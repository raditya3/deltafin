package dev.jdtech.jellyfin.seerr

import dev.jdtech.jellyfin.models.ExceptionUiText
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.models.User
import dev.jdtech.jellyfin.seerr.data.SeerrHttpException
import dev.jdtech.jellyfin.seerr.data.SeerrRepositoryImpl
import dev.jdtech.jellyfin.seerr.data.SeerrServerFinder
import dev.jdtech.jellyfin.seerr.data.toQuery
import dev.jdtech.jellyfin.seerr.domain.SeerrAccountType
import dev.jdtech.jellyfin.seerr.domain.SeerrConnection
import dev.jdtech.jellyfin.seerr.domain.SeerrFilter
import dev.jdtech.jellyfin.seerr.domain.SeerrLength
import dev.jdtech.jellyfin.seerr.domain.SeerrList
import dev.jdtech.jellyfin.seerr.domain.SeerrMediaType
import dev.jdtech.jellyfin.seerr.domain.SeerrPeriod
import dev.jdtech.jellyfin.seerr.domain.SeerrSort
import dev.jdtech.jellyfin.seerr.domain.SeerrStatus
import dev.jdtech.jellyfin.testing.ServerItems
import dev.jdtech.jellyfin.testing.TestEnvironment
import dev.jdtech.jellyfin.testing.TestServer
import java.io.IOException
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import okhttp3.OkHttpClient
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.BaseItemPerson
import org.jellyfin.sdk.model.api.PersonKind
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Uses a pretend Seerr server next to the pretend Jellyfin server. */
@RunWith(RobolectricTestRunner::class)
class SeerrRepositoryTest {
    @get:Rule val environment = TestEnvironment()

    private val seerr = TestSeerrServer()
    private lateinit var repository: SeerrRepositoryImpl

    @Before
    fun setUp() {
        environment.logIn()
        environment.server.overrides[AUTHORIZE] = { environment.server.json(true) }
        seerr.isCodeConfirmed = {
            environment.server.requestsTo(AUTHORIZE).any {
                it.url.queryParameter("code") == "123456"
            }
        }
        repository = createRepository()
    }

    @After fun tearDown() = seerr.close()

    private fun createRepository(userId: UUID = TestEnvironment.USER_ID) =
        SeerrRepositoryImpl(
            environment.createApi().also { it.userId = userId },
            environment.seerrDao,
            environment.preferences,
            OkHttpClient(),
        )

    private suspend fun account() = environment.seerrDao.getAccount(TestEnvironment.USER_ID)

    private suspend fun getError(block: suspend () -> Unit): Int {
        val error = runCatching { block() }.exceptionOrNull()
        return ((error as ExceptionUiText).uiText as UiText.StringResource).resId
    }

    // Connect

    @Test
    fun `connects without a password`() = runBlocking {
        assertFalse(repository.isConnected.first())

        assertEquals(SeerrConnection.Connected, repository.connect(seerr.address))

        assertTrue(repository.isConnected.first())
        assertEquals(seerr.address, repository.getAddress())
        assertEquals(seerr.session, account()!!.session)
    }

    @Test
    fun `never sends the login of Jellyfin to Seerr`() = runBlocking {
        repository.connect(seerr.address)
        repository.getList(SeerrList.TRENDING)

        for (request in seerr.requests) {
            val content = "${request.url} ${request.headers} ${request.body?.utf8()}"
            assertFalse(content, TestServer.TOKEN in content)
            assertFalse(request.url.toString(), seerr.session in request.url.toString())
        }
        assertTrue(environment.server.requests.none { it.headers["Cookie"] != null })
    }

    @Test
    fun `completes the address`() = runBlocking {
        repository.connect(" ${seerr.host}/ ")
        assertEquals(seerr.address, repository.getAddress())

        fun candidates(input: String) = SeerrServerFinder.getCandidates(input).map { it.toString() }
        assertEquals(
            listOf("https://tv.home/", "http://tv.home/", "http://tv.home:5055/"),
            candidates("tv.home"),
        )
        assertEquals(
            listOf("https://tv.home:80/a", "http://tv.home/a"),
            candidates("tv.home:80/a"),
        )
        assertEquals(listOf("https://tv.home/"), candidates("https://tv.home"))
        assertEquals(emptyList<String>(), candidates("not an address"))
    }

