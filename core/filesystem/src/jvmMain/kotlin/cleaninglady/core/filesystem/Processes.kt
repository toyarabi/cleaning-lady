package cleaninglady.core.filesystem

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** What a finished program printed and how it ended. */
class ProcessOutput(val exit: Int, val out: String, val err: String)

/** Runs other programs (Tesseract, macOS `security`) so that a hung one can't hang the app. */
object Processes {
    /** How long the output may still come after the program ended (a child it left could hold the pipe open). */
    private const val DRAIN_MILLIS = 1_000L

    /**
     * Runs [command] with [stdin] and waits at most [timeoutMillis]. Standard input is written and the output
     * and errors are read on their own threads, so a full pipe can't block it, and the wait starts at once.
     * With [mergeErrors] the errors come in [ProcessOutput.out]. Null when it ran too long; it is then killed,
     * as when the calling thread is interrupted (a cancelled `runInterruptible`). Blocking.
     * @throws IOException when it can't be started.
     */
    fun run(command: List<String>, stdin: ByteArray? = null, timeoutMillis: Long, mergeErrors: Boolean = false): ProcessOutput? {
        val process = ProcessBuilder(command).redirectErrorStream(mergeErrors).start()
        try {
            val out = Drain(process.inputStream)
            val err = if (mergeErrors) null else Drain(process.errorStream)
            val writer = thread(isDaemon = true, name = "process-stdin") {
                runCatching { process.outputStream.use { o -> stdin?.let(o::write) } }
            }
            if (!process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)) return null
            val output = ProcessOutput(process.exitValue(), out.text(DRAIN_MILLIS), err?.text(DRAIN_MILLIS).orEmpty())
            writer.join(DRAIN_MILLIS)
            return output
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }

    /** Reads [input] to its end on a thread of its own. */
    private class Drain(input: InputStream) {
        private val buffer = ByteArrayOutputStream()
        private val reader = thread(isDaemon = true, name = "process-output") {
            runCatching {
                input.use {
                    val chunk = ByteArray(8192)
                    while (true) {
                        val n = it.read(chunk)
                        if (n < 0) break
                        synchronized(buffer) { buffer.write(chunk, 0, n) }
                    }
                }
            }
        }

        /** What was read, after waiting at most [waitMillis] for the end. */
        fun text(waitMillis: Long): String {
            reader.join(waitMillis)
            return synchronized(buffer) { buffer.toByteArray().decodeToString() }
        }
    }
}
