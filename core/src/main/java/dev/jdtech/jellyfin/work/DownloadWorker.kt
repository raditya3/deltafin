package dev.jdtech.jellyfin.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkInfo
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.jdtech.jellyfin.download.BatteryMonitor
import dev.jdtech.jellyfin.download.DownloadQueue
import dev.jdtech.jellyfin.download.DownloadRunner
import dev.jdtech.jellyfin.download.DownloadScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Processes the download queue in slices, for when the system does not accept a
 * [DownloadJobService]. The system stops workers after 10 minutes, and starting a foreground
 * service to prevent that is not allowed from the background.
 */
@HiltWorker
class DownloadWorker
@AssistedInject
constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val runner: DownloadRunner,
    private val scheduler: DownloadScheduler,
    private val batteryMonitor: BatteryMonitor,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        try {
            processQueue()
        } catch (e: CancellationException) {
            // Otherwise it is replaced by new work
            if (stopReason != WorkInfo.STOP_REASON_CANCELLED_BY_APP) scheduler.showStopped()
            throw e
        }

    private suspend fun processQueue(): Result {
        // The job is going to do this, and does not have to be stopped every few minutes
        if (scheduler.isJobScheduled) return Result.success()

        val isContinuation = inputData.getBoolean(KEY_IS_CONTINUATION, false)
        val outcome =
            withTimeoutOrNull(SLICE_MILLIS) { runner.run(isContinuation) }
                ?: DownloadQueue.Outcome.OUT_OF_TIME

        return when (outcome) {
            DownloadQueue.Outcome.FINISHED -> {
                scheduler.resetIgnoreBattery()
                Result.success()
            }
            DownloadQueue.Outcome.LOW_BATTERY -> {
                scheduler.waitForBattery(batteryMonitor.getStatus())
                scheduler.showStopped()
                Result.success()
            }
            DownloadQueue.Outcome.OUT_OF_TIME -> {
                scheduler.continueLater()
                Result.success()
            }
            DownloadQueue.Outcome.INTERRUPTED_WITH_PROGRESS -> {
                // Prevents that an unstable connection leads to longer and longer back-offs
                scheduler.continueLater(delayMillis = DownloadRunner.RETRY_DELAY_MILLIS)
                Result.success()
            }
            DownloadQueue.Outcome.INTERRUPTED -> {
                scheduler.showStopped()
                Result.retry()
            }
        }
    }

    companion object {
        const val KEY_IS_CONTINUATION = "KEY_IS_CONTINUATION"
        private const val SLICE_MILLIS = 9 * 60 * 1000L
    }
}
