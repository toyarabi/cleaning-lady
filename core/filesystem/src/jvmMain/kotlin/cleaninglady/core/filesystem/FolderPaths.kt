package cleaninglady.core.filesystem

import java.io.File
import java.io.IOException
import java.nio.file.Paths

object FolderPaths {
    /**
     * Absolute path with symlinks resolved (e.g. macOS `/tmp` → `/private/tmp`), so the same folder
     * picked two ways is stored once. Falls back to a normalized absolute path if it doesn't exist.
     */
    fun normalize(path: String): String {
        val p = Paths.get(path).toAbsolutePath().normalize()
        return try {
            p.toRealPath().toString()
        } catch (_: IOException) {
            p.toString()
        }
    }

    /** For display: on macOS and Linux a path inside the home folder starts with `~`, as in a shell. */
    fun display(path: String, home: String = System.getProperty("user.home")): String {
        if (File.separatorChar != '/' || home.isEmpty()) return path
        return when {
            path == home -> "~"
            path.startsWith("$home/") -> "~" + path.substring(home.length)
            else -> path
        }
    }
}
