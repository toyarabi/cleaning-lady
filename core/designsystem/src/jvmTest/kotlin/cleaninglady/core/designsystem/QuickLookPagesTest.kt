package cleaninglady.core.designsystem

import cleaninglady.core.designsystem.component.QuickLookPages
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// runCurrent, not advanceUntilIdle: the latter returns when only backgroundScope's work is left, without running it.
@OptIn(ExperimentalCoroutinesApi::class)
class QuickLookPagesTest {
    private val png = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB), "png", it) }.toByteArray()

    private fun TestScope.pages() = QuickLookPages(backgroundScope, StandardTestDispatcher(testScheduler), maxPages = 3)

    @Test
    fun eachPageIsRenderedOnceAndAtMostMaxPagesAreKept() = runTest {
        val pages = pages()
        val rendered = mutableListOf<Int>()

        for (i in 0 until 5) pages.render("a.pdf", i, render = { rendered += i; png })
        runCurrent()
        pages.render("a.pdf", 4, render = { rendered += 4; png })
        runCurrent()

        assertEquals(listOf(0, 1, 2, 3, 4), rendered)
        // The latest pages stay (bug: the Cleaning screen's own copy kept every page, about 11 MB each).
        assertEquals(setOf(2, 3, 4), pages.pages.value.of("a.pdf").keys)
    }

    @Test
    fun anotherFileDropsThePagesAndClearDropsAll() = runTest {
        val pages = pages()
        pages.render("a.pdf", 0, render = { png })
        runCurrent()

        pages.render("b.pdf", 1, render = { png })
        runCurrent()
        assertTrue(pages.pages.value.of("a.pdf").isEmpty())
        assertEquals(setOf(1), pages.pages.value.of("b.pdf").keys)

        pages.clear()
        assertTrue(pages.pages.value.of("b.pdf").isEmpty())
    }

    @Test
    fun aFailureIsReportedAndThePageCanBeAskedAgain() = runTest {
        val pages = pages()
        val errors = mutableListOf<String>()
        pages.render("a.pdf", 0, render = { error("damaged") }, onError = { errors += it.message.orEmpty() })
        runCurrent()
        var shown: ByteArray? = null
        pages.render("a.pdf", 0, render = { png }, then = { shown = it })
        runCurrent()

        assertEquals(listOf("damaged"), errors)
        assertEquals(setOf(0), pages.pages.value.of("a.pdf").keys)
        assertTrue(shown.contentEquals(png))
    }
}
