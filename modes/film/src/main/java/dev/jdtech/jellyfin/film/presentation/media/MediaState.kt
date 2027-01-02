package dev.jdtech.jellyfin.film.presentation.media

import dev.jdtech.jellyfin.models.FindroidCollection

data class MediaState(
    val libraries: List<FindroidCollection> = emptyList(),
    val isLoading: Boolean = false,
    /** The server has answered, so that no libraries means that there are none. */
    val isLoaded: Boolean = false,
    val error: Exception? = null,
)
