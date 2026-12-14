package cleaninglady.core.filesystem

import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ScannedPathsTest {
    private val parent = Files.createTempDirectory("paths")
    private val root = Files.createDirectories(parent.resolve("Inbox"))

    @AfterTest
    fun tearDown() {
        parent.toFile().deleteRecursively()
    }

    @Test
    fun aPathInTheFolderResolves() {
        assertEquals(root.toAbsolutePath().normalize().resolve("a/b.pdf"), resolveInside(root.toString(), "a/./x/../b.pdf"))
    }

    @Test
    fun nothingOutsideTheFolderNorTheFolderItself() {
        for (rel in listOf("../secret.txt", "a/../../secret.txt", parent.resolve("secret.txt").toString(), "", ".")) {
            assertFailsWith<IllegalArgumentException>(rel) { resolveInside(root.toString(), rel) }
        }
    }

    @Test
    fun theHasherRefusesAPathOutsideTheFolder() {
        // It read any path the database held before.
        Files.writeString(parent.resolve("secret.txt"), "not yours")

        assertFailsWith<IllegalArgumentException> { runBlocking { Sha256FileHasher().fingerprint(root.toString(), "../secret.txt") } }
    }
}
