package dev.jdtech.jellyfin.seerr.domain

import java.util.UUID
import kotlinx.coroutines.flow.Flow

/** Finds and requests movies and shows with the Seerr account of the current Jellyfin user. */
interface SeerrRepository {
    val isConnected: Flow<Boolean>

    /** The Jellyfin user that the recommendations and requests belong to. */
    val userId: UUID?

    /** Grows when something is requested or cancelled, or another account is used. */
    val changes: Int

    suspend fun getAddress(): String?

    /** Logs in without a password if Seerr uses the same Jellyfin server. */
    suspend fun connect(address: String): SeerrConnection

    suspend fun logIn(
        address: String,
        username: String,
        password: String,
        accountType: SeerrAccountType,
    )

    suspend fun disconnect()

    suspend fun getList(list: SeerrList): List<SeerrMedia>

    /** Pages start at 1. */
    suspend fun search(query: String, page: Int): SeerrSearchPage

    suspend fun getFiltered(filter: SeerrFilter, page: Int): SeerrSearchPage

    suspend fun getGenres(type: SeerrMediaType): List<SeerrGenre>

    /** Based on what the user has watched lately in Jellyfin, and on their [requests]. */
    suspend fun getRecommendations(
        requests: suspend () -> List<SeerrMedia>,
    ): List<SeerrRecommendation>

    suspend fun getSimilar(type: SeerrMediaType, id: Int): List<SeerrMedia>

    /** The ones who play in most of the movies that the user has watched lately in Jellyfin. */
    suspend fun getWatchedActors(): List<SeerrPerson>

    suspend fun getFilmography(personId: Int): SeerrFilmography

    /**
     * Which of the [movieIds] to play one after another: one that was started, and then those that
     * the user hasn't watched. All of them if there is nothing new, or if Jellyfin can't tell.
     */
    suspend fun getPlaylist(movieIds: List<UUID>): List<UUID>

    /** The latest ones first. */
    suspend fun getOwnRequests(): List<SeerrMedia>

    suspend fun getDetails(type: SeerrMediaType, id: Int): SeerrDetails

    /** [seasons] is only used for shows. */
    suspend fun request(type: SeerrMediaType, id: Int, seasons: List<Int>)

    suspend fun cancelRequests(requestIds: List<Int>)
}
