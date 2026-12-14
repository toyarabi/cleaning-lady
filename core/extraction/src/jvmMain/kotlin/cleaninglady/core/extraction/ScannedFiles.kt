package cleaninglady.core.extraction

import cleaninglady.core.filesystem.resolveInside
import cleaninglady.core.model.ExtractionTarget
import java.nio.file.Files
import java.nio.file.Path

/**
 * The file of [target] inside [root], checked to still be the one the scan saw: the text is
 * stored under the scan's hash. Blocking.
 * @throws FileChangedException when its size or modified time changed since the scan.
 */
internal fun scannedFile(root: String, target: ExtractionTarget): Path {
    // Never anything outside the folder.
    val path = resolveInside(root, target.relPath)
    if (Files.size(path) != target.size || Files.getLastModifiedTime(path).toMillis() != target.modifiedAt) {
        throw FileChangedException(target.relPath)
    }
    return path
}
