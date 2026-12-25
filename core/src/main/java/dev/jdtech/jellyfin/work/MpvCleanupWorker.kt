package dev.jdtech.jellyfin.work

import android.content.Context
import androidx.core.content.edit
import androidx.hilt.work.HiltWorker
import androidx.work.Worker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import java.io.File

/** Removes the files and settings of mpv, which older versions could use as player. */
@HiltWorker
class MpvCleanupWorker
@AssistedInject
constructor(
    @Assisted private val context: Context,
    @Assisted private val workerParameters: WorkerParameters,
    val appPreferences: AppPreferences,
) : Worker(context, workerParameters) {
    override fun doWork(): Result {
        listOfNotNull(context.getExternalFilesDir(null), context.filesDir, context.cacheDir)
            .forEach { File(it, "mpv").deleteRecursively() }
        // Only mpv has used it
        File(context.cacheDir, "fontconfig").deleteRecursively()

        appPreferences.sharedPreferences.edit { OLD_SETTINGS.forEach { remove(it) } }
        appPreferences.setValue(appPreferences.mpvRemoved, true)

        return Result.success()
    }

    private companion object {
        val OLD_SETTINGS =
            listOf(
                "mpv_migrated",
                "pref_player_backend",
                "pref_player_mpv",
                "pref_player_mpv_ao",
                "pref_player_mpv_hwdec",
                "pref_player_mpv_vo",
            )
    }
}
