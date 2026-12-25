package dev.jdtech.jellyfin.presentation.seerr.components

import dev.jdtech.jellyfin.seerr.domain.SeerrMedia
import dev.jdtech.jellyfin.seerr.domain.SeerrMediaType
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
