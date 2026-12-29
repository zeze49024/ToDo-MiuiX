package cn.local.todo.ui

import kotlin.math.roundToInt

/** Same discrete value for pointer, keyboard, accessibility and both materials. */
internal fun snappedSliderValue(value: Float,range: ClosedFloatingPointRange<Float>,steps: Int): Float {
    require(steps>=0 && range.endInclusive>range.start)
    val bounded=if(value.isFinite()) value.coerceIn(range) else range.start
    if(steps==0) return bounded
    val intervals=steps+1
    val index=((bounded-range.start)/(range.endInclusive-range.start)*intervals).roundToInt().coerceIn(0,intervals)
    return (range.start+(range.endInclusive-range.start)*index/intervals).coerceIn(range)
}
