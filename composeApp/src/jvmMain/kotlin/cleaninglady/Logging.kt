package cleaninglady

import io.github.oshai.kotlinlogging.KotlinLogging

/**
 * Sets up logging before anything logs: Logback reads `logback.xml`, which writes to
 * [AppDirs.logs] and stdout. `-Dcleaninglady.logLevel=DEBUG` adds per-file scan details.
 */
object Logging {

    fun init() {
        AppDirs.logs.mkdirs()
        System.setProperty("cleaninglady.logDir", AppDirs.logs.absolutePath)
        // Otherwise a crash on any thread (AWT included) only goes to stderr, which a packaged app doesn't keep.
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            KotlinLogging.logger("cleaninglady.Crash").error(e) { "Uncaught exception on thread ${thread.name}" }
            previous?.uncaughtException(thread, e)
        }
    }
}
