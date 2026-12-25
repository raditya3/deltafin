package dev.jdtech.jellyfin.seerr

import dev.jdtech.jellyfin.models.ExceptionUiText
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.seerr.domain.SeerrAccountType
import dev.jdtech.jellyfin.seerr.domain.SeerrConnection
import dev.jdtech.jellyfin.seerr.domain.SeerrDetails
import dev.jdtech.jellyfin.seerr.domain.SeerrList
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia
import dev.jdtech.jellyfin.seerr.domain.SeerrMediaType
import dev.jdtech.jellyfin.seerr.domain.SeerrRepository
import dev.jdtech.jellyfin.seerr.domain.SeerrSearchPage
import dev.jdtech.jellyfin.seerr.domain.SeerrSeason
import dev.jdtech.jellyfin.seerr.domain.SeerrStatus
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

        override suspend fun getOwnRequests(): List<SeerrMedia> {
            failIfNeeded()
            return emptyList()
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
