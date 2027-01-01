package dev.jdtech.jellyfin.presentation.seerr.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.jdtech.jellyfin.seerr.R as SeerrR
import dev.jdtech.jellyfin.seerr.domain.SeerrLength
import dev.jdtech.jellyfin.seerr.domain.SeerrMediaType
import dev.jdtech.jellyfin.seerr.domain.SeerrPeriod
import dev.jdtech.jellyfin.seerr.domain.SeerrSort

// The names of the filters, which are used in the sheet and in the bar

@Composable
internal fun SeerrMediaType.label(): String =
    stringResource(
        when (this) {
            SeerrMediaType.MOVIE -> SeerrR.string.seerr_movies
            SeerrMediaType.SHOW -> SeerrR.string.seerr_shows
        },
    )

@Composable
internal fun SeerrSort.label(): String =
    stringResource(
        when (this) {
            SeerrSort.POPULARITY -> SeerrR.string.seerr_sort_popularity
            SeerrSort.RATING -> SeerrR.string.seerr_sort_rating
            SeerrSort.NEWEST -> SeerrR.string.seerr_sort_newest
        },
    )

@Composable
internal fun SeerrPeriod.label(): String {
    val decade = firstYear
    return if (decade != null) stringResource(SeerrR.string.seerr_filter_period_decade, decade)
    else stringResource(SeerrR.string.seerr_filter_period_before, (lastYear ?: 0) + 1)
}

@Composable
internal fun SeerrLength.label(): String =
    stringResource(
        when (this) {
            SeerrLength.SHORT -> SeerrR.string.seerr_filter_length_short
            SeerrLength.MEDIUM -> SeerrR.string.seerr_filter_length_medium
            SeerrLength.LONG -> SeerrR.string.seerr_filter_length_long
        },
    )

@Composable
internal fun ratingLabel(minRating: Int): String =
    stringResource(SeerrR.string.seerr_filter_rating_from, minRating)
