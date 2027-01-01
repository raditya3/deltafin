package dev.jdtech.jellyfin.seerr.data

import dev.jdtech.jellyfin.api.JellyfinApi
import dev.jdtech.jellyfin.seerr.domain.SeerrMediaType
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import timber.log.Timber

/** A title that recommendations are based on. [id] is its number at TMDB. */
internal data class SeerrSeed(
    val type: SeerrMediaType,
    val id: Int,
    val title: String,
    val isWatched: Boolean,
)

/** Finds out what the user has watched in Jellyfin. */
internal class WatchedTitles(private val jellyfinApi: JellyfinApi) {
    /** The latest ones first. Empty when Jellyfin can't tell, other recommendations still work. */
    suspend fun get(limit: Int): List<SeerrSeed> =
        withContext(Dispatchers.IO) {
            val userId = jellyfinApi.userId ?: return@withContext emptyList()
            try {
                val played = getPlayed(userId)
                // Only episodes know when they were watched, but recommendations are for shows
                val showIds = played.mapNotNull { it.seriesId }.distinct().take(limit)
                val shows = getShows(userId, showIds)
                played
                    .mapNotNull { item ->
                        if (item.type == BaseItemKind.EPISODE) shows[item.seriesId] else item
                    }
                    .mapNotNull { it.toSeed() }
                    // The same movie can be there in several versions
                    .distinctBy { it.type to it.id }
                    .take(limit)
            } catch (e: ApiClientException) {
                Timber.w("Couldn't get what was watched: %s", e.message)
                emptyList()
            }
        }

    private suspend fun getPlayed(userId: UUID): List<BaseItemDto> =
        jellyfinApi.libraryApi
            .getItems(
                userId,
                filters = listOf(ItemFilter.IS_PLAYED),
                includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE),
                recursive = true,
                sortBy = listOf(ItemSortBy.DATE_PLAYED),
                sortOrder = listOf(SortOrder.DESCENDING),
                fields = listOf(ItemFields.PROVIDER_IDS),
                limit = MAX_PLAYED,
            )
            .content
            .items

    private suspend fun getShows(userId: UUID, ids: List<UUID>): Map<UUID, BaseItemDto> {
        if (ids.isEmpty()) return emptyMap()
        return jellyfinApi.libraryApi
            .getItems(userId, ids = ids, fields = listOf(ItemFields.PROVIDER_IDS))
            .content
            .items
            .associateBy { it.id }
    }

    private fun BaseItemDto.toSeed(): SeerrSeed? {
        val tmdbId =
            providerIds
                ?.entries
                ?.find { it.key.equals("Tmdb", ignoreCase = true) }
                ?.value
                ?.toIntOrNull() ?: return null
        val seedType = if (type == BaseItemKind.MOVIE) SeerrMediaType.MOVIE else SeerrMediaType.SHOW
        return SeerrSeed(seedType, tmdbId, name.orEmpty(), isWatched = true)
    }

    private companion object {
        /** Several, because a whole season may have been watched lately. */
        const val MAX_PLAYED = 50
    }
}
