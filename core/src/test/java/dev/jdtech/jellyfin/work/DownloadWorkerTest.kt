package dev.jdtech.jellyfin.work

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import dev.jdtech.jellyfin.download.DownloadPartProcessor
import dev.jdtech.jellyfin.download.DownloadStep
import dev.jdtech.jellyfin.download.DownloadTestStack
import dev.jdtech.jellyfin.download.FakeBatteryMonitor
import dev.jdtech.jellyfin.models.DownloadDto
import dev.jdtech.jellyfin.models.DownloadType
import dev.jdtech.jellyfin.testing.TestEnvironment
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What the background work does after the queue has been processed. */
@RunWith(RobolectricTestRunner::class)
class DownloadWorkerTest {
    @get:Rule val environment = TestEnvironment()

    private lateinit var stack: DownloadTestStack
    private var steps = listOf<DownloadStep>()
    private var processedCount = 0

    private val processor =
        object : DownloadPartProcessor {
            override fun reset() = Unit

            override suspend fun process(
                download: DownloadDto,
                onProgress: () -> Unit,
            ): DownloadStep {
                val step = steps[processedCount++]
                if (step == DownloadStep.Done) environment.database.deleteDownload(download.id)
                return step
            }
        }

    @Before
    fun setUp() {
        stack = DownloadTestStack(environment, processor)
    }

    private fun run(vararg steps: DownloadStep): ListenableWorker.Result = runBlocking {
        this@DownloadWorkerTest.steps = steps.toList()
        for (index in steps.indices) {
            environment.database.insertDownload(
                DownloadDto(
                    sourceId = "$index",
                    itemId = UUID(0, 5),
                    serverId = "server",
                    userId = UUID(0, 6),
                    type = DownloadType.VIDEO,
                    queuedAt = index.toLong(),
                ),
            )
        }
        TestListenableWorkerBuilder<DownloadWorker>(environment.application)
            .setWorkerFactory(
                object : WorkerFactory() {
                    override fun createWorker(
                        appContext: Context,
                        workerClassName: String,
                        workerParameters: WorkerParameters,
                    ) = DownloadWorker(appContext, workerParameters, stack.runner, stack.scheduler)
                },
            )
            .build()
            .doWork()
    }

    private fun enqueued(name: String) =
        stack.workManager.getWorkInfosForUniqueWork(name).get().count {
            it.state == WorkInfo.State.ENQUEUED
        }

    @Test
    fun `is done when everything is downloaded`() {
        assertEquals(ListenableWorker.Result.success(), run(DownloadStep.Done))
        assertEquals(0, enqueued("downloads"))
    }

    @Test
    fun `lets the system try again when there is no connection`() {
        assertEquals(ListenableWorker.Result.retry(), run(DownloadStep.ConnectionLost))
    }

    @Test
    fun `continues soon when a part was downloaded`() {
        assertEquals(
            ListenableWorker.Result.success(),
            run(DownloadStep.Done, DownloadStep.ConnectionLost),
        )
        assertEquals(1, enqueued("downloads"))
    }

    @Test
    fun `waits for the battery`() {
        stack.battery.status.value = FakeBatteryMonitor.LOW

        assertEquals(ListenableWorker.Result.success(), run(DownloadStep.Done))

        assertEquals(0, processedCount)
        assertTrue(stack.conditions.isWaitingForBattery.value)
        assertEquals(1, enqueued("downloads_charging"))
    }

    @Test
    fun `leaves it to the job when there is one`() {
        stack.scheduler.start()

        assertEquals(ListenableWorker.Result.success(), run(DownloadStep.Done))
        assertEquals(0, processedCount)
    }
}
