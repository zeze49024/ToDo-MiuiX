package cn.local.todo.ui

import org.junit.Assert.*
import org.junit.Test

class GlassPolicyTest {
    @Test fun lowMemoryAndLegacyFallbackNeverChangeTheSavedMaterialChoice() {
        for(material in cn.local.todo.data.GlassMaterial.entries) {
            for(sdk in 29..32) for(lowMemory in listOf(false,true))
                assertEquals(GlassRendering.SOLID,GlassPolicy.rendering(sdk,material,lowMemory))
        }
        assertEquals(GlassRendering.SOLID,GlassPolicy.rendering(33,cn.local.todo.data.GlassMaterial.LIQUID,true))
        assertEquals(GlassRendering.LIQUID,GlassPolicy.rendering(33,cn.local.todo.data.GlassMaterial.LIQUID,false))
        assertEquals(GlassRendering.FROSTED,GlassPolicy.rendering(37,cn.local.todo.data.GlassMaterial.FROSTED,true))
    }
    @Test fun android12LStaysOpaqueAndAndroid13KeepsGlass() {
        for(sdk in 29..32) assertTrue("API $sdk must hide the backdrop",GlassPolicy.solidBackground(sdk))
        for(sdk in 33..37) assertFalse("API $sdk retains modern glass",GlassPolicy.solidBackground(sdk))
    }
}
