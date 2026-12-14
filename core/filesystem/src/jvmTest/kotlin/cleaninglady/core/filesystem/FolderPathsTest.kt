package cleaninglady.core.filesystem

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class FolderPathsTest {

    @Test
    fun `home folder is shown as tilde on unix`() {
        if (File.separatorChar != '/') return
        assertEquals("~/Documents/Inbox", FolderPaths.display("/Users/ann/Documents/Inbox", home = "/Users/ann"))
        assertEquals("~", FolderPaths.display("/Users/ann", home = "/Users/ann"))
        assertEquals("/Users/anna/Inbox", FolderPaths.display("/Users/anna/Inbox", home = "/Users/ann"))
        assertEquals("/Volumes/NAS/input", FolderPaths.display("/Volumes/NAS/input", home = "/Users/ann"))
    }
}
