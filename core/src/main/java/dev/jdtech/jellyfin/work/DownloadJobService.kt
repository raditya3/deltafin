package dev.jdtech.jellyfin.work

import android.app.job.JobParameters
import android.app.job.JobService
import android.os.Build
import androidx.annotation.RequiresApi
import dagger.hilt.android.AndroidEntryPoint
import dev.jdtech.jellyfin.download.BatteryMonitor
import dev.jdtech.jellyfin.download.DownloadNotifications
import dev.jdtech.jellyfin.download.DownloadQueue
import dev.jdtech.jellyfin.download.DownloadRunner
import dev.jdtech.jellyfin.download.DownloadScheduler
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Processes the download queue without a time limit, see [DownloadWorker] for when it can't. */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@AndroidEntryPoint
class DownloadJobService : JobService() {
    @Inject lateinit var runner: DownloadRunner
    @Inject lateinit var scheduler: DownloadScheduler
    @Inject lateinit var batteryMonitor: BatteryMonitor
    @Inject lateinit var notifications: DownloadNotifications

    // Not cancelled in onDestroy, a stopped download still has to save its position
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Only used on the main thread. A replaced job can be stopped after the new one has started.
    private val works = mutableMapOf<String?, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        // The system requires this within 10 seconds
        setNotification(
            params,
            DownloadNotifications.PROGRESS_ID,
            notifications.createPreparing(),
            JOB_END_NOTIFICATION_POLICY_REMOVE,
        )
        val scheduleId = params.extras.getString(KEY_SCHEDULE_ID)
        works.remove(scheduleId)?.cancel()
        works[scheduleId] = scope.launch {
            val needsRetry = process()
            // Before the job ends, the app can be frozen right after that
            scheduler.showStopped()
            jobFinished(params, needsRetry)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        works.remove(params.extras.getString(KEY_SCHEDULE_ID))?.cancel()
        // Otherwise it is replaced by a new one
        if (params.stopReason != JobParameters.STOP_REASON_CANCELLED_BY_APP) scheduler.showStopped()
        return true
    }

    /** Returns if the system has to try it again later. */
    private suspend fun process(): Boolean {
        var isContinuation = false
        while (true) {
            when (runner.run(isContinuation)) {
                DownloadQueue.Outcome.FINISHED -> {
                    scheduler.resetIgnoreBattery()
                    return false
                }
                DownloadQueue.Outcome.LOW_BATTERY -> {
                    scheduler.waitForBattery(batteryMonitor.getStatus())
                    return false
                }
                DownloadQueue.Outcome.INTERRUPTED_WITH_PROGRESS -> {
                    delay(DownloadRunner.RETRY_DELAY_MILLIS)
                    isContinuation = true
                }
                DownloadQueue.Outcome.OUT_OF_TIME,
                DownloadQueue.Outcome.INTERRUPTED -> return true
            }
        }
    }

    companion object {
        /** Different every time the job is scheduled, the id of the job is always the same. */
        const val KEY_SCHEDULE_ID = "KEY_SCHEDULE_ID"
    }
}
