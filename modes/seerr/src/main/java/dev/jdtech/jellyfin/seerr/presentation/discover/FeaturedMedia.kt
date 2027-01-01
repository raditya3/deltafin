package dev.jdtech.jellyfin.seerr.presentation.discover

import dev.jdtech.jellyfin.seerr.R
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia
import dev.jdtech.jellyfin.seerr.domain.SeerrMediaType
import kotlin.random.Random

private const val MAX_FEATURED = 5

/** With the [section] that it is from, which explains why it is shown. */
data class FeaturedMedia(val media: SeerrMedia, val section: DiscoverSection) {
    val key = media.key
}

private val SeerrMedia.key: Pair<SeerrMediaType, Int>
    get() = type to id

/**
 * Some titles with artwork in a random order, if possible ones to request. Recommendations come
 * first, and the other sections only fill what is left. The [previous] titles are only used again
 * when there are no others, and never start with the same one if there is a choice.
 */
internal fun chooseFeatured(
    sections: List<DiscoverSection>,
    previous: List<FeaturedMedia> = emptyList(),
    random: Random = Random.Default,
): List<FeaturedMedia> {
    val (recommendations, others) =
        sections
            .filter { it.title != R.string.seerr_section_requests }
            .partition { it.isRecommendation }
    val groups =
        (listOf(recommendations) + others.map { listOf(it) }).map { group ->
            group.flatMap { section ->
                section.items.filter { it.backdropUrl != null }.map { FeaturedMedia(it, section) }
            }
        }
    val requestable = groups.map { group -> group.filter { it.media.status == null } }
    val previousKeys = previous.map { it.key }

    return requestable
        .takeIf { it.any { group -> group.isNotEmpty() } }
        .let { it ?: groups }
        .flatMap { it.shuffled(random) }
        .distinctBy { it.key }
        .sortedBy {
            when (previousKeys.indexOf(it.key)) {
                -1 -> 0
                0 -> 2
                else -> 1
            }
        }
        .take(MAX_FEATURED)
}

/**
 * The same titles with what is new about them, and more at the end if there were only a few. Titles
 * that are missing now stay as they are, because the user may be looking at them while a part of
 * the sections couldn't be loaded.
 */
internal fun List<FeaturedMedia>.updatedFrom(sections: List<DiscoverSection>): List<FeaturedMedia> {
    val current = sections.flatMap { it.items }.associateBy { it.key }
    val updated = map { featured ->
        current[featured.key]?.let { featured.copy(media = it) } ?: featured
    }
    if (size >= MAX_FEATURED) return updated
    return (updated + chooseFeatured(sections)).distinctBy { it.key }.take(MAX_FEATURED)
}
