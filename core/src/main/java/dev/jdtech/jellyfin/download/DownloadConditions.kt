package dev.jdtech.jellyfin.download

import androidx.work.NetworkType
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the user has chosen about when to download, and if that is what the downloads wait for. */
@Singleton
class DownloadConditions @Inject constructor(private val appPreferences: AppPreferences) {
    /** The names of the settings that change these conditions. */
    val preferenceNames =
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

    private val _isWaitingForBattery = MutableStateFlow(false)
    val isWaitingForBattery = _isWaitingForBattery.asStateFlow()

    fun setWaitingForBattery(isWaiting: Boolean) {
        _isWaitingForBattery.value = isWaiting
    }

    /** Until everything is downloaded or [resetIgnoreBattery] is called. */
    fun ignoreBattery() {
        ignoreBattery = true
    }

    fun resetIgnoreBattery() {
        ignoreBattery = false
    }
}
