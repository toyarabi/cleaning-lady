package cleaninglady.core.database

import cleaninglady.core.model.ScanOptions
import cleaninglady.core.model.value.FileHash
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class SqlLeftOutRepositoryTest {
    private val db = DatabaseFactory.inMemory()
    private val folderId = db.folders.add("/docs", ScanOptions(), now = 100).id

    @AfterTest
    fun close() = db.close()

    @Test
    fun leavingOutAndIncludingAgainIsRemembered() = runTest {
        db.leftOut.set(folderId, listOf(FileHash("0000000000000000000000000000000000000000000000000000000000000001"), FileHash("0000000000000000000000000000000000000000000000000000000000000002")), leftOut = true)
        assertEquals(setOf(FileHash("0000000000000000000000000000000000000000000000000000000000000001"), FileHash("0000000000000000000000000000000000000000000000000000000000000002")), db.leftOut.fileHashes(folderId))
        assertEquals(setOf(FileHash("0000000000000000000000000000000000000000000000000000000000000001"), FileHash("0000000000000000000000000000000000000000000000000000000000000002")), db.leftOut.observe(folderId).first())

        db.leftOut.set(folderId, listOf(FileHash("0000000000000000000000000000000000000000000000000000000000000001")), leftOut = false)
        assertEquals(setOf(FileHash("0000000000000000000000000000000000000000000000000000000000000002")), db.leftOut.fileHashes(folderId))
    }

    @Test
    fun leavingOutTwiceKeepsOneRow() {
        db.leftOut.set(folderId, listOf(FileHash("0000000000000000000000000000000000000000000000000000000000000001")), leftOut = true)
        db.leftOut.set(folderId, listOf(FileHash("0000000000000000000000000000000000000000000000000000000000000001")), leftOut = true)
        assertEquals(setOf(FileHash("0000000000000000000000000000000000000000000000000000000000000001")), db.leftOut.fileHashes(folderId))
    }

    @Test
    fun itBelongsToTheFolder() {
        val other = db.folders.add("/other", ScanOptions(), now = 100).id
        db.leftOut.set(folderId, listOf(FileHash("0000000000000000000000000000000000000000000000000000000000000001")), leftOut = true)
        assertEquals(emptySet(), db.leftOut.fileHashes(other))
    }

    @Test
    fun deletingTheFolderForgetsIt() {
        db.leftOut.set(folderId, listOf(FileHash("0000000000000000000000000000000000000000000000000000000000000001")), leftOut = true)
        db.folders.remove(folderId)
        assertEquals(emptySet(), db.leftOut.fileHashes(folderId))
    }
}
