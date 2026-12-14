package cleaninglady

import cleaninglady.core.model.SecretStore
import java.io.File
import java.security.MessageDigest
import io.github.oshai.kotlinlogging.KotlinLogging
import java.util.prefs.BackingStoreException
import java.util.prefs.Preferences

/**
 * Per-user folders the app writes to:
 * macOS `~/Library/Application Support/CleaningLady`, Windows `%APPDATA%\CleaningLady`,
 * Linux `$XDG_DATA_HOME/cleaninglady` (default `~/.local/share/cleaninglady`).
 */
object AppDirs {

    val data: File by lazy {
        // If a custom data directory is provided via system property, use it.
        System.getProperty("cleaninglady.dataDir")?.let { File(it) } ?: run {
            val home = File(System.getProperty("user.home"))
            val os = System.getProperty("os.name").lowercase()
            when {
                "mac" in os -> home.resolve("Library/Application Support/CleaningLady")
                "win" in os -> File(System.getenv("APPDATA") ?: home.resolve("AppData/Roaming").path).resolve("CleaningLady")
                else -> File(System.getenv("XDG_DATA_HOME") ?: home.resolve(".local/share").path).resolve("cleaninglady")
            }
        }
    }

    val database: File get() = data.resolve("cleaninglady.db")

    /**
     * Where the Ollama API key is kept: `-Dcleaninglady.secrets=file` keeps it in `<data>/api-key` (mode 600,
     * for a sandboxed run without Keychain access), `=keychain` in the system's store. Not set: the system's
     * store, except for a Pi agent run (its launcher only gives a data directory under `.pi-app`), which uses the file.
     */
    fun secrets(): SecretStore = secretsFor(System.getProperty("cleaninglady.secrets"), System.getProperty("cleaninglady.dataDir"))

    internal fun secretsFor(choice: String?, dataDir: String?): SecretStore = when {
        choice == "file" || (choice == null && dataDir?.contains(".pi-app") == true) -> FileSecrets(data.resolve("api-key"))
        else -> KeychainSecrets.forThisSystem()
    }

    /** Copies of [database] made at every start, see `DatabaseBackup`. */
    val backups: File get() = data.resolve("backups")

    /** `cleaninglady.log` plus rolled-over files, see `logback.xml`. */
    val logs: File get() = data.resolve("logs")

    /**
     * The preference node for settings, the theme and the last folder. A run with
     * `cleaninglady.dataDir` (the `run` task, an agent) gets a node of its own for that directory,
     * so it never changes the installed app's settings. An empty one starts as a copy of them.
     */
    val prefs: Preferences by lazy {
        prefsFor(Preferences.userRoot(), System.getProperty("cleaninglady.dataDir"))
    }

    internal fun prefsFor(root: Preferences, dataDir: String?): Preferences {
        val installed = root.node(PREFS_NODE)
        if (dataDir == null) return installed
        val path = File(dataDir).toPath().toAbsolutePath().normalize().toString()
        val dev = root.node("$PREFS_NODE-dev/${shortHash(path)}")
        if (dev.keys().isEmpty()) {
            installed.keys().forEach { key -> installed.get(key, null)?.let { dev.put(key, it) } }
            try {
                dev.flush()
            } catch (e: BackingStoreException) {
                // The copy still works for this run; it is just not saved yet.
                KotlinLogging.logger {}.warn(e) { "Could not save the copied settings to ${dev.absolutePath()}" }
            }
        }
        return dev
    }

    private fun shortHash(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }.take(8)

    private const val PREFS_NODE = "cleaninglady"
}
