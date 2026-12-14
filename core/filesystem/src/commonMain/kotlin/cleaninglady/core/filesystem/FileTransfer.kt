package cleaninglady.core.filesystem

/**
 * Copies and moves single files by absolute path, creating the target's folders. Never replaces:
 * a target that exists is an error, so nothing is ever overwritten. Blocking I/O.
 */
interface FileTransfer {
    fun exists(path: String): Boolean

    /**
     * Copies [source] to [target] and checks the copy has the same bytes; a failed or different
     * copy is removed again.
     * @throws Exception when [target] exists or the copy failed.
     */
    fun copy(source: String, target: String)

    /**
     * Moves [source] to [target]: a rename on the same disk, otherwise a checked [copy] after which
     * the source is deleted.
     * @throws Exception when [target] exists or the move failed; the source is then still there.
     */
    fun move(source: String, target: String)
}
