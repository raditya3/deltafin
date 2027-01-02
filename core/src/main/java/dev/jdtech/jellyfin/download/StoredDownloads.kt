package dev.jdtech.jellyfin.download

import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.models.FindroidEpisodeDto
import dev.jdtech.jellyfin.models.FindroidSourceDto
import dev.jdtech.jellyfin.models.PARTIAL_DOWNLOAD_SUFFIX
import dev.jdtech.jellyfin.models.indexFileOf
import dev.jdtech.jellyfin.models.toFindroidEpisode
import dev.jdtech.jellyfin.models.toFindroidMovie
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.utils.Downloader
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * A movie or episode that takes up storage, or is still in the queue.
 *
 * @property seasonNumber Null for a movie, like [episodeNumber].
 * @property bytes On this device.
 * @property isFinished False as long as it is downloaded, and after that has failed.
 */
data class StoredDownload(
    val itemId: UUID,
    val sourceId: String,
    val name: String,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val bytes: Long,
    val isFinished: Boolean,
    val isWatched: Boolean,
)

/** What is on the device of a movie, show or season. Needs no connection. */
class StoredDownloads
@Inject
constructor(
    private val database: ServerDatabaseDao,
    private val downloader: Downloader,
    private val appPreferences: AppPreferences,
) {
    /** @param itemId of a movie, show or season */
    suspend fun load(itemId: UUID): List<StoredDownload> =
        withContext(Dispatchers.IO) {
            val userId = getUserId()
            val movie = database.findMovie(itemId)
            if (movie != null) {
                return@withContext database.getSources(itemId).map {
                    it.toStoredDownload(movie.name, episode = null, userId)
                }
            }
            getEpisodes(itemId).flatMap { episode ->
                database.getSources(episode.id).map {
                    it.toStoredDownload(episode.name, episode, userId)
                }
            }
        }

    /** Goes on when the user leaves the screen. Stops the ones that are still downloaded. */
    suspend fun delete(downloads: List<StoredDownload>) =
        withContext(NonCancellable + Dispatchers.IO) {
            val userId = getUserId() ?: return@withContext
            // From the end, otherwise the next one in the queue would start every time
            for (download in downloads.asReversed()) {
                val item =
                    database.findEpisode(download.itemId)?.toFindroidEpisode(database, userId)
                        ?: database.findMovie(download.itemId)?.toFindroidMovie(database, userId)
                        ?: continue
                downloader.cancelDownload(item, download.sourceId)
            }
        }

    private suspend fun getEpisodes(parentId: UUID): List<FindroidEpisodeDto> =
        database.getEpisodesBySeasonId(parentId).ifEmpty { database.getEpisodesByShowId(parentId) }

    private suspend fun getUserId(): UUID? =
        appPreferences.getValue(appPreferences.currentServer)?.let {
            database.getServerCurrentUser(it)?.id
        }

    private suspend fun FindroidSourceDto.toStoredDownload(
        name: String,
        episode: FindroidEpisodeDto?,
        userId: UUID?,
    ) =
        StoredDownload(
            itemId = itemId,
            sourceId = id,
            name = name,
            seasonNumber = episode?.parentIndexNumber,
            episodeNumber = episode?.indexNumber,
            bytes = File(path).length() + indexFileOf(path).length(),
            isFinished = !path.endsWith(PARTIAL_DOWNLOAD_SUFFIX),
            isWatched = userId?.let { database.getUserData(itemId, it) }?.played == true,
        )
}
