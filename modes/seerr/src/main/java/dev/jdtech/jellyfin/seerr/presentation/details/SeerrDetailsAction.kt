package dev.jdtech.jellyfin.seerr.presentation.details

import dev.jdtech.jellyfin.seerr.domain.SeerrMedia
import dev.jdtech.jellyfin.seerr.domain.SeerrPerson
import java.util.UUID

sealed interface SeerrDetailsAction {
    data class OnRequestClick(val seasons: List<Int>) : SeerrDetailsAction

    data object OnCancelRequestClick : SeerrDetailsAction

    data class OnOpenClick(val jellyfinId: UUID) : SeerrDetailsAction

    data class OnSimilarClick(val media: SeerrMedia) : SeerrDetailsAction

    data class OnPersonClick(val person: SeerrPerson) : SeerrDetailsAction

    data object OnRetryClick : SeerrDetailsAction

    data object OnBackClick : SeerrDetailsAction

    data object OnHomeClick : SeerrDetailsAction
}
