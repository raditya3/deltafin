package dev.jdtech.jellyfin.film.presentation.search

import dev.jdtech.jellyfin.models.FindroidItem

sealed interface SearchAction {
    data class Search(val query: String) : SearchAction

    data object OnRetryClick : SearchAction

    data class OnItemClick(val item: FindroidItem) : SearchAction
}
