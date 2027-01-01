package dev.jdtech.jellyfin.seerr.presentation.details

import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.seerr.domain.SeerrDetails
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia

data class SeerrDetailsState(
    val details: SeerrDetails? = null,
    val similar: List<SeerrMedia> = emptyList(),
    val isSending: Boolean = false,
    val error: UiText? = null,
)
