package cleaninglady.core.testing

import cleaninglady.core.model.value.FileHash
import java.security.MessageDigest

/** The SHA-256 of [text] as written by [write], in hex: what the scan stores for that file. */
fun sha256Hex(text: String): String = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

/** The content hash of a file holding [text]. */
fun hashOfText(text: String) = FileHash(sha256Hex(text))

/** A made-up content hash: 'a' → 64 × 'a'. */
fun fakeHash(c: Char) = FileHash(c.toString().repeat(64))

/** A made-up content hash: "B" → 63 zeros and "B". */
fun fakeHash(s: String) = FileHash(s.padStart(64, '0'))