    @Test
    fun `uses the address that Seerr redirects to`() = runBlocking {
        TestSeerrServer().use { old ->
            old.overrides["/status"] = {
                MockResponse.Builder()
                    .code(301)
                    .addHeader("Location", "${seerr.address}api/v1/status")
                    .build()
            }
            repository.connect(old.address)
        }
        assertEquals(seerr.address, repository.getAddress())
    }

    @Test
    fun `explains why it can't connect`() = runBlocking {
        // Something else answers with a page
        seerr.overrides["/status"] = { MockResponse.Builder().body("<html></html>").build() }
        assertEquals(
            R.string.seerr_error_not_found,
            getError { repository.connect(seerr.address) },
        )

        seerr.overrides.clear()
        seerr.isInitialized = false
        assertEquals(
            R.string.seerr_error_not_set_up,
            getError { repository.connect(seerr.address) },
        )
        assertNull(account())
    }

    @Test
    fun `asks for a password if Quick Connect is disabled`() = runBlocking {
        seerr.hasQuickConnect = false

        val connection = repository.connect(seerr.address)

        assertEquals(
            SeerrConnection.NeedsPassword(seerr.address, SeerrAccountType.entries),
            connection,
        )
        assertNull(account())
    }

    @Test
    fun `asks for a password if Seerr uses another Jellyfin server`() = runBlocking {
        environment.server.failWith(AUTHORIZE, 404)
        seerr.isCodeConfirmed = { false }

        assertTrue(repository.connect(seerr.address) is SeerrConnection.NeedsPassword)
    }

    @Test
    fun `logs in with both kinds of accounts`() = runBlocking {
        seerr.hasCsrfProtection = true

        repository.logIn(seerr.address, "Alex", "correct", SeerrAccountType.JELLYFIN)
        assertNotNull(account())
        val jellyfinLogin = seerr.requestsTo("auth/jellyfin", "POST").single().body!!.utf8()
        assertTrue(jellyfinLogin, "\"username\":\"Alex\"" in jellyfinLogin)

        repository.logIn(seerr.address, "a@example.com", "correct", SeerrAccountType.SEERR)
        val localLogin = seerr.requestsTo("auth/local", "POST").single().body!!.utf8()
        assertTrue(localLogin, "\"email\":\"a@example.com\"" in localLogin)
    }

    @Test
    fun `explains why the login has failed`() = runBlocking {
        suspend fun logIn(username: String, password: String) = getError {
            repository.logIn(seerr.address, username, password, SeerrAccountType.JELLYFIN)
        }

        assertEquals(R.string.seerr_error_wrong_login, logIn("Alex", "wrong"))
        assertEquals(R.string.seerr_error_no_access, logIn("unknown", "correct"))
        assertNull(account())
    }

    @Test
    fun `disconnects even if Seerr can't be reached`() = runBlocking {
        repository.connect(seerr.address)
        repository.disconnect()
        assertEquals(1, seerr.requestsTo("auth/logout", "POST").size)
        assertFalse(repository.isConnected.first())

        repository.connect(seerr.address)
        seerr.close()
        repository.disconnect()
        assertNull(account())
    }

    @Test
    fun `belongs to one user`() = runBlocking {
        val otherId = UUID(0, 9)
        environment.database.insertUser(User(otherId, "Sam", TestServer.ID, "other-token"))
        repository.connect(seerr.address)

        assertNull(createRepository(otherId).getAddress())
        environment.database.updateServerCurrentUser(TestServer.ID, otherId)
        assertFalse(repository.isConnected.first())

        environment.database.deleteUser(TestEnvironment.USER_ID)
        assertNull(account())
    }

    // Session

    @Test
    fun `keeps the session after a restart`() = runBlocking {
        repository.connect(seerr.address)

        assertEquals("Sintel", createRepository().getList(SeerrList.TRENDING).single().title)
        assertEquals(1, seerr.requestsTo(INITIATE, "POST").size)
    }

