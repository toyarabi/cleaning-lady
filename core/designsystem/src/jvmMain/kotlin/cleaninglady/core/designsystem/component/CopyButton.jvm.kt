package cleaninglady.core.designsystem.component

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import java.awt.datatransfer.StringSelection

// ClipEntry's desktop constructor is still marked experimental; it is how LocalClipboard takes plain text here.
@OptIn(ExperimentalComposeUiApi::class)
actual fun plainTextClipEntry(text: String): ClipEntry = ClipEntry(StringSelection(text))
