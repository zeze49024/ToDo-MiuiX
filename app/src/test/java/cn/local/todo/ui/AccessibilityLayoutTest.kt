package cn.local.todo.ui

import org.junit.Assert.*
import org.junit.Test

class AccessibilityLayoutTest {
    @Test fun cardColumnsAdaptWithoutShrinkingLargeText() {
        assertEquals(2,cardColumns(448f,1f));assertEquals(1,cardColumns(448f,2f))
        assertEquals(3,cardColumns(800f,1f));assertEquals(2,cardColumns(800f,2f))
        assertEquals(1,cardColumns(280f,3f))
    }
}
