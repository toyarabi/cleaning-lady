package cleaninglady.core.filesystem

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProcessesTest {

    @Test
    fun aProgramThatHangsIsKilledAtTheTimeout() {
        // Bug: the output was read to its end before the timeout started, so a hung program was waited for forever.
        val started = System.currentTimeMillis()

        assertNull(Processes.run(listOf("sh", "-c", "sleep 30"), timeoutMillis = 300))

        assertTrue(System.currentTimeMillis() - started < 5_000, "took ${System.currentTimeMillis() - started} ms")
    }

    @Test
    fun aHungTesseractIsGivenUpOnAtItsTimeout() {
        val started = System.currentTimeMillis()

        assertNull(Tesseract.run("sh", listOf("-c", "sleep 30"), stdin = null, timeoutSeconds = 1))

        assertTrue(System.currentTimeMillis() - started < 5_000, "took ${System.currentTimeMillis() - started} ms")
    }

    @Test
    fun aCancelledCallerKillsTheProgram() = runBlocking {
        val started = System.currentTimeMillis()
        val job = launch(Dispatchers.IO) { runInterruptible { Processes.run(listOf("sh", "-c", "sleep 30"), timeoutMillis = 60_000) } }
        Thread.sleep(300)

        job.cancel()
        job.join()

        assertTrue(System.currentTimeMillis() - started < 5_000, "took ${System.currentTimeMillis() - started} ms")
    }

    @Test
    fun largeOutputAndErrorsDontBlockAndInputIsGiven() {
        val script = "cat; head -c 300000 /dev/zero | tr '\\0' a; head -c 300000 /dev/zero | tr '\\0' b >&2; exit 3"

        val result = Processes.run(listOf("sh", "-c", script), "hello ".encodeToByteArray(), timeoutMillis = 10_000)!!

        assertEquals(3, result.exit)
        assertTrue(result.out.startsWith("hello a"), result.out.take(20))
        assertEquals(300_006, result.out.length)
        assertEquals(300_000, result.err.length)
    }

    @Test
    fun errorsCanComeWithTheOutput() {
        val result = Processes.run(listOf("sh", "-c", "echo out; echo err >&2"), timeoutMillis = 10_000, mergeErrors = true)!!

        assertEquals(setOf("out", "err"), result.out.lines().filter { it.isNotEmpty() }.toSet())
        assertEquals("", result.err)
    }

    @Test
    fun aMissingProgramCantBeStarted() {
        assertFailsWith<IOException> { Processes.run(listOf("/no/such/program"), timeoutMillis = 1_000) }
    }
}
