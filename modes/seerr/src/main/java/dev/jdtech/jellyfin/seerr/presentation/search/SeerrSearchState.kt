package dev.jdtech.jellyfin.seerr.presentation.search

import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia

data class SeerrSearchState(
    val query: String = "",
    val items: List<SeerrMedia> = emptyList(),
    val isLoading: Boolean = false,
    val hasMore: Boolean = false,
    val error: UiText? = null,
)
