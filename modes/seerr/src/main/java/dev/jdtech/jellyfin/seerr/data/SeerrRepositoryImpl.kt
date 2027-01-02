package dev.jdtech.jellyfin.seerr.data

import dev.jdtech.jellyfin.api.JellyfinApi
import dev.jdtech.jellyfin.database.SeerrDao
import dev.jdtech.jellyfin.models.ExceptionUiText
import dev.jdtech.jellyfin.models.SeerrAccount
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.seerr.R
import dev.jdtech.jellyfin.seerr.domain.SeerrAccountType
import dev.jdtech.jellyfin.seerr.domain.SeerrConnection
import dev.jdtech.jellyfin.seerr.domain.SeerrDetails
import dev.jdtech.jellyfin.seerr.domain.SeerrFilmography
import dev.jdtech.jellyfin.seerr.domain.SeerrFilter
import dev.jdtech.jellyfin.seerr.domain.SeerrGenre
import dev.jdtech.jellyfin.seerr.domain.SeerrList
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia
import dev.jdtech.jellyfin.seerr.domain.SeerrMediaType
import dev.jdtech.jellyfin.seerr.domain.SeerrPerson
import dev.jdtech.jellyfin.seerr.domain.SeerrRecommendation
import dev.jdtech.jellyfin.seerr.domain.SeerrRepository
import dev.jdtech.jellyfin.seerr.domain.SeerrSearchPage
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import java.io.IOException
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import timber.log.Timber

