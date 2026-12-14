package cleaninglady

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.awt.Dimension
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess
import kotlin.time.Duration.Companion.seconds

/** How long ending the app waits for jobs to stop and the database to close. */
private val SHUTDOWN_TIMEOUT = 10.seconds

fun main() {
    Logging.init()
    val log = KotlinLogging.logger {}
    log.info {
        "Cleaning Lady ${BuildInfo.VERSION} starting: commit ${BuildInfo.GIT_DESCRIBE} (${BuildInfo.GIT_COMMIT}" +
            "${if (BuildInfo.GIT_DIRTY) ", dirty" else ""}), ${System.getProperty("os.name")} ${System.getProperty("os.version")}" +
            " ${System.getProperty("os.arch")}, Java ${System.getProperty("java.version")}, data ${AppDirs.data}, prefs ${AppDirs.prefs.absolutePath()}"
    }
    // Before anything reads a type: the settings, the database, the screens.
    DocumentTypesFile.install(AppDirs.data)
    AppIcon.applyToTaskbar()
    val appearance = AppearancePreference()
    AppearancePreference.applyToApp(appearance.load().isDark)
    val graph = AppGraph()
    runBlocking { graph.start() }
    // Once, whichever comes first: the window closing, or the process being asked to end (kill, logout, run_app.sh),
    // where the JVM runs only shutdown hooks. A running scan is then saved as interrupted and the database closed.
    val shutDown = AtomicBoolean(false)
    fun shutDownOnce(why: String) {
        if (!shutDown.compareAndSet(false, true)) return
        log.info { "$why, shutting down" }
        runBlocking { withTimeoutOrNull(SHUTDOWN_TIMEOUT) { graph.shutdown() } ?: log.warn { "Shutdown took over $SHUTDOWN_TIMEOUT" } }
    }
    Runtime.getRuntime().addShutdownHook(Thread({ shutDownOnce("Asked to end") }, "shutdown"))

    // Returns when the window closes, so a running scan can be saved before the process ends.
    application(exitProcessOnExit = false) {
        Window(
            onCloseRequest = ::exitApplication,
            title = "Cleaning Lady ${BuildInfo.VERSION}",
            icon = AppIcon.painter,
            state = rememberWindowState(size = DpSize(1280.dp, 800.dp)),
        ) {
            window.minimumSize = Dimension(900, 640)
            var look by remember { mutableStateOf(appearance.load()) }
            LaunchedEffect(look) { AppearancePreference.applyToWindow(window.rootPane, look.isDark) }
            App(
                graph.dependencies,
                pickFolder = { FolderPicker.pick(window) },
                appearance = look,
                onNextAppearance = if (!appearance.switchable) null else {
                    {
                        look = look.next()
                        appearance.save(look)
                        log.info { "Appearance: ${look.name.lowercase()}" }
                    }
                },
            )
        }
    }

    shutDownOnce("Window closed")
    log.info { "Exited" }
    exitProcess(0)
}
