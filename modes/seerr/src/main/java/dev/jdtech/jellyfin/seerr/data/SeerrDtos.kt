package dev.jdtech.jellyfin.seerr.data

import kotlinx.serialization.Serializable

// Only what the app needs of https://github.com/seerr-team/seerr/blob/develop/seerr-api.yml

@Serializable internal data class StatusDto(val version: String)

@Serializable
internal data class PublicSettingsDto(
    val initialized: Boolean = false,
    val mediaServerType: Int = 0,
    val mediaServerLogin: Boolean = true,
    val localLogin: Boolean = true,
    val partialRequestsEnabled: Boolean = true,
    val enableSpecialEpisodes: Boolean = false,
)

@Serializable internal data class QuickConnectDto(val code: String, val secret: String)

@Serializable internal data class UserDto(val id: Int, val permissions: Long = 0)

@Serializable
internal data class PageDto<T>(
    val page: Int = 1,
    val totalPages: Int = 1,
    val results: List<T> = emptyList(),
)

/** Movies have a title and shows have a name. The type is missing in the details. */
@Serializable
internal data class MediaDto(
    val id: Int,
    val mediaType: String? = null,
    val title: String? = null,
    val name: String? = null,
    val releaseDate: String? = null,
    val firstAirDate: String? = null,
    val overview: String? = null,
    val voteAverage: Float? = null,
    val posterPath: String? = null,
    val backdropPath: String? = null,
    val mediaInfo: MediaInfoDto? = null,
    val runtime: Int? = null,
    val genres: List<GenreDto> = emptyList(),
    val seasons: List<SeasonDto> = emptyList(),
    val credits: CreditsDto? = null,
    // Only what a person has played in has these two
    val character: String? = null,
    val voteCount: Int = 0,
    // Persons are between the movies and shows that were found
    val profilePath: String? = null,
)

/** Of a movie or show. */
@Serializable internal data class CreditsDto(val cast: List<CastDto> = emptyList())

@Serializable
internal data class CastDto(
    val id: Int,
    val name: String? = null,
    val character: String? = null,
    val profilePath: String? = null,
)

/** What a person has played in. */
@Serializable internal data class FilmographyDto(val cast: List<MediaDto> = emptyList())

@Serializable internal data class GenreDto(val name: String? = null)

/** The backdrops are of popular titles of the genre. */
@Serializable
internal data class GenreSliderDto(
    val id: Int,
    val name: String? = null,
    val backdrops: List<String> = emptyList(),
)

@Serializable
internal data class SeasonDto(
    val seasonNumber: Int,
    val name: String? = null,
    val episodeCount: Int = 0,
)

@Serializable
internal data class MediaInfoDto(
    val tmdbId: Int? = null,
    val status: Int = 0,
    val jellyfinMediaId: String? = null,
    val seasons: List<SeasonStatusDto> = emptyList(),
    val requests: List<RequestDto> = emptyList(),
)

@Serializable internal data class SeasonStatusDto(val seasonNumber: Int, val status: Int = 0)

@Serializable
internal data class RequestDto(
    val id: Int,
    val status: Int = 0,
    val type: String? = null,
    val is4k: Boolean = false,
    val media: MediaInfoDto? = null,
    val requestedBy: UserDto? = null,
    val seasons: List<SeasonStatusDto> = emptyList(),
)

@Serializable internal data class ErrorDto(val message: String? = null, val error: String? = null)