class SeerrRepositoryImpl(
    private val jellyfinApi: JellyfinApi,
    private val database: SeerrDao,
    private val appPreferences: AppPreferences,
    private val httpClient: OkHttpClient,
) : SeerrRepository {
    private class Session(val account: SeerrAccount, val client: SeerrClient)

    private val watchedTitles = WatchedTitles(jellyfinApi)
    private val watchedActors = WatchedActors(jellyfinApi)

    @Volatile private var lastSession: Session? = null
    private val renewMutex = Mutex()

    @OptIn(ExperimentalCoroutinesApi::class)
    override val isConnected: Flow<Boolean> =
        appPreferences.observe(appPreferences.currentServer).flatMapLatest { serverId ->
            if (serverId == null) flowOf(false) else database.observeIsConnected(serverId)
        }

    override val userId: UUID?
        get() = jellyfinApi.userId

    private val changeCount = AtomicInteger()
    override val changes: Int
        get() = changeCount.get()

    override suspend fun getAddress(): String? =
        jellyfinApi.userId?.let { database.getAccount(it) }?.address

    override suspend fun connect(address: String): SeerrConnection {
        val userId = requireUserId()
        val url =
            SeerrServerFinder(httpClient).find(address)
                ?: throw createException(R.string.seerr_error_not_found)
        val client = SeerrClient(httpClient, url)
        val settings = client.get<PublicSettingsDto>("settings/public")
        if (!settings.initialized) throw createException(R.string.seerr_error_not_set_up)

        if (settings.mediaServerType == JELLYFIN && logInWithQuickConnect(client)) {
            save(userId, client)
            changeCount.incrementAndGet()
            return SeerrConnection.Connected
        }
        val accountTypes = buildList {
            if (settings.mediaServerType == JELLYFIN && settings.mediaServerLogin) {
                add(SeerrAccountType.JELLYFIN)
            }
            if (settings.localLogin) add(SeerrAccountType.SEERR)
        }
        if (accountTypes.isEmpty()) throw createException(R.string.seerr_error_no_login)
        return SeerrConnection.NeedsPassword(url.toString(), accountTypes)
    }

    override suspend fun logIn(
        address: String,
        username: String,
        password: String,
        accountType: SeerrAccountType,
    ) {
        val userId = requireUserId()
        val client = SeerrClient(httpClient, address.toHttpUrl())
        client.loadCsrfToken()
        val isJellyfin = accountType == SeerrAccountType.JELLYFIN
        try {
            client.post<UserDto>(
                if (isJellyfin) "auth/jellyfin" else "auth/local",
                buildJsonObject {
                    put(if (isJellyfin) "username" else "email", username)
                    put("password", password)
                },
            )
        } catch (e: SeerrHttpException) {
            Timber.w("Seerr has refused the login: %s", e.message)
            throw when {
                // The password was right, but the user has to be added to Seerr first
                isJellyfin && e.code == 403 -> createException(R.string.seerr_error_no_access)
                e.code == 401 || e.code == 403 -> createException(R.string.seerr_error_wrong_login)
                else -> e
            }
        }
        save(userId, client)
        changeCount.incrementAndGet()
    }

    override suspend fun disconnect() {
        val session = getSession() ?: return
        try {
            session.client.loadCsrfToken()
            session.client.postWithoutResult("auth/logout")
        } catch (e: IOException) {
            // It expires by itself
            Timber.w("Couldn't log out of Seerr: %s", e.message)
        }
        database.deleteAccount(session.account.userId)
        lastSession = null
        changeCount.incrementAndGet()
    }

    override suspend fun getList(list: SeerrList): List<SeerrMedia> {
        val path =
            when (list) {
                SeerrList.TRENDING -> "discover/trending"
                SeerrList.POPULAR_MOVIES -> "discover/movies"
                SeerrList.POPULAR_SHOWS -> "discover/tv"
                SeerrList.UPCOMING_MOVIES -> "discover/movies/upcoming"
                SeerrList.UPCOMING_SHOWS -> "discover/tv/upcoming"
            }
        return send { it.get<PageDto<MediaDto>>(path, "page" to "1") }.toMedia()
    }

    override suspend fun search(query: String, page: Int): SeerrSearchPage {
        val result = send {
            it.get<PageDto<MediaDto>>("search", "query" to query.trim(), "page" to "$page")
        }
        return SeerrSearchPage(
            items = result.toMedia(),
            hasMore = result.page < result.totalPages,
            people = result.results.mapNotNull { it.toPerson() }.distinctBy { it.id },
        )
    }

    override suspend fun getFiltered(filter: SeerrFilter, page: Int): SeerrSearchPage {
        val path =
            when (filter.type) {
                SeerrMediaType.MOVIE -> "discover/movies"
                SeerrMediaType.SHOW -> "discover/tv"
            }
        val query = filter.toQuery(page, LocalDate.now())
        val result = send { it.get<PageDto<MediaDto>>(path, *query) }
        return SeerrSearchPage(result.toMedia(), hasMore = result.page < result.totalPages)
    }

    override suspend fun getGenres(type: SeerrMediaType): List<SeerrGenre> = send {
        it.get<List<GenreSliderDto>>("discover/genreslider/${type.key}")
    }
        .toGenres()

    override suspend fun getRecommendations(
        requests: suspend () -> List<SeerrMedia>,
    ): List<SeerrRecommendation> = coroutineScope {
        fun List<SeerrSeed>.loadSimilar() = map { it to async { getSimilarOrNull(it) } }
        // Both need several answers of a server, so neither waits for the other
        val watched = async { watchedTitles.get(MAX_WATCHED).loadSimilar() }
        val requested = requests().map { SeerrSeed(it.type, it.id, it.title, isWatched = false) }
        val known = watched.await()
        val knownIds = known.map { (seed, _) -> seed.type to seed.id }.toSet()
        val others =
            requested
                .distinctBy { it.type to it.id }
                .filter { it.type to it.id !in knownIds }
                .take(MAX_SEEDS - known.size)
                .loadSimilar()
        val (seeds, similar) = (known + others).unzip()
        // Nothing twice, and not what it is based on
        val shown = seeds.map { it.type to it.id }.toMutableSet()
        seeds
            .zip(similar.awaitAll()) { seed, items ->
                val new = items.orEmpty().filter { shown.add(it.type to it.id) }
                SeerrRecommendation(seed.title, seed.isWatched, new)
            }
            .filter { it.items.isNotEmpty() }
            .take(MAX_RECOMMENDATIONS)
    }

    override suspend fun getSimilar(type: SeerrMediaType, id: Int): List<SeerrMedia> = send {
        it.get<PageDto<MediaDto>>("${type.key}/$id/recommendations", "page" to "1")
    }
        .toMedia()

    private suspend fun getSimilarOrNull(seed: SeerrSeed): List<SeerrMedia>? =
        try {
            getSimilar(seed.type, seed.id)
        } catch (e: IOException) {
            // The others can still be shown
            Timber.w("Couldn't get what is like %s %d: %s", seed.type.key, seed.id, e.message)
            null
        }

    override suspend fun getWatchedActors(): List<SeerrPerson> = watchedActors.get()

    /**
     * Somebody can have hundreds of titles, which a slow phone must not read in the main thread.
     */
    override suspend fun getFilmography(personId: Int): SeerrFilmography =
        withContext(Dispatchers.Default) {
            send { it.get<FilmographyDto>("person/$personId/combined_credits") }
                .toFilmography(LocalDate.now())
        }

    override suspend fun getPlaylist(movieIds: List<UUID>): List<UUID> =
        watchedActors.getPlaylist(movieIds)

    override suspend fun getOwnRequests(): List<SeerrMedia> = send { client ->
        val user = client.get<UserDto>("auth/me")
        val requests =
            client.get<PageDto<RequestDto>>(
                "request",
                "take" to "$MAX_REQUESTS",
                "sort" to "added",
                "requestedBy" to "${user.id}",
            )
        // Requests only contain the number of the movie or show
        coroutineScope {
            requests.results.map { async { client.getRequestedMedia(it) } }.awaitAll()
        }
            .filterNotNull()
        // Seasons of a show can be requested one by one
        .distinctBy { it.type to it.id }
    }

    override suspend fun getDetails(type: SeerrMediaType, id: Int): SeerrDetails = send { client ->
        coroutineScope {
            val user = async { client.get<UserDto>("auth/me") }
            val settings = async { client.get<PublicSettingsDto>("settings/public") }
            val media = client.get<MediaDto>("${type.key}/$id")
            media.toDetails(type, user.await(), settings.await())
        }
    }

    override suspend fun request(type: SeerrMediaType, id: Int, seasons: List<Int>) = change {
        send {
            it.postWithoutResult(
                "request",
                buildJsonObject {
                    put("mediaType", type.key)
                    put("mediaId", id)
                    if (type == SeerrMediaType.SHOW) {
                        putJsonArray("seasons") { seasons.forEach { add(JsonPrimitive(it)) } }
                    }
                },
            )
        }
    }

    override suspend fun cancelRequests(requestIds: List<Int>) = change {
        send { client -> requestIds.forEach { client.delete("request/$it") } }
    }

    /** Also counts an error, because the answer can get lost after the server has done it. */
    private suspend fun change(block: suspend () -> Unit) {
        try {
            block()
        } finally {
            changeCount.incrementAndGet()
        }
    }

    private suspend fun SeerrClient.getRequestedMedia(request: RequestDto): SeerrMedia? {
        val type = SeerrMediaType.entries.find { it.key == request.type } ?: return null
        val id = request.media?.tmdbId ?: return null
        return try {
            request.toMedia(get<MediaDto>("${type.key}/$id").toMedia(type))
        } catch (e: IOException) {
            // One that no longer exists must not hide the others
            Timber.w("Couldn't get %s %d: %s", type.key, id, e.message)
            null
        }
    }

    private fun PageDto<MediaDto>.toMedia() =
        // The next page can contain the same one again, and so can a single page
        results.mapNotNull { it.toMedia() }.distinctBy { it.type to it.id }

    /** Logs in again when the session has expired. */
    private suspend fun <T> send(request: suspend (SeerrClient) -> T): T {
        val session = getSession() ?: throw createException(R.string.seerr_error_not_connected)
        return try {
            request(session.client)
        } catch (e: SeerrHttpException) {
            // The same status is used for things that the user isn't allowed to do
            if (e.code != 403 || session.client.isLoggedIn()) throw e
            request(renew(session).client)
        }
    }

    /** Seerr can require a token for everything but reading, and sends it with any answer. */
    private suspend fun SeerrClient.loadCsrfToken() {
        get<PublicSettingsDto>("settings/public")
    }

    private suspend fun SeerrClient.isLoggedIn(): Boolean =
        try {
            get<UserDto>("auth/me")
            true
        } catch (e: SeerrHttpException) {
            if (e.code != 403) throw e
            false
        }

    /** Several requests can notice it at the same time, only the first one logs in. */
    private suspend fun renew(expired: Session): Session = renewMutex.withLock {
        val current = getSession()
        if (current != null && current.account != expired.account) return current
        val client = SeerrClient(httpClient, expired.client.address)
        client.loadCsrfToken()
        if (!logInWithQuickConnect(client)) {
            throw createException(R.string.seerr_error_session_expired)
        }
        save(expired.account.userId, client)
    }

    /**
     * Asks Seerr for a login code, and confirms it with the Jellyfin account of the app. False if
     * that isn't possible, for example with an older version or a different Jellyfin server.
     */
    private suspend fun logInWithQuickConnect(client: SeerrClient): Boolean =
        try {
            val request = client.post<QuickConnectDto>("auth/jellyfin/quickconnect/initiate")
            // Reads the answer in the thread of the caller
            withContext(Dispatchers.IO) {
                jellyfinApi.authenticationApi.authorizeQuickConnect(request.code)
            }
            client.post<UserDto>(
                "auth/jellyfin/quickconnect/authenticate",
                buildJsonObject { put("secret", request.secret) },
            )
            true
        } catch (e: SeerrHttpException) {
            Timber.i("Seerr doesn't allow Quick Connect: %s", e.message)
            false
        } catch (e: ApiClientException) {
            Timber.i("Jellyfin doesn't allow Quick Connect: %s", e.message)
            false
        }

    private suspend fun getSession(): Session? {
        val account = jellyfinApi.userId?.let { database.getAccount(it) } ?: return null
        lastSession?.let { if (it.account == account) return it }
        return createSession(
            account,
            SeerrClient(httpClient, account.address.toHttpUrl(), account.session),
        )
    }

    private suspend fun save(userId: UUID, client: SeerrClient): Session {
        val session = client.session ?: throw IOException("Seerr hasn't started a session")
        val account = SeerrAccount(userId, client.address.toString(), session)
        database.insertAccount(account)
        return createSession(account, client)
    }

    private fun createSession(account: SeerrAccount, client: SeerrClient) =
        Session(account, client).also { lastSession = it }

    private fun requireUserId(): UUID =
        jellyfinApi.userId ?: throw createException(R.string.seerr_error_not_connected)

    private fun createException(text: Int) = ExceptionUiText(UiText.StringResource(text))

    private companion object {
        const val JELLYFIN = 2
        const val MAX_REQUESTS = 20

        const val MAX_WATCHED = 4
        /** More than are shown, because there isn't something similar for every title. */
        const val MAX_SEEDS = 6
        const val MAX_RECOMMENDATIONS = 3
    }
}
