package cleaninglady.core.filesystem

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.File
import java.io.IOException

/**
 * Tesseract, run as a separate program the user installs (Homebrew on macOS, the UB Mannheim
 * installer on Windows): the rotation check's orientation detection, and [TesseractTextLocator].
 */
object Tesseract {
    /**
     * Output (and errors, with [errors]), null when it couldn't be run or ran too long; then it is killed, as
     * when the thread is interrupted, so a hung Tesseract doesn't keep the app from quitting.
     */
    fun run(exe: String, args: List<String>, stdin: ByteArray?, timeoutSeconds: Long, errors: Boolean = true): String? =
        try {
            Processes.run(listOf(exe) + args, stdin, timeoutSeconds * 1000, mergeErrors = errors)?.out
        } catch (_: IOException) {
            null
        }

    /** The program in PATH or the usual install folders (a Finder-started app has a short PATH). */
    fun find(): String? {
        val windows = System.getProperty("os.name").orEmpty().startsWith("Windows")
        val name = if (windows) "tesseract.exe" else "tesseract"
        val dirs = System.getenv("PATH").orEmpty().split(File.pathSeparatorChar).filter { it.isNotBlank() } +
            if (windows) {
                listOf("C:\\Program Files\\Tesseract-OCR", "C:\\Program Files (x86)\\Tesseract-OCR") +
                    listOfNotNull(System.getenv("LOCALAPPDATA")?.let { "$it\\Programs\\Tesseract-OCR" })
            } else {
                listOf("/opt/homebrew/bin", "/usr/local/bin", "/usr/bin", "/opt/local/bin")
            }
        return dirs.asSequence().map { File(it, name) }.firstOrNull { it.isFile && it.canExecute() }?.absolutePath
    }
}

/**
 * [TextLocator] with Tesseract's word boxes (its TSV output), in Polish and English when it has
 * their data. About a second a page (tested 2026-11-12 on a 2500 px scan).
 */
class TesseractTextLocator(
    /** The program to run; found in PATH and the usual install folders when null. */
    private val executable: () -> String? = { Tesseract.find() },
) : TextLocator {
    /** The program and its "-l" languages, looked up once. */
    private val program: Pair<String, String?>? by lazy {
        val exe = executable() ?: return@lazy null
        val langs = Tesseract.run(exe, listOf("--list-langs"), stdin = null, timeoutSeconds = 20)
            ?.lines()?.map { it.trim() }.orEmpty()
        exe to listOf("pol", "eng").filter { it in langs }.joinToString("+").ifEmpty { null }
    }

    override suspend fun locate(image: ByteArray, dpi: Int?): PdfPage? = runInterruptible(Dispatchers.IO) {
        val (exe, langs) = program ?: return@runInterruptible null
        val args = listOf("stdin", "stdout") +
            (if (langs != null) listOf("-l", langs) else emptyList()) +
            (if (dpi != null) listOf("--dpi", dpi.toString()) else emptyList()) +
            "tsv"
        Tesseract.run(exe, args, image, timeoutSeconds = 60, errors = false)?.let(::parseTesseractTsv)
    }
}

/**
 * The page in Tesseract's TSV: its words, a space between words and a line break between lines, and
 * each word's box split evenly over its characters (a date is often glued to a word: "dnia12.03.2024r.").
 * Null without a page row.
 */
internal fun parseTesseractTsv(tsv: String): PdfPage? {
    var width = 0f
    var height = 0f
    val text = StringBuilder()
    val boxes = mutableListOf<TextBox?>()
    var line: List<String>? = null
    for (row in tsv.lineSequence()) {
        val f = row.split('\t')
        if (f.size < 12) continue
        val level = f[0].toIntOrNull() ?: continue
        val left = f[6].toFloatOrNull() ?: continue
        val top = f[7].toFloatOrNull() ?: continue
        val w = f[8].toFloatOrNull() ?: continue
        val h = f[9].toFloatOrNull() ?: continue
        if (level == 1) {
            width = w
            height = h
        }
        val word = f[11].trim()
        if (level != 5 || word.isEmpty()) continue
        val at = f.subList(1, 5)
        if (text.isNotEmpty()) {
            text.append(if (at == line) ' ' else '\n')
            boxes += null
        }
        line = at
        val step = w / word.length
        word.forEachIndexed { i, c ->
            text.append(c)
            boxes += TextBox(left + i * step, top, left + (i + 1) * step, top + h)
        }
    }
    if (width <= 0f || height <= 0f) return null
    return PdfPage(width, height, text.toString(), boxes)
}
