package dev.jdtech.jellyfin.seerr.presentation.details

import java.util.UUID

sealed interface SeerrDetailsAction {
    data class OnRequestClick(val seasons: List<Int>) : SeerrDetailsAction

    data object OnCancelRequestClick : SeerrDetailsAction

    data class OnOpenClick(val jellyfinId: UUID) : SeerrDetailsAction

    data object OnRetryClick : SeerrDetailsAction

    data object OnBackClick : SeerrDetailsAction

    data object OnHomeClick : SeerrDetailsAction
}
