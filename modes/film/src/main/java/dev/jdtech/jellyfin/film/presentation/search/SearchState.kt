package dev.jdtech.jellyfin.film.presentation.search

import dev.jdtech.jellyfin.models.FindroidItem

/** What was found for [query], which is blank when nothing is searched. */
data class SearchState(
    val query: String = "",
    val items: List<FindroidItem> = emptyList(),
    val loading: Boolean = false,
    val error: Exception? = null,
) {
    /** The search has worked, but there is nothing to show. */
    val hasNoResults
        get() = query.isNotBlank() && !loading && error == null && items.isEmpty()
}
