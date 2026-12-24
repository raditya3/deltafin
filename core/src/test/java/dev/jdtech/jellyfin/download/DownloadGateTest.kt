package dev.jdtech.jellyfin.download

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadGateTest {
    private val gate = DownloadGate()

    @Test
    fun `stop waits until nothing is written anymore`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        var isWriting = true
        val download = async {
            gate.runDownload("a") {
                started.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    isWriting = false
                }
            }
        }
        started.await()

        gate.stop("a")

        assertFalse(isWriting)
        // The worker is not cancelled and can continue with the next download
        assertNull(download.await())
        assertEquals("done", gate.runDownload("b") { "done" })
    }

    @Test
    fun `stop does not affect other downloads`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val download = async {
            gate.runDownload("a") {
                started.complete(Unit)
                delay(50)
                "done"
            }
        }
        started.await()

        gate.stop("b")

        assertEquals("done", download.await())
    }

    @Test
    fun `cancelling the worker cancels the download`() = runBlocking {
        var isContinued = false
        val result =
            withTimeoutOrNull(50) {
                gate.withQueue {
                    gate.runDownload("a") { awaitCancellation() }
                    isContinued = true
                    "done"
                }
            }

        assertNull(result)
        assertFalse(isContinued)
    }

    @Test
    fun `workers do not run at the same time`() = runBlocking {
        var isRunning = false
        var completed = 0
        val workers =
            List(3) {
                launch {
                    gate.withQueue {
                        assertFalse(isRunning)
                        isRunning = true
                        delay(10)
                        isRunning = false
                        completed++
                    }
                }
            }
        workers.forEach { it.join() }
        assertTrue(completed == 3)
    }
}