    @Test
    fun `logs in again once when the session has expired`() = runBlocking {
        seerr.hasCsrfProtection = true
        repository.connect(seerr.address)
        seerr.session = "s%3Asession2"

        SeerrList.entries.map { async { repository.getList(it) } }.awaitAll()

        assertEquals("s%3Asession2", account()!!.session)
        assertEquals(2, seerr.requestsTo(INITIATE, "POST").size)
    }

    @Test
    fun `reports an expired session that can't be renewed`() = runBlocking {
        repository.connect(seerr.address)
        seerr.session = "s%3Asession2"
        seerr.hasQuickConnect = false

        val error = getError { repository.getList(SeerrList.TRENDING) }

        assertEquals(R.string.seerr_error_session_expired, error)
        // The address is still needed to log in again
        assertEquals(seerr.address, repository.getAddress())
    }

    @Test
    fun `doesn't log in again when something isn't allowed`() = runBlocking {
        repository.connect(seerr.address)
        seerr.overrides["/request"] = { seerr.json("""{"message":"Quota exceeded."}""", 403) }

        val error = runCatching { repository.request(SeerrMediaType.MOVIE, 10, emptyList()) }

        assertEquals("Quota exceeded.", (error.exceptionOrNull() as SeerrHttpException).message)
        assertEquals(1, seerr.requestsTo("request", "POST").size)
        assertEquals(1, seerr.requestsTo(INITIATE, "POST").size)
    }

    // Find

    @Test
    fun `finds movies and shows`() = runBlocking {
        repository.connect(seerr.address)

        val result = repository.search(" wall·e & (2) + 100%? ", page = 1)

        val (movie, show) = result.items
        assertEquals("Sintel", movie.title)
        assertEquals("2010", movie.year)
        assertEquals("https://image.tmdb.org/t/p/w342/sintel.jpg", movie.posterUrl)
        assertNull(movie.status)
        assertEquals("Pioneer One", show.title)
        assertNull(show.year)
        assertEquals(SeerrStatus.PROCESSING, show.status)
        assertEquals(2, result.items.size)
        // Without the one that has no picture
        val person = result.people.single()
        assertEquals("Halina Reijn", person.name)
        assertEquals("https://image.tmdb.org/t/p/w185/halina.jpg", person.imageUrl)
        assertTrue(result.hasMore)
        assertFalse(repository.search("wall", page = 2).hasMore)
        // Seerr refuses special characters that aren't encoded
        assertEquals(
            "query=wall%C2%B7e%20%26%20%282%29%20%2B%20100%25%3F&page=1",
            seerr.requestsTo("search").first().url.encodedQuery,
        )
    }

    @Test
    fun `lists the own requests`() = runBlocking {
        repository.connect(seerr.address)

        val requests = repository.getOwnRequests()

        assertEquals("7", seerr.requestsTo("request").single().url.queryParameter("requestedBy"))
        // One without details is left out, and a show is only listed once
        assertEquals(listOf("Pioneer One", "Sintel"), requests.map { it.title })
        assertEquals(
            listOf(SeerrStatus.REQUESTED, SeerrStatus.DECLINED),
            requests.map { it.status },
        )
    }

    @Test
    fun `shows a movie that can be requested`() = runBlocking {
        repository.connect(seerr.address)

        val details = repository.getDetails(SeerrMediaType.MOVIE, 10)

        assertEquals(15, details.runtimeMinutes)
        assertEquals(listOf("Fantasy"), details.genres)
        // Somebody with two roles is only listed once
        assertEquals(
            listOf("Halina Reijn" to "Sintel", "Thom Hoffman" to "Shaman"),
            details.cast.map { it.name to it.role },
        )
        assertTrue(details.canBeRequested && details.isAllowedToRequest)
        assertNull(details.jellyfinId)
    }

    @Test
    fun `shows which seasons can be requested`() = runBlocking {
        repository.connect(seerr.address)

        val details = repository.getDetails(SeerrMediaType.SHOW, 20)

        assertEquals(
            listOf(1 to SeerrStatus.AVAILABLE, 2 to SeerrStatus.REQUESTED, 3 to null, 4 to null),
            details.seasons.map { it.number to it.status },
        )
        assertEquals(listOf(3, 4), details.requestableSeasons)
        // Not the ones that are declined, for 4K or from somebody else
        assertEquals(listOf(3), details.pendingRequestIds)
        assertEquals("01234567-89ab-cdef-0123-456789abcdef", details.jellyfinId.toString())
    }

