package cleaninglady.core.testing

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime

/** Writes [text] to [rel] under this folder, creating its folders; [modifiedAt] sets the modified time. */
fun Path.write(rel: String, text: String, modifiedAt: Long? = null): Path = write(rel, text.toByteArray(), modifiedAt)

/** Writes [bytes] to [rel] under this folder, creating its folders; [modifiedAt] sets the modified time. */
fun Path.write(rel: String, bytes: ByteArray, modifiedAt: Long? = null): Path = resolve(rel).also {
    Files.createDirectories(it.parent)
    Files.write(it, bytes)
    if (modifiedAt != null) Files.setLastModifiedTime(it, FileTime.fromMillis(modifiedAt))
}

/** A "PNG" by its magic bytes, which is all the scan looks at, followed by [text]: different text, different content. */
fun pngBytes(text: String): ByteArray = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + text.toByteArray()

/** Every regular file under [root], relative, with '/'. */
fun tree(root: Path): Set<String> =
    Files.walk(root).use { s -> s.filter(Files::isRegularFile).map { root.relativize(it).toString().replace('\\', '/') }.toList().toSet() }
