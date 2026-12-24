package dev.jdtech.jellyfin.download

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.net.NetworkRequest
import android.os.Build
import android.os.PersistableBundle
import androidx.annotation.RequiresApi
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jdtech.jellyfin.work.DownloadJobService
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

/**
 * Schedules the [DownloadJobService] as a user-initiated data transfer. In contrast to other
 * background work the system starts it right away, and does not stop it when the user switches to
 * another app. The system only accepts it while the app is visible.
 */
@Singleton
class DownloadJobScheduler
@Inject
constructor(@param:ApplicationContext private val context: Context) {
    private val jobScheduler = context.getSystemService(JobScheduler::class.java)

    /** Also true when the job is running, or waiting for a network or the next attempt. */
    val isScheduled: Boolean
        get() =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                jobScheduler.getPendingJob(JOB_ID) != null

    /** Replaces the current job, returns false when the system does not accept the new one. */
    fun schedule(networkRequest: NetworkRequest): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        return try {
            jobScheduler.schedule(createJob(networkRequest)) == JobScheduler.RESULT_SUCCESS
        } catch (e: Exception) {
            Timber.e(e)
            false
        }
    }

    // The permissions are declared by the app. The size is not set on purpose, with that the system
    // could decide that a connection is too slow.
    @Suppress("MissingPermission")
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun createJob(networkRequest: NetworkRequest): JobInfo =
        JobInfo.Builder(JOB_ID, ComponentName(context, DownloadJobService::class.java))
            .setUserInitiated(true)
            .setRequiredNetwork(networkRequest)
            .setBackoffCriteria(BACKOFF_MILLIS, JobInfo.BACKOFF_POLICY_LINEAR)
            .setPersisted(true)
            .setExtras(
                PersistableBundle().apply {
                    putString(DownloadJobService.KEY_SCHEDULE_ID, UUID.randomUUID().toString())
                },
            )
            .build()

    private companion object {
        // WorkManager uses its own namespace for the ids on the versions that support this job
        const val JOB_ID = 1
        const val BACKOFF_MILLIS = 60_000L
    }
}
