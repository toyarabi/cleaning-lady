package cleaninglady.core.model.value

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class FileHashTest {
    @Test
    fun validSha256IsAccepted() {
        val hash = "a".repeat(64)
        val fileHash = FileHash(hash)
        assertEquals(hash, fileHash.value)
    }

    @Test
    fun invalidLengthThrows() {
        val shortHash = "a".repeat(63)
        val longHash = "a".repeat(65)
        
        assertThrows<IllegalArgumentException> { FileHash(shortHash) }
        assertThrows<IllegalArgumentException> { FileHash(longHash) }
    }

    @Test
    fun invalidCharactersThrow() {
        val invalidChars = "a".repeat(63) + "g"
        val withSpaces = "a".repeat(32) + " " + "b".repeat(31)
        val withUppercaseG = "g".repeat(64)
        
        assertThrows<IllegalArgumentException> { FileHash(invalidChars) }
        assertThrows<IllegalArgumentException> { FileHash(withSpaces) }
        assertThrows<IllegalArgumentException> { FileHash(withUppercaseG) }
    }

    @Test
    fun uppercaseIsKeptInLowercase() {
        val upper = FileHash("ABCDEF0123456789".repeat(4))
        assertEquals("abcdef0123456789".repeat(4), upper.value)
    }

    @Test
    fun hashesDifferingOnlyInCaseAreEqual() {
        val lower = FileHash("abcdef0123456789".repeat(4))
        val upper = FileHash("ABCDEF0123456789".repeat(4))
        assertEquals(lower, upper)
        assertEquals(lower.hashCode(), upper.hashCode())
        assertEquals(1, setOf(lower, upper).size)
        assertNotEquals(lower, FileHash("0".repeat(64)))
    }

    private inline fun <reified T : Throwable> assertThrows(block: () -> Unit) {
        try {
            block()
            error("Expected ${T::class.simpleName} but no exception was thrown")
        } catch (e: Throwable) {
            assertTrue(e is T, "Expected ${T::class.simpleName} but got ${e::class.simpleName}")
        }
    }
}
