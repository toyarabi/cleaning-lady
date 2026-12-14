package cleaninglady.core.database

import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.sql.DriverManager
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val log = KotlinLogging.logger {}

/**
 * Copies the database aside before the app opens (and possibly migrates) it, so a bug, a bad
 * migration or a deleted file can be undone by copying a backup back while the app is closed.
 *
 * Copies go to [dir] as `cleaninglady-YYYY-MM-DD_HHmmss.db`, made with `VACUUM INTO`, which also
 * picks up changes still in the WAL file after a crash. `VACUUM INTO` writes a `.tmp` file that gets
 * the copy's name only once complete, so a copy cut short (app killed, disk full) never passes for
 * a good one; such leftovers are deleted at the next backup. Kept: the [keepNewest] newest copies plus
 * the newest copy of each of the last [keepDays] days, so many quick restarts (or restarts after
 * the database was emptied) cannot push every good copy out; then the oldest go until all copies
 * together take at most [maxTotalBytes]. The newest copy always stays.
 */
object DatabaseBackup {

    private const val PREFIX = "cleaninglady-"
    private const val TMP = ".tmp"
    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss")

    /** Never throws: a failed backup is logged and the app still starts. Returns the new copy, if any. */
    fun backup(
        database: File,
        dir: File,
        keepNewest: Int = 10,
        keepDays: Int = 30,
        maxTotalBytes: Long = 2L * 1024 * 1024 * 1024,
        now: LocalDateTime = LocalDateTime.now(),
    ): File? {
        if (!database.isFile || database.length() == 0L) return null
        return try {
            dir.mkdirs()
            removeLeftovers(dir)
            val target = uniqueTarget(dir, now)
            val partial = dir.resolve(target.name + TMP)
            try {
                DriverManager.getConnection("jdbc:sqlite:${database.absolutePath}").use { connection ->
                    connection.createStatement().use { it.execute("VACUUM INTO '${partial.absolutePath.replace("'", "''")}'") }
                }
                Files.move(partial.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } finally {
                partial.delete()
            }
            log.info { "Database backed up to ${target.absolutePath} (${target.length()} bytes)" }
            prune(dir, keepNewest, keepDays, maxTotalBytes, now.toLocalDate())
            target
        } catch (e: Exception) {
            log.error(e) { "Database backup to ${dir.absolutePath} failed, starting anyway" }
            null
        }
    }

    private fun uniqueTarget(dir: File, now: LocalDateTime): File {
        val base = PREFIX + stamp.format(now)
        return generateSequence(0) { it + 1 }
            .map { n -> dir.resolve(if (n == 0) "$base.db" else "$base-$n.db") }
            .first { !it.exists() }
    }

    /** Backups this object made, newest first (the name sorts by time). */
    fun list(dir: File): List<File> =
        dir.listFiles { f -> f.isFile && f.name.startsWith(PREFIX) && f.name.endsWith(".db") }
            .orEmpty()
            .sortedByDescending { it.name }

    /** Copies a backup cut short left behind (the app was killed during `VACUUM INTO`). */
    private fun removeLeftovers(dir: File) {
        dir.listFiles { f -> f.isFile && f.name.startsWith(PREFIX) && f.name.endsWith(TMP) }.orEmpty().forEach { partial ->
            if (partial.delete()) log.warn { "Unfinished database backup removed: ${partial.name}" }
        }
    }

    private fun prune(dir: File, keepNewest: Int, keepDays: Int, maxTotalBytes: Long, today: LocalDate) {
        val all = list(dir)
        val keep = all.take(keepNewest).toMutableSet()
        all.groupBy { dayOf(it) }
            .filterKeys { day -> day != null && !day.isBefore(today.minusDays(keepDays.toLong() - 1)) }
            .values
            .forEach { sameDay -> keep += sameDay.first() }
        // Newest first: the oldest go until the rest fits, the newest always stays.
        var total = 0L
        val kept = all.filter { it in keep }.filterIndexed { index, copy ->
            total += copy.length()
            index == 0 || total <= maxTotalBytes
        }
        (all - kept.toSet()).forEach { old ->
            if (old.delete()) log.info { "Old database backup removed: ${old.name}" }
        }
    }

    private fun dayOf(file: File): LocalDate? =
        runCatching { LocalDate.parse(file.name.removePrefix(PREFIX).take(10)) }.getOrNull()
            ?: runCatching { Instant.ofEpochMilli(file.lastModified()).atZone(ZoneId.systemDefault()).toLocalDate() }.getOrNull()
}
