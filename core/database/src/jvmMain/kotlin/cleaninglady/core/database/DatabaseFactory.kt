package cleaninglady.core.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import cleaninglady.core.database.db.CleaningLadyDatabase
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.util.Properties

private val log = KotlinLogging.logger {}

object DatabaseFactory {

    /**
     * Opens (creating or migrating as needed) the database at [file]. [ioDispatcher] runs the repositories' flows;
     * a test can pass its own to run them in virtual time.
     */
    fun open(file: File, ioDispatcher: CoroutineDispatcher = Dispatchers.IO): AppDatabase {
        file.parentFile?.mkdirs()
        log.info { "Opening database ${file.absolutePath}" }
        val driver = JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}", pragmas(wal = true), CleaningLadyDatabase.Schema)
        return AppDatabase(driver, ioDispatcher)
    }

    /** Throwaway database for tests; [ioDispatcher] as in [open]. */
    fun inMemory(ioDispatcher: CoroutineDispatcher = Dispatchers.IO): AppDatabase =
        AppDatabase(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, pragmas(wal = false), CleaningLadyDatabase.Schema), ioDispatcher)

    /**
     * Applied by sqlite-jdbc to every connection. WAL lets a scan write while screens read;
     * foreign keys make deleting a folder cascade to its scans and files.
     */
    private fun pragmas(wal: Boolean) = Properties().apply {
        setProperty("foreign_keys", "true")
        setProperty("busy_timeout", "5000")
        if (wal) {
            setProperty("journal_mode", "WAL")
            setProperty("synchronous", "NORMAL")
        }
    }
}
