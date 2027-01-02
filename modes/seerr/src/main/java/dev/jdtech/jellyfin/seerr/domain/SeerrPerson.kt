package dev.jdtech.jellyfin.seerr.domain

/** An actor, identified by their number at TMDB. */
data class SeerrPerson(
    val id: Int,
    val name: String,
    val imageUrl: String?,
    /** Who they play in the title that they are listed for. */
    val role: String? = null,
)

/** What an actor has played in, the best known titles first. */
data class SeerrFilmography(
    /** Movies that can be played now. */
    val library: List<SeerrMedia> = emptyList(),
    val otherMovies: List<SeerrMedia> = emptyList(),
    val shows: List<SeerrMedia> = emptyList(),
) {
    val isEmpty = library.isEmpty() && otherMovies.isEmpty() && shows.isEmpty()
}
