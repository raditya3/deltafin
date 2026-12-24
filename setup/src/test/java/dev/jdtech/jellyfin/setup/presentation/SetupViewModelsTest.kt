package dev.jdtech.jellyfin.setup.presentation

import dev.jdtech.jellyfin.models.ExceptionUiText
import dev.jdtech.jellyfin.models.Server
import dev.jdtech.jellyfin.models.ServerWithAddresses
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.models.User
import dev.jdtech.jellyfin.settings.domain.models.PermissionDefinitions
import dev.jdtech.jellyfin.setup.R as SetupR
import dev.jdtech.jellyfin.setup.domain.SetupRepository
import dev.jdtech.jellyfin.setup.presentation.addresses.ServerAddressesAction
import dev.jdtech.jellyfin.setup.presentation.addresses.ServerAddressesViewModel
import dev.jdtech.jellyfin.setup.presentation.addserver.AddServerAction
import dev.jdtech.jellyfin.setup.presentation.addserver.AddServerEvent
import dev.jdtech.jellyfin.setup.presentation.addserver.AddServerViewModel
import dev.jdtech.jellyfin.setup.presentation.login.LoginAction
import dev.jdtech.jellyfin.setup.presentation.login.LoginEvent
import dev.jdtech.jellyfin.setup.presentation.login.LoginViewModel
import dev.jdtech.jellyfin.setup.presentation.permission.PermissionAction
import dev.jdtech.jellyfin.setup.presentation.permission.PermissionRequest
import dev.jdtech.jellyfin.setup.presentation.permission.PermissionViewModel
import dev.jdtech.jellyfin.setup.presentation.servers.ServersAction
import dev.jdtech.jellyfin.setup.presentation.servers.ServersEvent
import dev.jdtech.jellyfin.setup.presentation.servers.ServersViewModel
import dev.jdtech.jellyfin.setup.presentation.users.UsersAction
import dev.jdtech.jellyfin.setup.presentation.users.UsersEvent
import dev.jdtech.jellyfin.setup.presentation.users.UsersViewModel
import dev.jdtech.jellyfin.testing.MainDispatcherRule
import dev.jdtech.jellyfin.testing.TestEnvironment
import dev.jdtech.jellyfin.testing.TestServer
import dev.jdtech.jellyfin.testing.unused
import java.time.LocalDateTime
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.jellyfin.sdk.model.api.QuickConnectResult
import org.jellyfin.sdk.model.api.ServerDiscoveryInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The screens that are shown until the user is logged in. */
@RunWith(RobolectricTestRunner::class)
class SetupViewModelsTest {
    @get:Rule(order = 0) val mainDispatcher = MainDispatcherRule()
    @get:Rule(order = 1) val environment = TestEnvironment()

    private val repository = FakeSetupRepository()

    private class FakeSetupRepository : SetupRepository by unused() {
        var error: Exception? = null
        val calls = mutableListOf<String>()
        val server = Server("server", "My server", null, null)
        val users = mutableListOf(User(UUID(0, 1), "Alex", "server", "token"))
        private var quickConnectChecks = 0

        private fun call(name: String) {
            calls += name
            error?.let { throw it }
        }

        override fun discoverServers() =
            flowOf(ServerDiscoveryInfo("http://192.168.1.2:8096", "server", "My server"))

        override suspend fun addServer(address: String): Server {
            call("add $address")
            return server
        }

        override suspend fun getServers() =
            if ("delete server" in calls) emptyList()
            else listOf(ServerWithAddresses(server, emptyList(), null))

        override suspend fun getCurrentServer() = server

        override suspend fun setCurrentServer(serverId: String) = call("set $serverId")

        override suspend fun setCurrentAddress(addressId: UUID) = call("set address")

        override suspend fun deleteServer(serverId: String) = call("delete $serverId")

        override suspend fun login(username: String, password: String) = call("login $username")

        override suspend fun loginWithSecret(secret: String) = call("login with $secret")

        override suspend fun getUsers(serverId: String) = users.toList()

        override suspend fun getPublicUsers(serverId: String) =
            users + User(UUID(0, 2), "Sam", serverId)

        override suspend fun setCurrentUser(userId: UUID) = call("set user")

        override suspend fun deleteUser(userId: UUID) {
            call("delete user")
            users.removeIf { it.id == userId }
        }

        override suspend fun initiateQuickConnect() = quickConnect(isAuthenticated = false)

        override suspend fun getQuickConnectState(secret: String) =
            quickConnect(isAuthenticated = ++quickConnectChecks > 1)

        private fun quickConnect(isAuthenticated: Boolean) =
            QuickConnectResult(
                authenticated = isAuthenticated,
                secret = "secret",
                code = "123456",
                deviceId = "",
                deviceName = "",
                appName = "",
                appVersion = "",
                dateAdded = LocalDateTime.MIN,
            )
    }

    @Test
    fun `finds servers in the network and adds one`() = runBlocking {
        val viewModel = AddServerViewModel(repository, environment.preferences)
        viewModel.discoverServers()
        val found = viewModel.state.value.discoveredServers.single()

        viewModel.onAction(AddServerAction.OnConnectClick(found.address))

        assertEquals(AddServerEvent.Success, viewModel.events.first())
        assertEquals(listOf("add http://192.168.1.2:8096"), repository.calls)
        assertEquals(
            "server",
            environment.preferences.getValue(environment.preferences.currentServer),
        )
    }

