package dev.jdtech.jellyfin.film

import androidx.lifecycle.ViewModel
import androidx.paging.PagingData
import dev.jdtech.jellyfin.film.domain.VideoMetadataParser
import dev.jdtech.jellyfin.film.presentation.collection.CollectionViewModel
import dev.jdtech.jellyfin.film.presentation.downloads.DownloadsViewModel
import dev.jdtech.jellyfin.film.presentation.episode.EpisodeAction
import dev.jdtech.jellyfin.film.presentation.episode.EpisodeViewModel
import dev.jdtech.jellyfin.film.presentation.favorites.FavoritesViewModel
import dev.jdtech.jellyfin.film.presentation.home.HomeAction
import dev.jdtech.jellyfin.film.presentation.home.HomeState
import dev.jdtech.jellyfin.film.presentation.home.HomeViewModel
import dev.jdtech.jellyfin.film.presentation.library.LibraryAction
import dev.jdtech.jellyfin.film.presentation.library.LibraryViewModel
import dev.jdtech.jellyfin.film.presentation.media.MediaAction
import dev.jdtech.jellyfin.film.presentation.media.MediaViewModel
import dev.jdtech.jellyfin.film.presentation.movie.MovieAction
import dev.jdtech.jellyfin.film.presentation.movie.MovieViewModel
import dev.jdtech.jellyfin.film.presentation.person.PersonViewModel
import dev.jdtech.jellyfin.film.presentation.search.SearchAction
import dev.jdtech.jellyfin.film.presentation.search.SearchViewModel
import dev.jdtech.jellyfin.film.presentation.season.SeasonAction
import dev.jdtech.jellyfin.film.presentation.season.SeasonViewModel
import dev.jdtech.jellyfin.film.presentation.show.ShowAction
import dev.jdtech.jellyfin.film.presentation.show.ShowViewModel
import dev.jdtech.jellyfin.models.CollectionType
import dev.jdtech.jellyfin.models.FindroidCollection
import dev.jdtech.jellyfin.models.FindroidImages
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidPerson
import dev.jdtech.jellyfin.models.SortBy
import dev.jdtech.jellyfin.models.SortOrder
import dev.jdtech.jellyfin.models.toFindroidMovieDto
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.repository.JellyfinRepositoryOfflineImpl
import dev.jdtech.jellyfin.repository.LocalFallback
import dev.jdtech.jellyfin.repository.PlaybackStops
import dev.jdtech.jellyfin.testing.MainDispatcherRule
import dev.jdtech.jellyfin.testing.TestEnvironment
import dev.jdtech.jellyfin.testing.TestItems
import dev.jdtech.jellyfin.testing.TestServer
import dev.jdtech.jellyfin.testing.unused
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What the screens show for the data of the repository, and what their buttons do. */
@RunWith(RobolectricTestRunner::class)
class FilmViewModelsTest {
    @get:Rule(order = 0) val mainDispatcher = MainDispatcherRule()
    @get:Rule(order = 1) val environment = TestEnvironment()

    private val repository = FakeRepository()
    private lateinit var localFallback: LocalFallback

    private class FakeRepository : JellyfinRepository by unused() {
        var error: Exception? = null
        var suggestionsError: Exception? = null

        /** Requests that don't get an answer until these are completed. */
        var suggestionsAnswer = CompletableDeferred(Unit)
        var resumeAnswer = CompletableDeferred(Unit)
        var searchItems = mixedItems
        var position = 0L
        val calls = mutableListOf<String>()

        private fun <T> load(value: T): T = error?.let { throw it } ?: value

        override suspend fun getMovie(itemId: UUID) =
            load(TestItems.movie(itemId, playbackPositionTicks = position))

        override suspend fun getEpisode(itemId: UUID) = load(TestItems.episode(itemId))

        override suspend fun getShow(itemId: UUID) = load(TestItems.show(itemId))

        override suspend fun getSeason(itemId: UUID) = load(TestItems.season(itemId))

        override suspend fun getSeasons(seriesId: UUID, offline: Boolean) =
            load(listOf(TestItems.season()))

