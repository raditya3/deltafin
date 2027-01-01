package dev.jdtech.jellyfin.seerr.data

import dev.jdtech.jellyfin.seerr.domain.SeerrFilter
import dev.jdtech.jellyfin.seerr.domain.SeerrMediaType
import dev.jdtech.jellyfin.seerr.domain.SeerrSort
import java.time.LocalDate

/** Otherwise titles with a single vote of 10 are the best ones. */
private const val MIN_VOTES_FOR_RATING = 200

/** Leaves out the many new titles that nobody knows. */
private const val MIN_VOTES_FOR_NEWEST = 10

internal fun SeerrFilter.toQuery(page: Int, today: LocalDate): Array<Pair<String, String>> {
    val isMovie = type == SeerrMediaType.MOVIE
    val date = if (isMovie) "primaryReleaseDate" else "firstAirDate"
    val lastDay =
        listOfNotNull(
                period?.lastYear?.let { LocalDate.of(it, 12, 31) },
                today.takeIf { sort == SeerrSort.NEWEST },
            )
            .minOrNull()
    val minVotes =
        when {
            minRating != null || sort == SeerrSort.RATING -> MIN_VOTES_FOR_RATING
            sort == SeerrSort.NEWEST -> MIN_VOTES_FOR_NEWEST
            else -> null
        }
    val sortBy =
        when (sort) {
            SeerrSort.POPULARITY -> "popularity.desc"
            SeerrSort.RATING -> "vote_average.desc"
            SeerrSort.NEWEST -> if (isMovie) "primary_release_date.desc" else "first_air_date.desc"
        }
    return listOfNotNull(
            "page" to "$page",
            "sortBy" to sortBy,
            genreIds.ifEmpty { null }?.let { "genre" to it.sorted().joinToString(",") },
            minRating?.let { "voteAverageGte" to "$it" },
            minVotes?.let { "voteCountGte" to "$it" },
            period?.firstYear?.let { "${date}Gte" to "$it-01-01" },
            lastDay?.let { "${date}Lte" to "$it" },
            length?.min?.takeIf { isMovie }?.let { "withRuntimeGte" to "$it" },
            length?.max?.takeIf { isMovie }?.let { "withRuntimeLte" to "$it" },
        )
        .toTypedArray()
}
