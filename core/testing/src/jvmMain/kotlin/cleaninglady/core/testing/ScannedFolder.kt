package cleaninglady.core.testing

import cleaninglady.core.database.AppDatabase
import cleaninglady.core.filesystem.FolderPaths
import cleaninglady.core.filesystem.NioFolderWalker
import cleaninglady.core.filesystem.Sha256FileHasher
import cleaninglady.core.model.JobState
import cleaninglady.core.model.ScanOptions
import cleaninglady.core.scanning.ScanService
import cleaninglady.core.scanning.WorkLock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertTrue

/**
 * A real folder on disk ([root], named [name] plus a random suffix), the app's database in a temp
 * file, an app scope and a scan service with its work lock, as the app wires them, all on [dispatcher]
 * (the test's `StandardTestDispatcher`: one thread, virtual time). [close] (from `@AfterTest`)
 * cancels the scope and deletes the folder and the database.
 */
class ScannedFolder(val dispatcher: CoroutineDispatcher, name: String = "Inbox") : AutoCloseable {
    val root: Path = Files.createTempDirectory(name)

    /** [root] as the app stores folder paths. */
    val path: String = FolderPaths.normalize(root.toString())

    private val database = TempDatabase(dispatcher, name)
    val db: AppDatabase = database.db
    val scope = CoroutineScope(SupervisorJob() + dispatcher)
    val lock = WorkLock()
    val scanner = ScanService(
        db.folders, db.scans, db.files, NioFolderWalker(), Sha256FileHasher(ioDispatcher = dispatcher), scope, dispatcher, System::currentTimeMillis, workLock = lock,
    )

    /** Writes [text] to [rel] in the folder. */
    fun write(rel: String, text: String, modifiedAt: Long? = null): Path = root.write(rel, text, modifiedAt)

    /** Adds [path] (the folder by default) to the app's folders. */
    fun addFolder(options: ScanOptions = ScanOptions(), now: Long = 1, path: String = this.path): Long = db.folders.add(path, options, now).id

    /** Scans folder [id] to the end. */
    suspend fun scan(id: Long) {
        assertTrue(scanner.start(id), "The scan didn't start")
        scanner.state.await { it is JobState.Completed }
    }

    /** Adds the folder and scans it. */
    suspend fun addAndScan(options: ScanOptions = ScanOptions(), now: Long = 1): Long = addFolder(options, now).also { scan(it) }

    override fun close() {
        scope.cancel()
        database.close()
        root.toFile().deleteRecursively()
    }
}
