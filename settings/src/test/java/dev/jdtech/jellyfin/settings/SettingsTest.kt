package dev.jdtech.jellyfin.settings

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.presentation.enums.DeviceType
import dev.jdtech.jellyfin.settings.presentation.models.Preference
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceCategory
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceIntInput
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceSelect
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceSwitch
import dev.jdtech.jellyfin.settings.presentation.settings.SettingsAction
import dev.jdtech.jellyfin.settings.presentation.settings.SettingsViewModel
import dev.jdtech.jellyfin.testing.MainDispatcherRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
class SettingsTest {
    @get:Rule val mainDispatcher = MainDispatcherRule()

    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val storage = application.getSharedPreferences("test", Context.MODE_PRIVATE)
    private val preferences = AppPreferences(storage)

    private val viewModel = SettingsViewModel(preferences)

    private fun open(vararg categories: Int, deviceType: DeviceType = DeviceType.PHONE) =
        viewModel.run {
            loadPreferences(categories.toList(), deviceType)
            state.value.preferenceGroups.flatMap { it.preferences }
        }

    private inline fun <reified T : Preference> List<Preference>.find(name: Int) =
        filterIsInstance<T>().single { it.nameStringResource == name }

    @Test
    fun `keeps every kind of value`() {
        preferences.setValue(preferences.downloadMinBatteryLevel, 70)
        preferences.setValue(preferences.offlineMode, true)
        preferences.setValue(preferences.requestTimeout, 5L)
        preferences.setValue(preferences.currentServer, "server")
        preferences.setValue(preferences.playerMediaSegmentsSkipButtonType, setOf("INTRO"))

        val reopened = AppPreferences(storage)
        assertEquals(70, reopened.getValue(reopened.downloadMinBatteryLevel))
        assertTrue(reopened.getValue(reopened.offlineMode))
        assertEquals(5L, reopened.getValue(reopened.requestTimeout))
        assertEquals("server", reopened.getValue(reopened.currentServer))
        assertEquals(
            setOf("INTRO"),
            reopened.getValue(reopened.playerMediaSegmentsSkipButtonType),
        )
    }

    @Test
    fun `replaces a value that can't be read by the default`() {
        storage.edit().putString(preferences.offlineMode.backendName, "text").commit()

        assertFalse(preferences.getValue(preferences.offlineMode))
    }

    @Test
    fun `reports changes`() = runBlocking {
        val values = mutableListOf<Boolean>()
        // Unconfined, so that it is already listening when the value changes
        val job =
            launch(Dispatchers.Unconfined) {
                preferences.observe(preferences.offlineMode).take(2).toList(values)
            }

        preferences.setValue(preferences.offlineMode, true)
        ShadowLooper.idleMainLooper()

        withTimeout(5000) { job.join() }
        assertEquals(listOf(false, true), values)
    }

    @Test
    fun `changes the conditions for downloads`() {
        val category = R.string.title_download
        val roaming = open(category).find<PreferenceSwitch>(R.string.download_roaming)
        assertFalse("Needs mobile data", roaming.enabled)

        val mobileData = open(category).find<PreferenceSwitch>(R.string.download_mobile_data)
        viewModel.onAction(SettingsAction.OnUpdate(mobileData.copy(value = true)))
        assertTrue(preferences.getValue(preferences.downloadOverMobileData))
        assertTrue(open(category).find<PreferenceSwitch>(R.string.download_roaming).enabled)

        val level =
            open(category).filterIsInstance<PreferenceIntInput>().single {
                it.backendPreference == preferences.downloadMinBatteryLevel
            }
        viewModel.onAction(SettingsAction.OnUpdate(level.copy(value = 500)))
        assertEquals(level.range!!.last, preferences.getValue(level.backendPreference))
    }

    @Test
    fun `changes the quality of downloads`() {
        val quality =
            open(R.string.title_download).find<PreferenceSelect>(R.string.download_quality)
        assertEquals("ORIGINAL", quality.value)

        viewModel.onAction(SettingsAction.OnUpdate(quality.copy(value = "SMALL")))

        assertEquals("SMALL", preferences.getValue(preferences.downloadQuality))
    }

    @Test
    fun `only shows downloads on a phone`() {
        fun names(deviceType: DeviceType) =
            open(deviceType = deviceType).filterIsInstance<PreferenceCategory>().map {
                it.nameStringResource
            }

        assertTrue(R.string.title_download in names(DeviceType.PHONE))
        assertFalse(R.string.title_download in names(DeviceType.TV))
    }

    @Test
    fun `offers Seerr on the phone only`() {
        val seerr = R.string.settings_category_seerr

        assertEquals(seerr, open().find<PreferenceCategory>(seerr).nameStringResource)
        assertTrue(open(deviceType = DeviceType.TV).none { it.nameStringResource == seerr })
    }
}
