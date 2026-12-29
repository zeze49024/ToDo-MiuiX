package cn.local.todo.reminder

import cn.local.todo.domain.ReminderMode
import org.junit.Assert.*
import org.junit.Test

class CompatibilityTest {
    private val ready=Capabilities(true,true,true,5,false,false,true)
    @Test fun sixBrandsAndSubBrandsAreRecognizedRegardlessOfCase() {
        for((manufacturer,brand,vendor) in listOf(
            Triple("Xiaomi","POCO",DeviceVendor.XIAOMI),Triple("Xiaomi","Redmi",DeviceVendor.XIAOMI),
            Triple("OPPO","oppo",DeviceVendor.OPPO),Triple("vivo","iQOO",DeviceVendor.VIVO),
            Triple("HONOR","honor",DeviceVendor.HONOR),Triple("OPPO","OnePlus",DeviceVendor.ONEPLUS),
            Triple("OPPO","realme",DeviceVendor.REALME))) assertEquals(vendor,DeviceVendor.detect(manufacturer,brand))
    }
    @Test fun unknownBrandsGetGeneralGuidanceAndManufacturerFallbackWorks() {
        assertEquals(DeviceVendor.OTHER,DeviceVendor.detect("Google","google"))
        assertEquals(DeviceVendor.VIVO,DeviceVendor.detect(" VIVO ","unknown"))
        assertTrue(DeviceVendor.entries.all { it.steps.isNotEmpty() && it.steps.all { step -> step.first.isNotBlank() && step.second.isNotBlank() } })
    }
    @Test fun channelFailuresAreIndependentAndPointToTheCorrectRepair() {
        val normal=ready.copy(normalChannel=false)
        assertFalse(normal.ordinaryReady);assertTrue(normal.strongReady)
        assertEquals("normal-channel",normal.repairTarget(ReminderMode.NOTIFICATION))
        val alarm=ready.copy(alarmChannel=false)
        assertTrue(alarm.ordinaryReady);assertFalse(alarm.strongReady)
        assertEquals("alarm-channel",alarm.repairTarget(ReminderMode.ALARM))
    }
    @Test fun missingPermissionsExposeAllIssuesAndNeverClaimStrongReadiness() {
        val missing=ready.copy(notification=false,exact=false,fullScreen=false,overlay=false,alarmVolume=0,alarmChannel=false)
        assertFalse(missing.strongReady);assertEquals(6,missing.issues(ReminderMode.ALARM).size)
        assertEquals("notification",missing.repairTarget(ReminderMode.ALARM))
        assertEquals("exact",missing.copy(notification=true).repairTarget(ReminderMode.ALARM))
        assertEquals("volume",ready.copy(alarmVolume=0).repairTarget(ReminderMode.ALARM))
    }
    @Test fun OptionalBackgroundAndDndSettingsDoNotPretendToBeRequiredPermissions() {
        assertTrue(ready.ordinaryReady);assertTrue(ready.strongReady)
        assertTrue(ready.issues(ReminderMode.ALARM).isEmpty())
    }
}
