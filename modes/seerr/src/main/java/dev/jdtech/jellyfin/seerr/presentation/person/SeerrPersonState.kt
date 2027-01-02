package dev.jdtech.jellyfin.seerr.presentation.person

import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.seerr.domain.SeerrFilmography
import java.util.UUID

data class SeerrPersonState(
    /** Null until it is loaded. */
    val filmography: SeerrFilmography? = null,
    val error: UiText? = null,
    /** The user wants to play the movies, and the app finds out which ones are left. */
    val isPreparing: Boolean = false,
    /** What to play now, one after another. */
    val playlist: List<UUID>? = null,
)
