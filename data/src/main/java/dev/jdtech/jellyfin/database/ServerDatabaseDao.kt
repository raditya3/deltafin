package dev.jdtech.jellyfin.database

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Update
import androidx.room3.Upsert
import dev.jdtech.jellyfin.models.DownloadDto
import dev.jdtech.jellyfin.models.DownloadError
import dev.jdtech.jellyfin.models.DownloadState
import dev.jdtech.jellyfin.models.FindroidEpisodeDto
import dev.jdtech.jellyfin.models.FindroidMediaStreamDto
import dev.jdtech.jellyfin.models.FindroidMovieDto
import dev.jdtech.jellyfin.models.FindroidSeasonDto
import dev.jdtech.jellyfin.models.FindroidSegmentDto
import dev.jdtech.jellyfin.models.FindroidShowDto
import dev.jdtech.jellyfin.models.FindroidSourceDto
import dev.jdtech.jellyfin.models.FindroidTrickplayInfoDto
import dev.jdtech.jellyfin.models.FindroidUserDataDto
import dev.jdtech.jellyfin.models.Server
import dev.jdtech.jellyfin.models.ServerAddress
import dev.jdtech.jellyfin.models.ServerWithAddressAndUser
import dev.jdtech.jellyfin.models.ServerWithAddresses
import dev.jdtech.jellyfin.models.ServerWithAddressesAndUsers
import dev.jdtech.jellyfin.models.StoredVideo
import dev.jdtech.jellyfin.models.User
import java.util.UUID
import kotlinx.coroutines.flow.Flow

