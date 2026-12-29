package cn.local.todo.ui

import cn.local.todo.data.GlassMaterial

enum class GlassRendering { SOLID, FROSTED, LIQUID }

/** Android 10-12L use opaque surfaces. Keep the API 33 boundary shared by app and widgets. */
object GlassPolicy {
    fun solidBackground(sdk: Int): Boolean = sdk < 33
    fun rendering(sdk: Int,material: GlassMaterial,lowMemory: Boolean): GlassRendering = when {
        solidBackground(sdk)->GlassRendering.SOLID
        material==GlassMaterial.FROSTED->GlassRendering.FROSTED
        lowMemory->GlassRendering.SOLID
        else->GlassRendering.LIQUID
    }
}
