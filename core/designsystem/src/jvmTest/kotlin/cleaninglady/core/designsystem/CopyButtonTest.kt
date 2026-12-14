package cleaninglady.core.designsystem

import androidx.compose.ui.ExperimentalComposeUiApi
import cleaninglady.core.designsystem.component.plainTextClipEntry
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import kotlin.test.Test
import kotlin.test.assertEquals

class CopyButtonTest {
    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun theClipboardGetsThePlainText() {
        val entry = plainTextClipEntry("8b41e3c0ffee07d2")

        assertEquals("8b41e3c0ffee07d2", (entry.nativeClipEntry as Transferable).getTransferData(DataFlavor.stringFlavor))
    }
}
