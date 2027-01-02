package dev.jdtech.jellyfin.seerr.presentation.search

import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia
import dev.jdtech.jellyfin.seerr.domain.SeerrPerson

data class SeerrSearchState(
    val query: String = "",
    val items: List<SeerrMedia> = emptyList(),
    /** Only the best matches, which are shown before the titles. */
    val people: List<SeerrPerson> = emptyList(),
    val isLoading: Boolean = false,
    val hasMore: Boolean = false,
    val error: UiText? = null,
)