    @Test
    fun `shows why a server can't be added`() {
        val text = UiText.DynamicString("too old")
        val viewModel = AddServerViewModel(repository, environment.preferences)

        repository.error = ExceptionUiText(text)
        viewModel.onAction(AddServerAction.OnConnectClick("a"))
        assertEquals(listOf(text), viewModel.state.value.error)

        repository.error = IllegalStateException("broken")
        viewModel.onAction(AddServerAction.OnConnectClick("a"))
        assertEquals(listOf(UiText.DynamicString("broken")), viewModel.state.value.error)
        assertFalse(viewModel.state.value.isLoading)
    }

    @Test
    fun `logs in with a password`() = runBlocking {
        val viewModel = LoginViewModel(repository)
        viewModel.loadServer()
        viewModel.onAction(LoginAction.OnLoginClick("Alex", "password"))

        assertEquals("My server", viewModel.state.value.serverName)
        assertEquals(LoginEvent.Success, viewModel.events.first())
        assertEquals(listOf("login Alex"), repository.calls)
    }

    @Test
    fun `tells the difference between a wrong password and other problems`() {
        val viewModel = LoginViewModel(repository)
        fun loginError(message: String): Int {
            repository.error = Exception(message)
            viewModel.onAction(LoginAction.OnLoginClick("Alex", "password"))
            return (viewModel.state.value.error as UiText.StringResource).resId
        }

        val wrongPassword = SetupR.string.login_error_wrong_username_password
        assertEquals(wrongPassword, loginError("Invalid HTTP status in response: 401"))
        assertTrue(loginError("Timeout") != wrongPassword)
    }

    @Test
    fun `logs in with a code that is confirmed on another device`() = runTest {
        val viewModel = LoginViewModel(repository)

        viewModel.onAction(LoginAction.OnQuickConnectClick)
        assertEquals("123456", viewModel.state.value.quickConnectCode)

        assertEquals(LoginEvent.Success, viewModel.events.first())
        assertNull(viewModel.state.value.quickConnectCode)
        assertEquals(listOf("login with secret"), repository.calls)
    }

    @Test
    fun `switches to another server and address`() = runBlocking {
        val viewModel = ServersViewModel(repository, environment.preferences)
        viewModel.loadServers()
        assertEquals(1, viewModel.state.value.servers.size)

        viewModel.onAction(ServersAction.OnServerClick("server"))
        assertEquals(ServersEvent.ServerChanged, viewModel.events.first())
        assertEquals(
            "server",
            environment.preferences.getValue(environment.preferences.currentServer),
        )

        viewModel.onAction(ServersAction.OnAddressClick(UUID(0, 1)))
        assertEquals(ServersEvent.AddressChanged, viewModel.events.first())

        viewModel.onAction(ServersAction.DeleteServer("server"))
        assertTrue(viewModel.state.value.servers.isEmpty())
    }

    @Test
    fun `switches to another user`() = runBlocking {
        val viewModel = UsersViewModel(repository)
        viewModel.loadUsers()
        assertEquals(listOf("Alex"), viewModel.state.value.users.map { it.name })
        assertEquals(listOf("Sam"), viewModel.state.value.publicUsers.map { it.name })

        viewModel.onAction(UsersAction.OnUserClick(UUID(0, 1)))
        assertEquals(UsersEvent.NavigateToHome, viewModel.events.first())

        viewModel.onAction(UsersAction.OnDeleteUser(UUID(0, 1)))
        assertTrue(viewModel.state.value.users.isEmpty())
    }

    @Test
    fun `adds and removes addresses of the same server`() = runBlocking {
        environment.logIn()
        val viewModel = ServerAddressesViewModel(environment.application, environment.database)
        suspend fun waitForAddresses(count: Int) =
            withTimeout(5000) { viewModel.state.first { it.addresses.size == count } }.addresses
        viewModel.loadAddresses(TestServer.ID)
        waitForAddresses(1)

        val other = environment.server.address.replace("localhost", "127.0.0.1")
        viewModel.onAction(ServerAddressesAction.AddAddress(other))
        val added = waitForAddresses(2).single { it.address == other }

        viewModel.onAction(ServerAddressesAction.DeleteAddress(added.id))
        assertEquals(TestEnvironment.ADDRESS_ID, waitForAddresses(1).single().id)
    }

    @Test
    fun `asks for a permission until the user has decided`() {
        val preference = environment.preferences.localNetworkPermissionDecided
        val permission = PermissionDefinitions.localNetwork.copy(minSdk = 29)
        val request = PermissionRequest(permission, preference)
        fun createViewModel() =
            PermissionViewModel(environment.preferences, environment.application, listOf(request))

        val viewModel = createViewModel()
        assertTrue(viewModel.state.value.showInterstitial)
        viewModel.onAction(PermissionAction.OnDismiss)
        assertFalse(viewModel.state.value.showInterstitial)

        assertTrue("Asked again the next time", createViewModel().state.value.showInterstitial)
        viewModel.onAction(PermissionAction.OnSkipClick)
        assertFalse(createViewModel().state.value.showInterstitial)
    }

    @Test
    fun `does not ask for a permission that Android does not have`() {
        val permission = PermissionDefinitions.localNetwork
        val preference = environment.preferences.localNetworkPermissionDecided
        val viewModel =
            PermissionViewModel(
                environment.preferences,
                environment.application,
                listOf(PermissionRequest(permission, preference)),
            )

        assertNull(viewModel.state.value.currentRequest)
    }
}
