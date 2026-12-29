package cn.local.todo.data

import cn.local.todo.domain.Codec
import org.junit.Assert.*
import org.junit.Test

class MaterialSettingsTest {
    @Test fun migrate202SettingsAndRoundTripBothStyles() {
        val old=Codec.decodeFromString<AppSettings>("""{"theme":"DARK","material":"FROSTED","tags":["read"],"snooze":15}""")
        assertTrue(old.os4 && old.blur && old.smooth)
        val next=old.copy(os4=false,blur=false,smooth=false)
        val restored=Codec.decodeFromString<AppSettings>(Codec.encodeToString(next))
        assertEquals(next,restored)
        assertEquals(listOf("read"),restored.tags)
        assertEquals("DARK",restored.theme)
        assertEquals(15,restored.snooze)
    }

    @Test fun existingInstallDefaultsToLiquidWithoutLosingPreferences() {
        val old=Codec.decodeFromString<AppSettings>("""{"theme":"DARK","snooze":25,"logo":"E","categories":["旅行"],"featureGuideVersion":1}""")
        assertEquals(GlassMaterial.LIQUID,old.material)
        assertEquals("DARK",old.theme);assertEquals(25,old.snooze)
        assertEquals(AppLogo.E,old.logo);assertEquals(listOf("旅行"),old.categories)
        assertEquals(1,old.featureGuideVersion)
        assertEquals(GlassMaterial.LIQUID,AppSettings().material)
    }
    @Test fun materialChoicePersistsIndependentlyOfDisplayModeAndBackupRestore() {
        for(material in GlassMaterial.entries) for(mode in listOf("SYSTEM","LIGHT","DARK")) {
            val value=AppSettings(material=material,theme=mode,liveUpdates=false)
            val restored=Codec.decodeFromString<AppSettings>(Codec.encodeToString(value)).forBackupRestore()
            assertEquals(material,restored.material);assertEquals(mode,restored.theme)
            assertFalse(restored.liveUpdates)
        }
    }
    @Test fun oldAndroidForcesFrostedWithoutChangingOtherPreferences() {
        val settings=AppSettings(material=GlassMaterial.LIQUID,theme="DARK",snooze=30,categories=listOf("旅行"),liveUpdates=false)
        for(sdk in 29..32) {
            val normalized=settings.forSdk(sdk)
            assertEquals(GlassMaterial.FROSTED,normalized.material)
            assertEquals(settings.copy(material=GlassMaterial.FROSTED),normalized)
            // A restored preference is normalized by the same rule.
            val restored=Codec.decodeFromString<AppSettings>(Codec.encodeToString(settings)).forBackupRestore().forSdk(sdk)
            assertEquals(GlassMaterial.FROSTED,restored.material)
        }
        for(sdk in 33..37) for(material in GlassMaterial.entries) {
            val chosen=settings.copy(material=material)
            assertEquals(chosen,chosen.forSdk(sdk))
        }
    }

}
