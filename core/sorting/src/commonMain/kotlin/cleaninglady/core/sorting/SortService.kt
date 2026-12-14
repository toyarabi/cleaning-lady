package cleaninglady.core.sorting

import kotlinx.datetime.LocalDate
import cleaninglady.core.model.TypeRule
import cleaninglady.core.model.ClassificationSettings
import cleaninglady.core.model.DocumentClassification
import cleaninglady.core.model.ScanRunner
import cleaninglady.core.filesystem.contentProblem
import cleaninglady.core.filesystem.FileHasher
import cleaninglady.core.filesystem.FileTransfer
import cleaninglady.core.filesystem.FileTrash
import cleaninglady.core.filesystem.FolderWalker
import cleaninglady.core.filesystem.WalkEntry
import cleaninglady.core.model.ClassificationRepository
import cleaninglady.core.model.FileRepository
import cleaninglady.core.model.FileType
import cleaninglady.core.model.FilingOutcome
import cleaninglady.core.model.FilingRecord
import cleaninglady.core.model.FilingRepository
import cleaninglady.core.model.FolderRepository
import cleaninglady.core.model.FolderTemplate
import cleaninglady.core.model.LeftOutRepository
import cleaninglady.core.model.ScanOptions
import cleaninglady.core.model.ScannedFile
import cleaninglady.core.model.SettingsStore
import cleaninglady.core.model.SortMode
import cleaninglady.core.model.value.FileHash
import cleaninglady.core.scanning.WorkLock
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private val log = KotlinLogging.logger {}

/**
 * Sorts a folder's confirmed documents into the destination from Settings → Classification.
 *
 * [plan] is the dry run: it reads the database and the destination and touches nothing. It looks
 * for each document's content anywhere in the destination (any name, any folder), so a document
 * sorted before, renamed or not, isn't placed twice. [apply] then carries out a plan the user has
 * seen, checking each step again against the disk: a source that changed or a target that
 * appeared meanwhile is skipped, never overwritten.
 */
