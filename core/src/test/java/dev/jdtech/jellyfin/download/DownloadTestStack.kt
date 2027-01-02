package dev.jdtech.jellyfin.download

import android.os.Environment
import android.util.Log
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.repository.JellyfinRepositoryImpl
import dev.jdtech.jellyfin.testing.TestEnvironment
import dev.jdtech.jellyfin.utils.DownloaderImpl
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.ShadowStatFs

class FakeBatteryMonitor : BatteryMonitor {
    override val status = MutableStateFlow(FULL)

    override fun getStatus() = status.value

    companion object {
        val FULL = BatteryStatus(level = 100, isPlugged = false, isCharging = false)
        val LOW = BatteryStatus(level = 10, isPlugged = false, isCharging = false)
        val LOW_CHARGING = BatteryStatus(level = 10, isPlugged = true, isCharging = true)
    }
}

class FakeNetworkMonitor : NetworkMonitor {
    override val status = MutableStateFlow(NetworkStatus(isConnected = true))
}

/** Everything that is needed to download, connected in the same way as in the app. */
class DownloadTestStack(environment: TestEnvironment, processor: DownloadPartProcessor? = null) {
    private val context = environment.application
    private val database = environment.database
    private val preferences = environment.preferences

    val battery = FakeBatteryMonitor()
    val network = FakeNetworkMonitor()
    val workManager: WorkManager

    init {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder()
                .setMinimumLoggingLevel(Log.ERROR)
                .setExecutor(SynchronousExecutor())
                .build(),
        )
        workManager = WorkManager.getInstance(context)
        for (directory in context.getExternalFilesDirs(null)) {
            ShadowEnvironment.setExternalStorageState(directory, Environment.MEDIA_MOUNTED)
        }
        setFreeBytes(10L * 1024 * 1024 * 1024)
    }

    val storage = DownloadStorage(context)
    val conditions = DownloadConditions(preferences)
    val speeds = DownloadSpeeds(context, preferences, conditions, network)
    val gate = DownloadGate()
    val notifications = DownloadNotifications(context, database)
    val cleaner = DownloadCleaner(database, storage)
    val jobScheduler = DownloadJobScheduler(context)
    val scheduler =
        DownloadScheduler(
            workManager,
            jobScheduler,
            database,
            preferences,
            conditions,
            gate,
            battery,
            network,
            notifications,
            cleaner,
        )
    private val partProcessor =
        processor
            ?: JellyfinPartProcessor(
                database,
                DownloadSessionFactory(context, database, preferences),
                storage,
                notifications,
                speeds,
            )
    val queue = DownloadQueue(database, partProcessor, storage, gate, notifications)
    val runner = DownloadRunner(gate, queue, scheduler, conditions, cleaner, battery, notifications)
    val downloader =
        DownloaderImpl(
            context,
            database,
            JellyfinRepositoryImpl(context, environment.createApi(), database, preferences),
            preferences,
            storage,
            scheduler,
            conditions,
            gate,
            network,
            notifications,
        )

    val planner = DownloadPlanner(preferences, environment.createApi())

    fun createEpisodeDownloads(repository: JellyfinRepository) =
        EpisodeDownloads(repository, database, downloader, storage, conditions, network, planner)

    val storedDownloads = StoredDownloads(database, downloader, preferences)

    val files: List<File>
        get() =
            (storage.videoDirectories + storage.itemRoots).flatMap { root ->
                root.walk().filter { it.isFile }
            }

    fun setFreeBytes(bytes: Long) {
        val blocks = (bytes / ShadowStatFs.BLOCK_SIZE).toInt()
        for (directory in context.getExternalFilesDirs(null)) {
            ShadowStatFs.registerStats(directory, blocks, blocks, blocks)
        }
    }
}
