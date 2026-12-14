package cleaninglady

import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import io.github.oshai.kotlinlogging.KotlinLogging
import java.awt.Taskbar
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

/**
 * The app icon (`app-icon.png`, made by `composeApp/icons/RenderIcon.java`) for the window, and for the
 * Dock while run from Gradle: a packaged app has its own from the .icns / .ico.
 */
object AppIcon {
    private val log = KotlinLogging.logger {}

    private val image: BufferedImage? by lazy {
        AppIcon::class.java.getResourceAsStream("/app-icon.png")?.use(ImageIO::read)
            ?: null.also { log.warn { "app-icon.png is missing" } }
    }

    val painter: Painter? by lazy { image?.let { BitmapPainter(it.toComposeImageBitmap()) } }

    /** The Dock / taskbar icon, where the system lets the app set it. */
    fun applyToTaskbar() {
        val icon = image ?: return
        try {
            if (Taskbar.isTaskbarSupported() && Taskbar.getTaskbar().isSupported(Taskbar.Feature.ICON_IMAGE)) {
                Taskbar.getTaskbar().iconImage = icon
            }
        } catch (e: Exception) {
            log.debug(e) { "No taskbar icon" }
        }
    }
}
