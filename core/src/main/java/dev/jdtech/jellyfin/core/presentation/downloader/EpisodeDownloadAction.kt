package dev.jdtech.jellyfin.core.presentation.downloader

import java.util.UUID

sealed interface EpisodeDownloadAction {
    /** @property seasonId Null for the whole show. */
    data class Open(val showId: UUID, val seasonId: UUID? = null) : EpisodeDownloadAction

    data object Close : EpisodeDownloadAction

    data object Retry : EpisodeDownloadAction

    data class SelectWholeSeason(val isWholeSeason: Boolean) : EpisodeDownloadAction

    data class SelectSmaller(val isSmaller: Boolean) : EpisodeDownloadAction

    data class SelectStorage(val storageIndex: Int) : EpisodeDownloadAction

    data object Download : EpisodeDownloadAction

    data object CancelAll : EpisodeDownloadAction
}
