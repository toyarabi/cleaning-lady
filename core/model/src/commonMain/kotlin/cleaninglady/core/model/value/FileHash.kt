package cleaninglady.core.model.value

/**
 * SHA-256 of a file's content: 64 hex characters, kept in lowercase, so two hashes that differ only in case are
 * equal (and hash the same in sets and maps).
 */
class FileHash(value: String) {
    val value: String = value.lowercase()

    init {
        require(this.value.length == 64) { "Invalid SHA-256 hash: must be 64 characters, got ${this.value.length}" }
        require(this.value.all { it in '0'..'9' || it in 'a'..'f' }) { "Invalid SHA-256 hash: must contain only hex characters" }
    }

    override fun equals(other: Any?): Boolean = other is FileHash && other.value == value

    override fun hashCode(): Int = value.hashCode()

    override fun toString(): String = value
}