        override suspend fun getNextUp(seriesId: UUID?) =
            load(listOf(TestItems.episode(indexNumber = 2)))

        override suspend fun getEpisodes(
            seriesId: UUID,
            seasonId: UUID,
            fields: List<ItemFields>?,
            startItemId: UUID?,
            limit: Int?,
            offline: Boolean,
        ) = load(listOf(TestItems.episode()))

        override suspend fun getFavoriteItems() = load(mixedItems)

        override suspend fun getDownloads() = load(mixedItems)

        override suspend fun getItems(
            parentId: UUID?,
            includeTypes: List<BaseItemKind>?,
            recursive: Boolean,
            sortBy: SortBy,
            sortOrder: SortOrder,
            startIndex: Int?,
            limit: Int?,
        ) = load(mixedItems)

        override suspend fun getItemsPaging(
            parentId: UUID?,
            includeTypes: List<BaseItemKind>?,
            recursive: Boolean,
            sortBy: SortBy,
            sortOrder: SortOrder,
        ): Flow<PagingData<FindroidItem>> {
            calls += "$includeTypes $sortBy $sortOrder"
            return load(flowOf(PagingData.from(mixedItems)))
        }

        override suspend fun getLibraries() =
            load(
                listOf(
                    FindroidCollection(
                        UUID(0, 1),
                        "Movies",
                        type = CollectionType.Movies,
                        images = FindroidImages(),
                    ),
                ),
            )

        override suspend fun getPerson(personId: UUID) =
            load(FindroidPerson(personId, "Actor", "", FindroidImages()))

        override suspend fun getPersonItems(
            personIds: List<UUID>,
            includeTypes: List<BaseItemKind>?,
            recursive: Boolean,
        ) = load(mixedItems)

        override suspend fun getSearchItems(query: String): List<FindroidItem> {
            calls += "search $query"
            return load(searchItems)
        }

        override suspend fun getSuggestions(): List<FindroidItem> {
            suggestionsAnswer.await()
            suggestionsError?.let { throw it }
            return load(mixedItems)
        }

        override suspend fun getResumeItems(): List<FindroidItem> {
            resumeAnswer.await()
            return load(listOf(TestItems.movie()))
        }

        override suspend fun getUserViews() = load(emptyList<BaseItemDto>())

        override suspend fun markAsPlayed(itemId: UUID) = call("played $itemId")

        override suspend fun markAsUnplayed(itemId: UUID) = call("unplayed $itemId")

        override suspend fun markAsFavorite(itemId: UUID) = call("favorite $itemId")

        override suspend fun unmarkAsFavorite(itemId: UUID) = call("not favorite $itemId")

        private fun call(name: String) {
            calls += name
        }
    }

    @Before
    fun setUp() {
        val offlineRepository =
            JellyfinRepositoryOfflineImpl(
                environment.application,
                environment.createApi(),
                environment.database,
                environment.preferences,
            )
        localFallback = LocalFallback(repository, offlineRepository)
    }

    private fun <T> StateFlow<T>.waitFor(condition: (T) -> Boolean): T = runBlocking {
        withTimeout(5000) { first { condition(it) } }
    }

    private val playbackStops = PlaybackStops()

    private fun movieViewModel() =
        MovieViewModel(
            repository,
            localFallback,
            environment.preferences,
            VideoMetadataParser,
            playbackStops,
        )

    private fun homeViewModel() =
        HomeViewModel(
            repository,
            localFallback,
            environment.preferences,
            environment.database,
        )

    private fun episodeViewModel() =
        EpisodeViewModel(
            repository,
            localFallback,
            environment.preferences,
            VideoMetadataParser,
            playbackStops,
        )

    @Test
    fun `shows the new position after the player was closed`() {
        val movie = movieViewModel().apply { loadMovie(TestItems.MOVIE_ID) }
        movie.state.waitFor { it.movie != null }

        repository.position = 500
        playbackStops.report(TestItems.EPISODE_ID)
        assertEquals(0L, movie.state.value.movie!!.playbackPositionTicks)

        playbackStops.report(TestItems.MOVIE_ID)
        movie.state.waitFor { it.movie!!.playbackPositionTicks == 500L }
    }

