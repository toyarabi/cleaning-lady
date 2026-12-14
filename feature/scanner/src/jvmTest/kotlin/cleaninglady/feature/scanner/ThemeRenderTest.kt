package cleaninglady.feature.scanner

import androidx.compose.runtime.Composable
import cleaninglady.core.testing.renderInAllThemes
import cleaninglady.core.designsystem.component.AppTab
import cleaninglady.core.testing.readmeScreenshot
import kotlin.test.Test

/** Renders the screen headless in both themes to build/scanner-*.png, to compare with the design by eye. */
class ThemeRenderTest {
    private fun render(name: String, content: @Composable () -> Unit) = renderInAllThemes("scanner", name, content = content)

    @Test
    fun screens() {
        render("scanning") { ScannerScreen(SampleScannerData.scanning, onAction = {}) }
        render("complete") { ScannerScreen(SampleScannerData.complete, onAction = {}) }
        readmeScreenshot("scanner", AppTab.SCANNER) { ScannerScreen(SampleScannerData.complete, onAction = {}) }
        render("duplicates") { ScannerScreen(SampleScannerData.complete.copy(tab = ScannerTab.DUPLICATES), onAction = {}) }
        render("rotation") { ScannerScreen(SampleScannerData.complete.copy(tab = ScannerTab.ROTATION), onAction = {}, rotation = SampleScannerData.rotation) }
    }

    @Test
    fun dialogs() {
        val complete = SampleScannerData.complete
        val group = (complete.scan as ScannerScan.Finished).duplicates.groups.first()
        val text = PreviewContent.Text("Invoice 2026-03\nTotal 120.00", truncated = false)
        render("trash-confirm") { ScannerScreen(complete.copy(tab = ScannerTab.DUPLICATES, confirmTrash = TrashConfirmation(3, 3_400_000)), onAction = {}) }
        render("preview") { ScannerScreen(complete.copy(preview = FilePreviewState(SampleScannerData.files.first(), "Inbox/invoice.pdf", 1, 16, text)), onAction = {}) }
        render("compare") {
            ScannerScreen(complete.copy(tab = ScannerTab.DUPLICATES, compare = DuplicateCompareState(group, group.copies[1].fileId, text, groupCount = 3)), onAction = {})
        }
        val confirm = RotationConfirmation(listOf(RotationConfirmLine("scan_0012.jpg", "Turn 90° right"), RotationConfirmLine("contract.pdf", "Page 2: turn 180°")))
        render("rotate-confirm") {
            ScannerScreen(complete.copy(tab = ScannerTab.ROTATION), onAction = {}, rotation = SampleScannerData.rotation.copy(confirm = confirm))
        }
    }
}
