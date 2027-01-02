package dev.jdtech.jellyfin.seerr.domain

import java.util.UUID

/** Movies and shows are identified by their number at TMDB, which is only unique per type. */
enum class SeerrMediaType(val key: String) {
    MOVIE("movie"),
    SHOW("tv"),
}

enum class SeerrStatus {
    REQUESTED,
    PROCESSING,
    PARTIALLY_AVAILABLE,
    AVAILABLE,
    DECLINED,
    FAILED,
    BLOCKED,
}

data class SeerrMedia(
    val id: Int,
    val type: SeerrMediaType,
    val title: String,
    val year: String?,
    val overview: String,
    val rating: Float?,
    val posterUrl: String?,
    val backdropUrl: String?,
    /** Null when nobody has requested it yet. */
    val status: SeerrStatus?,
    /** The item in Jellyfin, when it is available there. */
    val jellyfinId: UUID? = null,
)

data class SeerrSeason(val number: Int, val name: String, val status: SeerrStatus?)

data class SeerrDetails(
    val media: SeerrMedia,
    val genres: List<String>,
    val runtimeMinutes: Int?,
    val seasons: List<SeerrSeason>,
    val isAllowedToRequest: Boolean,
    /** Otherwise all seasons have to be requested together. */
    val canChooseSeasons: Boolean,
    /** Requests of this user that nobody has decided about yet. */
    val pendingRequestIds: List<Int>,
    /** The item in Jellyfin, when it is available there. */
    val jellyfinId: UUID?,
    val cast: List<SeerrPerson> = emptyList(),
) {
    val requestableSeasons = seasons.filter { it.status == null }.map { it.number }

    val canBeRequested =
        when (media.type) {
            SeerrMediaType.MOVIE -> media.status == null
            SeerrMediaType.SHOW ->
                media.status != SeerrStatus.BLOCKED && requestableSeasons.isNotEmpty()
        }
}

data class SeerrSearchPage(
    val items: List<SeerrMedia>,
    val hasMore: Boolean,
    val people: List<SeerrPerson> = emptyList(),
)

enum class SeerrList {
    TRENDING,
    POPULAR_MOVIES,
    POPULAR_SHOWS,
    UPCOMING_MOVIES,
    UPCOMING_SHOWS,
}

enum class SeerrAccountType {
    JELLYFIN,
    SEERR,
}

sealed interface SeerrConnection {
    data object Connected : SeerrConnection

    /** [address] is complete, unlike the one that the user has entered. */
    data class NeedsPassword(val address: String, val accountTypes: List<SeerrAccountType>) :
        SeerrConnection
}
