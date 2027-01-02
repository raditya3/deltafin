package dev.jdtech.jellyfin.core.presentation.downloader

import dev.jdtech.jellyfin.download.StoredDownload

/** @property downloads Never empty. */
data class DeleteDownloadsState(
    val title: String,
    val downloads: List<StoredDownload>,
    val selectedIds: Set<String> = downloads.mapTo(mutableSetOf()) { it.sourceId },
    val isDeleting: Boolean = false,
) {
    val selected: List<StoredDownload>
        get() = downloads.filter { it.sourceId in selectedIds }

    /** What is free afterwards. */
    val selectedBytes: Long
        get() = selected.sumOf { it.bytes }

    val isEverythingSelected: Boolean
        get() = selected.size == downloads.size

    /** There is no need to offer it when everything or nothing is watched. */
    val canSelectWatched: Boolean
        get() = downloads.any { it.isWatched } && downloads.any { !it.isWatched }
}

/** @property isEverything Nothing of the item that was opened is left on the device. */
data class DownloadsDeleted(val isEverything: Boolean)
