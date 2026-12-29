package cn.local.todo.ui

import org.junit.Assert.*
import org.junit.Test

class CardSwipeGestureTest {
    @Test fun crossingThresholdDoesNotCommitUntilRelease() {
        val gesture=CardSwipeGesture();gesture.begin(300f,56f)
        assertFalse(gesture.drag(99f));assertFalse(gesture.ready)
        assertTrue(gesture.drag(1f));assertTrue(gesture.ready)
        assertTrue(gesture.ready) // Holding the finger has no completion callback or state mutation.
        assertEquals(CardSwipeAction.COMPLETE,gesture.release())
        assertEquals(CardSwipeAction.NONE,gesture.release())
    }
    @Test fun returningBelowThresholdCancelsAndHapticOccursOncePerGesture() {
        val gesture=CardSwipeGesture();gesture.begin(300f,56f)
        assertTrue(gesture.drag(130f));assertFalse(gesture.drag(-60f));assertFalse(gesture.ready)
        assertFalse(gesture.drag(60f));assertTrue(gesture.ready)
        gesture.drag(-60f);assertEquals(CardSwipeAction.NONE,gesture.release())
        gesture.begin(300f,56f);assertTrue(gesture.drag(100f))
    }
    @Test fun cancellationNeverCompletesAndNewGestureStartsAtZero() {
        val gesture=CardSwipeGesture();gesture.begin(300f,56f);gesture.drag(220f)
        gesture.cancel();assertEquals(CardSwipeAction.NONE,gesture.release())
        gesture.begin(300f,56f);gesture.drag(30f)
        assertEquals(CardSwipeAction.NONE,gesture.release())
    }
    @Test fun thresholdAdaptsToWidthAndShortSwipesCannotComplete() {
        for(width in listOf(150f,300f,600f)) {
            val gesture=CardSwipeGesture();gesture.begin(width,56f);gesture.drag(width*.3f)
            assertEquals(CardSwipeAction.NONE,gesture.release())
            gesture.begin(width,56f);gesture.drag(width/3f)
            assertEquals(CardSwipeAction.COMPLETE,gesture.release())
        }
    }
    @Test fun leftSwipeStillOpensDetailsAndNoMeasuredWidthDoesNothing() {
        val gesture=CardSwipeGesture();gesture.begin(300f,56f);gesture.drag(-60f)
        assertEquals(CardSwipeAction.OPEN_DETAILS,gesture.release())
        gesture.begin(0f,56f);gesture.drag(100f);assertEquals(CardSwipeAction.NONE,gesture.release())
    }
}
