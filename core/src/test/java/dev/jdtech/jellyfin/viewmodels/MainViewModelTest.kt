package dev.jdtech.jellyfin.viewmodels

import dev.jdtech.jellyfin.testing.MainDispatcherRule
import dev.jdtech.jellyfin.testing.TestEnvironment
import dev.jdtech.jellyfin.testing.TestServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Decides if the app starts with the setup, the login or the home screen. */
@RunWith(RobolectricTestRunner::class)
class MainViewModelTest {
    @get:Rule(order = 0) val mainDispatcher = MainDispatcherRule()
    @get:Rule(order = 1) val environment = TestEnvironment()

    private fun waitForState(condition: (MainState) -> Boolean) = runBlocking {
        val viewModel = MainViewModel(environment.preferences, environment.database)
        withTimeout(5000) { viewModel.state.first { !it.isLoading && condition(it) } }
    }

    @Test
    fun `starts with the setup after the installation`() {
        val state = waitForState { true }

        assertFalse(state.hasServers || state.hasCurrentServer || state.hasCurrentUser)
    }

    @Test
    fun `starts with the setup when only the settings were restored from a backup`() {
        environment.preferences.setValue(environment.preferences.currentServer, "unknown")

        val state = waitForState { true }

        assertFalse(state.hasServers || state.hasCurrentServer || state.hasCurrentUser)
    }

    @Test
    fun `goes to the home screen after the login`() {
        environment.logIn()

        assertTrue(waitForState { it.hasCurrentUser }.hasCurrentServer)
    }

    @Test
    fun `goes back to the login when the user is removed`() = runBlocking {
        environment.logIn()
        val server = environment.database.getServer(TestServer.ID)!!
        environment.database.updateServer(server.copy(currentUserId = null))

        val state = waitForState { it.hasCurrentServer }

        assertEquals(false, state.hasCurrentUser)
    }
}
