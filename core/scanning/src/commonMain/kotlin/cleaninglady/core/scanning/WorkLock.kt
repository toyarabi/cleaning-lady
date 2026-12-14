package cleaninglady.core.scanning

import kotlinx.coroutines.sync.Mutex

/**
 * One job that changes what the app knows about folders at a time: a scan or moving duplicates
 * to the Trash. Shared by [ScanService] and [DuplicateTrash]; a job that can't get it doesn't start.
 */
class WorkLock {
    private val mutex = Mutex()

    fun tryAcquire(): Boolean = mutex.tryLock()

    /** Waits until the running job is done, e.g. the rescan after a move, then takes the lock. */
    suspend fun acquire() = mutex.lock()

    fun release() = mutex.unlock()
}
