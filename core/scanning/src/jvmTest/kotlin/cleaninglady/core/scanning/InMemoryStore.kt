package cleaninglady.core.scanning

import cleaninglady.core.model.DuplicateGroup
import cleaninglady.core.model.FileRepository
import cleaninglady.core.model.FileWrite
import cleaninglady.core.model.Folder
import cleaninglady.core.model.FolderRepository
import cleaninglady.core.model.FolderSummary
import cleaninglady.core.model.Scan
import cleaninglady.core.model.ScanCounts
import cleaninglady.core.model.ScanOptions
import cleaninglady.core.model.ScanRepository
import cleaninglady.core.model.ScanStatus
import cleaninglady.core.model.ScannedFile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** Test double for the three repositories, with the same semantics as the SQLite implementation. */
class InMemoryStore : FolderRepository, ScanRepository, FileRepository {
    private val changes = MutableStateFlow(0)
    private val folderRows = mutableMapOf<Long, Folder>()
    private val scanRows = mutableMapOf<Long, Scan>()
    private val fileRows = mutableMapOf<Long, ScannedFile>()
    private var nextId = 1L

    /** How many times each rel path was written as new or changed, across all scans. */
    val upserts = mutableMapOf<String, Int>()

    private fun changed() = changes.value++

    // Folders

    override fun add(path: String, options: ScanOptions, now: Long): Folder =
        folderRows.values.firstOrNull { it.path == path }
            ?: Folder(nextId++, path, options, now).also { folderRows[it.id] = it; changed() }

    override fun folder(id: Long) = folderRows[id]
    override fun folders() = folderRows.values.sortedByDescending { it.addedAt }
    override fun observeAll(): Flow<List<Folder>> = changes.map { folders() }
    override fun updateOptions(id: Long, options: ScanOptions) {
        folderRows[id] = folderRows.getValue(id).copy(options = options); changed()
    }

    override fun remove(id: Long) {
        folderRows.remove(id)
        scanRows.values.removeAll { it.folderId == id }
        fileRows.values.removeAll { it.folderId == id }
        changed()
    }

    // Scans

    override fun start(folderId: Long, now: Long): Long =
        nextId++.also { scanRows[it] = Scan(it, folderId, now, null, ScanStatus.RUNNING, ScanCounts()); changed() }

    override fun updateCounts(scanId: Long, counts: ScanCounts) {
        scanRows[scanId] = scanRows.getValue(scanId).copy(counts = counts); changed()
    }

    override fun finish(scanId: Long, status: ScanStatus, now: Long, errorMessage: String?) {
        scanRows[scanId] = scanRows.getValue(scanId).copy(status = status, finishedAt = now); changed()
    }

    override fun latest(folderId: Long) = scanRows.values.filter { it.folderId == folderId }.maxByOrNull { it.id }
    override fun observeLatest(folderId: Long): Flow<Scan?> = changes.map { latest(folderId) }
    override fun markRunningAsInterrupted(now: Long): Long {
        val running = scanRows.values.filter { it.status == ScanStatus.RUNNING }
        running.forEach { scanRows[it.id] = it.copy(status = ScanStatus.INTERRUPTED, finishedAt = now) }
        return running.size.toLong()
    }

    override fun scan(id: Long) = scanRows[id]

    // Files

    override fun find(folderId: Long, relPath: String) =
        fileRows.values.firstOrNull { it.folderId == folderId && it.relPath == relPath }

    override fun saveBatch(folderId: Long, scanId: Long, writes: List<FileWrite>) {
        for (write in writes) when (write) {
            is FileWrite.Unchanged -> fileRows[write.fileId] = fileRows.getValue(write.fileId).copy(lastSeenScanId = scanId)
            is FileWrite.Upsert -> {
                upserts[write.relPath] = (upserts[write.relPath] ?: 0) + 1
                val existing = find(folderId, write.relPath)
                val id = existing?.id ?: nextId++
                fileRows[id] = ScannedFile(
                    id, folderId, write.relPath, write.size, write.modifiedAt, write.fileHash, write.detectedType,
                    write.extensionMismatch, write.error, existing?.firstSeenScanId ?: scanId, scanId,
                )
            }
        }
        changed()
    }

    override fun removeMissing(folderId: Long, scanId: Long): Int {
        val gone = fileRows.values.filter { it.folderId == folderId && it.lastSeenScanId < scanId }
        gone.forEach { fileRows.remove(it.id) }
        changed()
        return gone.size
    }

    override fun files(folderId: Long) = fileRows.values.filter { it.folderId == folderId }.sortedBy { it.relPath }

    override fun summary(folderId: Long): FolderSummary {
        val files = files(folderId)
        val groups = duplicateGroups(folderId)
        return FolderSummary(
            files = files.size.toLong(),
            bytes = files.sumOf { it.size },
            mismatches = files.count { it.extensionMismatch }.toLong(),
            unreadable = files.count { it.error != null }.toLong(),
            duplicateGroups = groups.size.toLong(),
            duplicateFiles = groups.sumOf { it.files.size }.toLong(),
            reclaimableBytes = groups.sumOf { it.size * (it.files.size - 1) },
        )
    }

    override fun observeSummary(folderId: Long): Flow<FolderSummary> = changes.map { summary(folderId) }

    override fun duplicateGroups(folderId: Long) = files(folderId)
        .filter { it.fileHash != null && it.size > 0 }
        .groupBy { it.fileHash!! }
        .filterValues { it.size > 1 }
        .map { (hash, files) -> DuplicateGroup(hash, files.first().size, files) }
        .sortedByDescending { it.size * (it.files.size - 1) }

    override fun mismatches(folderId: Long) = files(folderId).filter { it.extensionMismatch }
    override fun unreadable(folderId: Long) = files(folderId).filter { it.error != null }

    // One folder's scan only: no other folders to find copies in.
    override fun copiesInOtherFolders(folderId: Long) = emptyList<cleaninglady.core.model.OtherCopy>()
}