    @Test
    fun `follows the permissions of the user`() = runBlocking {
        seerr.permissions = 1 shl 18
        repository.connect(seerr.address)

        assertTrue(repository.getDetails(SeerrMediaType.MOVIE, 10).isAllowedToRequest)
        assertFalse(repository.getDetails(SeerrMediaType.SHOW, 20).isAllowedToRequest)
    }

    // Discover

    private fun filterQuery(filter: SeerrFilter): Map<String, String?> = runBlocking {
        repository.getFiltered(filter, page = 2)
        val url = seerr.requests.last().url
        url.queryParameterNames.associateWith { url.queryParameter(it) }
    }

    @Test
    fun `finds movies with filters`() = runBlocking {
        repository.connect(seerr.address)

        assertEquals(
            mapOf("page" to "2", "sortBy" to "popularity.desc"),
            filterQuery(SeerrFilter()),
        )
        assertEquals(1, seerr.requestsTo("discover/movies").size)
        assertEquals(
            mapOf(
                "page" to "2",
                "sortBy" to "vote_average.desc",
                "genre" to "12,28",
                "voteAverageGte" to "7",
                // Not the ones with a single vote
                "voteCountGte" to "200",
                "primaryReleaseDateGte" to "1990-01-01",
                "primaryReleaseDateLte" to "1999-12-31",
                "withRuntimeGte" to "90",
                "withRuntimeLte" to "120",
            ),
            filterQuery(
                SeerrFilter(
                    sort = SeerrSort.RATING,
                    genreIds = setOf(28, 12),
                    minRating = 7,
                    period = SeerrPeriod.NINETIES,
                    length = SeerrLength.MEDIUM,
                ),
            ),
        )
    }

    @Test
    fun `finds new shows, but not future ones`() = runBlocking {
        repository.connect(seerr.address)
        val today = LocalDate.of(2026, 5, 1)
        val filter =
            SeerrFilter(
                type = SeerrMediaType.SHOW,
                sort = SeerrSort.NEWEST,
                length = SeerrLength.LONG,
            )

        assertEquals(
            mapOf(
                "page" to "1",
                "sortBy" to "first_air_date.desc",
                "voteCountGte" to "10",
                "firstAirDateLte" to "2026-05-01",
            ),
            filter.toQuery(page = 1, today).toMap(),
        )
        // The end of the decade is earlier than today
        assertEquals(
            "2019-12-31",
            filter.copy(period = SeerrPeriod.TENS).toQuery(1, today).toMap()["firstAirDateLte"],
        )
        filterQuery(filter)
        assertEquals(1, seerr.requestsTo("discover/tv").size)
    }

    @Test
    fun `lists the genres with different pictures`() = runBlocking {
        repository.connect(seerr.address)

        val genres = repository.getGenres(SeerrMediaType.MOVIE)

        assertEquals(listOf("Action", "Adventure", "Documentary"), genres.map { it.name })
        assertEquals(
            listOf(
                "https://image.tmdb.org/t/p/w780/a.jpg",
                "https://image.tmdb.org/t/p/w780/b.jpg",
                null,
            ),
            genres.map { it.backdropUrl },
        )
    }

