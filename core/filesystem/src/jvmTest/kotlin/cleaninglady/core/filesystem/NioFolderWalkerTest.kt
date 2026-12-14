package cleaninglady.core.filesystem

import cleaninglady.core.model.ScanOptions
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class NioFolderWalkerTest {

    private val root: Path = Files.createTempDirectory("walker")
    private val walker = NioFolderWalker()

    @AfterTest
    fun cleanUp() {
        root.toFile().deleteRecursively()
    }

    private fun file(rel: String, text: String = "x") {
        root.resolve(rel).also { it.parent.createDirectories() }.writeText(text)
    }

    private fun walk(options: ScanOptions = ScanOptions()) =
        walker.walk(root.toString(), options).map { it.relPath }.toList()

    @Test
    fun walksSubfoldersInNameOrder() {
        file("b.txt"); file("a.txt"); file("sub/c.txt"); file("sub/deeper/d.txt"); file("z/e.txt")
        assertEquals(listOf("a.txt", "b.txt", "sub/c.txt", "sub/deeper/d.txt", "z/e.txt"), walk())
    }

    @Test
    fun alwaysSkipsGitFolders() {
        file("a.txt"); file(".git/HEAD"); file("nested/.git/config"); file("nested/b.txt")
        assertEquals(listOf("a.txt", "nested/b.txt"), walk())
        assertEquals(listOf("a.txt", "nested/b.txt"), walk(ScanOptions(includeHidden = true)))
    }

    @Test
    fun hiddenFilesAndFoldersOnlyWhenIncluded() {
        file("a.txt"); file(".env"); file(".cache/x.bin")
        assertEquals(listOf("a.txt"), walk())
        assertEquals(listOf(".env", "a.txt", ".cache/x.bin"), walk(ScanOptions(includeHidden = true)))
    }

    @Test
    fun topLevelOnlyWithoutSubfolders() {
        file("a.txt"); file("sub/b.txt")
        assertEquals(listOf("a.txt"), walk(ScanOptions(includeSubfolders = false)))
    }

    @Test
    fun skipsSymbolicLinks() {
        file("real/a.txt")
        root.resolve("loop").createSymbolicLinkPointingTo(root)
        root.resolve("link.txt").createSymbolicLinkPointingTo(root.resolve("real/a.txt"))
        assertEquals(listOf("real/a.txt"), walk())
    }

    @Test
    fun reportsSizeAndModifiedTime() {
        file("a.txt", "hello")
        val entry = walker.walk(root.toString(), ScanOptions()).single() as WalkEntry.File
        assertEquals(5, entry.size)
        assertEquals(Files.getLastModifiedTime(root.resolve("a.txt")).toMillis(), entry.modifiedAt)
    }

    @Test
    fun unreadableFolderIsReportedAndWalkContinues() {
        file("locked/secret.txt"); file("open/a.txt")
        val locked = root.resolve("locked").toFile()
        locked.setReadable(false)
        try {
            val entries = walker.walk(root.toString(), ScanOptions()).toList()
            assertEquals(listOf(WalkEntry.Failed("locked", "Permission denied")), entries.filterIsInstance<WalkEntry.Failed>())
            assertEquals(listOf("open/a.txt"), entries.filterIsInstance<WalkEntry.File>().map { it.relPath })
        } finally {
            locked.setReadable(true)
        }
    }

    @Test
    fun missingRootFails() {
        assertFailsWith<IllegalArgumentException> { walker.walk(root.resolve("nope").toString(), ScanOptions()) }
    }
}
