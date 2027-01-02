package dev.jdtech.jellyfin.seerr

import dev.jdtech.jellyfin.models.ExceptionUiText
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.seerr.domain.SeerrAccountType
import dev.jdtech.jellyfin.seerr.domain.SeerrConnection
import dev.jdtech.jellyfin.seerr.domain.SeerrDetails
import dev.jdtech.jellyfin.seerr.domain.SeerrFilmography
import dev.jdtech.jellyfin.seerr.domain.SeerrFilter
import dev.jdtech.jellyfin.seerr.domain.SeerrGenre
import dev.jdtech.jellyfin.seerr.domain.SeerrLength
import dev.jdtech.jellyfin.seerr.domain.SeerrList
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia
import dev.jdtech.jellyfin.seerr.domain.SeerrMediaType
import dev.jdtech.jellyfin.seerr.domain.SeerrPerson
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
import dev.jdtech.jellyfin.seerr.presentation.person.SeerrPersonViewModel
import dev.jdtech.jellyfin.seerr.presentation.search.SeerrSearchViewModel
import dev.jdtech.jellyfin.testing.MainDispatcherRule
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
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
    fun `features titles with artwork that can be requested`() {
        val available = withArtwork(2, SeerrStatus.AVAILABLE)
        val requestable = withArtwork(3)
        fun feature(vararg items: SeerrMedia): List<SeerrMedia> {
            repository.lists[SeerrList.TRENDING] = { items.toList() }
            return DiscoverViewModel(repository).apply { load() }.featured()
        }

        assertEquals(listOf(requestable), feature(media(1), available, requestable))
        assertEquals(listOf(available), feature(media(1), available))
        assertEquals(emptyList<SeerrMedia>(), feature(media(1)))
    }

    @Test
    fun `features other titles every time`() {
        repository.lists[SeerrList.TRENDING] = { (1..10).map { withArtwork(it) } }
        val viewModel = DiscoverViewModel(repository)
        viewModel.load()
        val first = viewModel.featured()
        val choice = viewModel.state.value.featuredChoice
        assertEquals(5, first.toSet().size)

        viewModel.changeFeatured()
        val second = viewModel.featured()
        assertEquals(5, second.toSet().size)
        assertTrue(second.none { it in first })
        assertTrue(viewModel.state.value.featuredChoice != choice)

        viewModel.refresh()
        assertTrue(viewModel.featured().none { it in second })
    }

    @Test
    fun `starts with another title when there are only a few`() {
        repository.lists[SeerrList.TRENDING] = { listOf(withArtwork(1), withArtwork(2)) }
        val viewModel = DiscoverViewModel(repository)
        viewModel.load()

        repeat(10) {
            val previous = viewModel.featured().first()
            viewModel.changeFeatured()
            assertEquals(2, viewModel.featured().size)
            assertTrue(viewModel.featured().first() != previous)
        }
    }

    @Test
    fun `keeps the featured titles when the user returns`() {
        repository.lists[SeerrList.TRENDING] = { (1..10).map { withArtwork(it) } }
        val viewModel = DiscoverViewModel(repository)
        viewModel.load()
        val before = viewModel.featured()
        val choice = viewModel.state.value.featuredChoice

        // One was requested, and another one isn't in the lists anymore
        val requested = before[0].copy(status = SeerrStatus.REQUESTED)
        repository.changes++
        repository.ownRequests = listOf(requested)
        repository.lists[SeerrList.TRENDING] = {
            (1..10).map { withArtwork(it) }.filter { it != before[0] && it != before[1] }
        }
        viewModel.load()

        assertEquals(listOf(requested) + before.drop(1), viewModel.featured())
        assertEquals(choice, viewModel.state.value.featuredChoice)
    }

    @Test
    fun `keeps the featured titles when they can't be loaded again`() {
        repository.recommendations = {
            val items = (1..5).map { withArtwork(it) }
            listOf(SeerrRecommendation("Arrival", isWatched = true, items))
        }
        repository.lists[SeerrList.TRENDING] = { (6..9).map { withArtwork(it) } }
        val viewModel = DiscoverViewModel(repository)
        viewModel.load()
        val before = viewModel.state.value

        repository.changes++
        repository.recommendations = { throw IOException() }
        viewModel.load()
        assertEquals(before, viewModel.state.value)

        // There are also none when Jellyfin can't tell what was watched
        repository.changes++
        repository.recommendations = { emptyList() }
        viewModel.load()
        assertEquals(before, viewModel.state.value)
    }

    @Test
    fun `shows every list as soon as it is there`() = runTest {
        repository.lists[SeerrList.TRENDING] = { listOf(withArtwork(1)) }
        repository.recommendations = {
            listOf(SeerrRecommendation("Arrival", isWatched = true, listOf(withArtwork(2))))
        }
        repository.recommendationsGate = CompletableDeferred()
        val viewModel = DiscoverViewModel(repository)

        viewModel.load()
        assertEquals(
            R.string.seerr_section_trending,
            viewModel.state.value.sections.single().title,
        )
        // There is space for the large title, which waits for the recommendations
        assertTrue(viewModel.state.value.isLoading && viewModel.state.value.hasFeatured)
        assertTrue(viewModel.featured().isEmpty())

        repository.recommendationsGate?.complete(Unit)
        advanceUntilIdle()
        assertEquals(
            listOf(R.string.seerr_section_watched, R.string.seerr_section_trending),
            viewModel.state.value.sections.map { it.title },
        )
        assertEquals(listOf(2, 1), viewModel.featured().map { it.id })
        assertFalse(viewModel.state.value.isLoading)
    }

    @Test
    fun `features other titles when the recommendations take long`() = runTest {
        repository.lists[SeerrList.TRENDING] = { listOf(withArtwork(1)) }
        repository.recommendations = {
            listOf(SeerrRecommendation("Arrival", isWatched = true, listOf(withArtwork(2))))
        }
        repository.recommendationsGate = CompletableDeferred()
        val viewModel = DiscoverViewModel(repository)

        viewModel.load()
        advanceTimeBy(DiscoverViewModel.MAX_WAIT_MILLIS + 1)
        assertEquals(listOf(1), viewModel.featured().map { it.id })

        // The one that the user sees stays, the others come after it
        repository.recommendationsGate?.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(1, 2), viewModel.featured().map { it.id })
    }

    @Test
    fun `only loads again when something may be different`() {
        repository.lists[SeerrList.TRENDING] = { listOf(media(1)) }
        repository.genres = { listOf(SeerrGenre(1, "Drama", null)) }
        repository.recommendations = {
            listOf(SeerrRecommendation("Arrival", isWatched = true, listOf(media(2))))
        }
        var time = 1_000_000L
        val viewModel = DiscoverViewModel(repository).apply { now = { time } }
        fun callsOf(action: () -> Unit): Int {
            val before = repository.calls
            action()
            return repository.calls - before
        }

        val all = callsOf { viewModel.load() }
        assertTrue(all > SeerrList.entries.size)
        assertEquals(0, callsOf { viewModel.load() })

        val withoutGenres = all - SeerrMediaType.entries.size
        repository.changes++
        assertEquals(withoutGenres, callsOf { viewModel.load() })
        assertEquals(withoutGenres, callsOf { viewModel.refresh() })
        time += DiscoverViewModel.MAX_AGE_MILLIS
        assertEquals(0, callsOf { viewModel.load() })
        time++
        assertEquals(withoutGenres, callsOf { viewModel.load() })
    }

    @Test
    fun `only loads what is missing after an error`() {
        repository.genres = { listOf(SeerrGenre(1, "Drama", null)) }
        repository.recommendations = {
            listOf(SeerrRecommendation("Arrival", isWatched = true, listOf(media(2))))
        }
        repository.lists[SeerrList.POPULAR_MOVIES] = { throw IOException() }
        val viewModel = DiscoverViewModel(repository)
        viewModel.load()
        val calls = repository.calls

        repository.lists[SeerrList.POPULAR_MOVIES] = { listOf(media(1)) }
        viewModel.load()

        assertEquals(calls + 1, repository.calls)
        assertEquals(
            R.string.seerr_section_popular_movies,
            viewModel.state.value.sections.last().title,
        )
    }

    @Test
    fun `goes on loading while the user looks at a title`() = runTest {
        repository.recommendations = {
            listOf(SeerrRecommendation("Arrival", isWatched = true, listOf(media(2))))
        }
        repository.recommendationsGate = CompletableDeferred()
        val viewModel = DiscoverViewModel(repository)
        viewModel.load()
        val calls = repository.calls

        viewModel.load()
        assertEquals(calls, repository.calls)

        repository.recommendationsGate?.complete(Unit)
        advanceUntilIdle()
        assertEquals("Arrival", viewModel.state.value.sections.single().titleArgument)
    }

    @Test
    fun `shows nothing of another user`() {
        repository.recommendations = {
            listOf(SeerrRecommendation("Arrival", isWatched = true, listOf(withArtwork(1))))
        }
        val viewModel = DiscoverViewModel(repository)
        viewModel.load()
        assertEquals(1, viewModel.featured().size)

        repository.userId = UUID.randomUUID()
        repository.error = IOException()
        viewModel.load()

        assertTrue(viewModel.state.value.sections.isEmpty())
        assertTrue(viewModel.featured().isEmpty())
    }

    @Test
    fun `features recommendations before other titles`() {
        val recommended = (1..3).map { withArtwork(it) }
        repository.recommendations = {
            listOf(SeerrRecommendation("Arrival", isWatched = true, recommended))
        }
        // The first one is in both
        repository.lists[SeerrList.TRENDING] = { (3..9).map { withArtwork(it) } }
        val viewModel = DiscoverViewModel(repository)

        viewModel.load()

        val featured = viewModel.state.value.featured
        assertEquals(recommended.toSet(), featured.take(3).map { it.media }.toSet())
        assertTrue(featured.take(3).all { it.section.titleArgument == "Arrival" })
        assertEquals(5, featured.map { it.media }.toSet().size)
        assertTrue(featured.drop(3).all { it.section.title == R.string.seerr_section_trending })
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
        assertTrue(viewModel.featured().isEmpty())

        val popular = withArtwork(2)
        repository.lists[SeerrList.POPULAR_MOVIES] = { listOf(popular) }
        viewModel.refresh()
        assertEquals(listOf(popular), viewModel.featured())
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
        assertEquals(recommended, state.featured.first().media)
        assertEquals("Arrival", state.featured.first().section.titleArgument)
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

    @Test
    fun `shows the watched actors, and tries again when they are missing`() {
        repository.lists[SeerrList.TRENDING] = { listOf(media(1)) }
        repository.actors = { throw IOException() }
        val viewModel = DiscoverViewModel(repository)
        viewModel.load()
        assertNull(viewModel.state.value.actors)
        assertFalse(viewModel.state.value.isLoadingActors)
        // The page doesn't depend on them
        assertNull(viewModel.state.value.error)
        assertEquals(1, viewModel.state.value.sections.size)

        repository.actors = { listOf(ACTOR) }
        viewModel.load()
        assertEquals(listOf(ACTOR), viewModel.state.value.actors)

        // They belong to the user who has watched them
        repository.userId = UUID.randomUUID()
        repository.actors = { throw IOException() }
        viewModel.load()
        assertNull(viewModel.state.value.actors)
    }

    @Test
    fun `keeps space for the actors only until they are known`() = runTest {
        repository.lists[SeerrList.TRENDING] = { listOf(media(1)) }
        repository.actorsGate = CompletableDeferred()
        val viewModel = DiscoverViewModel(repository)
        viewModel.load()
        assertEquals(1, viewModel.state.value.sections.size)
        assertTrue(viewModel.state.value.isLoadingActors)

        repository.actorsGate?.complete(Unit)
        advanceUntilIdle()
        assertFalse(viewModel.state.value.isLoadingActors)

        // The user watches nobody, so an empty row must not appear every time
        repository.actorsGate = CompletableDeferred()
        viewModel.refresh()
        assertFalse(viewModel.state.value.isLoadingActors)
        repository.actorsGate?.complete(Unit)
    }

    // Actors

    private val library =
        listOf(1, 2).map {
            media(it, SeerrStatus.AVAILABLE).copy(jellyfinId = UUID(0, it.toLong()))
        }

    @Test
    fun `loads the movies of an actor again after a request`() {
        repository.filmography = { throw IOException() }
        val viewModel = SeerrPersonViewModel(repository)
        viewModel.load(12)
        assertError(R.string.seerr_error_unreachable, viewModel.state.value.error)

        repository.filmography = { SeerrFilmography(library) }
        viewModel.load(12)
        assertNull(viewModel.state.value.error)
        assertEquals(library, viewModel.state.value.filmography?.library)

        val calls = repository.calls
        viewModel.load(12)
        assertEquals(calls, repository.calls)
        repository.changes++
        viewModel.load(12)
        assertEquals(calls + 1, repository.calls)
    }

    @Test
    fun `plays the movies of an actor that are left`() = runTest {
        repository.filmography = { SeerrFilmography(library, otherMovies = listOf(media(3))) }
        val viewModel = SeerrPersonViewModel(repository)
        viewModel.play()
        assertFalse("There is nothing yet", viewModel.state.value.isPreparing)
        viewModel.load(12)

        repository.playlistGate = CompletableDeferred()
        viewModel.play()
        assertTrue(viewModel.state.value.isPreparing)
        // A second tap doesn't matter
        viewModel.play()
        repository.playlistGate?.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(library.map { it.jellyfinId }), repository.playlists)
        assertEquals(listOf(UUID(0, 2)), viewModel.state.value.playlist)
        assertFalse(viewModel.state.value.isPreparing)

        viewModel.onPlaylistStarted()
        assertNull(viewModel.state.value.playlist)
    }

    @Test
    fun `doesn't play an actor after the user has left`() = runTest {
        repository.filmography = { SeerrFilmography(library) }
        val viewModel = SeerrPersonViewModel(repository)
        viewModel.load(12)
        repository.playlistGate = CompletableDeferred()
        viewModel.play()

        viewModel.load(12)
        repository.playlistGate?.complete(Unit)
        advanceUntilIdle()

        assertNull(viewModel.state.value.playlist)
        assertFalse(viewModel.state.value.isPreparing)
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

    @Test
    fun `finds people with the first results`() = runTest {
        repository.pages = mapOf(1 to listOf(media(1)), 2 to listOf(media(2)))
        repository.people = listOf(ACTOR)
        val viewModel = SeerrSearchViewModel(repository)
        viewModel.search("halina")
        advanceUntilIdle()
        assertEquals(listOf(ACTOR), viewModel.state.value.people)

        // Nothing above the titles changes while the user scrolls
        repository.people = listOf(ACTOR.copy(id = 13))
        viewModel.loadMore()
        advanceUntilIdle()
        assertEquals(listOf(ACTOR), viewModel.state.value.people)

        repository.error = IOException()
        viewModel.search("other")
        advanceUntilIdle()
        assertTrue(viewModel.state.value.people.isEmpty())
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

    private fun withArtwork(id: Int, status: SeerrStatus? = null) =
        media(id, status).copy(backdropUrl = "$id")

    private fun DiscoverViewModel.featured() = state.value.featured.map { it.media }

    private inner class FakeRepository : SeerrRepository {
        override var userId: UUID? = UUID.randomUUID()
        override var changes = 0
        /** How often anything was asked for. */
        var calls = 0
        var recommendationsGate: CompletableDeferred<Unit>? = null
        var error: Exception? = null
        var requestError: Exception? = null
        var connection: SeerrConnection = SeerrConnection.Connected
        var pages = emptyMap<Int, List<SeerrMedia>>()
        var ownRequests = emptyList<SeerrMedia>()
        var recommendations: (List<SeerrMedia>) -> List<SeerrRecommendation> = { emptyList() }
        var genres: () -> List<SeerrGenre> = { emptyList() }
        var actorsGate: CompletableDeferred<Unit>? = null
        var actors: () -> List<SeerrPerson> = { emptyList() }
        var people = emptyList<SeerrPerson>()
        var filmography: () -> SeerrFilmography = { SeerrFilmography() }
        var playlistGate: CompletableDeferred<Unit>? = null
        val playlists = mutableListOf<List<UUID>>()
        var similar: () -> List<SeerrMedia> = { emptyList() }
        val filters = mutableListOf<Pair<SeerrFilter, Int>>()
        val lists = mutableMapOf<SeerrList, () -> List<SeerrMedia>>()
        val searches = mutableListOf<Pair<String, Int>>()
        val requests = mutableListOf<Triple<SeerrMediaType, Int, List<Int>>>()

        private var savedAddress: String? = null
        override val isConnected = MutableStateFlow(false)

        private fun failIfNeeded() {
            calls++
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
            return SeerrSearchPage(pages[page].orEmpty(), hasMore = page + 1 in pages, people)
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
            recommendationsGate?.await()
            return recommendations(requests())
        }

        override suspend fun getWatchedActors(): List<SeerrPerson> {
            failIfNeeded()
            actorsGate?.await()
            return actors()
        }

        override suspend fun getFilmography(personId: Int): SeerrFilmography {
            failIfNeeded()
            return filmography()
        }

        /** The first one is watched. */
        override suspend fun getPlaylist(movieIds: List<UUID>): List<UUID> {
            playlists += movieIds
            playlistGate?.await()
            return movieIds.drop(1)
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
        val ACTOR = SeerrPerson(12, "Halina Reijn", null)
    }
}
