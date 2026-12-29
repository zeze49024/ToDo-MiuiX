package cn.local.todo.data

import cn.local.todo.domain.Codec
import kotlinx.serialization.SerializationException
import org.junit.Assert.*
import org.junit.Test

class AppLogoSettingsTest {
    @Test fun oldSettingsAndBackupsDefaultToCWithoutLosingExistingPreferences() {
        val old = Codec.decodeFromString<AppSettings>("""{"theme":"DARK","snooze":25,"categories":["旅行"],"vendorConfirmed":true}""")
        assertEquals(AppLogo.C,old.logo)
        assertEquals("DARK",old.theme);assertEquals(25,old.snooze)
        assertEquals(listOf("旅行"),old.categories);assertTrue(old.vendorConfirmed)
        assertEquals(AppLogo.C,Codec.decodeFromString<AppSettings>("{}").logo)
    }
    @Test fun everyLogoRoundTripsAlongsideReminderPreferences() {
        for(logo in AppLogo.entries) {
            val settings = AppSettings(logo=logo,defaultStrong=true,allDayTime="08:30",tags=listOf("计划"))
            assertEquals(settings,Codec.decodeFromString<AppSettings>(Codec.encodeToString(settings)))
        }
    }
    @Test fun unknownBackupLogoIsRejectedInsteadOfSilentlyDiscardingTheChoice() {
        assertThrows(SerializationException::class.java) { Codec.decodeFromString<AppSettings>("""{"logo":"F"}""") }
    }
    @Test fun backupRestoreKeepsLogoAndPreferencesButRequiresFreshDevicePermissionGuidance() {
        val source=AppSettings(logo=AppLogo.E,theme="DARK",vendorConfirmed=true,vendorConfirmationDevice="old phone",permissionGuidesSeen=listOf("ALARM","NOTIFICATION"))
        val restored=source.forBackupRestore()
        assertEquals(AppLogo.E,restored.logo);assertEquals("DARK",restored.theme)
        assertFalse(restored.vendorConfirmed);assertEquals("",restored.vendorConfirmationDevice)
        assertTrue(restored.permissionGuidesSeen.isEmpty())
        val old=Codec.decodeFromString<AppSettings>("""{"vendorConfirmed":true}""")
        assertTrue(old.permissionGuidesSeen.isEmpty());assertEquals("",old.vendorConfirmationDevice)
    }
}
