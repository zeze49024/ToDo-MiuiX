package cn.local.todo.ui

/** Completion is independent of the app version; ordinary upgrades do not reset it. */
const val FEATURE_GUIDE_VERSION = 1
const val FEATURE_GUIDE_STEPS = 5

data class FeatureGuideProgress(val step: Int = 0, val watched: Set<Int> = emptySet()) {
    val ready: Boolean get() = step in watched
    val canConfirm: Boolean get() = step == FEATURE_GUIDE_STEPS - 1 &&
        (0 until FEATURE_GUIDE_STEPS).all { it in watched }
    fun finishStep() = copy(watched = watched + step)
    fun next() = if (ready && step < FEATURE_GUIDE_STEPS - 1) copy(step = step + 1) else this
}
