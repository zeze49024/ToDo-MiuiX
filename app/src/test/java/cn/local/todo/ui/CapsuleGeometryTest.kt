package cn.local.todo.ui

import org.junit.Assert.*
import org.junit.Test

class CapsuleGeometryTest {
    private val calendar=CapsuleGeometry(64f,4f,2,false)
    @Test fun twoOptionTabsUseActualCentersAndBoundaries() {
        assertEquals(0,calendar.indexAt(36f));assertEquals(1,calendar.indexAt(100f))
        assertEquals(0,calendar.indexAt(67.9f));assertEquals(1,calendar.indexAt(68f))
        assertEquals(0f,calendar.positionAt(36f),.001f);assertEquals(1f,calendar.positionAt(100f),.001f)
    }
    @Test fun draggingBetweenCalendarTabsProducesContinuousPositions() {
        assertEquals(.25f,calendar.positionAt(52f),.001f)
        assertEquals(.5f,calendar.positionAt(68f),.001f)
        assertEquals(.75f,calendar.positionAt(84f),.001f)
    }
    @Test fun bottomBarRetainsItsThreeDestinations() {
        val bar=CapsuleGeometry(100f,4f,3,false)
        for(index in 0..2) {
            val x=54f+index*100f
            assertEquals(index,bar.indexAt(x));assertEquals(index.toFloat(),bar.positionAt(x),.001f)
        }
        assertEquals(1.5f,bar.positionAt(204f),.001f)
    }
    @Test fun rtlMirrorsBothPressedTabAndContinuousDrag() {
        val rtl=calendar.copy(rtl=true)
        assertEquals(1,rtl.indexAt(36f));assertEquals(0,rtl.indexAt(100f))
        assertEquals(.75f,rtl.positionAt(52f),.001f)
        assertEquals(.25f,rtl.positionAt(84f),.001f)
    }
    @Test fun horizontalOvershootClampsWithoutInventingAnotherDestination() {
        for(geometry in listOf(calendar,calendar.copy(rtl=true))) {
            assertTrue(geometry.indexAt(-1000f) in 0..1);assertTrue(geometry.indexAt(1000f) in 0..1)
            assertEquals(if(geometry.rtl) 1f else 0f,geometry.positionAt(-1000f),.001f)
            assertEquals(if(geometry.rtl) 0f else 1f,geometry.positionAt(1000f),.001f)
        }
    }
    @Test fun releaseSnapsToNearestTabAndClampsCancelledOvershoot() {
        assertEquals(0,calendar.destination(.49f));assertEquals(1,calendar.destination(.51f))
        assertEquals(0,calendar.destination(-3f));assertEquals(1,calendar.destination(9f))
    }
    @Test fun releaseOutsideVerticalToleranceDoesNotCommit() {
        assertTrue(calendar.releaseInside(-24f,48f,24f));assertTrue(calendar.releaseInside(72f,48f,24f))
        assertFalse(calendar.releaseInside(-24.1f,48f,24f));assertFalse(calendar.releaseInside(72.1f,48f,24f))
    }
    @Test(expected=IllegalArgumentException::class) fun invalidGeometryFailsBeforePointerDivision() {
        CapsuleGeometry(0f,4f,2,false)
    }
}
