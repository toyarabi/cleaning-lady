package cleaninglady.core.filesystem

import java.nio.file.Path
import java.nio.file.Paths

/**
 * The file at [relPath] in the folder [root], as an absolute normalized path. Relative paths come from the scan
 * (the database), never from the user, yet nothing outside the folder is ever read, changed or sent anywhere:
 * a path that leaves [root] ("../", an absolute path) or is the folder itself is refused.
 * @throws IllegalArgumentException when [relPath] isn't inside [root].
 */
fun resolveInside(root: String, relPath: String): Path {
    val base = Paths.get(root).toAbsolutePath().normalize()
    val path = base.resolve(relPath).normalize()
    require(path.startsWith(base) && path != base) { "$relPath is outside $root" }
    return path
}
