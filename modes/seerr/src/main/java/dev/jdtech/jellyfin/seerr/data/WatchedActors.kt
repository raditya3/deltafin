package dev.jdtech.jellyfin.seerr.data

import dev.jdtech.jellyfin.api.JellyfinApi
import dev.jdtech.jellyfin.models.tmdbId
import dev.jdtech.jellyfin.seerr.domain.SeerrPerson
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.BaseItemPerson
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.PersonKind
import org.jellyfin.sdk.model.api.SortOrder
import timber.log.Timber

/** Finds out in Jellyfin whose movies the user watches, and which of them are left. */
internal class WatchedActors(private val jellyfinApi: JellyfinApi) {
    /** Those who play in most of the movies first, otherwise in the one watched last. */
    suspend fun get(): List<SeerrPerson> =
        withContext(Dispatchers.IO) {
            val userId = jellyfinApi.userId ?: return@withContext emptyList()
            try {
                val actors =
                    getPlayed(userId)
                        .flatMap { movie ->
                            movie.people
                                .orEmpty()
                                .filter { it.type == PersonKind.ACTOR }
                                .distinctBy { it.id }
                                .take(MAX_LEADING_ROLES)
                        }
                        .groupBy { it.id }
                        .values
                        .sortedByDescending { it.size }
                        .take(MAX_ACTORS)
                        .map { it.first() }
                coroutineScope { actors.map { async { getPerson(it, userId) } }.awaitAll() }
                    .filterNotNull()
                    .distinctBy { it.id }
            } catch (e: ApiClientException) {
                throw IOException("Jellyfin can't tell what was watched", e)
            }
        }

    /** See [dev.jdtech.jellyfin.seerr.domain.SeerrRepository.getPlaylist]. */
    suspend fun getPlaylist(movieIds: List<UUID>): List<UUID> =
        withContext(Dispatchers.IO) {
            val userId = jellyfinApi.userId ?: return@withContext movieIds
            try {
                val movies =
                    jellyfinApi.libraryApi
                        .getItems(userId, ids = movieIds, enableImages = false)
                        .content
                        .items
                        .associateBy { it.id }
                // Seerr can still list movies that were deleted
                val existing = movieIds.mapNotNull { movies[it] }
                existing
                    .filter { it.userData?.played != true }
                    .ifEmpty { existing }
                    .sortedByDescending { (it.userData?.playbackPositionTicks ?: 0) > 0 }
                    .map { it.id }
                    .ifEmpty { movieIds }
            } catch (e: ApiClientException) {
                Timber.w("Couldn't get what is left to watch: %s", e.message)
                movieIds
            }
        }

    private suspend fun getPlayed(userId: UUID): List<BaseItemDto> =
        jellyfinApi.libraryApi
            .getItems(
                userId,
                filters = listOf(ItemFilter.IS_PLAYED),
                includeItemTypes = listOf(BaseItemKind.MOVIE),
                recursive = true,
                sortBy = listOf(ItemSortBy.DATE_PLAYED),
                sortOrder = listOf(SortOrder.DESCENDING),
                fields = listOf(ItemFields.PEOPLE),
                // The whole cast and crew is sent for each of them
                limit = MAX_PLAYED,
            )
            .content
            .items

    /** Null if Jellyfin doesn't know their number at TMDB, which is only sent for a single one. */
    private suspend fun getPerson(person: BaseItemPerson, userId: UUID): SeerrPerson? {
        val tmdbId =
            try {
                jellyfinApi.libraryApi.getItem(person.id, userId).content.tmdbId
            } catch (e: ApiClientException) {
                // The others can still be shown
                Timber.w("Couldn't get the person %s: %s", person.id, e.message)
                null
            } ?: return null
        val imageUrl =
            person.primaryImageTag?.let {
                "${jellyfinApi.api.baseUrl}/items/${person.id}/Images/Primary?tag=$it"
            }
        return SeerrPerson(tmdbId, person.name.orEmpty(), imageUrl)
    }

    private companion object {
        const val MAX_PLAYED = 20
        /** Jellyfin lists the most important ones first. */
        const val MAX_LEADING_ROLES = 5
        const val MAX_ACTORS = 12
    }
}
