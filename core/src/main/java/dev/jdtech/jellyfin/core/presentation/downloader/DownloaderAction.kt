package dev.jdtech.jellyfin.core.presentation.downloader

import dev.jdtech.jellyfin.models.FindroidItem

sealed interface DownloaderAction {
    data class Download(val item: FindroidItem, val storageIndex: Int = 0) : DownloaderAction

    /** Uses [DownloaderState.alternative] from now on, also for a download that has started. */
    data class SwitchQuality(val item: FindroidItem) : DownloaderAction

    data class DeleteDownload(val item: FindroidItem) : DownloaderAction

    data class CancelDownload(val item: FindroidItem) : DownloaderAction

    data object PauseDownload : DownloaderAction

    data object ResumeDownload : DownloaderAction

    data object StartNow : DownloaderAction
}
