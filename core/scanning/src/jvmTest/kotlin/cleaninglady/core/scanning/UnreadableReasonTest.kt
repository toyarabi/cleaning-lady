package cleaninglady.core.scanning

import cleaninglady.core.model.folderName

import kotlin.test.Test
import kotlin.test.assertEquals

class UnreadableReasonTest {

    @Test
    fun `names the folder when all files share it`() {
        assertEquals(
            "Permission denied in Inbox/private/",
            unreadableReasonOf(listOf("Inbox/private/a.pdf" to "Permission denied", "Inbox/private/b.pdf" to "Permission denied")),
        )
        assertEquals("Permission denied", unreadableReasonOf(listOf("a.pdf" to "Permission denied", "x/b.pdf" to "Permission denied")))
        assertEquals("Permission denied", unreadableReasonOf(listOf("top.pdf" to "Permission denied")))
        assertEquals("Disappeared during scan", unreadableReasonOf(listOf("a" to "Disappeared during scan", "b" to "Disappeared during scan", "c" to "x")))
    }

    @Test
    fun `folder name is the last path segment`() {
        assertEquals("Inbox", folderName("/Users/me/Documents/Inbox"))
        assertEquals("Inbox", folderName("/Users/me/Documents/Inbox/"))
        assertEquals("Inbox", folderName("C:\\Users\\me\\Inbox"))
    }
}
