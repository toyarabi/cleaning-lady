package cleaninglady.core.testing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import cleaninglady.core.designsystem.ClAppearance
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.component.AppTab
import cleaninglady.core.designsystem.component.ClAppBar
import cleaninglady.core.designsystem.component.ClTabCount
import cleaninglady.core.designsystem.component.clScanlines
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/**
 * A README screenshot: [content] under the app's top bar with [tab] selected, in the terminal look, at
 * 2560×1600 (1280×800 at 2×), to `$CL_SCREENSHOTS/[name].png`. Does nothing unless `CL_SCREENSHOTS` names
 * a folder, e.g. `CL_SCREENSHOTS=$PWD/build/screenshots ./gradlew jvmTest`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun readmeScreenshot(
    name: String,
    tab: AppTab,
    folderPath: String = "~/Documents/Inbox",
    reviewCount: Int = 3,
    readyCount: Int = 7,
    fileCount: Int = 16,
    content: @Composable () -> Unit,
) {
    val dir = System.getenv("CL_SCREENSHOTS")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
    val scene = ImageComposeScene(2560, 1600, Density(2f), coroutineContext = StandardTestDispatcher()) {
        CleaningLadyTheme(ClAppearance.TERMINAL) {
            Box(Modifier.fillMaxSize().clScanlines()) {
                Column(Modifier.fillMaxSize().background(ClColors.Background)) {
                    ClAppBar(
                        current = tab,
                        folderPath = folderPath,
                        scanRunning = false,
                        fileCount = { ClTabCount(fileCount) },
                        reviewCount = reviewCount,
                        readyCount = readyCount,
                        onSelect = {},
                        appearance = ClAppearance.TERMINAL,
                        onNextAppearance = null,
                        onGear = {},
                    )
                    Box(Modifier.fillMaxWidth().weight(1f)) { content() }
                }
            }
        }
    }
    try {
        dir.mkdirs()
        File(dir, "$name.png").writeBytes(scene.render().encodeToData(EncodedImageFormat.PNG)!!.bytes)
    } finally {
        scene.close()
    }
}
