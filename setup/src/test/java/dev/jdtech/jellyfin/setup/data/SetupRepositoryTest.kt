package dev.jdtech.jellyfin.setup.data

import dev.jdtech.jellyfin.api.JellyfinApi
import dev.jdtech.jellyfin.models.ExceptionUiText
import dev.jdtech.jellyfin.models.ExceptionUiTexts
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.models.User
import dev.jdtech.jellyfin.setup.R as SetupR
import dev.jdtech.jellyfin.testing.TestEnvironment
import dev.jdtech.jellyfin.testing.TestServer
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Adding servers and logging in, with a real connection to a pretend server. */
@RunWith(RobolectricTestRunner::class)
class SetupRepositoryTest {
    @get:Rule val environment = TestEnvironment()

    private val database
        get() = environment.database

    private lateinit var api: JellyfinApi
    private lateinit var repository: SetupRepositoryImpl

    @Before
    fun setUp() {
        api = environment.createApi(isLoggedIn = false)
        repository = SetupRepositoryImpl(api, database, environment.preferences)
    }

    private fun addServer() = runBlocking {
        repository.addServer(environment.server.address).also {
            environment.preferences.setValue(environment.preferences.currentServer, it.id)
        }
    }

    @Test
    fun `adds a server once`() = runBlocking {
        addServer()
        addServer()

        val server = repository.getServers().single()
        assertEquals("Test server", server.server.name)
        assertEquals(environment.server.address, server.addresses.single().address)
        assertEquals(TestServer.ID, repository.getCurrentServer()!!.id)
    }

    @Test
    fun `explains that a server is too old`() {
        environment.server.version = "10.11.6"

        val error = assertThrows(ExceptionUiTexts::class.java) { addServer() }

        val text = error.uiTexts.first() as UiText.StringResource
        assertTrue(
            text.resId == SetupR.string.add_server_error_version ||
                text.resId == SetupR.string.add_server_error_outdated,
        )
        assertEquals("10.11.6", text.args.single().toString())
        assertTrue(runBlocking { repository.getServers() }.isEmpty())
    }

    @Test
    fun `explains that there is no server at an address`() {
        assertThrows(ExceptionUiText::class.java) { runBlocking { repository.addServer(" ") } }
        environment.server.close()
        assertThrows(Exception::class.java) { addServer() }
    }

    @Test
    fun `logs in and stays logged in`() = runBlocking {
        addServer()

        repository.login("Alex", TestServer.PASSWORD)

        assertEquals("Alex", repository.getCurrentUser()!!.name)
        assertEquals(TestServer.TOKEN, repository.getCurrentUser()!!.accessToken)
        assertEquals(TestServer.TOKEN, api.api.accessToken)
        assertEquals(TestEnvironment.USER_ID, api.userId)
    }

    @Test
    fun `does not store anything after a wrong password`() {
        addServer()

        val error =
            assertThrows(InvalidStatusException::class.java) {
                runBlocking { repository.login("Alex", "wrong") }
            }

        assertEquals(401, error.status)
        assertNull(runBlocking { repository.getCurrentUser() })
    }

    @Test
    fun `switches between users`() = runBlocking {
        addServer()
        repository.login("Alex", TestServer.PASSWORD)
        val other = User(UUID(0, 9), "Sam", TestServer.ID, "other-token")
        database.insertUser(other)

        repository.setCurrentUser(other.id)

        assertEquals("Sam", repository.getCurrentUser()!!.name)
        assertEquals("other-token", api.api.accessToken)
        assertEquals(other.id, api.userId)
    }

    @Test
    fun `removes the users together with their server`() = runBlocking {
        addServer()
        repository.login("Alex", TestServer.PASSWORD)

        repository.deleteServer(TestServer.ID)

        assertTrue(repository.getServers().isEmpty())
        assertNull(database.getUser(TestEnvironment.USER_ID))
        assertNull(repository.getCurrentServer())
    }
}
