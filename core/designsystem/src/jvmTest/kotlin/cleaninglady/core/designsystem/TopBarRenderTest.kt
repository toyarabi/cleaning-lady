package cleaninglady.core.designsystem

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cleaninglady.core.designsystem.component.ClBarCount
import cleaninglady.core.designsystem.component.ClBarIconButton
import cleaninglady.core.designsystem.component.ClBarPath
import cleaninglady.core.designsystem.component.ClBarTab
import cleaninglady.core.designsystem.component.ClTopBar
import cleaninglady.core.designsystem.component.clScreenBackground
import cleaninglady.core.designsystem.icon.ClIcons
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse

/**
 * The app's top bar over a list screen's background, in each look, to build/topbar-{light,dark,terminal}.png
 * to compare with the design ("Top bar (shared)" for the terminal look) by eye.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TopBarRenderTest {
    @Test
    fun rendersInEveryLook() {
        val pngs = ClAppearance.entries.map { appearance ->
            val scene = ImageComposeScene(1280, 160, Density(1f), coroutineContext = StandardTestDispatcher()) {
                CleaningLadyTheme(appearance) {
                    Column(Modifier.fillMaxSize().clScreenBackground(glass = true)) {
                        ClTopBar(
                            tabs = {
                                ClBarTab("Dashboard", selected = false, onClick = {})
                                ClBarTab("Folder Scanner", selected = false, onClick = {}, icon = ClIcons.FolderSearch)
                                ClBarTab("Content Extraction", selected = true, onClick = {})
                                ClBarTab("Classification", selected = false, onClick = {}, trailing = { ClBarCount("3") })
                                ClBarTab("Cleaning", selected = false, onClick = {}, trailing = { ClBarCount("5") })
                            },
                            trailing = {
                                ClBarPath("~/Documents/Inbox", Modifier.padding(end = 14.dp))
                                ClBarIconButton(ClIcons.Sun, "Switch to light mode", onClick = {})
                                ClBarIconButton(ClIcons.Gear, "Settings", onClick = {}, modifier = Modifier.padding(start = 8.dp))
                            },
                        )
                    }
                }
            }
            val png = try {
                scene.render().encodeToData(EncodedImageFormat.PNG)!!.bytes
            } finally {
                scene.close()
            }
            File("build/topbar-${appearance.name.lowercase()}.png").writeBytes(png)
            png
        }
        assertFalse(pngs[1].contentEquals(pngs[2]), "dark and terminal top bars are the same")
    }
}