class SortService(
    private val folders: FolderRepository,
    private val files: FileRepository,
    private val classifications: ClassificationRepository,
    /** Where every handled file is written down for good. */
    private val filings: FilingRepository,
    private val settings: SettingsStore,
    private val walker: FolderWalker,
    private val hasher: FileHasher,
    private val transfer: FileTransfer,
    private val trash: FileTrash,
    private val scanner: ScanRunner,
    private val workLock: WorkLock,
    private val ioDispatcher: CoroutineDispatcher,
    /** An absolute, normalized path for a destination as typed ("~" resolved). */
    private val resolvePath: (String) -> String,
    /** Epoch ms, for the filing history. */
    private val clock: () -> Long,
    /** Contents the user left out: held, never filed, never looked for in the destination. */
    private val leftOut: LeftOutRepository,
    /**
     * Whether Content Extraction can read a file of this type and extension: such a file without
     * text is a document not ready yet (held). Every other file is an "other file" and goes to
     * [OTHER_FOLDER] with its path in the scanned folder, so nothing is left behind; an empty one goes to the Trash with Move. Null: only documents are listed.
     */
    private val readable: ((FileType, String) -> Boolean)?,
) : SortRunner {

    /**
     * The dry run for [folderId] with the current settings. [onProgress]: archive files looked at so far.
     *
     * [checkDestination] false: a quick preview from the database only, the list before a dry run; the
     * destination isn't read, so nothing shows as already there and an unreadable one isn't noticed.
     */
    override suspend fun plan(folderId: Long, checkDestination: Boolean, onProgress: (Int) -> Unit): SortPlan = withContext(ioDispatcher) {
        val rules = settings.classification.value
        val folder = folders.folder(folderId)
            ?: return@withContext SortPlan(folderId, "", "", rules.mode, emptyList(), 0, SortProblem.FOLDER_MISSING)
        val destination = rules.destination.trim().takeIf { it.isNotEmpty() }?.let(resolvePath).orEmpty()
        fun failed(problem: SortProblem) = SortPlan(folderId, folder.path, destination, rules.mode, emptyList(), 0, problem)
        if (destination.isEmpty()) return@withContext failed(SortProblem.NO_DESTINATION)
        if (destination == folder.path) return@withContext failed(SortProblem.SAME_AS_FOLDER)

        val byHash = classifications.observe(folderId).first().associateBy { it.fileHash }
        // Every document the Classification screen lists (one per content with text), classified or not.
        val hashes = (classifications.targets(folderId).map { it.fileHash } + byHash.keys).toSet()
        val archive = if (!checkDestination) ArchiveIndex.EMPTY else try {
            ArchiveIndex.read(destination, folder.path, walker, transfer, onProgress)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn(e) { "SORT: can't read the destination $destination" }
            return@withContext failed(SortProblem.DESTINATION_UNREADABLE)
        }

        val all = files.files(folderId)
        // A destination inside the scanned folder: what's already in it was sorted before.
        val builder = PlanBuilder(archive, leftOut.fileHashes(folderId), relativeTo(folder.path, destination))
        builder.documents(hashes, all.filter { it.fileHash != null }.groupBy { it.fileHash!! }, byHash, rules)
        // Every other file of the folder: not a document the Classification screen lists.
        if (readable != null) builder.others(all, hashes, rules.mode, readable)
        val plan = SortPlan(folderId, folder.path, destination, rules.mode, builder.items, builder.inside)
        if (checkDestination) log.info {
            "SORT: dry run for ${folder.path} → $destination (${rules.mode}): ${plan.toPlace} to place, " +
                "${plan.alreadyThere} already there, ${plan.held} held, ${plan.insideDestination} inside the destination"
        }
        plan
    }

    /**
     * One dry run's items, content by content: each content's oldest copy is placed (or found already archived)
     * and the other copies follow it. Remembers the targets taken so far, so two contents never get one name.
     */
    private inner class PlanBuilder(private val archive: ArchiveIndex, private val leftOut: Set<FileHash>, private val destinationRel: String?) {
        val items = ArrayList<SortItem>()

        /** Files skipped because they are inside the destination. */
        var inside = 0
            private set
        private val takenTargets = HashMap<String, FileHash>()

        private fun outside(list: List<ScannedFile>) = list.filter { file ->
            val isInside = destinationRel != null && (file.relPath + "/").startsWith("$destinationRel/")
            if (isInside) inside++
            !isInside
        }

        private fun taken(target: String) = archive.contains(target) || takenTargets.containsKey(target)

        /** The documents [hashes], with their [copies] in the folder and what is stored about them ([byHash]). */
        suspend fun documents(
            hashes: Set<FileHash>,
            copies: Map<FileHash, List<ScannedFile>>,
            byHash: Map<FileHash, DocumentClassification>,
            rules: ClassificationSettings,
        ) {
            for (sha in hashes.sortedBy { copies[it]?.let(::oldest)?.relPath.orEmpty() }) {
                val sources = outside(copies[sha].orEmpty())
                if (sources.isEmpty()) continue
                val doc = byHash[sha]
                val rule = doc?.let { rules.rule(it.finalType) }
                val date = doc?.finalDate
                val target = targetOf(rule, date, oldest(sources).name, sha)
                val hold = holdReason(sha in leftOut, doc, rule, date)
                // Only a confirmed document of a sorted type is looked for in the destination: then
                // content already there counts as sorted, even without a date.
                val lookUp = doc != null && doc.reviewed && hold != HoldReason.TYPE_OFF && hold != HoldReason.LEFT_OUT
                decide(sha, sources, target, hold, lookUp) { file, action -> SortItem(sha, file, doc?.finalType, date, target, action) }
            }
        }

        /** The folder's other readable files (not in [documents]): empty ones, documents without text, and the rest to [OTHER_FOLDER]. */
        suspend fun others(all: List<ScannedFile>, documents: Set<FileHash>, mode: SortMode, readable: (FileType, String) -> Boolean) {
            val rest = all.filter { it.fileHash != null && it.error == null && it.fileHash !in documents }
            val (empty, nonEmpty) = outside(rest).partition { it.size == 0L || it.detectedType == FileType.EMPTY }
            for (file in empty.sortedBy { it.relPath }) {
                val action = when {
                    file.fileHash in leftOut -> SortAction.Held(HoldReason.LEFT_OUT)
                    mode == SortMode.MOVE -> SortAction.TrashEmpty
                    else -> SortAction.Held(HoldReason.EMPTY)
                }
                items += SortItem(file.fileHash!!, file, null, null, null, action, other = true)
            }
            val bySha = nonEmpty.groupBy { it.fileHash!! }
            for ((sha, sources) in bySha.entries.sortedBy { oldest(it.value).relPath }) {
                val first = oldest(sources)
                val type = first.detectedType ?: FileType.UNKNOWN
                if (readable(type, first.extension)) {
                    // A document whose text isn't read (yet): not extracted, or it can't be (a password).
                    val hold = if (sha in leftOut) HoldReason.LEFT_OUT else HoldReason.NO_TEXT
                    sources.forEach { items += SortItem(sha, it, null, null, null, SortAction.Held(hold), other = false) }
                    continue
                }
                // Its path in the scanned folder under other/; the hash code only when that name is taken.
                val plain = "$OTHER_FOLDER/${first.relPath}"
                val target = if (taken(plain)) {
                    val dir = first.relPath.substringBeforeLast('/', "")
                    "$OTHER_FOLDER/" + (if (dir.isEmpty()) "" else "$dir/") + FolderTemplate.fileName(first.name, sha)
                } else plain
                val hold = if (sha in leftOut) HoldReason.LEFT_OUT else null
                decide(sha, sources, target, hold, lookUp = hold == null) { file, action -> SortItem(sha, file, null, null, target, action, other = true) }
            }
        }

        /**
         * One content's copies [sources]: the oldest is placed at [target] (or found already archived,
         * when [lookUp]), unless [hold] says why not; the other copies follow it.
         */
        private suspend fun decide(sha: FileHash, sources: List<ScannedFile>, target: String?, hold: HoldReason?, lookUp: Boolean, item: (ScannedFile, SortAction) -> SortItem) {
            val first = oldest(sources)
            val existing = if (lookUp) archive.findAll(sha, first.size, hasher) else emptyList()
            val primary = when {
                existing.isNotEmpty() -> {
                    // Can it go to its planned path instead, if the user chooses so?
                    val blocked = when {
                        target == null -> ReplaceBlock.NO_FOLDER
                        target in existing -> ReplaceBlock.AT_TARGET
                        taken(target) -> ReplaceBlock.NAME_TAKEN
                        else -> null
                    }
                    if (blocked == null) takenTargets[target!!] = sha
                    SortAction.AlreadyArchived(existing, replaceBlocked = blocked)
                }
                hold != null -> SortAction.Held(hold)
                else -> {
                    val placed = target!!
                    if (taken(placed)) SortAction.Held(HoldReason.NAME_TAKEN)
                    else SortAction.Place(placed).also { takenTargets[placed] = sha }
                }
            }
            items += item(first, primary)
            for (other in sources - first) {
                items += item(
                    other,
                    when (primary) {
                        is SortAction.Place -> SortAction.ExtraCopy(first.relPath, primary.target)
                        is SortAction.AlreadyArchived -> primary.copy(copyOf = first.relPath)
                        // Held: every copy is.
                        else -> primary
                    },
                )
            }
        }
    }

    /**
     * Carries out [plan]: places files first, then (Move only) sends to the Trash the copies whose
     * content is safely in the destination. Rescans the folder when a file left it, also when
     * cancelled (Stop) part way. [onItem]: each item's outcome as it happens, with (done, total).
     */
    override suspend fun apply(plan: SortPlan, onItem: (ItemOutcome, Int, Int) -> Unit): SortResult {
        if (plan.problem != null) return SortResult.Done(emptyList())
        if (!workLock.tryAcquire()) {
            log.info { "SORT: not started for ${plan.folderPath}: a scan or another job is running" }
            return SortResult.Busy
        }
        val outcomes = ArrayList<ItemOutcome>()
        try {
            withContext(ioDispatcher) { applyAll(plan, outcomes, onItem) }
        } finally {
            workLock.release()
            if (outcomes.any { it.outcome is Outcome.Moved || it.outcome is Outcome.Trashed || it.outcome is Outcome.Replaced || it.outcome == Outcome.EmptyTrashed }) {
                withContext(NonCancellable) { scanner.start(plan.folderId) }
            }
        }
        return SortResult.Done(outcomes)
    }

    /**
     * Undoes [outcomes] of [plan]'s run: moved files go back where they were, copies go to the
     * Trash. Only while the file in the destination still has the content; a moved file whose old
     * place is taken again stays. Files sent to the Trash (also archived copies a replacement sent
     * there) can't be brought back from here. Waits for a running job (the rescan the move started)
     * instead of refusing.
     */
    override suspend fun undo(plan: SortPlan, outcomes: List<ItemOutcome>): SortResult {
        workLock.acquire()
        val undone = ArrayList<ItemOutcome>()
        val runAt = clock()
        try {
            withContext(ioDispatcher) {
                for (done in outcomes) {
                    val item = done.item
                    val (target, moved) = when (val o = done.outcome) {
                        is Outcome.Moved -> o.target to true
                        is Outcome.Copied -> o.target to false
                        is Outcome.Replaced -> o.target to o.moved
                        else -> continue
                    }
                    val result = try {
                        when {
                            !hasContent(plan.destination, target, item.fileHash) -> Outcome.Skipped("Changed or gone in the destination")
                            moved && transfer.exists("${plan.folderPath}/${item.file.relPath}") -> Outcome.Skipped("Another file is at its old place")
                            moved -> {
                                transfer.move("${plan.destination}/$target", "${plan.folderPath}/${item.file.relPath}")
                                Outcome.MovedBack
                            }
                            !trash.isAvailable -> Outcome.Skipped("No Trash on this system")
                            else -> {
                                trash.moveToTrash(plan.destination, target)
                                Outcome.MovedBack
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        log.warn(e) { "SORT: undo of ${item.file.relPath} failed" }
                        Outcome.Failed(e.message ?: e::class.simpleName.orEmpty())
                    }
                    log.info { "SORT: undo ${item.file.relPath}: $result" }
                    record(plan, runAt, item, result, undoneTarget = target)
                    undone += ItemOutcome(item, result)
                }
            }
        } finally {
            workLock.release()
            if (plan.mode == SortMode.MOVE && undone.any { it.outcome is Outcome.MovedBack }) {
                withContext(NonCancellable) { scanner.start(plan.folderId) }
            }
        }
        return SortResult.Done(undone)
    }

    private suspend fun applyAll(plan: SortPlan, outcomes: MutableList<ItemOutcome>, onItem: (ItemOutcome, Int, Int) -> Unit) {
        val move = plan.mode == SortMode.MOVE
        log.info { "SORT: applying ${plan.items.size} item(s) for ${plan.folderPath} → ${plan.destination} (${plan.mode})" }
        val runAt = clock()
        // Places before removals: an extra copy is only removed once its content is in place.
        val ordered = plan.items.sortedBy { item ->
            val action = item.action
            if (action is SortAction.Place || (plan.replaces(item) && (action as SortAction.AlreadyArchived).copyOf == null)) 0 else 1
        }
        for ((index, item) in ordered.withIndex()) {
            val outcome = try {
                applyOne(plan, item, move)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.warn(e) { "SORT: ${item.file.relPath} failed" }
                Outcome.Failed(e.message ?: e::class.simpleName.orEmpty())
            }
            if (outcome !is Outcome.Unchanged) {
                log.info { "SORT: ${item.file.relPath}: $outcome" }
                record(plan, runAt, item, outcome)
            }
            val done = ItemOutcome(item, outcome)
            outcomes += done
            onItem(done, index + 1, ordered.size)
        }
        log.info { "SORT: done for ${plan.folderPath}: ${outcomes.groupingBy { it.outcome::class.simpleName }.eachCount()}" }
    }

    /** Writes [outcome] to the filing history; [undoneTarget]: Undo of the file filed there. Never fails the run. */
    private fun record(plan: SortPlan, runAt: Long, item: SortItem, outcome: Outcome, undoneTarget: String? = null) {
        val undo = undoneTarget != null
        val (kind, target) = when (outcome) {
            is Outcome.Moved -> FilingOutcome.MOVED to outcome.target
            is Outcome.Copied -> FilingOutcome.COPIED to outcome.target
            is Outcome.Replaced -> FilingOutcome.REPLACED to outcome.target
            is Outcome.Trashed -> FilingOutcome.TRASHED to outcome.archived
            Outcome.EmptyTrashed -> FilingOutcome.TRASHED to null
            is Outcome.AlreadyThere -> FilingOutcome.ALREADY_THERE to outcome.archived
            Outcome.MovedBack -> FilingOutcome.UNDONE to undoneTarget
            is Outcome.Skipped -> (if (undo) FilingOutcome.UNDO_SKIPPED else FilingOutcome.SKIPPED) to (undoneTarget ?: item.target)
            is Outcome.Failed -> (if (undo) FilingOutcome.UNDO_FAILED else FilingOutcome.FAILED) to (undoneTarget ?: item.target)
            Outcome.Unchanged -> return
        }
        val record = FilingRecord(
            runAt = runAt,
            filedAt = clock(),
            fileHash = item.fileHash,
            size = item.file.size,
            sourceFolder = plan.folderPath,
            sourcePath = item.file.relPath,
            destination = plan.destination,
            mode = plan.mode,
            outcome = kind,
            target = target,
            trashedArchived = (outcome as? Outcome.Replaced)?.trashedArchived.orEmpty(),
            type = item.type,
            date = item.date?.toString(),
            detail = (outcome as? Outcome.Skipped)?.reason ?: (outcome as? Outcome.Failed)?.message,
        )
        runCatching { filings.record(record) }.onFailure { log.warn(it) { "SORT: filing history for ${item.file.relPath} not saved" } }
    }

    private suspend fun applyOne(plan: SortPlan, item: SortItem, move: Boolean): Outcome {
        val source = "${plan.folderPath}/${item.file.relPath}"
        return when (val action = item.action) {
            is SortAction.Held -> Outcome.Unchanged
            SortAction.TrashEmpty -> {
                if (!move) return Outcome.Unchanged
                if (!trash.isAvailable) return Outcome.Skipped("No Trash on this system")
                sourceProblem(plan.folderPath, item)?.let { return Outcome.Skipped(it) }
                trash.moveToTrash(plan.folderPath, item.file.relPath)
                Outcome.EmptyTrashed
            }
            is SortAction.Place -> {
                sourceProblem(plan.folderPath, item)?.let { return Outcome.Skipped(it) }
                val target = "${plan.destination}/${action.target}"
                if (transfer.exists(target)) {
                    // Appeared since the dry run: the same content counts as already there, anything else stays.
                    return if (hasContent(plan.destination, action.target, item.fileHash)) removeSource(plan, item, move, action.target)
                    else Outcome.Skipped("A different file is already at ${action.target}")
                }
                if (move) {
                    transfer.move(source, target)
                    Outcome.Moved(action.target)
                } else {
                    transfer.copy(source, target)
                    Outcome.Copied(action.target)
                }
            }
            is SortAction.AlreadyArchived -> when {
                !plan.replaces(item) -> {
                    if (!move) return Outcome.Unchanged
                    val archived = action.existing.firstOrNull { hasContent(plan.destination, it, item.fileHash) }
                        ?: return Outcome.Skipped("The copy in the destination is gone or changed")
                    removeSource(plan, item, move, archived)
                }
                action.copyOf == null -> replaceArchived(plan, item, action, move)
                else -> {
                    // Another copy of this content takes the new location.
                    val target = item.target!!
                    if (!move) return Outcome.Unchanged
                    if (!hasContent(plan.destination, target, item.fileHash)) return Outcome.Skipped("Its other copy wasn't placed")
                    removeSource(plan, item, move, target)
                }
            }
            is SortAction.ExtraCopy -> {
                if (!move) return Outcome.Unchanged
                if (!hasContent(plan.destination, action.target, item.fileHash)) return Outcome.Skipped("Its other copy wasn't placed")
                removeSource(plan, item, move, action.target)
            }
        }
    }

    /**
     * "Use new location": [item] goes to its planned path, then every archived copy that still has
     * the content goes to the Trash (a changed one is left alone).
     */
    private suspend fun replaceArchived(plan: SortPlan, item: SortItem, action: SortAction.AlreadyArchived, move: Boolean): Outcome {
        if (!trash.isAvailable) return Outcome.Skipped("No Trash on this system")
        sourceProblem(plan.folderPath, item)?.let { return Outcome.Skipped(it) }
        val relTarget = item.target!!
        val target = "${plan.destination}/$relTarget"
        if (transfer.exists(target)) return Outcome.Skipped("A different file is already at $relTarget")
        if (move) transfer.move("${plan.folderPath}/${item.file.relPath}", target) else transfer.copy("${plan.folderPath}/${item.file.relPath}", target)
        val trashed = action.existing.filter { hasContent(plan.destination, it, item.fileHash) }
        trashed.forEach { trash.moveToTrash(plan.destination, it) }
        return Outcome.Replaced(relTarget, trashed, moved = move)
    }

    /** The content is at [archived] in the destination: with Move the source goes to the Trash. */
    private suspend fun removeSource(plan: SortPlan, item: SortItem, move: Boolean, archived: String): Outcome {
        if (!move) return Outcome.AlreadyThere(archived)
        if (!trash.isAvailable) return Outcome.Skipped("No Trash on this system")
        sourceProblem(plan.folderPath, item)?.let { return Outcome.Skipped(it) }
        trash.moveToTrash(plan.folderPath, item.file.relPath)
        return Outcome.Trashed(archived)
    }

    /** Null when the source still has the planned content. */
    private suspend fun sourceProblem(root: String, item: SortItem): String? = hasher.contentProblem(root, item.file.relPath, item.fileHash)

    private suspend fun hasContent(root: String, relPath: String, fileHash: FileHash): Boolean = hasher.contentProblem(root, relPath, fileHash) == null

    private fun oldest(files: List<ScannedFile>): ScannedFile = files.minWith(compareBy({ it.modifiedAt }, { it.relPath }))
}

/** Where files that aren't documents go in the destination, under their path in the scanned folder. */
/** Where a document goes (or would go once confirmed), when its type's folder can be worked out for [date]. */
internal fun targetOf(rule: TypeRule?, date: LocalDate?, name: String, sha: FileHash): String? =
    rule?.takeIf { it.sort && FolderTemplate.error(it.folder) == null && (date != null || !FolderTemplate.usesDate(it.folder)) }
        ?.let { "${FolderTemplate.render(it.folder, date)}/${FolderTemplate.fileName(name, sha)}" }

/** Why a document isn't filed, in the design's order (the first that applies is shown); null: it is. */
internal fun holdReason(leftOut: Boolean, doc: DocumentClassification?, rule: TypeRule?, date: LocalDate?): HoldReason? = when {
    leftOut -> HoldReason.LEFT_OUT
    doc == null || rule == null -> HoldReason.NOT_CLASSIFIED
    !rule.sort -> HoldReason.TYPE_OFF
    FolderTemplate.usesDate(rule.folder) && date == null -> HoldReason.NEEDS_DATE
    !doc.reviewed && doc.needsReview -> HoldReason.NEEDS_REVIEW
    !doc.reviewed -> HoldReason.NOT_CONFIRMED
    FolderTemplate.error(rule.folder) != null -> HoldReason.BAD_FOLDER
    else -> null
}

const val OTHER_FOLDER = "other"

/** [path] relative to [root] when it lies strictly inside it, else null. */
internal fun relativeTo(root: String, path: String): String? {
    val prefix = root.trimEnd('/', '\\') + "/"
    val p = path.replace('\\', '/')
    val r = prefix.replace('\\', '/')
    return if (p.startsWith(r) && p.length > r.length) p.substring(r.length).trimEnd('/') else null
}

/** Files a folder's documents, as the Cleaning screen sees it; see [SortService]. */
interface SortRunner {
    /** The dry run for [folderId]; [checkDestination] false: from the database only. */
    suspend fun plan(folderId: Long, checkDestination: Boolean = true, onProgress: (Int) -> Unit = {}): SortPlan

    /** Carries out [plan], reporting each item to [onItem] (outcome, done, total). */
    suspend fun apply(plan: SortPlan, onItem: (ItemOutcome, Int, Int) -> Unit = { _, _, _ -> }): SortResult

    /** Puts back what [outcomes] of [plan] moved. */
    suspend fun undo(plan: SortPlan, outcomes: List<ItemOutcome>): SortResult
}

sealed interface SortResult {
    /** A scan or another job is running; nothing was touched. */
    data object Busy : SortResult

    data class Done(val outcomes: List<ItemOutcome>) : SortResult
}

data class ItemOutcome(val item: SortItem, val outcome: Outcome)

sealed interface Outcome {
    /** [target] relative to the destination. */
    data class Moved(val target: String) : Outcome
    data class Copied(val target: String) : Outcome

    /** Moved to the Trash: its content is at [archived] in the destination. */
    data class Trashed(val archived: String) : Outcome

    /**
     * "Use new location": moved ([moved]) or copied to [target]; [trashedArchived], the archived
     * copies with the same content, went to the Trash.
     */
    data class Replaced(val target: String, val trashedArchived: List<String>, val moved: Boolean) : Outcome

    /** Move: an empty file went to the Trash, nothing to keep. */
    data object EmptyTrashed : Outcome

    /** Copy mode: its content is already at [archived]; the file stays. */
    data class AlreadyThere(val archived: String) : Outcome

    /** Held, or already there with Copy: nothing to do. */
    data object Unchanged : Outcome

    /** Undo: moved back to where it was, or the copy sent to the Trash. */
    data object MovedBack : Outcome

    data class Skipped(val reason: String) : Outcome
    data class Failed(val message: String) : Outcome
}