    @Test
    fun `shows a movie, episode, season and show`() {
        val movie = movieViewModel().apply { loadMovie(TestItems.MOVIE_ID) }
        assertEquals("Test movie", movie.state.waitFor { it.movie != null }.movie!!.name)

        val episode = episodeViewModel().apply { loadEpisode(TestItems.EPISODE_ID) }
        assertNotNull(episode.state.waitFor { it.episode != null }.videoMetadata)

        val season = SeasonViewModel(repository, localFallback)
        season.loadSeason(TestItems.SEASON_ID)
        assertEquals(1, season.state.waitFor { it.season != null }.episodes.size)

        val show = ShowViewModel(repository, localFallback)
        show.loadShow(TestItems.SHOW_ID)
        val showState = show.state.waitFor { it.show != null }
        assertEquals(2, showState.nextUp!!.indexNumber)
        assertEquals(1, showState.seasons.size)
    }

    @Test
    fun `marks items as played and as favorite`() {
        val id = UUID(0, 1)
        movieViewModel().apply {
            loadMovie(id)
            onAction(MovieAction.MarkAsPlayed)
            onAction(MovieAction.UnmarkAsPlayed)
            onAction(MovieAction.MarkAsFavorite)
            onAction(MovieAction.UnmarkAsFavorite)
        }
        episodeViewModel().apply {
            loadEpisode(id)
            onAction(EpisodeAction.MarkAsPlayed)
            onAction(EpisodeAction.UnmarkAsPlayed)
            onAction(EpisodeAction.MarkAsFavorite)
            onAction(EpisodeAction.UnmarkAsFavorite)
        }
        SeasonViewModel(repository, localFallback).apply {
            loadSeason(id)
            onAction(SeasonAction.MarkAsPlayed)
            onAction(SeasonAction.UnmarkAsPlayed)
            onAction(SeasonAction.MarkAsFavorite)
            onAction(SeasonAction.UnmarkAsFavorite)
        }
        ShowViewModel(repository, localFallback).apply {
            loadShow(id)
            onAction(ShowAction.MarkAsPlayed)
            onAction(ShowAction.UnmarkAsPlayed)
            onAction(ShowAction.MarkAsFavorite)
            onAction(ShowAction.UnmarkAsFavorite)
        }

        val expected = listOf("played $id", "unplayed $id", "favorite $id", "not favorite $id")
        assertEquals(expected + expected + expected + expected, repository.calls)
    }

    @Test
    fun `groups favorites, downloads and collections by type`() {
        val id = UUID(0, 1)
        val favorites = FavoritesViewModel(repository).apply { loadItems() }
        val downloads = DownloadsViewModel(repository).apply { loadItems() }
        val collection = CollectionViewModel(repository).apply { loadItems(id) }

        for ((viewModel, sectionCount) in listOf(favorites to 3, collection to 3)) {
            assertEquals(sectionCount, viewModel.sectionCount())
        }
        // Only complete shows, their episodes are on the screen of the show
        assertEquals(2, downloads.sectionCount())
    }

    private fun ViewModel.sectionCount(): Int {
        val state =
            when (this) {
                is FavoritesViewModel -> state
                is DownloadsViewModel -> state
                is CollectionViewModel -> state
                else -> error("Unexpected view model")
            }
        return state.waitFor { !it.isLoading && it.sections.isNotEmpty() }.sections.size
    }

    @Test
    fun `shows that something can't be loaded, and tries it again`() {
        val error = IllegalStateException("no connection")
        repository.error = error

        val movie = movieViewModel().apply { loadMovie(TestItems.MOVIE_ID) }
        assertSame(error, movie.state.waitFor { it.error != null }.error)
        val downloads = DownloadsViewModel(repository).apply { loadItems() }
        assertSame(error, downloads.state.waitFor { it.error != null }.error)
        val media = MediaViewModel(repository).apply { loadData() }
        assertSame(error, media.state.waitFor { it.error != null }.error)
        // Nobody knows yet if there are libraries
        assertFalse(media.state.value.isLoaded)

        repository.error = null
        media.onAction(MediaAction.OnRetryClick)

        assertNull(media.state.value.error)
        assertEquals("Movies", media.state.value.libraries.single().name)
        assertTrue(media.state.value.isLoaded)
    }

