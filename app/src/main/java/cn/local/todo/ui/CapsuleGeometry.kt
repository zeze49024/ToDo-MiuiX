package cn.local.todo.ui

import kotlin.math.floor
import kotlin.math.roundToInt

/** Coordinates shared by the two-option calendar and three-tab bottom bar. */
internal data class CapsuleGeometry(val itemPx: Float,val insetPx: Float,val count: Int,val rtl: Boolean) {
    init { require(itemPx>0f && count>0) }
    private fun logical(physical: Float)=if(rtl) count-1f-physical else physical
    fun indexAt(x: Float)=logical(floor((x-insetPx)/itemPx).coerceIn(0f,count-1f)).toInt()
    fun positionAt(x: Float)=logical(((x-insetPx)/itemPx-.5f).coerceIn(0f,count-1f))
    fun destination(position: Float)=position.roundToInt().coerceIn(0,count-1)
    fun releaseInside(y: Float,heightPx: Float,marginPx: Float)=y>=-marginPx && y<=heightPx+marginPx
}
