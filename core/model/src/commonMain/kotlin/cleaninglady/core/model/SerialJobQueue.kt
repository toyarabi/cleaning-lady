package cleaninglady.core.model

import io.github.oshai.kotlinlogging.KLogger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** How far a [SerialJobQueue] run is. */
interface QueueProgress {
    /** Distinct items in this run. */
    val total: Int
    val done: Int

    /** Items that couldn't be done now; tried again next run. */
    val skipped: Int
}

/**
 * A background job that works through a queue one item at a time on [scope], each item on
 * [ioDispatcher] (text extraction, classification). A run starts when items are queued into an idle
 * job and completes when the queue is empty; [cancel] stops the item being worked on and drops the
 * rest. Subclasses queue the items (under [lock]: [queue] and [progress], then [wakeUp]), [process]
 * each one and end it with [itemDone], or the whole run with [endRun].
 *
 * [lock] guards [queue], [current] and [progress]; members marked "Under [lock]" expect it held.
 */
abstract class SerialJobQueue<I : Any, P : QueueProgress>(
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
    protected val log: KLogger,
    /** "Text extraction": the job in the log. */
    private val name: String,
    /** "extracted": a done item in the log. */
    private val doneLabel: String,
) : BackgroundJob<P> {

    private val _state = MutableStateFlow<JobState<P>>(JobState.Idle)
    final override val state: StateFlow<JobState<P>> = _state.asStateFlow()

    protected val lock = Mutex()
    protected val queue = ArrayDeque<I>()

    /** The item being worked on, null between items. */
    protected var current: I? = null
        private set
    private var run: Job? = null

    /** The run in progress, null between runs. */
    protected var progress: P? = null

    private val wake = Channel<Unit>(Channel.CONFLATED)

    private val worker: Job = scope.launch {
        for (signal in wake) {
            while (true) {
                val next = lock.withLock { startNext() } ?: break
                next.join()
            }
        }
    }

    /** Works on [item] and ends it with [itemDone] or the run with [endRun]. On the IO dispatcher. */
    protected abstract suspend fun process(item: I)

    /** The run's progress while [item] is worked on: names it, and lists [queue] as waiting. */
    protected abstract fun P.working(item: I): P

    /** The run's progress with nothing being worked on and nothing waiting. */
    protected abstract fun P.idle(): P

    /** Has the worker take what was queued. */
    protected fun wakeUp() {
        wake.trySend(Unit)
    }

    protected fun publish(state: JobState<P>) {
        _state.value = state
    }

    /** Stops the item being worked on and empties the queue. What was saved stays. */
    override fun cancel() {
        scope.launch {
            lock.withLock {
                val stopping = run
                val stopped = endRun { JobState.Cancelled(it.idle()) } ?: return@withLock
                stopping?.cancel()
                log.info { "$name stopped after ${stopped.done} of ${stopped.total}" }
            }
        }
    }

    /** For app exit: stops the worker and waits for the item being worked on to finish or stop. */
    suspend fun shutdown() {
        wake.close()
        lock.withLock {
            queue.clear()
            run?.cancel()
        }
        worker.cancelAndJoin()
    }

    /** Under [lock]: [current] is over; the run's progress, null when the run was stopped meanwhile. */
    protected fun itemDone(): P? {
        current = null
        run = null
        return progress
    }

    /**
     * Under [lock]: ends the run as [end] says (cancelled, failed) and drops the queue, without stopping
     * the item being worked on; the run's last progress, null when there was no run.
     */
    protected fun endRun(end: (P) -> JobState<P>): P? {
        val ended = progress ?: return null
        queue.clear()
        current = null
        run = null
        progress = null
        publish(end(ended))
        return ended
    }

    /** Takes the next queued item and starts it; completes the run when there is none. Under [lock]. */
    private fun startNext(): Job? {
        val item = queue.removeFirstOrNull()
        if (item == null) {
            val finished = progress ?: return null
            progress = null
            log.info { "$name done: ${finished.done} $doneLabel, ${finished.skipped} skipped" }
            publish(JobState.Completed(finished.idle()))
            return null
        }
        current = item
        progress = progress?.working(item)
        progress?.let { publish(JobState.Running(it)) }
        // Started only once it's [run], so cancel() always reaches it.
        val job = scope.launch(ioDispatcher, start = CoroutineStart.LAZY) { process(item) }
        run = job
        job.start()
        return job
    }
}