    @Test
    fun `shows the sections of the home screen that the user has chosen`() {
        environment.logIn()
        environment.preferences.setValue(environment.preferences.homeNextUp, false)
        val viewModel = homeViewModel()

        viewModel.loadData()

        val state = viewModel.state.waitFor { !it.isLoading && it.server != null }
        assertEquals("Test server", state.server!!.name)
        assertEquals(1, state.resumeSection!!.homeSection.items.size)
        assertNotNull(state.suggestionsSection)
        assertNull(state.nextUpSection)
    }

    private fun storeStartedDownload() = runBlocking {
        val database = environment.database
        for ((id, name) in listOf(UUID(1, 1) to "Started", UUID(1, 2) to "Not started")) {
            val movie = TestItems.movie(id).copy(name = name)
            database.insertMovie(movie.toFindroidMovieDto(TestServer.ID))
            database.getUserDataOrCreateNew(id, TestEnvironment.USER_ID)
        }
        database.setPlaybackPositionTicks(UUID(1, 1), TestEnvironment.USER_ID, 500)
    }

    @Test
    fun `continues with the downloads when the server can't be reached`() {
        environment.logIn()
        storeStartedDownload()
        val error = ApiClientException("no connection")
        repository.error = error
        val viewModel = homeViewModel()

        viewModel.loadData()

        val state = viewModel.state.waitFor { !it.isLoading && it.server != null }
        assertEquals(
            listOf("Started"),
            state.resumeSection!!.homeSection.items.map { it.name },
        )
        // The other sections still need the server
        assertSame(error, state.error)

        repository.error = null
        viewModel.onAction(HomeAction.OnRetryClick)

        val newState = viewModel.state.waitFor { !it.isLoading && it.error == null }
        assertEquals(
            listOf("Test movie"),
            newState.resumeSection!!.homeSection.items.map { it.name },
        )
    }

    private fun HomeState.resumeNames() = resumeSection?.homeSection?.items?.map { it.name }

    @Test
    fun `slow suggestions don't delay the other sections`() {
        environment.logIn()
        repository.suggestionsAnswer = CompletableDeferred()
        val viewModel = homeViewModel()

        viewModel.loadData()

        val state =
            viewModel.state.waitFor {
                it.resumeNames() == listOf("Test movie") && it.nextUpSection != null
            }
        assertTrue(state.isLoading)
        assertNull(state.suggestionsSection)

        repository.suggestionsAnswer.complete(Unit)

        assertNotNull(viewModel.state.waitFor { !it.isLoading }.suggestionsSection)
    }

    @Test
    fun `failed suggestions don't hide the other sections`() {
        environment.logIn()
        val error = ApiClientException("no connection")
        repository.suggestionsError = error
        val viewModel = homeViewModel()

        viewModel.loadData()

        val state = viewModel.state.waitFor { !it.isLoading && it.error != null }
        assertSame(error, state.error)
        assertEquals(listOf("Test movie"), state.resumeNames())
        assertNotNull(state.nextUpSection)
    }

    @Test
    fun `shows the started downloads until the server has answered`() {
        environment.logIn()
        storeStartedDownload()
        repository.suggestionsAnswer = CompletableDeferred()
        repository.resumeAnswer = CompletableDeferred()
        val viewModel = homeViewModel()

        viewModel.loadData()

        val state = viewModel.state.waitFor { it.resumeSection != null }
        assertEquals(listOf("Started"), state.resumeNames())
        assertTrue(state.isLoading)

        repository.resumeAnswer.complete(Unit)

        viewModel.state.waitFor { it.resumeNames() == listOf("Test movie") }
        repository.suggestionsAnswer.complete(Unit)
        viewModel.state.waitFor { !it.isLoading }

        // Loading again keeps the list of the server, instead of going back to the downloads
        repository.resumeAnswer = CompletableDeferred()
        viewModel.loadData()
        runBlocking { delay(300) }
        assertEquals(listOf("Test movie"), viewModel.state.value.resumeNames())
        repository.resumeAnswer.complete(Unit)
    }

