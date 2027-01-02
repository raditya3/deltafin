package dev.jdtech.jellyfin.seerr.presentation.discover

import androidx.annotation.StringRes
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.seerr.domain.SeerrGenre
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia
import dev.jdtech.jellyfin.seerr.domain.SeerrMediaType
import dev.jdtech.jellyfin.seerr.domain.SeerrPerson

data class DiscoverState(
    val isLoading: Boolean = false,
    val sections: List<DiscoverSection> = emptyList(),
    val genres: Map<SeerrMediaType, List<SeerrGenre>> = emptyMap(),
    /** Whose movies the user watches. Null until Jellyfin has told them. */
    val actors: List<SeerrPerson>? = null,
    /** Only the first time, so that there is space for them and nothing moves afterwards. */
    val isLoadingActors: Boolean = false,
    val error: UiText? = null,
    /** Shown large at the top, one at a time. */
    val featured: List<FeaturedMedia> = emptyList(),
    /** Changes when other titles are chosen, and not when only something about them is new. */
    val featuredChoice: Int = 0,
) {
    /** Also while they are loaded, so that there is space for them. */
    val hasFeatured = featured.isNotEmpty() || isLoading
}

/** [titleArgument] is the name of the title that the recommendations of this section are for. */
data class DiscoverSection(
    @param:StringRes val title: Int,
    val items: List<SeerrMedia>,
    val titleArgument: String? = null,
) {
    val isRecommendation = titleArgument != null
}
