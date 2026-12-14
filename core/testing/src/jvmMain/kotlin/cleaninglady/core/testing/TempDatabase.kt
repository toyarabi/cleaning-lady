package cleaninglady.core.testing

import cleaninglady.core.database.AppDatabase
import cleaninglady.core.database.DatabaseFactory
import kotlinx.coroutines.CoroutineDispatcher
import java.nio.file.Files
import java.nio.file.Path

/**
 * The app's database in a temp file, as in the app: the in-memory driver shares one connection between
 * threads, so a read transaction on one thread can nest into a scan's write transaction and change
 * notifications get lost. Queries run on [dispatcher]. [close] deletes it with its WAL files.
 */
class TempDatabase(dispatcher: CoroutineDispatcher, prefix: String = "test") : AutoCloseable {
    val file: Path = Files.createTempFile(prefix, ".db")
    val db: AppDatabase = DatabaseFactory.open(file.toFile(), dispatcher)

    override fun close() {
        db.close()
        listOf("", "-wal", "-shm").forEach { Files.deleteIfExists(Path.of("$file$it")) }
    }
}