    @Test
    fun `recommends what is like the watched and requested titles`() = runBlocking {
        repository.connect(seerr.address)
        val movie = ServerItems.movie().copy(name = "Arrival", providerIds = mapOf("Tmdb" to "1"))
        val show = ServerItems.show().copy(providerIds = mapOf("tmdb" to "2", "Imdb" to "tt1"))
        environment.server.overrides["/Items"] = {
            val request = environment.server.requests.last()
            when {
                request.url.queryParameter("ids") != null -> environment.server.items(show)
                else ->
                    environment.server.items(
                        ServerItems.episode(indexNumber = 2),
                        ServerItems.episode(),
                        movie,
                        movie.copy(id = UUID(9, 9), name = "Arrival 4K"),
                        // Jellyfin doesn't know what this one is
                        ServerItems.movie(),
                    )
            }
        }
        seerr.recommendations["tv/2"] = movies(1, 5, 6)
        seerr.recommendations["movie/1"] = movies(6, 7)
        seerr.recommendations["movie/10"] = movies(8)
        val requests = repository.getOwnRequests().filter { it.type == SeerrMediaType.MOVIE }

        val result = repository.getRecommendations { requests }

        // Not what was watched, and nothing twice
        assertEquals(
            listOf("Test show" to listOf(5, 6), "Arrival" to listOf(7), "Sintel" to listOf(8)),
            result.map { recommendation ->
                recommendation.title to recommendation.items.map { it.id }
            },
        )
        assertEquals(listOf(true, true, false), result.map { it.isWatched })
        assertEquals(1, seerr.requestsTo("movie/1/recommendations").size)
        val played = environment.server.requestsTo("/Items").first().url
        assertEquals("IsPlayed", played.queryParameter("filters"))
        assertEquals("DatePlayed", played.queryParameter("sortBy"))
    }

    @Test
    fun `recommends something even if Jellyfin or one title doesn't work`() = runBlocking {
        repository.connect(seerr.address)
        environment.server.failWith("/Items", 500)
        seerr.overrides["tv/20/recommendations"] = { seerr.json("{}", 500) }
        seerr.recommendations["movie/10"] = movies(8)

        val result = repository.getRecommendations { repository.getOwnRequests() }

        assertEquals("Sintel", result.single().title)
        assertFalse(result.single().isWatched)
    }

    @Test
    fun `doesn't wait for the requests before it looks for what is like a watched title`() =
        runBlocking {
            repository.connect(seerr.address)
            val movie =
                ServerItems.movie().copy(name = "Arrival", providerIds = mapOf("Tmdb" to "1"))
            environment.server.overrides["/Items"] = { environment.server.items(movie) }
            seerr.recommendations["movie/1"] = movies(7)

            val result = repository.getRecommendations {
                withTimeout(5_000) {
                    while (seerr.requestsTo("movie/1/recommendations").isEmpty()) delay(10)
                }
                emptyList()
            }

            assertEquals("Arrival", result.single().title)
        }

    private fun movies(vararg ids: Int) =
        ids.joinToString(prefix = """{"results":[""", postfix = "]}") {
            """{"id":$it,"mediaType":"movie","title":"Movie $it"}"""
        }

    // Actors

    private fun actor(id: Long, name: String = "Actor $id", type: PersonKind = PersonKind.ACTOR) =
        BaseItemPerson(id = UUID(7, id), name = name, type = type, primaryImageTag = "tag")

    /** Every actor has the same number at TMDB as in Jellyfin, except for the unknown one. */
    private fun setWatched(vararg movies: List<BaseItemPerson>, unknown: Long = 0) {
        environment.server.overrides["/Items"] = {
            val url = environment.server.requests.last().url
            val id = url.pathSegments.last().takeIf { it.length >= 32 }?.takeLast(12)?.toLong(16)
            when (id) {
                null ->
                    environment.server.items(
                        *movies
                            .mapIndexed { index, people ->
                                ServerItems.movie(UUID(8, index.toLong())).copy(people = people)
                            }
                            .toTypedArray(),
                    )
                else ->
                    environment.server.json(
                        ServerItems.movie(UUID(7, id))
                            .copy(
                                type = BaseItemKind.PERSON,
                                providerIds =
                                    if (id == unknown) emptyMap() else mapOf("Tmdb" to "$id"),
                            ),
                    )
            }
        }
    }

    @Test
    fun `finds the actors of the watched movies`() = runBlocking {
        val director = actor(9, type = PersonKind.DIRECTOR)
        setWatched(
            listOf(director, actor(1), actor(2), actor(4)),
            listOf(director, actor(3), actor(2)),
            unknown = 4,
        )

        val actors = repository.getWatchedActors()

        // The one of both movies is first, and the one that Jellyfin doesn't know is left out
        assertEquals(listOf(2, 1, 3), actors.map { it.id })
        assertEquals("Actor 2", actors.first().name)
        assertTrue(actors.first().imageUrl!!.startsWith(environment.server.address))
        val played = environment.server.requestsTo("/Items").first().url
        assertEquals("IsPlayed", played.queryParameter("filters"))
        assertEquals("Movie", played.queryParameter("includeItemTypes"))
    }

