package dev.jdtech.jellyfin.work

import android.content.Context
import androidx.core.content.edit
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import dev.jdtech.jellyfin.testing.TestEnvironment
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Older versions could use mpv as player. */
@RunWith(RobolectricTestRunner::class)
class MpvCleanupWorkerTest {
    @get:Rule val environment = TestEnvironment()

    @Test
    fun `removes everything of mpv and nothing else`() = runBlocking {
        val application = environment.application
        val preferences = environment.preferences
        val configuration = File(application.filesDir, "mpv/mpv.conf")
        val fonts = File(application.cacheDir, "fontconfig/cache")
        val download = File(application.filesDir, "downloads/movie")
        listOf(configuration, fonts, download).forEach {
            it.parentFile!!.mkdirs()
            it.writeText("content")
        }
        preferences.sharedPreferences.edit { putString("pref_player_mpv_vo", "gpu-next") }
        preferences.setValue(preferences.offlineMode, true)

        TestListenableWorkerBuilder<MpvCleanupWorker>(application)
            .setWorkerFactory(
                object : WorkerFactory() {
                    override fun createWorker(
                        appContext: Context,
                        workerClassName: String,
                        workerParameters: WorkerParameters,
                    ) = MpvCleanupWorker(appContext, workerParameters, preferences)
                },
            )
            .build()
            .startWork()
            .get()

        assertFalse(configuration.parentFile!!.exists())
        assertFalse(fonts.parentFile!!.exists())
        assertTrue(download.exists())
        assertFalse(preferences.sharedPreferences.contains("pref_player_mpv_vo"))
        assertTrue(preferences.getValue(preferences.offlineMode))
        assertTrue(preferences.getValue(preferences.mpvRemoved))
    }
}
