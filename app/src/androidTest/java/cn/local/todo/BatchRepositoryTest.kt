package cn.local.todo

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.reminder.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class BatchRepositoryTest {
    private lateinit var repo: TodoRepository
    private lateinit var db: TodoDatabase
    @Before fun setup() = runBlocking<Unit> {
        val context=ApplicationProvider.getApplicationContext<Context>()
        db=Room.inMemoryDatabaseBuilder(context,TodoDatabase::class.java).build()
        repo=TodoRepository(context,db,SettingsStore(context));repo.scheduler=ReminderScheduler(context,repo);repo.initialize()
    }
    @After fun clean() = runBlocking<Unit> {
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER IF EXISTS fail_batch")
        repo.batchState(repo.dao.open().map { it.id }.toSet(),TaskState.DELETED)
        db.close()
    }
    private fun task() = TaskContent("批量重复测试",date=LocalDate.now().plusDays(1).toString(),time="10:00",repeat=RepeatRule(RepeatKind.DAILY,count=4))
    @Test fun completesOnlySelectedPeriodsAndUndoRestoresTheirFutureReminders() = runBlocking<Unit> {
        val first=repo.create(task()); val rows=repo.dao.occurrences().sortedBy { it.occurrenceKey }
        val selected=rows.take(2).map { it.id }.toSet()
        val receipt=repo.batchState(selected,TaskState.COMPLETED)
        assertEquals(2,receipt.entries.size)
        assertTrue(repo.dao.occurrences().filter { it.id in selected }.all { it.state=="COMPLETED" })
        assertTrue(repo.dao.occurrences().filter { it.id !in selected }.all { it.state=="OPEN" && it.version==1 })
        assertTrue(repo.dao.events().filter { it.occurrenceId in selected }.all { it.state=="CANCELLED" })
        assertTrue(repo.dao.definition(repo.dao.occurrence(first)!!.definitionId)!!.active)
        assertEquals(2,repo.undoBatch(receipt))
        assertTrue(repo.dao.occurrences().all { it.state=="OPEN" })
        assertTrue(repo.dao.pending().filter { it.occurrenceId in selected }.all { it.version==3 })
    }
    @Test fun deleteDoesNotStopFutureRuleOrDeleteUnselectedPeriod() = runBlocking<Unit> {
        val first=repo.create(task()); val before=repo.dao.occurrences().associateBy { it.id }
        assertEquals(1,repo.batchState(setOf(first),TaskState.DELETED).entries.size)
        repo.reconcile()
        assertEquals("DELETED",repo.dao.occurrence(first)!!.state)
        assertTrue(repo.dao.occurrences().filter { it.id!=first }.all { it.state=="OPEN" && it.version==before[it.id]!!.version })
        assertTrue(repo.dao.definitions().single().active)
    }
    @Test fun databaseErrorRollsBackTheEntireBatch() = runBlocking<Unit> {
        repo.create(task());val rows=repo.dao.occurrences().sortedBy { it.occurrenceKey }
        val blocked=rows[1].id
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER fail_batch BEFORE UPDATE ON occurrences WHEN NEW.id='$blocked' AND NEW.state='COMPLETED' BEGIN SELECT RAISE(ABORT,'batch rollback test'); END")
        try { repo.batchState(rows.take(2).map { it.id }.toSet(),TaskState.COMPLETED);fail("Expected database failure") } catch(_: android.database.sqlite.SQLiteException) {}
        assertEquals(rows,repo.dao.occurrences().sortedBy { it.occurrenceKey })
        assertFalse(repo.dao.logs().any { it.action=="BATCH_COMPLETED" })
    }
    @Test fun undoPreservesChecklistEditsAndSkipsLaterStateChanges() = runBlocking<Unit> {
        val first=repo.create(task().copy(checklist=listOf(CheckItem(id="check",text="子任务"))))
        val second=repo.dao.open().first { it.id!=first }.id
        repo.snooze(first,30)
        val receipt=repo.batchState(setOf(first,second),TaskState.COMPLETED)
        repo.checklist(first,"check"); repo.state(second,TaskState.DELETED)
        assertEquals(1,repo.undoBatch(receipt))
        assertTrue(repo.dao.occurrence(first)!!.task().checklist.single().done)
        assertEquals("DELETED",repo.dao.occurrence(second)!!.state)
        assertTrue(repo.dao.pending().any { it.occurrenceId==first && it.kind=="SNOOZE" })
    }
    @Test fun bulkWorksAcrossSqliteParameterChunks() = runBlocking<Unit> {
        val content=TaskContent("大量待办",kind=TimeKind.NONE,reminders=emptyList())
        val ids=mutableSetOf<String>()
        db.withTransaction { repeat(1005) {
            val definition=Definition(newId(),Codec.encodeToString(content));val item=Occurrence.create(definition,content,"undated")
            repo.dao.put(definition);repo.dao.put(item);ids+=item.id
        } }
        assertEquals(1005,repo.batchState(ids,TaskState.COMPLETED).entries.size)
        assertTrue(repo.dao.occurrences().all { it.state=="COMPLETED" })
    }
}
