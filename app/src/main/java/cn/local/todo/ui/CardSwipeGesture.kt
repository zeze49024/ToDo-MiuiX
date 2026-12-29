package cn.local.todo.ui

enum class CardSwipeAction { NONE, COMPLETE, OPEN_DETAILS }

/** Physical horizontal distance, never fling velocity. Mutations are committed only by release(). */
class CardSwipeGesture {
    var offset = 0f
        private set
    private var width = 0f
    private var leftThreshold = 0f
    private var hapticSent = false
    val ready get() = width > 0 && offset >= width / 3f

    fun begin(width: Float, leftThreshold: Float) {
        this.width = width.coerceAtLeast(0f)
        this.leftThreshold = leftThreshold.coerceAtLeast(1f)
        offset = 0f; hapticSent = false
    }

    /** True only on the first activation in this gesture; crossing back never commits a change. */
    fun drag(delta: Float): Boolean {
        if (!delta.isFinite()) return false
        offset = (offset + delta).coerceIn(-width, width)
        return if (ready && !hapticSent) { hapticSent = true; true } else false
    }

    fun release(): CardSwipeAction {
        val result = when {
            ready -> CardSwipeAction.COMPLETE
            width > 0 && offset <= -leftThreshold -> CardSwipeAction.OPEN_DETAILS
            else -> CardSwipeAction.NONE
        }
        cancel()
        return result
    }

    fun cancel() { offset = 0f; hapticSent = false }
}
