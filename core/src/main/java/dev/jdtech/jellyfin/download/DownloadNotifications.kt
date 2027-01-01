package dev.jdtech.jellyfin.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.models.DownloadDto
import dev.jdtech.jellyfin.models.DownloadError
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.runBlocking
import timber.log.Timber

@get:StringRes
val DownloadError.messageRes: Int
    get() =
        when (this) {
            DownloadError.SERVER_REJECTED -> CoreR.string.download_error_server
            DownloadError.STORAGE_FULL -> CoreR.string.download_error_storage_full
            DownloadError.STORAGE_UNAVAILABLE -> CoreR.string.storage_unavailable
            DownloadError.UNKNOWN -> CoreR.string.downloading_error
            DownloadError.CONVERSION_FAILED -> CoreR.string.download_error_conversion
        }

/** The system ignores these as long as the user has not allowed notifications. */
@Singleton
class DownloadNotifications
@Inject
constructor(
    @param:ApplicationContext private val context: Context,
    private val database: ServerDatabaseDao,
) {
    private val notificationManager = context.getSystemService(NotificationManager::class.java)

    /** Shown until the first call of [showProgress]. */
    fun createPreparing(): Notification =
        createBuilder(android.R.drawable.stat_sys_download)
            .setProgress(0, 0, true)
            .setOngoing(true)
            .build()

    fun showProgress(download: DownloadDto, downloadedBytes: Long, totalBytes: Long) {
        if (downloadedBytes > download.downloadedBytes) cancelStopped()
        val percentage = if (totalBytes > 0) (downloadedBytes * 100 / totalBytes).toInt() else 0
        tryNotify(tag = null, id = PROGRESS_ID) {
            createBuilder(download, android.R.drawable.stat_sys_download)
                .setContentText(context.getString(CoreR.string.download_downloading))
                .setSubText("$percentage%")
                .setProgress(100, percentage, totalBytes <= 0)
                .setOngoing(true)
                // Notifications are not removed when the process is killed
                .setTimeoutAfter(PROGRESS_TIMEOUT_MILLIS)
                .build()
        }
    }

    fun cancelProgress() {
        notificationManager.cancel(PROGRESS_ID)
    }

    /** Asks the user to open the app, removed as soon as there is any progress. */
    fun showStopped(@StringRes textRes: Int) {
        tryNotify(tag = null, id = STOPPED_ID) {
            val text = context.getString(textRes)
            createBuilder(android.R.drawable.stat_sys_warning)
                .setContentTitle(context.getString(CoreR.string.download_stopped))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .build()
        }
    }

    fun cancelStopped() {
        notificationManager.cancel(STOPPED_ID)
    }

    fun showFinished(download: DownloadDto) {
        showResult(download, context.getString(CoreR.string.download_finished))
    }

    fun showFailed(download: DownloadDto, error: DownloadError) {
        showResult(
            download,
            context.getString(CoreR.string.download_failed) +
                ". " +
                context.getString(error.messageRes),
        )
    }

    fun cancelResult(sourceId: String) {
        notificationManager.cancel(sourceId, RESULT_ID)
    }

    private fun showResult(download: DownloadDto, text: String) {
        tryNotify(tag = download.sourceId, id = RESULT_ID) {
            createBuilder(download, android.R.drawable.stat_sys_download_done)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .build()
        }
    }

    private fun createBuilder(download: DownloadDto, icon: Int): NotificationCompat.Builder {
        val builder = createBuilder(icon)
        getTitle(download)?.let { builder.setContentTitle(it) }
        return builder
    }

    private fun createBuilder(icon: Int): NotificationCompat.Builder {
        val channelName = context.getString(CoreR.string.title_download)
        notificationManager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, channelName, NotificationManager.IMPORTANCE_LOW),
        )
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(icon)
            .setContentTitle(channelName)
            .setOnlyAlertOnce(true)
            .setContentIntent(
                launchIntent?.let {
                    PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE)
                },
            )
    }

    /** A download should never fail because of its notification. */
    private fun tryNotify(tag: String?, id: Int, build: () -> Notification) {
        try {
            notificationManager.notify(tag, id, build())
        } catch (e: Exception) {
            Timber.e(e)
        }
    }

    private fun getTitle(download: DownloadDto): String? = runBlocking {
        database.findMovie(download.itemId)?.name
            ?: database.findEpisode(download.itemId)?.let { episode ->
                "${episode.seriesName} - " +
                    context.getString(
                        CoreR.string.episode_name_extended,
                        episode.parentIndexNumber,
                        episode.indexNumber,
                        episode.name,
                    )
            }
    }

    companion object {
        const val PROGRESS_ID = 1
        private const val CHANNEL_ID = "downloads"
        private const val RESULT_ID = 2
        private const val STOPPED_ID = 3
        private const val PROGRESS_TIMEOUT_MILLIS = 2 * 60 * 1000L
    }
}
