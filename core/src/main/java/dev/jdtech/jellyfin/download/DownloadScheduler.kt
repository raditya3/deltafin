package dev.jdtech.jellyfin.download

import android.content.SharedPreferences
import android.database.SQLException
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.work.ChargingWorker
import dev.jdtech.jellyfin.work.DownloadJobService
import dev.jdtech.jellyfin.work.DownloadWorker
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.runBlocking
import timber.log.Timber

/**
 * Work can only be started when all of its constraints are met, so "charging or enough battery" has
 * to be split up:
 * - [DownloadJobService] is used when the downloads are started while the app is visible, and
 *   [DownloadWorker] in all other cases. They do the same.
 * - [DownloadWorker] runs when there is a network, and checks the [BatteryRule] itself.
 * - [ChargingWorker] is scheduled when the battery is too low, and starts the downloads again when
 *   the device is charging.
 * - [DownloadWorker] also checks the battery again once in a while. The system can take more than
 *   15 minutes to report that a device is charging, it may already be disconnected by then.
 */
@Singleton
class DownloadScheduler
@Inject
constructor(
    private val workManager: WorkManager,
    private val jobScheduler: DownloadJobScheduler,
    private val database: ServerDatabaseDao,
    private val appPreferences: AppPreferences,
    private val gate: DownloadGate,
    private val batteryMonitor: BatteryMonitor,
    private val networkMonitor: NetworkMonitor,
    private val notifications: DownloadNotifications,
    private val cleaner: DownloadCleaner,
) {
    // Has to be a property, SharedPreferences only keeps a weak reference
    private val preferencesListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key in observedPreferences) {
            ignoreBattery = false
            if (hasUnfinishedDownloads()) start()
        }
    }

    private val observedPreferences =
        setOf(
            appPreferences.downloadOverMobileData.backendName,
            appPreferences.downloadWhenRoaming.backendName,
            appPreferences.downloadOnBattery.backendName,
            appPreferences.downloadMinBatteryLevel.backendName,
        )

    val requiredNetworkType
        get() =
            when {
                !appPreferences.getValue(appPreferences.downloadOverMobileData) ->
                    NetworkType.UNMETERED
                !appPreferences.getValue(appPreferences.downloadWhenRoaming) ->
                    NetworkType.NOT_ROAMING
                else -> NetworkType.CONNECTED
            }

    // Not persisted on purpose, that could drain the battery long after the user has asked for it
    @Volatile private var ignoreBattery = false

    val batteryRule
        get() =
            if (ignoreBattery) BatteryRule(allowOnBattery = true, minLevel = 0)
            else
                BatteryRule(
                    allowOnBattery = appPreferences.getValue(appPreferences.downloadOnBattery),
                    minLevel = appPreferences.getValue(appPreferences.downloadMinBatteryLevel),
                )

    /** More than one when switching between activities. */
    private val visibleActivities = AtomicInteger()
    private val isAppVisible
        get() = visibleActivities.get() > 0

    val isJobScheduled
        get() = jobScheduler.isScheduled

    private val _isWaitingForBattery = MutableStateFlow(false)
    val isWaitingForBattery = _isWaitingForBattery.asStateFlow()

    /** Has to be called when the process is created, so before any worker is running. */
    fun onAppStart() {
        appPreferences.sharedPreferences.registerOnSharedPreferenceChangeListener(
            preferencesListener,
        )
        // The previous process may have been killed during a download
        notifications.cancelProgress()
        cleaner.start()
        try {
            // Has to be finished before a worker can start
            runBlocking { database.setRunningDownloadsWaiting() }
            if (hasUnfinishedDownloads() && !isJobScheduled) {
                // Normally the work still exists, this is for when the system has dropped it
                enqueueDownloads(ExistingWorkPolicy.KEEP)
            }
        } catch (e: SQLException) {
            // The database can't even be read when the storage is completely full
            Timber.e(e)
        }
    }

    /**
     * The system can delay work for a long time, for example it takes up to 15 minutes before a
     * device is considered to be charging. There is no reason to wait for that when the app is
     * used. Has to be called by every activity that can be visible for a while.
     */
    suspend fun resumeWhileVisible() {
        visibleActivities.incrementAndGet()
        notifications.cancelStopped()
        try {
            startWhenPossible()
        } finally {
            visibleActivities.decrementAndGet()
            if (!gate.isRunning) showStopped()
        }
    }

    private suspend fun startWhenPossible() {
        combine(batteryMonitor.status, networkMonitor.status) { battery, network ->
                batteryRule.canStart(battery) to network.meets(requiredNetworkType)
            }
            .distinctUntilChanged()
            .collect { (hasPower, hasNetwork) ->
                if (!hasUnfinishedDownloads()) return@collect
                if (!hasPower) {
                    if (!gate.isRunning) _isWaitingForBattery.value = true
                } else if (hasNetwork && !gate.isRunning) {
                    start()
                } else if (!isJobScheduled) {
                    // The worker could be stopped as soon as the user switches to another app
                    startJob()
                }
            }
    }

    /**
     * Has to be called when the downloads can't continue for now. They are tried again later, but
     * some devices prevent that until the app is used. For example Samsung freezes apps in the
     * background, and blocks their network and alarms.
     */
    fun showStopped() {
        if (isAppVisible || !hasUnfinishedDownloads()) return
        notifications.showStopped(
            when {
                isWaitingForBattery.value -> CoreR.string.download_stopped_battery
                requiredNetworkType == NetworkType.UNMETERED -> CoreR.string.download_stopped_wifi
                else -> CoreR.string.download_stopped_network
            },
        )
    }

    /** Processes the queue as soon as possible, skipping the remaining time of a back-off. */
    fun start() {
        _isWaitingForBattery.value = false
        if (!startJob()) enqueueDownloads(ExistingWorkPolicy.REPLACE)
    }

    private fun startJob(): Boolean {
        if (!jobScheduler.schedule(createNetworkRequest())) return false
        workManager.cancelUniqueWork(WORK_NAME)
        return true
    }

    /**
     * Ignores the battery level until everything is downloaded or [resetIgnoreBattery] is called.
     */
    fun startNow() {
        ignoreBattery = true
        start()
    }

    fun resetIgnoreBattery() {
        ignoreBattery = false
    }

    fun onCharging() {
        // Replaces the work that is waiting to check the battery again
        if (!gate.isRunning && hasUnfinishedDownloads()) start()
    }

    /** Has to be called from the worker, continues after it has finished. */
    fun continueLater(delayMillis: Long = 0) {
        enqueueDownloads(ExistingWorkPolicy.APPEND_OR_REPLACE, delayMillis, isContinuation = true)
    }

    /** Has to be called from the worker or the job. */
    fun waitForBattery(status: BatteryStatus) {
        _isWaitingForBattery.value = true
        if (batteryRule.allowOnBattery) {
            enqueueDownloads(ExistingWorkPolicy.APPEND_OR_REPLACE, BATTERY_CHECK_DELAY_MILLIS)
        }

        val delayMillis =
            // The system can consider a weak charger to be charging, don't try that continuously
            if (status.isPlugged) WEAK_CHARGER_DELAY_MILLIS
            // The system needs a moment to notice that the charger is disconnected
            else UNPLUGGED_DELAY_MILLIS

        workManager.enqueueUniqueWork(
            uniqueWorkName = CHARGING_WORK_NAME,
            existingWorkPolicy = ExistingWorkPolicy.REPLACE,
            request =
                OneTimeWorkRequestBuilder<ChargingWorker>()
                    .setConstraints(Constraints.Builder().setRequiresCharging(true).build())
                    .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
                    .build(),
        )
    }

    fun stopWaitingForBattery() {
        _isWaitingForBattery.value = false
        workManager.cancelUniqueWork(CHARGING_WORK_NAME)
    }

    private fun hasUnfinishedDownloads() = runBlocking {
        database.getUnfinishedDownloads().isNotEmpty()
    }

    private fun enqueueDownloads(
        policy: ExistingWorkPolicy,
        delayMillis: Long = 0,
        isContinuation: Boolean = false,
    ) {
        val request =
            OneTimeWorkRequestBuilder<DownloadWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkRequest(createNetworkRequest(), requiredNetworkType)
                        .build(),
                )
                .setInputData(workDataOf(DownloadWorker.KEY_IS_CONTINUATION to isContinuation))
                .setBackoffCriteria(BackoffPolicy.LINEAR, 1, TimeUnit.MINUTES)
                .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
                .build()

        workManager.enqueueUniqueWork(
            uniqueWorkName = WORK_NAME,
            existingWorkPolicy = policy,
            request = request,
        )
    }

    /**
     * With only a network type the system also waits until it has validated that the network has
     * access to the internet. That fails for slow connections, and for servers on a local network.
     */
    private fun createNetworkRequest(): NetworkRequest =
        NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .apply {
                when (requiredNetworkType) {
                    NetworkType.UNMETERED ->
                        addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                    NetworkType.NOT_ROAMING ->
                        addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)
                    else -> Unit
                }
            }
            .build()

    private companion object {
        const val WORK_NAME = "downloads"
        const val CHARGING_WORK_NAME = "downloads_charging"
        const val BATTERY_CHECK_DELAY_MILLIS = 60 * 60 * 1000L
        const val UNPLUGGED_DELAY_MILLIS = 10_000L
        const val WEAK_CHARGER_DELAY_MILLIS = 15 * 60 * 1000L
    }
}
