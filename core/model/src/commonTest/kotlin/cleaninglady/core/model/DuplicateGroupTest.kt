package cleaninglady.core.model

import cleaninglady.core.model.value.FileHash
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The rule: removing duplicates always leaves exactly one copy of the group. */
class DuplicateGroupTest {

fun validHash(prefix: String = "0"): FileHash {
    val suffix = "0".repeat(64 - prefix.length)
    return FileHash(prefix + suffix)
}

fun shortHash(length: Int): FileHash {
    require(length in 1..64) { "length must be 1-64" }
    val prefix = "a".repeat(length)
    val suffix = "0".repeat(64 - length)
    return FileHash(prefix + suffix)
}

    private fun file(id: Long, relPath: String, modifiedAt: Long, hash: String = "0".repeat(64)) =
        ScannedFile(id, 1, relPath, 4, modifiedAt, FileHash(hash), FileType.TEXT, false, null, 1, 1)

    private val group = DuplicateGroup(FileHash("0".repeat(64)), 4, listOf(file(1, "b.txt", 20), file(2, "c.txt", 10), file(3, "a.txt", 10)))

    @Test
    fun oldestComesFirstThenByPath() {
        assertEquals(listOf(3L, 2L, 1L), group.sorted.map { it.id })
        assertEquals(3L, group.oldest.id)
    }

    @Test
    fun removingKeepsExactlyTheChosenCopy() {
        assertEquals(listOf(3L, 1L), group.toRemove(keepId = 2).map { it.id })
    }

    @Test
    fun whicheverCopyIsKeptItIsTheOnlyOneLeft() {
        for (kept in group.files) {
            val left = group.files - group.toRemove(kept.id).toSet()
            assertEquals(listOf(kept), left, "keeping #${kept.id}")
        }
    }

    @Test
    fun theOldestCopyIsNeverRemovedByDefault() {
        assertFalse(group.oldest in group.toRemove(group.oldest.id))
    }

    @Test
    fun keepingAFileFromAnotherGroupIsRejected() {
        assertFailsWith<IllegalArgumentException> { group.toRemove(keepId = 99) }
    }

    @Test
    fun aSingleCopyIsNeverRemoved() {
        val single = DuplicateGroup(FileHash("0".repeat(64)), 4, listOf(file(7, "only.txt", 1, "0".repeat(64))))
        assertTrue(single.toRemove(7).isEmpty())
    }

    /** Any group, any keep id (in the group or not): either rejected, or exactly one copy stays. */
    @Test
    fun noKeepIdCanEmptyAGroup() {
        val random = Random(42)
        repeat(500) { round ->
            val lastChar = (round % 15 + 1).toString(16)
            val hash = "0".repeat(64 - lastChar.length) + lastChar
            val files = (1..random.nextInt(1, 12)).map { i ->
                file(round * 100L + i, "f${random.nextInt(1000)}.txt", random.nextLong(0, 5), hash)
            }
            val group = DuplicateGroup(FileHash(hash), 4, files)
            val candidates = files.map { it.id } + listOf(-1L, 0L, round * 100L + 99)
            for (keepId in candidates) {
                val removed = runCatching { group.toRemove(keepId) }.getOrNull() ?: continue
                assertEquals(files.size - 1, removed.size, "round $round, keep #$keepId")
                assertTrue(removed.none { it.id == keepId }, "round $round, keep #$keepId removed")
                assertEquals(1, files.count { it !in removed }, "round $round, keep #$keepId")
            }
        }
    }
}
