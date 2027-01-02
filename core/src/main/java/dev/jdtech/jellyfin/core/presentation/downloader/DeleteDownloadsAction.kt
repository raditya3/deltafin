package dev.jdtech.jellyfin.core.presentation.downloader

import java.util.UUID

sealed interface DeleteDownloadsAction {
    /** @property itemId of a movie, show or season */
    data class Open(val itemId: UUID, val title: String) : DeleteDownloadsAction

    data object Close : DeleteDownloadsAction

    data class Select(val sourceId: String, val isSelected: Boolean) : DeleteDownloadsAction

    data class SelectAll(val isSelected: Boolean) : DeleteDownloadsAction

    /** Selects what has been watched, and nothing else. */
    data object SelectWatched : DeleteDownloadsAction

    data object Delete : DeleteDownloadsAction
}
