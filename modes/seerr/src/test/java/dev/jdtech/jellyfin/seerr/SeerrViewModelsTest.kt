package dev.jdtech.jellyfin.seerr

import dev.jdtech.jellyfin.models.ExceptionUiText
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.seerr.domain.SeerrAccountType
import dev.jdtech.jellyfin.seerr.domain.SeerrConnection
import dev.jdtech.jellyfin.seerr.domain.SeerrDetails
import dev.jdtech.jellyfin.seerr.domain.SeerrFilter
import dev.jdtech.jellyfin.seerr.domain.SeerrGenre
import dev.jdtech.jellyfin.seerr.domain.SeerrLength
import dev.jdtech.jellyfin.seerr.domain.SeerrList
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia
import dev.jdtech.jellyfin.seerr.domain.SeerrMediaType
import dev.jdtech.jellyfin.seerr.domain.SeerrRecommendation
import dev.jdtech.jellyfin.seerr.domain.SeerrRepository
import dev.jdtech.jellyfin.seerr.domain.SeerrSearchPage
import dev.jdtech.jellyfin.seerr.domain.SeerrSeason
import dev.jdtech.jellyfin.seerr.domain.SeerrStatus
import dev.jdtech.jellyfin.seerr.presentation.browse.SeerrBrowseViewModel
import dev.jdtech.jellyfin.seerr.presentation.connect.SeerrConnectAction
import dev.jdtech.jellyfin.seerr.presentation.connect.SeerrConnectViewModel
import dev.jdtech.jellyfin.seerr.presentation.details.SeerrDetailsAction
import dev.jdtech.jellyfin.seerr.presentation.details.SeerrDetailsViewModel
import dev.jdtech.jellyfin.seerr.presentation.discover.DiscoverViewModel
import dev.jdtech.jellyfin.seerr.presentation.search.SeerrSearchViewModel
import dev.jdtech.jellyfin.testing.MainDispatcherRule
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SeerrViewModelsTest {
    @get:Rule val mainDispatcher = MainDispatcherRule()

    private val repository = FakeRepository()

    // Connect

    @Test
    fun `connects and disconnects`() {
        val viewModel = SeerrConnectViewModel(repository)
        viewModel.load()
        assertNull(viewModel.state.value.connectedAddress)

        viewModel.onAction(SeerrConnectAction.OnConnectClick("seerr"))
        assertEquals("seerr", viewModel.state.value.connectedAddress)
        assertFalse(viewModel.state.value.isLoading)

        viewModel.onAction(SeerrConnectAction.OnDisconnectClick)
        assertNull(viewModel.state.value.connectedAddress)
    }

    @Test
    fun `asks for the password when needed`() {
        val login = SeerrConnection.NeedsPassword("http://seerr/", SeerrAccountType.entries)
        repository.connection = login
        val viewModel = SeerrConnectViewModel(repository)

        viewModel.onAction(SeerrConnectAction.OnConnectClick("seerr"))
        assertEquals(login, viewModel.state.value.login)

        repository.error = ExceptionUiText(UiText.StringResource(R.string.seerr_error_wrong_login))
        val action = SeerrConnectAction.OnLoginClick("Alex", "secret", SeerrAccountType.JELLYFIN)
        viewModel.onAction(action)
        assertError(R.string.seerr_error_wrong_login, viewModel.state.value.error)
        assertEquals(login, viewModel.state.value.login)

        repository.error = null
        viewModel.onAction(action)
        assertNull(viewModel.state.value.login)
        assertNull(viewModel.state.value.error)
        assertEquals("http://seerr/", viewModel.state.value.connectedAddress)
    }

    // Discover

    @Test
    fun `shows the lists that aren't empty`() {
        repository.lists[SeerrList.TRENDING] = { listOf(media(1)) }
        repository.lists[SeerrList.POPULAR_MOVIES] = { throw IOException() }
        val viewModel = DiscoverViewModel(repository)

        viewModel.load()

        val section = viewModel.state.value.sections.single()
        assertEquals(R.string.seerr_section_trending, section.title)
        assertNull(viewModel.state.value.error)
    }

    @Test
    fun `shows an error if nothing can be loaded`() {
        repository.error = IOException()
        val viewModel = DiscoverViewModel(repository)

        viewModel.load()
        assertError(R.string.seerr_error_unreachable, viewModel.state.value.error)
        assertFalse(viewModel.state.value.isLoading)

        repository.error = null
        repository.lists[SeerrList.TRENDING] = { listOf(media(1)) }
        viewModel.load()
        assertNull(viewModel.state.value.error)
        assertEquals(1, viewModel.state.value.sections.size)
    }

    @Test
    fun `features a title with artwork that can be requested`() {
        val available = media(2, SeerrStatus.AVAILABLE).copy(backdropUrl = "2")
        val requestable = media(3).copy(backdropUrl = "3")
        fun feature(vararg items: SeerrMedia): SeerrMedia? {
            repository.lists[SeerrList.TRENDING] = { items.toList() }
            return DiscoverViewModel(repository).apply { load() }.state.value.featured?.media
        }

        assertEquals(requestable, feature(media(1), available, requestable))
        assertEquals(available, feature(media(1), available))
        assertNull(feature(media(1)))
    }

    @Test
    fun `doesn't feature an own request`() {
        repository.ownRequests = listOf(media(1).copy(backdropUrl = "1"))
        val viewModel = DiscoverViewModel(repository)

        viewModel.load()
        assertEquals(
            R.string.seerr_section_requests,
            viewModel.state.value.sections.single().title,
        )
        assertNull(viewModel.state.value.featured)

        val popular = media(2).copy(backdropUrl = "2")
        repository.lists[SeerrList.POPULAR_MOVIES] = { listOf(popular) }
        viewModel.load()
        assertEquals(popular, viewModel.state.value.featured?.media)
    }

    @Test
    fun `shows recommendations first`() {
        val recommended = media(5).copy(backdropUrl = "5")
        repository.lists[SeerrList.TRENDING] = { listOf(media(1).copy(backdropUrl = "1")) }
        repository.ownRequests = listOf(media(2))
        repository.recommendations = { requests ->
            assertEquals(listOf(media(2)), requests)
            listOf(
                SeerrRecommendation("Arrival", isWatched = true, listOf(recommended)),
                SeerrRecommendation("Dune", isWatched = false, listOf(media(6))),
            )
        }
        val viewModel = DiscoverViewModel(repository)

        viewModel.load()

        val state = viewModel.state.value
        assertEquals(
            listOf(
                R.string.seerr_section_watched to "Arrival",
                R.string.seerr_section_requested to "Dune",
                R.string.seerr_section_trending to null,
                R.string.seerr_section_requests to null,
            ),
            state.sections.map { it.title to it.titleArgument },
        )
        assertEquals(recommended, state.featured?.media)
        assertEquals("Arrival", state.featured?.section?.titleArgument)
    }

    @Test
    fun `loads the genres until they are there`() {
        repository.lists[SeerrList.TRENDING] = { listOf(media(1)) }
        val viewModel = DiscoverViewModel(repository)

        repository.genres = { throw IOException() }
        viewModel.load()
        assertTrue(viewModel.state.value.genres.isEmpty())
        assertNull(viewModel.state.value.error)

        var count = 0
        repository.genres = { listOf(SeerrGenre(++count, "Drama", null)) }
        viewModel.load()
        viewModel.load()
        assertEquals(SeerrMediaType.entries.toSet(), viewModel.state.value.genres.keys)
        assertEquals(2, count)
    }

    // Browse

    @Test
    fun `browses with filters and loads more`() {
        val filter = SeerrFilter(genreIds = setOf(18), minRating = 7)
        repository.pages = mapOf(1 to listOf(media(1), media(2)), 2 to listOf(media(2), media(3)))
        val viewModel = SeerrBrowseViewModel(repository)
        viewModel.loadMore()
        assertTrue(repository.filters.isEmpty())

        viewModel.browse(filter)
        assertEquals(listOf(1, 2), viewModel.state.value.items.map { it.id })
        assertTrue(viewModel.state.value.hasMore)

        viewModel.loadMore()
        viewModel.loadMore()
        assertEquals(listOf(1, 2, 3), viewModel.state.value.items.map { it.id })
        assertEquals(listOf(filter to 1, filter to 2), repository.filters)

        viewModel.browse(null)
        assertNull(viewModel.state.value.filter)
        assertTrue(viewModel.state.value.items.isEmpty())
    }

    @Test
    fun `can browse again after an error`() {
        repository.error = IOException()
        val viewModel = SeerrBrowseViewModel(repository)

        viewModel.browse(SeerrFilter())
        assertError(R.string.seerr_error_unreachable, viewModel.state.value.error)
        assertFalse(viewModel.state.value.isLoading)

        repository.error = null
        repository.pages = mapOf(1 to listOf(media(1)))
        viewModel.browse(viewModel.state.value.filter)
        assertNull(viewModel.state.value.error)
        assertEquals(1, viewModel.state.value.items.size)
    }

    @Test
    fun `can try again when more can't be loaded`() = runTest {
        repository.pages = mapOf(1 to listOf(media(1)), 2 to listOf(media(2)))
        val browse = SeerrBrowseViewModel(repository)
        val search = SeerrSearchViewModel(repository)
        browse.browse(SeerrFilter())
        search.search("si")
        advanceUntilIdle()

        repository.error = IOException()
        browse.loadMore()
        search.loadMore()
        advanceUntilIdle()
        assertError(R.string.seerr_error_unreachable, browse.state.value.error)
        assertError(R.string.seerr_error_unreachable, search.state.value.error)
        assertTrue(browse.state.value.hasMore && search.state.value.hasMore)

        repository.error = null
        browse.loadMore()
        search.loadMore()
        advanceUntilIdle()
        assertNull(browse.state.value.error)
        assertNull(search.state.value.error)
        assertEquals(listOf(1, 2), browse.state.value.items.map { it.id })
        assertEquals(listOf(1, 2), search.state.value.items.map { it.id })
    }

    @Test
    fun `keeps the filters that the other type has as well`() {
        val filter =
            SeerrFilter(
                genreIds = setOf(18, 28),
                minRating = 7,
                length = SeerrLength.SHORT,
            )
        assertEquals(4, filter.count)

        val changed = filter.withType(SeerrMediaType.SHOW, listOf(SeerrGenre(18, "Drama", null)))

        assertEquals(
            SeerrFilter(type = SeerrMediaType.SHOW, genreIds = setOf(18), minRating = 7),
            changed,
        )
        assertEquals(2, changed.count)
    }

    // Search

    @Test
    fun `searches when the user stops typing`() = runTest {
        val viewModel = SeerrSearchViewModel(repository)

        viewModel.search("s")
        viewModel.search("si")
        assertTrue(viewModel.state.value.isLoading)
        advanceUntilIdle()
        assertEquals(listOf("si" to 1), repository.searches)

        // The screen is shown again
        viewModel.search("si")
        advanceUntilIdle()
        assertEquals(1, repository.searches.size)

        viewModel.search(" ")
        advanceUntilIdle()
        assertTrue(viewModel.state.value.items.isEmpty())
        assertEquals(1, repository.searches.size)
    }

    @Test
    fun `loads more results without duplicates`() = runTest {
        repository.pages = mapOf(1 to listOf(media(1), media(2)), 2 to listOf(media(2), media(3)))
        val viewModel = SeerrSearchViewModel(repository)
        viewModel.search("si")
        advanceUntilIdle()

        viewModel.loadMore()
        advanceUntilIdle()
        viewModel.loadMore()
        advanceUntilIdle()

        assertEquals(listOf(1, 2, 3), viewModel.state.value.items.map { it.id })
        assertFalse(viewModel.state.value.hasMore)
        assertEquals(listOf("si" to 1, "si" to 2), repository.searches)
    }

    @Test
    fun `can search again after an error`() = runTest {
        repository.error = IOException()
        val viewModel = SeerrSearchViewModel(repository)
        viewModel.search("si")
        advanceUntilIdle()
        assertTrue(viewModel.state.value.error != null && !viewModel.state.value.isLoading)

        repository.error = null
        repository.pages = mapOf(1 to listOf(media(1)))
        viewModel.search("si")
        advanceUntilIdle()
        assertNull(viewModel.state.value.error)
        assertEquals(1, viewModel.state.value.items.size)
    }

    // Details

    @Test
    fun `shows similar titles`() {
        repository.similar = { listOf(media(5)) }
        val viewModel = SeerrDetailsViewModel(repository)
        viewModel.load(MOVIE, 1)
        assertEquals(listOf(media(5)), viewModel.state.value.similar)

        // The details don't depend on them
        repository.similar = { throw IOException() }
        val other = SeerrDetailsViewModel(repository)
        other.load(MOVIE, 1)
        assertNull(other.state.value.error)
        assertEquals(1, other.state.value.details?.media?.id)
    }

    @Test
    fun `requests and cancels`() {
        val viewModel = SeerrDetailsViewModel(repository)
        viewModel.load(SeerrMediaType.SHOW, 20)
        assertTrue(viewModel.state.value.details!!.canBeRequested)

        viewModel.onAction(SeerrDetailsAction.OnRequestClick(listOf(2)))
        assertEquals(listOf(Triple(SeerrMediaType.SHOW, 20, listOf(2))), repository.requests)
        assertEquals(SeerrStatus.REQUESTED, viewModel.state.value.details!!.media.status)

        viewModel.onAction(SeerrDetailsAction.OnCancelRequestClick)
        assertTrue(repository.requests.isEmpty())
        assertNull(viewModel.state.value.details!!.media.status)
        assertFalse(viewModel.state.value.isSending)
    }

    @Test
    fun `keeps the details when a request fails`() {
        val viewModel = SeerrDetailsViewModel(repository)
        viewModel.load(SeerrMediaType.MOVIE, 10)
        repository.requestError = IOException()

        viewModel.onAction(SeerrDetailsAction.OnRequestClick(emptyList()))

        assertError(R.string.seerr_error_unreachable, viewModel.state.value.error)
        assertTrue(viewModel.state.value.details!!.canBeRequested)
        assertFalse(viewModel.state.value.isSending)
    }

    private fun assertError(expected: Int, error: UiText?) =
        assertEquals(expected, (error as UiText.StringResource).resId)

    private fun media(id: Int, status: SeerrStatus? = null, type: SeerrMediaType = MOVIE) =
        SeerrMedia(id, type, "Title $id", null, "", null, null, null, status)

    private inner class FakeRepository : SeerrRepository {
        var error: Exception? = null
        var requestError: Exception? = null
        var connection: SeerrConnection = SeerrConnection.Connected
        var pages = emptyMap<Int, List<SeerrMedia>>()
        var ownRequests = emptyList<SeerrMedia>()
        var recommendations: (List<SeerrMedia>) -> List<SeerrRecommendation> = { emptyList() }
        var genres: () -> List<SeerrGenre> = { emptyList() }
        var similar: () -> List<SeerrMedia> = { emptyList() }
        val filters = mutableListOf<Pair<SeerrFilter, Int>>()
        val lists = mutableMapOf<SeerrList, () -> List<SeerrMedia>>()
        val searches = mutableListOf<Pair<String, Int>>()
        val requests = mutableListOf<Triple<SeerrMediaType, Int, List<Int>>>()

        private var savedAddress: String? = null
        override val isConnected = MutableStateFlow(false)

        private fun failIfNeeded() {
            error?.let { throw it }
        }

        override suspend fun getAddress() = savedAddress

        override suspend fun connect(address: String): SeerrConnection {
            failIfNeeded()
            if (connection == SeerrConnection.Connected) savedAddress = address
            return connection
        }

        override suspend fun logIn(
            address: String,
            username: String,
            password: String,
            accountType: SeerrAccountType,
        ) {
            failIfNeeded()
            savedAddress = address
        }

        override suspend fun disconnect() {
            savedAddress = null
        }

        override suspend fun getList(list: SeerrList): List<SeerrMedia> {
            failIfNeeded()
            return lists[list]?.invoke().orEmpty()
        }

        override suspend fun search(query: String, page: Int): SeerrSearchPage {
            failIfNeeded()
            searches += query to page
            return SeerrSearchPage(pages[page].orEmpty(), hasMore = page + 1 in pages)
        }

        override suspend fun getFiltered(filter: SeerrFilter, page: Int): SeerrSearchPage {
            failIfNeeded()
            filters += filter to page
            return SeerrSearchPage(pages[page].orEmpty(), hasMore = page + 1 in pages)
        }

        override suspend fun getGenres(type: SeerrMediaType): List<SeerrGenre> {
            failIfNeeded()
            return genres()
        }

        override suspend fun getRecommendations(
            requests: suspend () -> List<SeerrMedia>,
        ): List<SeerrRecommendation> {
            failIfNeeded()
            return recommendations(requests())
        }

        override suspend fun getSimilar(type: SeerrMediaType, id: Int) = similar()

        override suspend fun getOwnRequests(): List<SeerrMedia> {
            failIfNeeded()
            return ownRequests
        }

        override suspend fun getDetails(type: SeerrMediaType, id: Int): SeerrDetails {
            failIfNeeded()
            val isRequested = requests.any { it.first == type && it.second == id }
            return SeerrDetails(
                media = media(id, SeerrStatus.REQUESTED.takeIf { isRequested }, type),
                genres = emptyList(),
                runtimeMinutes = null,
                seasons = listOf(SeerrSeason(2, "Season 2", null)),
                isAllowedToRequest = true,
                canChooseSeasons = true,
                pendingRequestIds = if (isRequested) listOf(1) else emptyList(),
                jellyfinId = null,
            )
        }

        override suspend fun request(type: SeerrMediaType, id: Int, seasons: List<Int>) {
            requestError?.let { throw it }
            requests += Triple(type, id, seasons)
        }

        override suspend fun cancelRequests(requestIds: List<Int>) {
            if (1 in requestIds) requests.clear()
        }
    }

    private companion object {
        val MOVIE = SeerrMediaType.MOVIE
    }
}
