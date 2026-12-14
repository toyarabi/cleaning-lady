package cleaninglady

import java.util.prefs.Preferences

/**
 * The selected folder's id, kept between launches in the platform's preference store
 * (macOS `~/Library/Preferences`, Windows registry). Not in the database, so no schema change.
 */
class LastFolder(private val prefs: Preferences = AppDirs.prefs) {

    fun load(): Long? = prefs.getLong(KEY, NONE).takeIf { it != NONE }

    fun save(folderId: Long?) {
        if (folderId == null) prefs.remove(KEY) else prefs.putLong(KEY, folderId)
        prefs.flush()
    }

    private companion object {
        const val KEY = "selectedFolderId"
        const val NONE = -1L
    }
}
