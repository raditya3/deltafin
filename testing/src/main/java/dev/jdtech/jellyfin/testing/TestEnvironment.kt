package dev.jdtech.jellyfin.testing

import android.app.Application
import android.content.Context
import android.provider.Settings
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import dev.jdtech.jellyfin.api.JellyfinApi
import dev.jdtech.jellyfin.database.ServerDatabase
import dev.jdtech.jellyfin.models.Server
import dev.jdtech.jellyfin.models.ServerAddress
import dev.jdtech.jellyfin.models.User
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.rules.ExternalResource

/** A real database, real settings and a server that can be controlled, new for every test. */
class TestEnvironment : ExternalResource() {
    lateinit var application: Application
        private set

    lateinit var preferences: AppPreferences
        private set

    lateinit var server: TestServer
        private set

    private lateinit var roomDatabase: ServerDatabase
    val database
        get() = roomDatabase.getServerDatabaseDao()

    val seerrDao
        get() = roomDatabase.getSeerrDao()

    override fun before() {
        application = ApplicationProvider.getApplicationContext()
        // Identifies the device to the server, always exists on a real device
        Settings.Secure.putString(
            application.contentResolver,
            Settings.Secure.ANDROID_ID,
            "test-device",
        )
        preferences = AppPreferences(application.getSharedPreferences("test", Context.MODE_PRIVATE))
        roomDatabase =
            Room.inMemoryDatabaseBuilder(application, ServerDatabase::class.java)
                .setDriver(AndroidSQLiteDriver())
                .build()
        server = TestServer()
    }

    override fun after() {
        server.close()
        roomDatabase.close()
    }

    /** Like after a successful login. */
    fun logIn() = runBlocking {
        val address = ServerAddress(ADDRESS_ID, TestServer.ID, server.address)
        database.insertServer(Server(TestServer.ID, "Test server", ADDRESS_ID, null))
        database.insertServerAddress(address)
        database.insertUser(User(USER_ID, "Alex", TestServer.ID, TestServer.TOKEN))
        database.updateServerCurrentUser(TestServer.ID, USER_ID)
        preferences.setValue(preferences.currentServer, TestServer.ID)
    }

    fun createApi(isLoggedIn: Boolean = true) =
        JellyfinApi(application).apply {
            if (isLoggedIn) {
                api.update(baseUrl = server.address, accessToken = TestServer.TOKEN)
                userId = USER_ID
            }
        }

    companion object {
        val ADDRESS_ID: UUID = UUID(0, 1)
        val USER_ID: UUID = UUID(0, 2)
    }
}
