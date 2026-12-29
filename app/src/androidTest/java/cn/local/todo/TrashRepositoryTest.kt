package cn.local.todo

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.reminder.*
import cn.local.todo.widget.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.time.*

@RunWith(AndroidJUnit4::class) class TrashRepositoryTest {
    private lateinit var c: Context;private lateinit var db: TodoDatabase;private lateinit var repo: TodoRepository
    @Before fun setup()=runBlocking<Unit> {
        c=ApplicationProvider.getApplicationContext();db=Room.inMemoryDatabaseBuilder(c,TodoDatabase::class.java).build()
        repo=TodoRepository(c,db,SettingsStore(c));repo.scheduler=ReminderScheduler(c,repo);repo.initialize()
    }
    @After fun close() { db.close() }
    private fun task()=TaskContent("回收站测试",date=LocalDate.now(ZoneId.of("Asia/Shanghai")).plusDays(1).toString(),time="15:00",note="原备注",category="工作",tags=listOf("重要"),checklist=listOf(CheckItem(id="a",text="子项",done=true)))
    @Test fun restoresAllThreeStatesAndExactContentPinAndCompletionTime()=runBlocking<Unit> {
        for(state in listOf(TaskState.OPEN,TaskState.COMPLETED,TaskState.SKIPPED)) {
            val id=repo.create(task());if(state!=TaskState.OPEN) repo.state(id,state);repo.pin(setOf(id),true)
            val before=repo.dao.occurrence(id)!!;repo.state(id,TaskState.DELETED)
            val entry=repo.dao.trash(id)!!;assertEquals(before,entry.before());assertEquals(TrashPolicy.RETENTION,entry.expiresAt-entry.deletedAt)
            assertTrue(repo.dao.eventsForOccurrence(id).all { it.state=="CANCELLED" })
            repo.state(id,TaskState.DELETED);assertEquals(entry,repo.dao.trash(id))
            assertEquals(1,repo.restoreTrash(setOf(id)))
            assertEquals(before.copy(version=before.version+2),repo.dao.occurrence(id));assertNull(repo.dao.trash(id))
            assertEquals(state==TaskState.OPEN,repo.dao.pendingAlive().any { it.occurrenceId==id })
        }
    }
    @Test fun restoringPastDeadlineDoesNotReplayHistoricalReminders()=runBlocking<Unit> {
        val id=repo.create(task().copy(date=LocalDate.now(ZoneId.of("Asia/Shanghai")).minusDays(1).toString(),overdueMinutes=30))
        repo.state(id,TaskState.DELETED);repo.restoreTrash(setOf(id))
        val item=repo.dao.occurrence(id)!!;assertEquals("OPEN",item.state);assertTrue(item.due!!<System.currentTimeMillis())
        assertTrue(repo.dao.pendingAlive().all { it.fireAt>System.currentTimeMillis() })
        assertTrue(repo.dao.eventsForOccurrence(id).any { it.version==item.version && it.state=="MISSED" })
    }
    @Test fun restoreDoesNotReactivateStoppedRepeatRule()=runBlocking<Unit> {
        val id=repo.create(task().copy(repeat=RepeatRule(RepeatKind.DAILY,count=3)))
        val defId=repo.dao.occurrence(id)!!.definitionId;repo.state(id,TaskState.DELETED,true)
        assertEquals(3,repo.dao.trash().size);assertFalse(repo.dao.definition(defId)!!.active)
        repo.restoreTrash(setOf(id));repo.reconcile()
        assertFalse(repo.dao.definition(defId)!!.active);assertEquals(1,repo.dao.open().size);assertEquals(2,repo.dao.trash().size)
    }
    @Test fun batchDeletionAndFutureEditBothCaptureSnapshots()=runBlocking<Unit> {
        val id=repo.create(task().copy(repeat=RepeatRule(RepeatKind.DAILY,count=4)))
        val rows=repo.dao.occurrences().sortedBy { it.occurrenceKey }
        repo.batchState(setOf(id),TaskState.DELETED);assertEquals(rows.first(),repo.dao.trash(id)!!.before())
        repo.edit(rows[1].id,rows[1].task().copy(title="未来新安排"),true)
        assertTrue(rows.drop(2).all { repo.dao.trash(it.id)?.before()==it })
    }
    @Test fun expiredRecordsCannotRestoreAndErasureDoesNotRegenerateRepeatPeriod()=runBlocking<Unit> {
        val id=repo.create(task().copy(repeat=RepeatRule(RepeatKind.DAILY,count=3)))
        val before=repo.dao.occurrence(id)!!;repo.state(id,TaskState.DELETED)
        val e=repo.dao.trash(id)!!;repo.dao.put(e.copy(deletedAt=e.deletedAt-TrashPolicy.RETENTION,expiresAt=e.expiresAt-TrashPolicy.RETENTION))
        assertEquals(0,repo.restoreTrash(setOf(id)))
        assertEquals(1,repo.purgeExpiredTrash());assertNull(repo.dao.occurrence(id));assertNull(repo.dao.trash(id))
        assertTrue(repo.dao.eventsForOccurrence(id).isEmpty());assertFalse(repo.dao.logs().any { it.occurrenceId==id })
        assertTrue(before.occurrenceKey in repo.dao.retiredKeys(before.definitionId))
        repo.reconcile();assertEquals(2,repo.dao.occurrences().size);assertFalse(repo.dao.occurrences().any { it.occurrenceKey==before.occurrenceKey })
    }
    @Test fun statisticsAreGlobalExcludeTrashAndCountMoreThanOneThousand()=runBlocking<Unit> {
        val task=task().copy(kind=TimeKind.NONE,date=null,reminders=emptyList())
        db.withTransaction { repeat(1005) { val d=Definition(newId(),Codec.encodeToString(task));repo.dao.put(d);repo.dao.put(Occurrence.create(d,task,"undated")) } }
        val past=repo.create(task().copy(date=LocalDate.now(ZoneId.of("Asia/Shanghai")).minusDays(1).toString()))
        val done=repo.create(task());repo.state(done,TaskState.COMPLETED)
        assertEquals(PersonalCounts(1006,1,1),repo.dao.observePersonalCounts(System.currentTimeMillis()).first())
        repo.state(done,TaskState.DELETED);repo.state(past,TaskState.DELETED)
        assertEquals(PersonalCounts(1005,0,0),repo.dao.observePersonalCounts(System.currentTimeMillis()).first())
        repo.restoreTrash(setOf(done,past));assertEquals(PersonalCounts(1006,1,1),repo.dao.observePersonalCounts(System.currentTimeMillis()).first())
    }
    @Test fun backupRoundtripPreservesTrashAbsoluteExpiryAndOriginalState()=runBlocking<Unit> {
        val id=repo.create(task());repo.pin(setOf(id),true);repo.state(id,TaskState.COMPLETED);val before=repo.dao.occurrence(id)!!
        repo.state(id,TaskState.DELETED);val entry=repo.dao.trash(id)!!
        val file=File(c.cacheDir,"trash-roundtrip.todopack");val manager=BackupManager(c,repo)
        try {
            manager.export(Uri.fromFile(file));assertTrue(BackupStatusStore(c).lastSuccess()>0)
            repo.restoreTrash(setOf(id));manager.restore(manager.prepare(Uri.fromFile(file)))
            assertEquals(entry,repo.dao.trash(id));assertEquals(1,repo.restoreTrash(setOf(id)))
            val restored=repo.dao.occurrence(id)!!;assertEquals(before.content,restored.content);assertEquals(before.ended,restored.ended);assertTrue(restored.pinned);assertEquals("COMPLETED",restored.state)
        } finally { file.delete() }
    }
    @Test fun permanentErasureProtectsSharedAttachmentsAndScrubsInternalRollbackAndUndo()=runBlocking<Unit> {
        val source=File(c.cacheDir,"trash-shared.txt").apply { writeText("共享附件-"+newId()) }
        val attachment=AttachmentStore(c).import(Uri.fromFile(source));source.delete()
        val one=repo.create(task().copy(attachments=listOf(attachment)));val two=repo.create(task().copy(title="保留另一项",attachments=listOf(attachment)))
        val before=repo.dao.occurrence(one)!!
        val rollback=File(c.filesDir,"restore-rollback.json")
        rollback.writeText(Codec.encodeToString(BackupData(definitions=repo.dao.definitions(),occurrences=repo.dao.occurrences(),calendars=repo.dao.calendars(),logs=repo.dao.logs(),settings=repo.settings.get())))
        WidgetStore(c).saveUndo(99991,WidgetUndo(before,before.version+1,0))
        repo.state(one,TaskState.DELETED);repo.eraseTrash(setOf(one))
        assertTrue(AttachmentStore(c).file(attachment).exists());assertNull(repo.dao.occurrence(one));assertNotNull(repo.dao.occurrence(two))
        assertFalse(Codec.decodeFromString<BackupData>(rollback.readText()).occurrences.any { it.id==one })
        assertFalse(c.getSharedPreferences("desktop-widgets-v2",Context.MODE_PRIVATE).contains("undo:99991"))
        repo.state(two,TaskState.DELETED);repo.eraseTrash(setOf(two))
        assertFalse(AttachmentStore(c).file(attachment).exists());assertTrue(repo.dao.erasureJobs().isEmpty());rollback.delete()
    }
    @Test fun legacyDeletedRowsDoNotBecomeRecoverableAndInvalidActionsCannotReviveThem()=runBlocking<Unit> {
        val id=repo.create(task());val old=repo.dao.occurrence(id)!!;repo.dao.put(old.copy(state="DELETED"))
        assertTrue(repo.dao.trash().isEmpty());assertEquals(0,repo.restoreTrash(setOf(id)))
        repo.state(id,TaskState.OPEN);repo.snooze(id,10);repo.edit(id,task().copy(title="不应更新"),false)
        assertEquals(old.copy(state="DELETED"),repo.dao.occurrence(id))
    }
    @Test fun versionOneBackupRemainsImportableWithoutCreatingLegacyTrash()=runBlocking<Unit> {
        val id=repo.create(task());val data=BackupData(formatVersion=1,definitions=repo.dao.definitions(),occurrences=repo.dao.occurrences(),calendars=repo.dao.calendars(),logs=repo.dao.logs(),settings=repo.settings.get())
        val content=File(c.cacheDir,"legacy-data.json").apply { writeText(Codec.encodeToString(data).replace(",\"trash\":[],\"retired\":[]","")) }
        val archive=File(c.cacheDir,"legacy-trash-test.todopack")
        try {
            java.util.zip.ZipOutputStream(archive.outputStream()).use { zip->
                zip.putNextEntry(java.util.zip.ZipEntry("manifest.json"));zip.write(Codec.encodeToString(BackupManifest(version=1,dataSha256=sha256(content),attachments=emptyMap())).toByteArray());zip.closeEntry()
                zip.putNextEntry(java.util.zip.ZipEntry("data.json"));zip.write(content.readBytes());zip.closeEntry()
            }
            repo.state(id,TaskState.DELETED)
            val manager=BackupManager(c,repo);manager.restore(manager.prepare(Uri.fromFile(archive)))
            assertEquals("OPEN",repo.dao.occurrence(id)!!.state);assertTrue(repo.dao.trash().isEmpty())
        } finally { content.delete();archive.delete() }
    }

}
