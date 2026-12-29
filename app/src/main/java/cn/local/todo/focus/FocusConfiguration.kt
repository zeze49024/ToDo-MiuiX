package cn.local.todo.focus

/** UI limits only: never apply to a persisted running timer or its plan. */
data class FocusValueRange(val min: Int,val max: Int,val step: Int=1) {
    init {require(min<max && step>0 && (max-min)%step==0)}
    val sliderSteps get()=(max-min)/step-1
    fun normalize(value: Int): Int {
        val bounded=value.coerceIn(min,max)
        return (min+((bounded-min+step/2)/step)*step).coerceIn(min,max)
    }
}

object FocusConfiguration {
    val work=FocusValueRange(5,120,5)
    val short=FocusValueRange(5,30,5)
    val long=FocusValueRange(5,60,5)
    val rounds=FocusValueRange(1,20)
    fun normalize(p: FocusPreferences)=p.copy(work=work.normalize(p.work),short=short.normalize(p.short),
        long=long.normalize(p.long),every=rounds.normalize(p.every),rounds=rounds.normalize(p.rounds))

    /** The final work round ends the group; it never adds a trailing rest. */
    fun plannedMinutes(p: FocusPreferences): Int {
        p.validate()
        val rests=p.rounds-1
        val longRests=rests/p.every
        return p.work*p.rounds+longRests*p.long+(rests-longRests)*p.short
    }
}