    @Test
    fun `reports when Jellyfin can't tell the watched actors`() = runBlocking {
        environment.server.failWith("/Items", 500)

        val error = runCatching { repository.getWatchedActors() }.exceptionOrNull()

        // They are loaded again the next time
        assertTrue(error is IOException)
    }

    @Test
    fun `lists the movies of an actor`() = runBlocking {
        repository.connect(seerr.address)

        val filmography = repository.getFilmography(12)

        // The best known first
        assertEquals(listOf("Large", "Small"), filmography.library.map { it.title })
        assertEquals(listOf(UUID(0, 2), UUID(0, 1)), filmography.library.map { it.jellyfinId })
        assertEquals(listOf("Missing"), filmography.otherMovies.map { it.title })
        assertEquals(SeerrStatus.REQUESTED, filmography.otherMovies.single().status)
        assertEquals(listOf("Show"), filmography.shows.map { it.title })
        assertFalse(filmography.isEmpty)
    }

    private fun watchState(id: Long, played: Boolean, position: Long = 0) =
        ServerItems.movie(UUID(0, id))
            .copy(
                userData =
                    UserItemDataDto(
                        playbackPositionTicks = position,
                        playCount = 0,
                        isFavorite = false,
                        played = played,
                        key = "",
                        itemId = UUID(0, id),
                    ),
            )

    @Test
    fun `plays what is left of an actor`() = runBlocking {
        val ids = (1L..5L).map { UUID(0, it) }
        // In another order, and without the last one, which was deleted
        environment.server.overrides["/Items"] = {
            environment.server.items(
                watchState(4, played = false),
                watchState(3, played = false, position = 50),
                watchState(2, played = false),
                watchState(1, played = true),
            )
        }

        // The one that was started is first
        assertEquals(listOf(3L, 2L, 4L).map { UUID(0, it) }, repository.getPlaylist(ids))
    }

    @Test
    fun `plays everything of an actor if nothing is left or known`() = runBlocking {
        val ids = (1L..2L).map { UUID(0, it) }
        environment.server.overrides["/Items"] = {
            environment.server.items(watchState(2, played = true), watchState(1, played = true))
        }
        assertEquals(ids, repository.getPlaylist(ids))

        environment.server.failWith("/Items", 500)
        assertEquals(ids, repository.getPlaylist(ids))
    }

    // Request

    @Test
    fun `requests movies and seasons`() = runBlocking {
        seerr.hasCsrfProtection = true
        repository.connect(seerr.address)

        val changes = repository.changes

        repository.request(SeerrMediaType.MOVIE, 10, emptyList())
        repository.request(SeerrMediaType.SHOW, 20, listOf(3, 4))

        assertEquals(changes + 2, repository.changes)

        assertEquals(
            listOf(
                """{"mediaType":"movie","mediaId":10}""",
                """{"mediaType":"tv","mediaId":20,"seasons":[3,4]}""",
            ),
            seerr.requestsTo("request", "POST").map { it.body!!.utf8() },
        )
    }

    @Test
    fun `reports when nothing was requested`() = runBlocking {
        repository.connect(seerr.address)
        seerr.overrides["/request"] = {
            seerr.json("""{"message":"No seasons available to request"}""", 202)
        }

        val error = runCatching { repository.request(SeerrMediaType.SHOW, 20, listOf(1)) }

        assertEquals("No seasons available to request", error.exceptionOrNull()?.message)
    }

    @Test
    fun `cancels requests`() = runBlocking {
        repository.connect(seerr.address)

        val changes = repository.changes

        repository.cancelRequests(listOf(3, 9))

        assertEquals(changes + 1, repository.changes)
        assertEquals(1, seerr.requestsTo("request/3", "DELETE").size)
        assertEquals(1, seerr.requestsTo("request/9", "DELETE").size)
    }

    private companion object {
        const val AUTHORIZE = "/quickconnect/authorize"
        const val INITIATE = "auth/jellyfin/quickconnect/initiate"
    }
}
