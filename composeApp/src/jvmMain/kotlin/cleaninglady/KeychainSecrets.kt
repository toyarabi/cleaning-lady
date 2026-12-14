package cleaninglady

import cleaninglady.core.filesystem.Processes
import cleaninglady.core.model.SecretStore
import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.util.Properties

private val log = KotlinLogging.logger {}

/**
 * [SecretStore] in the macOS login Keychain, through the system's `security` tool: generic
 * passwords under the service [SERVICE], one per account. Keychain Access shows them as
 * "Cleaning Lady".
 *
 * The secret never goes on a command line (other processes can read those): it is written with
 * `security -i`, which reads the command from standard input. Read back after writing, so a write
 * that didn't take fails here instead of at the next request.
 */
class KeychainSecrets(private val security: String = SECURITY) : SecretStore {
    override val kind = "keychain"

    override fun read(account: String): String? {
        val result = run(listOf(security, "find-generic-password", "-s", SERVICE, "-a", account, "-w"))
        return when (result.exit) {
            0 -> result.out.trimEnd('\n')
            NOT_FOUND -> null
            else -> throw IllegalStateException("security find-generic-password failed (${result.exit}): ${result.err.trim()}")
        }
    }

    override fun write(account: String, secret: String) {
        // Quoted for `security -i`; an API key never holds these, nor a valid URL.
        require(listOf(account, secret).none { v -> v.any { it == '"' || it == '\\' || it == '\n' || it == '\r' } }) {
            "Can't store a value with quotes, backslashes or line breaks in the Keychain"
        }
        val result = run(listOf(security, "-i"), input = "add-generic-password -U -s \"$SERVICE\" -a \"$account\" -l \"$LABEL\" -w \"$secret\"\n")
        if (result.exit != 0) throw IllegalStateException("security add-generic-password failed (${result.exit}): ${result.err.trim()}")
        // The secret itself is never logged; only whether it reads back the same.
        check(read(account) == secret) { "The Keychain didn't keep the API key" }
        log.info { "Keychain: API key stored for $account" }
    }

    override fun delete(account: String) {
        val result = run(listOf(security, "delete-generic-password", "-s", SERVICE, "-a", account))
        if (result.exit != 0 && result.exit != NOT_FOUND) {
            throw IllegalStateException("security delete-generic-password failed (${result.exit}): ${result.err.trim()}")
        }
        if (result.exit == 0) log.info { "Keychain: API key removed for $account" }
    }

    private class Result(val exit: Int, val out: String, val err: String)

    private fun run(command: List<String>, input: String? = null): Result {
        // Waits at most the timeout even when `security` hangs before reading its input or closing its output.
        val output = Processes.run(command, input?.encodeToByteArray(), TIMEOUT_SECONDS * 1000)
            ?: throw IllegalStateException("security didn't answer in $TIMEOUT_SECONDS s")
        return Result(output.exit, output.out, output.err)
    }

    companion object {
        const val SECURITY = "/usr/bin/security"
        const val SERVICE = "cleaninglady.ollama-api-key"
        private const val LABEL = "Cleaning Lady"

        /** errSecItemNotFound, as `security` exits with it. */
        private const val NOT_FOUND = 44
        private const val TIMEOUT_SECONDS = 10L

        /** The Keychain on macOS, else [MemorySecrets]: a key there lasts until the app quits. */
        fun forThisSystem(): SecretStore =
            if (File(SECURITY).canExecute()) {
                KeychainSecrets()
            } else {
                log.warn { "No macOS Keychain: an Ollama API key is kept only until the app quits" }
                MemorySecrets()
            }
    }
}

/** [SecretStore] for systems without a Keychain the app can use: forgotten when the app quits. */
class MemorySecrets : SecretStore {
    override val kind = "memory"
    private val secrets = mutableMapOf<String, String>()

    @Synchronized override fun read(account: String): String? = secrets[account]

    @Synchronized override fun write(account: String, secret: String) {
        secrets[account] = secret
    }

    @Synchronized override fun delete(account: String) {
        secrets.remove(account)
    }
}

/**
 * [SecretStore] for dev mode, no Keychain calls: one secret per account in [file] (a properties file, readable
 * by the owner only). A file from before, holding only the key itself, is read as that key for every account
 * until the next write.
 */
class FileSecrets(private val file: File) : SecretStore {
    override val kind = "file"

    @Synchronized override fun read(account: String): String? = load()?.let { it[account] ?: it[ANY] }?.ifBlank { null }

    @Synchronized override fun write(account: String, secret: String) = store(own() + (account to secret))

    // Bug: the one file was deleted whatever the account, so changing the URL lost the new URL's key.
    @Synchronized override fun delete(account: String) = store(own() - account)

    /** The secrets by account; a file from before under [ANY]. Null without a file. */
    private fun load(): Map<String, String>? {
        if (!file.exists()) return null
        val text = file.readText()
        if (!text.startsWith(HEADER)) return text.trim().takeIf { it.isNotEmpty() }?.let { mapOf(ANY to it) }.orEmpty()
        val properties = Properties().apply { file.reader().use { load(it) } }
        return properties.stringPropertyNames().associateWith { properties.getProperty(it) }
    }

    /** What was stored per account; a key from before has none and is dropped at the first change. */
    private fun own(): Map<String, String> = load().orEmpty() - ANY

    private fun store(secrets: Map<String, String>) {
        val dir = file.absoluteFile.parentFile.toPath()
        Files.createDirectories(dir)
        val temp = Files.createTempFile(dir, ".${file.name}", ".tmp")
        try {
            try {
                Files.setPosixFilePermissions(temp, PosixFilePermissions.fromString("rw-------"))
            } catch (_: UnsupportedOperationException) {
                // Not POSIX: the folder's own access applies.
            }
            Files.newBufferedWriter(temp).use { out ->
                out.write(HEADER)
                out.newLine()
                Properties().apply { secrets.forEach { (k, v) -> setProperty(k, v) } }.store(out, null)
            }
            Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    private companion object {
        const val HEADER = "# Cleaning Lady API keys by account"

        /** Not a valid account (those are URLs): the key of a file from before. */
        const val ANY = ""
    }
}
