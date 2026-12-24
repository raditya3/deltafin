package dev.jdtech.jellyfin.download

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryRuleTest {
    private val rule = BatteryRule(allowOnBattery = true, minLevel = 40)

    private fun onBattery(level: Int) = BatteryStatus(level, isPlugged = false, isCharging = false)

    private fun charging(level: Int) = BatteryStatus(level, isPlugged = true, isCharging = true)

    @Test
    fun `starts at the minimum level`() {
        assertTrue(rule.canStart(onBattery(40)))
        assertFalse(rule.canStart(onBattery(39)))
    }

    @Test
    fun `stops 5 percent below the minimum level`() {
        assertTrue(rule.canContinue(onBattery(36)))
        assertFalse(rule.canContinue(onBattery(35)))
    }

    @Test
    fun `any level is enough while charging`() {
        assertTrue(rule.canStart(charging(1)))
        assertTrue(rule.canContinue(charging(1)))
    }

    @Test
    fun `a charger that is too weak does not count as charging`() {
        val status = BatteryStatus(level = 20, isPlugged = true, isCharging = false)
        assertFalse(rule.canStart(status))
        assertFalse(rule.canContinue(status))
    }

    @Test
    fun `can be limited to charging`() {
        val chargingOnly = rule.copy(allowOnBattery = false)
        assertFalse(chargingOnly.canStart(onBattery(100)))
        assertFalse(chargingOnly.canContinue(onBattery(100)))
        assertTrue(chargingOnly.canStart(charging(1)))
    }

    @Test
    fun `everything that can start can also continue`() {
        for (minLevel in listOf(10, 40, 100)) {
            for (level in 0..100) {
                val rule = BatteryRule(allowOnBattery = true, minLevel = minLevel)
                if (rule.canStart(onBattery(level))) assertTrue(rule.canContinue(onBattery(level)))
            }
        }
    }
}
