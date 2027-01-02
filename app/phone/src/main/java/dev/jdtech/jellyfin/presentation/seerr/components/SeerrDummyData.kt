package dev.jdtech.jellyfin.presentation.seerr.components

import dev.jdtech.jellyfin.seerr.domain.SeerrDetails
import dev.jdtech.jellyfin.seerr.domain.SeerrGenre
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia
import dev.jdtech.jellyfin.seerr.domain.SeerrMediaType
import dev.jdtech.jellyfin.seerr.domain.SeerrPerson
import dev.jdtech.jellyfin.seerr.domain.SeerrSeason
import dev.jdtech.jellyfin.seerr.domain.SeerrStatus

/** For previews. */
internal val dummySeerrMedia =
    SeerrMedia(
        id = 1,
        type = SeerrMediaType.SHOW,
        title = "Pioneer One",
        year = "2010",
        overview = "An object in the sky spreads radiation over North America.",
        rating = 7.2f,
        posterUrl = null,
        backdropUrl = null,
        status = SeerrStatus.REQUESTED,
    )

internal val dummySeerrPeople =
    listOf(
        SeerrPerson(1, "James Rich", imageUrl = null, role = "Tom Taylor"),
        SeerrPerson(2, "Alexandra Blatt", imageUrl = null, role = "Sofie Larson"),
    )

internal val dummySeerrDetails =
    SeerrDetails(
        media = dummySeerrMedia,
        genres = listOf("Drama", "Science fiction"),
        runtimeMinutes = 33,
        seasons =
            listOf(
                SeerrSeason(1, "Season 1", SeerrStatus.AVAILABLE),
                SeerrSeason(2, "Season 2", null),
                SeerrSeason(3, "Season 3", null),
            ),
        isAllowedToRequest = true,
        canChooseSeasons = true,
        pendingRequestIds = listOf(1),
        jellyfinId = null,
        cast = dummySeerrPeople,
    )

internal val dummySeerrGenres =
    SeerrMediaType.entries.associateWith {
        listOf("Action", "Comedy", "Drama", "Science fiction").mapIndexed { id, name ->
            SeerrGenre(id, name, backdropUrl = null)
        }
    }
