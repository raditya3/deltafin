package dev.jdtech.jellyfin.seerr.data

import dev.jdtech.jellyfin.seerr.domain.SeerrDetails
import dev.jdtech.jellyfin.seerr.domain.SeerrFilmography
import dev.jdtech.jellyfin.seerr.domain.SeerrGenre
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia
import dev.jdtech.jellyfin.seerr.domain.SeerrMediaType
import dev.jdtech.jellyfin.seerr.domain.SeerrPerson
import dev.jdtech.jellyfin.seerr.domain.SeerrSeason
import dev.jdtech.jellyfin.seerr.domain.SeerrStatus
import java.time.LocalDate
import org.jellyfin.sdk.model.serializer.toUUIDOrNull

private const val IMAGE_URL = "https://image.tmdb.org/t/p"

private const val MAX_CAST = 15

/** In talk shows, documentaries and the like, and not as an actor. */
private val NOT_ACTING =
    Regex(
        "^(self|himself|herself|themselves)\\b|archive footage|uncredited",
        RegexOption.IGNORE_CASE,
    )

private const val REQUEST_PENDING = 1
private const val REQUEST_DECLINED = 3
private const val REQUEST_FAILED = 4
private const val REQUEST_COMPLETED = 5

private const val PERMISSION_ADMIN = 1L shl 1
private const val PERMISSION_REQUEST = 1L shl 5
private const val PERMISSION_REQUEST_MOVIE = 1L shl 18
private const val PERMISSION_REQUEST_SHOW = 1L shl 19

private fun toStatus(mediaStatus: Int?): SeerrStatus? =
    when (mediaStatus) {
        2 -> SeerrStatus.REQUESTED
        3 -> SeerrStatus.PROCESSING
        4 -> SeerrStatus.PARTIALLY_AVAILABLE
        5 -> SeerrStatus.AVAILABLE
        6 -> SeerrStatus.BLOCKED
        else -> null
    }

/** Null for persons and collections, which can't be requested. */
internal fun MediaDto.toMedia(): SeerrMedia? =
    SeerrMediaType.entries.find { it.key == mediaType }?.let(::toMedia)

internal fun MediaDto.toMedia(type: SeerrMediaType): SeerrMedia {
    val status = toStatus(mediaInfo?.status)
    return SeerrMedia(
        id = id,
        type = type,
        title = title ?: name.orEmpty(),
        year = (releaseDate ?: firstAirDate)?.take(4)?.ifBlank { null },
        overview = overview.orEmpty(),
        // Nobody has rated it yet
        rating = voteAverage?.takeIf { it > 0 },
        posterUrl = posterPath?.let { "$IMAGE_URL/w342$it" },
        backdropUrl = backdropPath?.let { "$IMAGE_URL/w1280$it" },
        status = status,
        jellyfinId =
            mediaInfo
                ?.jellyfinMediaId
                ?.takeIf {
                    status == SeerrStatus.AVAILABLE || status == SeerrStatus.PARTIALLY_AVAILABLE
                }
                ?.toUUIDOrNull(),
    )
}

/** Null for movies and shows, and for the many people without a picture, whom nobody looks for. */
internal fun MediaDto.toPerson(): SeerrPerson? {
    if (mediaType != "person" || profilePath == null) return null
    return SeerrPerson(id, name.orEmpty(), toPortraitUrl(profilePath))
}

private fun List<CastDto>.toCast(): List<SeerrPerson> =
// Somebody can play several roles
distinctBy {
    it.id
}
    .take(MAX_CAST)
    .map { SeerrPerson(it.id, it.name.orEmpty(), toPortraitUrl(it.profilePath), it.character) }

private fun toPortraitUrl(path: String?) = path?.let { "$IMAGE_URL/w185$it" }

