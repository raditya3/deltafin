package dev.jdtech.jellyfin.seerr.presentation.browse

import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.seerr.domain.SeerrFilter
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia

data class SeerrBrowseState(
    /** Null when the user isn't browsing. */
    val filter: SeerrFilter? = null,
    val items: List<SeerrMedia> = emptyList(),
    val isLoading: Boolean = false,
    val hasMore: Boolean = false,
    val error: UiText? = null,
)
