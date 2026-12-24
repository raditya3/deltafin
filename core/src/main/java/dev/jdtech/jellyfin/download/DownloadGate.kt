package dev.jdtech.jellyfin.download

import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Makes sure that a file is only written by one worker, and not at all after it is deleted. */
@Singleton
class DownloadGate @Inject constructor() {
    private class ActiveDownload(val sourceId: String, val job: Job)

    private val queueMutex = Mutex()
    val isRunning
        get() = queueMutex.isLocked

    private val activeDownload = AtomicReference<ActiveDownload?>(null)

    /** A replaced worker can still be saving its position when the next one starts. */
    suspend fun <T> withQueue(block: suspend () -> T): T = queueMutex.withLock { block() }

    /** Runs [block], returns null when it is interrupted by [stop]. */
    suspend fun <T : Any> runDownload(sourceId: String, block: suspend () -> T): T? =
        supervisorScope {
            val work = async(start = CoroutineStart.LAZY) { block() }
            activeDownload.set(ActiveDownload(sourceId, work))
            try {
                work.await()
            } catch (_: CancellationException) {
                // Only the download is stopped, unless the worker itself is cancelled
                currentCoroutineContext().ensureActive()
                null
            } finally {
                activeDownload.set(null)
            }
        }

    /**
     * Returns when nothing is written for [sourceId] anymore. Its rows have to be removed from the
     * database first, otherwise it can be started again right away.
     */
    suspend fun stop(sourceId: String) {
        activeDownload.get()?.takeIf { it.sourceId == sourceId }?.job?.cancelAndJoin()
    }
}
