package dev.jdtech.jellyfin.core.presentation.downloader

import android.app.DownloadManager
import dev.jdtech.jellyfin.download.DownloadPlan
import dev.jdtech.jellyfin.models.UiText

/**
 * @property plan What is downloaded, or would be. Null if nothing can be downloaded.
 * @property alternative What the user can have instead of it.
 * @property remainingMillis From the current speed. Null when unknown.
 * @property estimatedMillis What is left of [plan], from the speed of earlier downloads. Null when
 *   unknown.
 * @property alternativeMillis The same for all of [alternative].
 */
data class DownloaderState(
    val status: Int = 0,
    val progress: Float = 0f,
    val errorText: UiText? = null,
    val waitText: UiText? = null,
    val canStartNow: Boolean = false,
    val canPause: Boolean = false,
    val canResume: Boolean = false,
    val plan: DownloadPlan? = null,
    val alternative: DownloadPlan? = null,
    val remainingMillis: Long? = null,
    val estimatedMillis: Long? = null,
    val alternativeMillis: Long? = null,
) {
    val isDownloading: Boolean
        get() =
            status in
                arrayOf(
                    DownloadManager.STATUS_PENDING,
                    DownloadManager.STATUS_RUNNING,
                    DownloadManager.STATUS_PAUSED,
                    DownloadManager.STATUS_FAILED,
                )
}
