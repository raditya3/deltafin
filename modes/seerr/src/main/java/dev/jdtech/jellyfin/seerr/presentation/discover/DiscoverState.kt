package dev.jdtech.jellyfin.seerr.presentation.discover

import androidx.annotation.StringRes
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.seerr.R
import dev.jdtech.jellyfin.seerr.domain.SeerrGenre
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia
import dev.jdtech.jellyfin.seerr.domain.SeerrMediaType

data class DiscoverState(
    val isLoading: Boolean = false,
    val sections: List<DiscoverSection> = emptyList(),
    val genres: Map<SeerrMediaType, List<SeerrGenre>> = emptyMap(),
    val error: UiText? = null,
) {
    /** Shown large at the top: the first title with artwork, if possible one to request. */
    val featured: FeaturedMedia? =
        sections
            .firstOrNull { it.title != R.string.seerr_section_requests }
            ?.let { section ->
                val items = section.items.filter { it.backdropUrl != null }
                val media = items.firstOrNull { it.status == null } ?: items.firstOrNull()
                media?.let { FeaturedMedia(it, section) }
            }
}

/** [titleArgument] is the name of the title that the recommendations of this section are for. */
data class DiscoverSection(
    @param:StringRes val title: Int,
    val items: List<SeerrMedia>,
    val titleArgument: String? = null,
) {
    val isRecommendation = titleArgument != null
}

/** With the [section] that it is from, which explains why it is shown. */
data class FeaturedMedia(val media: SeerrMedia, val section: DiscoverSection)