    @Test
    fun `does not continue with the downloads when the user is logged out`() {
        environment.logIn()
        storeStartedDownload()
        val error = InvalidStatusException(401)
        repository.error = error
        val viewModel = homeViewModel()

        viewModel.loadData()

        val state = viewModel.state.waitFor { !it.isLoading && it.error != null }
        assertSame(error, state.error)
        assertNull(state.resumeSection)
    }

    @Test
    fun `remembers how a library is sorted`() {
        val viewModel = LibraryViewModel(repository, environment.preferences)
        viewModel.setup(UUID(0, 1), CollectionType.TvShows)
        viewModel.loadItems()

        viewModel.onAction(
            LibraryAction.ChangeSorting(SortBy.DATE_PLAYED, SortOrder.DESCENDING),
        )

        assertEquals(
            listOf(
                "[${BaseItemKind.SERIES}] ${SortBy.NAME} ${SortOrder.ASCENDING}",
                "[${BaseItemKind.SERIES}] ${SortBy.SERIES_DATE_PLAYED} ${SortOrder.DESCENDING}",
            ),
            repository.calls,
        )
        val preferences = environment.preferences
        assertEquals(
            SortBy.DATE_PLAYED,
            SortBy.fromString(preferences.getValue(preferences.sortBy)),
        )
    }

    @Test
    fun `searches, except for nothing`() {
        val viewModel = SearchViewModel(repository)

        viewModel.onAction(SearchAction.Search("test"))
        assertEquals(mixedItems, viewModel.state.value.items)

        viewModel.onAction(SearchAction.Search(" "))
        assertTrue(viewModel.state.value.items.isEmpty())
        assertEquals(listOf("search test"), repository.calls)
    }

    @Test
    fun `tells when a search finds nothing`() {
        val viewModel = SearchViewModel(repository)
        assertFalse(viewModel.state.value.hasNoResults)

        repository.searchItems = emptyList()
        viewModel.onAction(SearchAction.Search("dune"))
        assertTrue(viewModel.state.value.hasNoResults)
        // Discover continues with this text
        assertEquals("dune", viewModel.state.value.query)

        repository.searchItems = mixedItems
        viewModel.onAction(SearchAction.Search("test"))
        assertFalse(viewModel.state.value.hasNoResults)

        viewModel.onAction(SearchAction.Search(""))
        assertFalse(viewModel.state.value.hasNoResults)
    }

    @Test
    fun `a failed search is not an empty one, and can be tried again`() {
        val viewModel = SearchViewModel(repository)
        viewModel.onAction(SearchAction.Search("test"))

        repository.error = IOException()
        viewModel.onAction(SearchAction.Search("dune"))
        assertNotNull(viewModel.state.value.error)
        assertFalse(viewModel.state.value.hasNoResults)
        assertFalse(viewModel.state.value.loading)
        // Not what was found for "test"
        assertTrue(viewModel.state.value.items.isEmpty())

        repository.error = null
        viewModel.onAction(SearchAction.OnRetryClick)
        assertNull(viewModel.state.value.error)
        assertEquals(mixedItems, viewModel.state.value.items)
        assertEquals("search dune", repository.calls.last())

        // An error doesn't stay when the text is removed
        repository.error = IOException()
        viewModel.onAction(SearchAction.Search("dune"))
        viewModel.onAction(SearchAction.Search(""))
        assertNull(viewModel.state.value.error)
    }

    @Test
    fun `shows a person with movies and shows`() {
        val viewModel = PersonViewModel(repository).apply { loadPerson(UUID(0, 1)) }

        val state = viewModel.state.value
        assertEquals("Actor", state.person!!.name)
        assertEquals(1, state.starredInMovies.size)
        assertEquals(1, state.starredInShows.size)
    }

    private companion object {
        val mixedItems = listOf(TestItems.movie(), TestItems.show(), TestItems.episode())
    }
}