/** Only what is already released by [today], and where the person is an actor. */
internal fun FilmographyDto.toFilmography(today: LocalDate): SeerrFilmography {
    val (movies, shows) =
        cast
            .filter { it.character == null || !NOT_ACTING.containsMatchIn(it.character) }
            .filter {
                val date = it.releaseDate ?: it.firstAirDate
                // Like 2010-09-27, so the order of the text is the one of the days
                !date.isNullOrBlank() && date <= today.toString()
            }
            .sortedByDescending { it.voteCount }
            .mapNotNull { it.toMedia() }
            .distinctBy { it.type to it.id }
            .partition { it.type == SeerrMediaType.MOVIE }
    val (library, otherMovies) = movies.partition { it.jellyfinId != null }
    return SeerrFilmography(library, otherMovies, shows)
}

/** With a different picture for each of them, as a popular title belongs to several genres. */
internal fun List<GenreSliderDto>.toGenres(): List<SeerrGenre> {
    val used = mutableSetOf<String>()
    return mapNotNull { genre ->
        val name = genre.name ?: return@mapNotNull null
        val backdrop = genre.backdrops.firstOrNull { it !in used } ?: genre.backdrops.firstOrNull()
        backdrop?.let { used += it }
        SeerrGenre(genre.id, name, backdrop?.let { "$IMAGE_URL/w780$it" })
    }
}

/** What has happened to the request is more useful than the status of the media. */
internal fun RequestDto.toMedia(details: SeerrMedia): SeerrMedia =
    details.copy(
        status =
            when (status) {
                REQUEST_PENDING -> SeerrStatus.REQUESTED
                REQUEST_DECLINED -> SeerrStatus.DECLINED
                REQUEST_FAILED -> SeerrStatus.FAILED
                else -> details.status
            },
    )

internal fun MediaDto.toDetails(
    type: SeerrMediaType,
    user: UserDto,
    settings: PublicSettingsDto,
): SeerrDetails {
    // The app doesn't request 4K versions, which are separate requests
    val requests = mediaInfo?.requests.orEmpty().filter { !it.is4k }
    val media = toMedia(type)
    return SeerrDetails(
        media = media,
        genres = genres.mapNotNull { it.name },
        runtimeMinutes = runtime?.takeIf { it > 0 },
        seasons = toSeasons(requests, settings),
        isAllowedToRequest = user.isAllowedToRequest(type),
        canChooseSeasons = settings.partialRequestsEnabled,
        pendingRequestIds =
            requests
                .filter { it.status == REQUEST_PENDING && it.requestedBy?.id == user.id }
                .map { it.id },
        jellyfinId = media.jellyfinId,
        cast = credits?.cast.orEmpty().toCast(),
    )
}

/** Follows the rules of Seerr, which ignores seasons that are already requested or available. */
private fun MediaDto.toSeasons(
    requests: List<RequestDto>,
    settings: PublicSettingsDto,
): List<SeerrSeason> {
    val available = mediaInfo?.seasons.orEmpty().associate { it.seasonNumber to it.status }
    val requested =
        requests
            .filter { it.status != REQUEST_DECLINED && it.status != REQUEST_COMPLETED }
            .flatMap { request -> request.seasons.map { it.seasonNumber } }
            .toSet()
    return seasons
        .filter { it.episodeCount > 0 }
        .filter { it.seasonNumber > 0 || settings.enableSpecialEpisodes }
        .map { season ->
            SeerrSeason(
                number = season.seasonNumber,
                name = season.name.orEmpty(),
                status =
                    toStatus(available[season.seasonNumber])
                        ?: SeerrStatus.REQUESTED.takeIf { season.seasonNumber in requested },
            )
        }
}

private fun UserDto.isAllowedToRequest(type: SeerrMediaType): Boolean {
    val allowed =
        PERMISSION_ADMIN or
            PERMISSION_REQUEST or
            when (type) {
                SeerrMediaType.MOVIE -> PERMISSION_REQUEST_MOVIE
                SeerrMediaType.SHOW -> PERMISSION_REQUEST_SHOW
            }
    return permissions and allowed != 0L
}
