package cn.local.todo

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.focus.*
import kotlinx.coroutines.*
import org.junit.Test
import org.junit.Assert.*
import java.io.File

/** Run prepare, kill the application process externally, then run verify after the alarm. */
class FocusProcessRecoveryTest {
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private val marker get()=File(c.cacheDir,"focus-process-test-token")
    @Test fun prepareTimerForExternalProcessKill()=runBlocking<Unit> {
        val manager=c.app.focus;manager.stop();manager.acknowledge();val now=manager.now()
        val state=FocusEngine.begin(FocusState(),FocusPreferences(work=1,rounds=2),now,newId()).copy(goal=12000,remaining=12000)
        marker.writeText(state.token)
        c.app.database.dao().put(FocusTimerRow(payload=Codec.encodeToString(state)));manager.reconcile()
        assertEquals(FocusStatus.RUNNING,manager.current().status)
    }
    @Test fun verifyAlarmRecoveredAfterProcessDeath()=runBlocking<Unit> {
        val manager=c.app.focus;val token=marker.readText()
        try {
            withTimeout(20000) {while(manager.current().phase!=FocusPhase.SHORT) delay(100)}
            val record=c.app.database.dao().focusRecords().single {it.id==token}.record()
            assertTrue(record.completed);assertEquals(12000L,record.duration);assertEquals(FocusPhase.SHORT,manager.current().phase);assertEquals(1,manager.current().done);assertEquals(FocusStatus.RUNNING,manager.current().status)
        } finally {
            manager.stop();manager.acknowledge();val keep=c.app.database.dao().focusRecords().filterNot {it.id==token}
            c.app.database.dao().clearFocusRecords();keep.forEach {c.app.database.dao().put(it)};marker.delete()
        }
    }
}
