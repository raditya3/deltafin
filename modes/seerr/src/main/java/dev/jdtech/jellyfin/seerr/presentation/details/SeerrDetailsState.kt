package dev.jdtech.jellyfin.seerr.presentation.details

import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.seerr.domain.SeerrDetails

data class SeerrDetailsState(
    val details: SeerrDetails? = null,
    val isSending: Boolean = false,
    val error: UiText? = null,
)
