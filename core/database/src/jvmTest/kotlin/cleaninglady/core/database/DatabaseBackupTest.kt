package cleaninglady.core.database

import java.io.File
import java.nio.file.Files
import java.sql.DriverManager
import java.time.LocalDateTime
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DatabaseBackupTest {

    private val root: File = Files.createTempDirectory("db-backup-test").toFile()
    private val db = root.resolve("cleaninglady.db")
    private val backups = root.resolve("backups")

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    private fun writeRow(file: File, value: String) {
        DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").use { c ->
            c.createStatement().use {
                it.execute("CREATE TABLE IF NOT EXISTS t(v TEXT)")
                it.execute("INSERT INTO t VALUES ('$value')")
            }
        }
    }

    private fun readRows(file: File): List<String> =
        DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").use { c ->
            c.createStatement().use { s ->
                s.executeQuery("SELECT v FROM t").use { r -> buildList { while (r.next()) add(r.getString(1)) } }
            }
        }

    @Test
    fun `no database means no backup`() {
        assertNull(DatabaseBackup.backup(db, backups))
        assertTrue(DatabaseBackup.list(backups).isEmpty())
    }

    @Test
    fun `backup holds the data and leaves the original alone`() {
        writeRow(db, "invoice")
        val copy = assertNotNull(DatabaseBackup.backup(db, backups, now = LocalDateTime.of(2026, 11, 29, 19, 40, 5)))
        assertEquals("cleaninglady-2026-11-29_194005.db", copy.name)
        assertEquals(listOf("invoice"), readRows(copy))
        assertEquals(listOf("invoice"), readRows(db))
    }

    @Test
    fun `two backups in the same second get different names`() {
        writeRow(db, "a")
        val now = LocalDateTime.of(2026, 11, 29, 19, 40, 5)
        val first = assertNotNull(DatabaseBackup.backup(db, backups, now = now))
        val second = assertNotNull(DatabaseBackup.backup(db, backups, now = now))
        assertTrue(first != second && first.exists() && second.exists())
    }

    @Test
    fun `keeps the newest copies plus one per day so quick restarts cannot push out older days`() {
        writeRow(db, "a")
        val start = LocalDateTime.of(2026, 11, 20, 10, 0, 0)
        // One copy on each of five days, then 12 quick restarts on the last day.
        (0L until 5L).forEach { DatabaseBackup.backup(db, backups, keepNewest = 3, keepDays = 30, now = start.plusDays(it)) }
        (1L..12L).forEach { DatabaseBackup.backup(db, backups, keepNewest = 3, keepDays = 30, now = start.plusDays(4).plusMinutes(it)) }

        val names = DatabaseBackup.list(backups).map { it.name }
        // 3 newest (all on the 24th) + the newest of the 20th..23rd.
        assertEquals(7, names.size, names.toString())
        listOf("2026-11-20", "2026-11-21", "2026-11-22", "2026-11-23").forEach { day ->
            assertTrue(names.any { it.startsWith("cleaninglady-$day") }, "missing $day in $names")
        }
    }

    @Test
    fun `days older than keepDays are removed beyond the newest copies`() {
        writeRow(db, "a")
        val start = LocalDateTime.of(2026, 10, 1, 10, 0, 0)
        (0L until 10L).forEach { DatabaseBackup.backup(db, backups, keepNewest = 2, keepDays = 3, now = start.plusDays(it)) }
        assertEquals(
            listOf("2026-10-10", "2026-10-09", "2026-10-08"),
            DatabaseBackup.list(backups).map { it.name.removePrefix("cleaninglady-").take(10) },
        )
    }

    @Test
    fun `a copy cut short never gets a backup's name and leaves nothing behind`() {
        // Not a database: VACUUM INTO fails, as when the disk is full or the app is killed.
        db.writeText("not a database, but long enough to look like a file " + "x".repeat(4096))
        assertNull(DatabaseBackup.backup(db, backups))
        assertEquals(emptyList(), backups.listFiles().orEmpty().map { it.name })
    }

    @Test
    fun `leftovers of a backup cut short are removed by the next one`() {
        writeRow(db, "a")
        backups.mkdirs()
        val leftover = backups.resolve("cleaninglady-2026-12-01_090000.db.tmp").apply { writeText("half a copy") }
        assertNotNull(DatabaseBackup.backup(db, backups, now = LocalDateTime.of(2026, 12, 8, 9, 0, 0)))
        assertTrue(!leftover.exists())
        assertEquals(listOf("cleaninglady-2026-12-08_090000.db"), backups.listFiles().orEmpty().map { it.name })
    }

    @Test
    fun `the oldest copies go when all copies together would take more than the cap, never the newest`() {
        writeRow(db, "a")
        val start = LocalDateTime.of(2026, 12, 1, 10, 0, 0)
        val size = assertNotNull(DatabaseBackup.backup(db, backups, now = start)).length()
        (1L..4L).forEach { DatabaseBackup.backup(db, backups, maxTotalBytes = size * 5 / 2, now = start.plusDays(it)) }
        assertEquals(
            listOf("2026-12-05", "2026-12-04"),
            DatabaseBackup.list(backups).map { it.name.removePrefix("cleaninglady-").take(10) },
        )

        // A cap below one copy still keeps the newest.
        DatabaseBackup.backup(db, backups, maxTotalBytes = 1, now = start.plusDays(5))
        assertEquals(listOf("cleaninglady-2026-12-06_100000.db"), DatabaseBackup.list(backups).map { it.name })
    }
}