@Dao
interface ServerDatabaseDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertServer(server: Server)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertServerAddress(address: ServerAddress)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertUser(user: User)

    @Update suspend fun updateServer(server: Server)

    @Query("SELECT * FROM servers WHERE id = :id") suspend fun getServer(id: String): Server?

    @Query("SELECT * FROM users WHERE id = :id") suspend fun getUser(id: UUID): User?

    @Transaction
    @Query("SELECT * FROM servers WHERE id = :id")
    suspend fun getServerWithAddresses(id: String): ServerWithAddresses

    @Query("SELECT * FROM serverAddresses WHERE id = :id")
    suspend fun getAddress(id: UUID): ServerAddress

    @Query("SELECT * FROM users WHERE serverId = :serverId")
    suspend fun getUsers(serverId: String): List<User>

    @Transaction
    @Query("SELECT * FROM servers WHERE id = :id")
    suspend fun getServerWithAddressesAndUsers(id: String): ServerWithAddressesAndUsers?

    @Transaction
    @Query("SELECT * FROM servers WHERE id = :id")
    suspend fun getServerWithAddressAndUser(id: String): ServerWithAddressAndUser?

    @Transaction
    @Query("SELECT * FROM servers")
    suspend fun getServersWithAddresses(): List<ServerWithAddresses>

    @Query("SELECT * FROM servers") suspend fun getServers(): List<Server>

    @Query("SELECT COUNT(*) FROM servers") suspend fun getServersCount(): Int

    @Query("SELECT COUNT(*) FROM servers") fun observeServersCount(): Flow<Int>

    @Query("SELECT * FROM servers WHERE id = :id") fun observeServer(id: String): Flow<Server?>

    @Query("SELECT currentUserId FROM servers WHERE id = :id")
    fun observeServerCurrentUserId(id: String): Flow<UUID?>

    @Query("DELETE FROM servers WHERE id = :id") suspend fun deleteServer(id: String)

    @Query("DELETE FROM users WHERE id = :id") suspend fun deleteUser(id: UUID)

    @Query("DELETE FROM serverAddresses WHERE id = :id") suspend fun deleteServerAddress(id: UUID)

    @Query("UPDATE servers SET currentUserId = :userId WHERE id = :serverId")
    suspend fun updateServerCurrentUser(serverId: String, userId: UUID)

    @Query(
        "SELECT * FROM users WHERE id = (SELECT currentUserId FROM servers WHERE id = :serverId)",
    )
    suspend fun getServerCurrentUser(serverId: String): User?

    @Query(
        "SELECT * FROM serverAddresses WHERE id = (SELECT currentServerAddressId FROM servers WHERE id = :serverId)",
    )
    suspend fun getServerCurrentAddress(serverId: String): ServerAddress?

    @Query("SELECT * FROM movies WHERE id = :id") suspend fun findMovie(id: UUID): FindroidMovieDto?

    /** Movies, shows, seasons and episodes. */
    @Query(
        "SELECT EXISTS(SELECT 1 FROM movies WHERE id = :id UNION ALL SELECT 1 FROM shows WHERE id = :id UNION ALL SELECT 1 FROM seasons WHERE id = :id UNION ALL SELECT 1 FROM episodes WHERE id = :id)",
    )
    suspend fun isItemStored(id: UUID): Boolean

    @Query("SELECT * FROM sources WHERE id = :id")
    suspend fun getSource(id: String): FindroidSourceDto?

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertMovie(movie: FindroidMovieDto)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSource(source: FindroidSourceDto)

    @Query("SELECT * FROM movies WHERE id = :id") suspend fun getMovie(id: UUID): FindroidMovieDto

    @Query("SELECT * FROM sources WHERE itemId = :itemId")
    suspend fun getSources(itemId: UUID): List<FindroidSourceDto>

    @Query("UPDATE sources SET path = :path WHERE id = :id")
    suspend fun setSourcePath(id: String, path: String)

    @Query("DELETE FROM sources WHERE id = :id") suspend fun deleteSource(id: String)

    @Query("DELETE FROM movies WHERE id = :id") suspend fun deleteMovie(id: UUID)

    @Query(
        "UPDATE userdata SET playbackPositionTicks = :playbackPositionTicks WHERE itemId = :itemId AND userid = :userId",
    )
    suspend fun setPlaybackPositionTicks(itemId: UUID, userId: UUID, playbackPositionTicks: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMediaStream(mediaStream: FindroidMediaStreamDto)

    @Query("SELECT * FROM mediastreams WHERE sourceId = :sourceId")
    suspend fun getMediaStreamsBySourceId(sourceId: String): List<FindroidMediaStreamDto>

    @Query("UPDATE mediastreams SET path = :path WHERE id = :id")
    suspend fun setMediaStreamPath(id: UUID, path: String)

    @Query("DELETE FROM mediastreams WHERE id = :id") suspend fun deleteMediaStream(id: UUID)

    @Query("DELETE FROM mediastreams WHERE sourceId = :sourceId")
    suspend fun deleteMediaStreamsBySourceId(sourceId: String)

    @Query("UPDATE userdata SET played = :played WHERE userId = :userId AND itemId = :itemId")
    suspend fun setPlayed(userId: UUID, itemId: UUID, played: Boolean)

    @Query("UPDATE userdata SET favorite = :favorite WHERE userId = :userId AND itemId = :itemId")
    suspend fun setFavorite(userId: UUID, itemId: UUID, favorite: Boolean)

    @Query("SELECT * FROM movies ORDER BY name ASC") suspend fun getMovies(): List<FindroidMovieDto>

    @Query("SELECT * FROM movies WHERE serverId = :serverId ORDER BY name ASC")
    suspend fun getMoviesByServerId(serverId: String): List<FindroidMovieDto>

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertShow(show: FindroidShowDto)

    @Upsert suspend fun upsertShow(show: FindroidShowDto)

    @Query("SELECT * FROM shows WHERE id = :id") suspend fun getShow(id: UUID): FindroidShowDto

    @Query("SELECT * FROM shows ORDER BY name ASC") suspend fun getShows(): List<FindroidShowDto>

    @Query("SELECT * FROM shows WHERE serverId = :serverId ORDER BY name ASC")
    suspend fun getShowsByServerId(serverId: String): List<FindroidShowDto>

    @Query("DELETE FROM shows WHERE id = :id") suspend fun deleteShow(id: UUID)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSeason(show: FindroidSeasonDto)

    @Upsert suspend fun upsertSeason(season: FindroidSeasonDto)

    @Query("SELECT * FROM seasons WHERE id = :id")
    suspend fun getSeason(id: UUID): FindroidSeasonDto

    @Query("SELECT * FROM seasons WHERE seriesId = :seriesId ORDER BY indexNumber ASC")
    suspend fun getSeasonsByShowId(seriesId: UUID): List<FindroidSeasonDto>

    @Query("DELETE FROM seasons WHERE id = :id") suspend fun deleteSeason(id: UUID)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEpisode(episode: FindroidEpisodeDto)

    @Query("SELECT * FROM episodes WHERE id = :id")
    suspend fun getEpisode(id: UUID): FindroidEpisodeDto

    @Query("SELECT * FROM episodes WHERE id = :id")
    suspend fun findEpisode(id: UUID): FindroidEpisodeDto?

    @Query(
        "SELECT * FROM episodes WHERE seriesId = :seriesId ORDER BY parentIndexNumber ASC, indexNumber ASC",
    )
    suspend fun getEpisodesByShowId(seriesId: UUID): List<FindroidEpisodeDto>

    @Query("SELECT * FROM episodes WHERE seasonId = :seasonId ORDER BY indexNumber ASC")
    suspend fun getEpisodesBySeasonId(seasonId: UUID): List<FindroidEpisodeDto>

    @Query(
        "SELECT * FROM episodes WHERE serverId = :serverId ORDER BY seriesName ASC, parentIndexNumber ASC, indexNumber ASC",
    )
    suspend fun getEpisodesByServerId(serverId: String): List<FindroidEpisodeDto>

    @Query("DELETE FROM episodes WHERE id = :id") suspend fun deleteEpisode(id: UUID)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSegment(segment: FindroidSegmentDto)

    @Query("SELECT * FROM segments WHERE itemId = :itemId")
    suspend fun getSegments(itemId: UUID): List<FindroidSegmentDto>

    @Query("SELECT * FROM seasons") suspend fun getSeasons(): List<FindroidSeasonDto>

    @Query("SELECT * FROM episodes") suspend fun getEpisodes(): List<FindroidEpisodeDto>

    @Query("SELECT * FROM userdata WHERE itemId = :itemId AND userId = :userId")
    suspend fun getUserData(itemId: UUID, userId: UUID): FindroidUserDataDto?

    @Transaction
    suspend fun getUserDataOrCreateNew(itemId: UUID, userId: UUID): FindroidUserDataDto {
        var userData = getUserData(itemId, userId)

        // Create user data when there is none
        if (userData == null) {
            userData =
                FindroidUserDataDto(
                    userId = userId,
                    itemId = itemId,
                    played = false,
                    favorite = false,
                    playbackPositionTicks = 0L,
                )
            insertUserData(userData)
        }

        return userData
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUserData(userData: FindroidUserDataDto)

    @Query("DELETE FROM userdata WHERE itemId = :itemId") suspend fun deleteUserData(itemId: UUID)

    /** Keeps what the server doesn't know yet, see [getUserDataToBeSynced]. */
    @Query("DELETE FROM userdata WHERE itemId = :itemId AND toBeSynced = 0")
    suspend fun deleteSyncedUserData(itemId: UUID)

    /** Of movies and episodes, also when they have been deleted from the device. */
    @Query(
        "SELECT * FROM userdata WHERE userId = :userId AND toBeSynced = 1 AND itemId NOT IN (SELECT id FROM shows UNION ALL SELECT id FROM seasons)",
    )
    suspend fun getUserDataToBeSynced(userId: UUID): List<FindroidUserDataDto>

    @Query("SELECT * FROM userdata WHERE userId = :userId AND itemId = :itemId AND toBeSynced = 1")
    suspend fun getUserDataToBeSynced(userId: UUID, itemId: UUID): FindroidUserDataDto?

    @Query(
        "UPDATE userdata SET toBeSynced = :toBeSynced WHERE itemId = :itemId AND userId = :userId",
    )
    suspend fun setUserDataToBeSynced(userId: UUID, itemId: UUID, toBeSynced: Boolean)

    @Query("SELECT * FROM movies WHERE serverId = :serverId AND name LIKE '%' || :name || '%'")
    suspend fun searchMovies(serverId: String, name: String): List<FindroidMovieDto>

    @Query("SELECT * FROM shows WHERE serverId = :serverId AND name LIKE '%' || :name || '%'")
    suspend fun searchShows(serverId: String, name: String): List<FindroidShowDto>

    @Query("SELECT * FROM episodes WHERE serverId = :serverId AND name LIKE '%' || :name || '%'")
    suspend fun searchEpisodes(serverId: String, name: String): List<FindroidEpisodeDto>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrickplayInfo(trickplayInfoDto: FindroidTrickplayInfoDto)

    @Query("SELECT * FROM trickplayInfos WHERE sourceId = :sourceId")
    suspend fun getTrickplayInfo(sourceId: String): FindroidTrickplayInfoDto?

    @Insert suspend fun insertDownload(download: DownloadDto): Long

    @Query("SELECT * FROM downloads WHERE id = :id") suspend fun getDownload(id: Long): DownloadDto?

    @Query("SELECT * FROM downloads WHERE sourceId = :sourceId")
    suspend fun getDownloadsBySourceId(sourceId: String): List<DownloadDto>

    @Query("SELECT * FROM downloads WHERE state NOT IN ('PAUSED', 'FAILED')")
    suspend fun getUnfinishedDownloads(): List<DownloadDto>

    @Query("SELECT * FROM downloads WHERE sourceId = :sourceId AND type = 'VIDEO' LIMIT 1")
    fun observeVideoDownload(sourceId: String): Flow<DownloadDto?>

    @Query("SELECT * FROM downloads") suspend fun getDownloads(): List<DownloadDto>

    /** Every video on the device, with the state of its download if it isn't finished. */
    @Query(
        "SELECT sources.itemId AS itemId, episodes.seriesId AS showId, sources.path AS path, downloads.state AS state, downloads.downloadedBytes AS downloadedBytes, downloads.totalBytes AS totalBytes FROM sources LEFT JOIN episodes ON episodes.id = sources.itemId LEFT JOIN downloads ON downloads.sourceId = sources.id AND downloads.type = 'VIDEO'",
    )
    fun observeStoredVideos(): Flow<List<StoredVideo>>

    /** The videos of a season or show that are not finished, in the order of the queue. */
    @Query(
        "SELECT downloads.* FROM downloads JOIN episodes ON episodes.id = downloads.itemId WHERE downloads.type = 'VIDEO' AND (episodes.seasonId = :parentId OR episodes.seriesId = :parentId) ORDER BY downloads.queuedAt ASC, downloads.sourceId ASC",
    )
    fun observeEpisodeDownloads(parentId: UUID): Flow<List<DownloadDto>>

    /** The episodes of a season or show that are completely on the device. */
    @Query(
        "SELECT DISTINCT episodes.id FROM episodes JOIN sources ON sources.itemId = episodes.id WHERE sources.path NOT LIKE '%.download' AND (episodes.seasonId = :parentId OR episodes.seriesId = :parentId)",
    )
    fun observeDownloadedEpisodes(parentId: UUID): Flow<List<UUID>>

    @Query("UPDATE downloads SET state = :state WHERE id = :id")
    suspend fun setDownloadState(id: Long, state: DownloadState)

    /** Returns 0 when the download has been removed or paused in the meantime. */
    @Query(
        "UPDATE downloads SET state = 'RUNNING' WHERE id = :id AND state NOT IN ('PAUSED', 'FAILED')",
    )
    suspend fun startDownload(id: Long): Int

    @Query("UPDATE downloads SET state = 'PAUSED' WHERE sourceId = :sourceId AND state != 'FAILED'")
    suspend fun pauseDownloads(sourceId: String)

    @Query("UPDATE downloads SET state = 'QUEUED' WHERE sourceId = :sourceId AND state = 'PAUSED'")
    suspend fun resumeDownloads(sourceId: String)

    @Query("UPDATE downloads SET state = 'WAITING' WHERE state = 'RUNNING'")
    suspend fun setRunningDownloadsWaiting()

    @Query(
        "UPDATE downloads SET downloadedBytes = :downloadedBytes, totalBytes = :totalBytes, validator = :validator, attempts = 0 WHERE id = :id",
    )
    suspend fun setDownloadProgress(
        id: Long,
        downloadedBytes: Long,
        totalBytes: Long,
        validator: String?,
    )

    @Query("UPDATE downloads SET attempts = attempts + 1 WHERE id = :id")
    suspend fun increaseDownloadAttempts(id: Long)

    @Query("UPDATE downloads SET state = 'FAILED', error = :error WHERE sourceId = :sourceId")
    suspend fun failDownloads(sourceId: String, error: DownloadError)

    @Query(
        "UPDATE downloads SET state = 'QUEUED', error = NULL, attempts = 0 WHERE sourceId = :sourceId AND state = 'FAILED'",
    )
    suspend fun requeueFailedDownloads(sourceId: String)

    @Query("UPDATE downloads SET url = :url WHERE sourceId = :sourceId AND type = 'VIDEO'")
    suspend fun setVideoDownloadUrl(sourceId: String, url: String)

    @Query("DELETE FROM downloads WHERE id = :id") suspend fun deleteDownload(id: Long)

    @Query("DELETE FROM downloads WHERE sourceId = :sourceId")
    suspend fun deleteDownloadsBySourceId(sourceId: String)

    /** Stores everything that is needed to finish a download without the user. */
    @Transaction
    suspend fun insertDownloads(
        source: FindroidSourceDto,
        userData: FindroidUserDataDto,
        downloads: List<DownloadDto>,
    ) {
        insertSource(source)
        insertUserData(userData)
        downloads.forEach { insertDownload(it) }
    }

    @Transaction
    suspend fun finishMetadataDownload(
        download: DownloadDto,
        videoUrl: String,
        subtitles: List<Pair<FindroidMediaStreamDto, DownloadDto>>,
    ) {
        setVideoDownloadUrl(download.sourceId, videoUrl)
        for ((mediaStream, subtitleDownload) in subtitles) {
            insertMediaStream(mediaStream)
            insertDownload(subtitleDownload)
        }
        deleteDownload(download.id)
    }

    /** Points the source or media stream to its finished file. */
    @Transaction
    suspend fun finishFileDownload(download: DownloadDto, path: String) {
        val mediaStreamId = download.mediaStreamId
        if (mediaStreamId != null) {
            setMediaStreamPath(mediaStreamId, path)
        } else {
            setSourcePath(download.sourceId, path)
        }
        deleteDownload(download.id)
    }
}
