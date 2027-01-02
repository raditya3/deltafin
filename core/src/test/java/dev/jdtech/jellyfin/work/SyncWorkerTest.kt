package dev.jdtech.jellyfin.work

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import dev.jdtech.jellyfin.models.FindroidUserDataDto
import dev.jdtech.jellyfin.models.toFindroidMovieDto
import dev.jdtech.jellyfin.testing.TestEnvironment
import dev.jdtech.jellyfin.testing.TestItems
import dev.jdtech.jellyfin.testing.TestServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Sends what was watched without a connection to the server. */
@RunWith(RobolectricTestRunner::class)
class SyncWorkerTest {
    @get:Rule val environment = TestEnvironment()

    @Before
    fun setUp() = runBlocking {
        environment.logIn()
        environment.database.insertMovie(TestItems.movie().toFindroidMovieDto(TestServer.ID))
    }

    private suspend fun addUserData(toBeSynced: Boolean) =
        environment.database.insertUserData(
            FindroidUserDataDto(
                userId = TestEnvironment.USER_ID,
                itemId = TestItems.MOVIE_ID,
                played = false,
                favorite = true,
                playbackPositionTicks = 1234,
                toBeSynced = toBeSynced,
            ),
        )

    private suspend fun sync() =
        TestListenableWorkerBuilder<SyncWorker>(environment.application)
            .setWorkerFactory(
                object : WorkerFactory() {
                    override fun createWorker(
                        appContext: Context,
                        workerClassName: String,
                        workerParameters: WorkerParameters,
                    ) =
                        SyncWorker(
                            appContext,
                            workerParameters,
                            environment.database,
                            environment.preferences,
                        )
                },
            )
            .build()
            .doWork()

    private suspend fun unsynced() =
        environment.database.getUserDataToBeSynced(TestEnvironment.USER_ID, TestItems.MOVIE_ID)

    @Test
    fun `sends the position once`() = runBlocking {
        addUserData(toBeSynced = true)

        assertEquals(ListenableWorker.Result.success(), sync())
        assertEquals(ListenableWorker.Result.success(), sync())

        val body = environment.server.requests.single().body!!.utf8()
        assertTrue(body, "\"PlaybackPositionTicks\":1234" in body && "\"IsFavorite\":true" in body)
        assertNull(unsynced())
    }

    @Test
    fun `sends what was watched before the download was deleted`() = runBlocking {
        addUserData(toBeSynced = true)
        environment.database.deleteMovie(TestItems.MOVIE_ID)
        environment.database.deleteSyncedUserData(TestItems.MOVIE_ID)

        sync()

        val body = environment.server.requests.single().body!!.utf8()
        assertTrue(body, "\"PlaybackPositionTicks\":1234" in body)
        assertNull(
            environment.database.getUserData(TestItems.MOVIE_ID, TestEnvironment.USER_ID),
        )
    }

    @Test
    fun `sends nothing that the server already has`() = runBlocking {
        addUserData(toBeSynced = false)

        sync()

        assertTrue(environment.server.requests.isEmpty())
    }

    @Test
    fun `tries it again the next time when the server is not available`() = runBlocking {
        addUserData(toBeSynced = true)
        environment.server.failWith("/", 503)

        assertEquals(ListenableWorker.Result.success(), sync())

        assertNotNull(unsynced())
    }
}
