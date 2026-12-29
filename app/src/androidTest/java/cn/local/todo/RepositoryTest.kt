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
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.time.*
import java.util.zip.*

@RunWith(AndroidJUnit4::class) class RepositoryTest {
    private lateinit var c: Context;private lateinit var db: TodoDatabase;private lateinit var repo: TodoRepository
    @Before fun setup() = runBlocking {
        c=ApplicationProvider.getApplicationContext();db=Room.inMemoryDatabaseBuilder(c,TodoDatabase::class.java).build()
        repo=TodoRepository(c,db,SettingsStore(c));repo.scheduler=ReminderScheduler(c,repo);repo.initialize()
    }
    @After fun close() { db.close() }
    private fun task(title: String="测试")=TaskContent(title,date=LocalDate.now(ZoneId.of("Asia/Shanghai")).plusDays(1).toString(),time="09:00")
    @Test fun organizationEditsPreserveHistoryRulesAndScheduledEvents()=runBlocking {
        val oldSettings=repo.settings.get()
        try {
            repo.settings.update { it.copy(categories=it.categories+"改名测试",tags=it.tags+"标签测试") }
            val id=repo.create(task().copy(category="改名测试",tags=listOf("标签测试"),repeat=RepeatRule(RepeatKind.DAILY,count=3)))
            repo.state(id,TaskState.COMPLETED)
            val events=repo.dao.events();val before=repo.dao.occurrences().associateBy { it.id }
            repo.updateGroup(false,"改名测试","新的分组")
            assertTrue(repo.dao.occurrences().all { it.category=="新的分组" && it.task().category=="新的分组" })
            assertTrue(repo.dao.definitions().all { it.task().category=="新的分组" })
            repo.updateGroup(true,"标签测试",null)
            assertTrue(repo.dao.occurrences().all { it.task().tags.isEmpty() })
            repo.updateGroup(false,"新的分组",null)
            assertTrue(repo.dao.occurrences().all { it.category.isEmpty() && it.version==before[it.id]!!.version && it.state==before[it.id]!!.state && it.ended==before[it.id]!!.ended })
            assertEquals(events.sortedBy { it.id },repo.dao.events().sortedBy { it.id })
        } finally { repo.settings.set(oldSettings) }
    }
    @Test fun completionCancelsOnlyOneOccurrenceAndUndoRestoresFuturePoints()=runBlocking {
        val first=repo.create(task().copy(repeat=RepeatRule(RepeatKind.DAILY,count=3)))
        assertEquals(3,repo.dao.open().size)
        repo.state(first,TaskState.COMPLETED);assertEquals(2,repo.dao.open().size)
        assertTrue(repo.dao.events().filter { it.occurrenceId==first }.all { it.state=="CANCELLED" })
        repo.state(first,TaskState.OPEN);assertEquals(3,repo.dao.open().size)
        assertTrue(repo.dao.pending().any { it.occurrenceId==first && it.version==3 })
    }
    @Test fun onlyThisEditDoesNotRewriteNextInstance()=runBlocking {
        val id=repo.create(task().copy(repeat=RepeatRule(RepeatKind.DAILY,count=2)))
        repo.edit(id,task("本期修改"),false)
        assertEquals("本期修改",repo.dao.occurrence(id)!!.task().title)
        assertEquals("测试",repo.dao.open().first { it.id!=id }.task().title)
        assertTrue(repo.dao.events().filter { it.occurrenceId==id && it.version==1 }.all { it.state=="CANCELLED" })
    }
    @Test fun editFuturePreservesCompletedHistory()=runBlocking {
        val id=repo.create(task().copy(repeat=RepeatRule(RepeatKind.DAILY,count=3)))
        repo.state(id,TaskState.COMPLETED)
        val next=repo.dao.open().minBy { it.date!! }
        repo.edit(next.id,next.task().copy(title="新的规则"),true)
        assertEquals("测试",repo.dao.occurrence(id)!!.task().title)
        assertTrue(repo.dao.open().all { it.task().title=="新的规则" })
    }
    @Test fun snoozeKeepsDeadlineAndPausesEscalationButNotOtherPoints()=runBlocking {
        val id=repo.create(task().copy(overdueMinutes=30,reminders=listOf(ReminderPoint(),ReminderPoint(beforeMinutes=10))))
        val before=repo.dao.occurrence(id)!!;repo.snooze(id,60)
        assertEquals(before.due,repo.dao.occurrence(id)!!.due)
        assertEquals(2,repo.dao.pending().count { it.occurrenceId==id && it.kind=="POINT" })
        val snooze=repo.dao.pending().single { it.kind=="SNOOZE" };assertNotNull(snooze.elapsedAt)
        assertTrue(repo.dao.pending().single { it.kind=="OVERDUE" }.fireAt>repo.dao.occurrence(id)!!.snoozeUntil!!)
        repo.pause(id);assertTrue(repo.dao.occurrence(id)!!.paused);assertFalse(repo.dao.pending().any { it.occurrenceId==id })
    }
    @Test fun chineseSearchIsSubstringAndIncludesNotes()=runBlocking {
        repo.create(task("提交日报").copy(note="检查季度预算"));repo.create(task("买牛奶"))
        val results=repo.dao.observe(q="季度").first()
        assertEquals("提交日报",results.single().task().title)
    }
    @Test fun backupRestoresAttachmentsAndRecreatesOnlyFutureEvents()=runBlocking {
        val file=File(c.cacheDir,"test-source.txt").apply { writeText("附件独立副本") }
        val attachment=AttachmentStore(c).import(Uri.fromFile(file));file.delete()
        val id=repo.create(task().copy(attachments=listOf(attachment)))
        val backup=File(c.cacheDir,"test.todopack");val manager=BackupManager(c,repo)
        manager.export(Uri.fromFile(backup));repo.state(id,TaskState.COMPLETED)
        val prepared=manager.prepare(Uri.fromFile(backup));AttachmentStore(c).file(attachment).writeText("损坏的旧副本");manager.restore(prepared)
        assertEquals("OPEN",repo.dao.occurrence(id)!!.state)
        assertEquals("附件独立副本",AttachmentStore(c).file(attachment).readText())
        assertTrue(repo.dao.pending().all { it.fireAt>System.currentTimeMillis() });backup.delete();Unit
    }
    @Test fun rejectsZipSlipWithoutChangingDatabase()=runBlocking {
        repo.create(task());val file=File(c.cacheDir,"bad.todopack")
        ZipOutputStream(file.outputStream()).use { it.putNextEntry(ZipEntry("../escape"));it.write("bad".toByteArray());it.closeEntry() }
        try { BackupManager(c,repo).prepare(Uri.fromFile(file));fail("Expected validation failure") } catch(e:IllegalArgumentException) { } catch(e:java.util.zip.ZipException) { }
        assertEquals(1,repo.dao.open().size);assertFalse(File(c.cacheDir,"escape").exists());file.delete();Unit
    }
    @Test fun detectsTamperedBackupBeforeReplacement()=runBlocking {
        repo.create(task());val manager=BackupManager(c,repo);val good=File(c.cacheDir,"good.todopack");val bad=File(c.cacheDir,"tampered.todopack")
        manager.export(Uri.fromFile(good))
        ZipInputStream(good.inputStream()).use { input -> ZipOutputStream(bad.outputStream()).use { out -> while(true) {
            val e=input.nextEntry?:break;out.putNextEntry(ZipEntry(e.name));if(e.name=="data.json") out.write("{}".toByteArray()) else input.copyTo(out);out.closeEntry()
        } } }
        try { manager.prepare(Uri.fromFile(bad));fail("Expected hash failure") } catch(e:IllegalArgumentException) { }
        assertEquals(1,repo.dao.open().size);good.delete();bad.delete();Unit
    }
    @Test fun chineseSubstringSearchAcrossTenThousandOccurrences()=runBlocking {
        db.withTransaction {
            repeat(1000) { series ->
                val template=task("项目 $series").copy(note="核对中文预算")
                val def=Definition(newId(),Codec.encodeToString(template));repo.dao.put(def)
                repeat(10) { index -> repo.dao.put(Occurrence.create(def,template.copy(title="项目 $series 第 $index 期"),"$index")) }
            }
        }
        val begin=android.os.SystemClock.elapsedRealtime()
        val result=repo.dao.observe(q="项目 999 第 9 期").first()
        val elapsed=android.os.SystemClock.elapsedRealtime()-begin
        assertEquals(1,result.size);assertEquals(1000,repo.dao.observe(q="中文预算").first().size)
        File(c.getExternalFilesDir(null),"qa-search.txt").writeText("1000 definitions / 10000 occurrences; Chinese substring search: $elapsed ms; bounded result 1000 rows")
    }
    @Test fun stopFutureUsesOriginalPeriodAfterOnlyThisWasRescheduled()=runBlocking {
        val id=repo.create(task().copy(repeat=RepeatRule(RepeatKind.DAILY,count=3)))
        val original=repo.dao.occurrence(id)!!
        repo.edit(id,original.task().copy(date=LocalDate.parse(original.date).plusYears(1).toString()),false)
        repo.state(id,TaskState.DELETED,true)
        assertTrue(repo.dao.open().isEmpty())
        assertFalse(repo.dao.definitions().single().active)
    }
    @Test fun interruptedRestoreRebuildsFutureEventsBeforeClearingJournal()=runBlocking {
        val id=repo.create(task())
        db.withTransaction { repo.dao.clearEvents();repo.dao.put(RestoreSettings(data=Codec.encodeToString(repo.settings.get()))) }
        repo.initialize()
        assertTrue(repo.dao.pending().any { it.occurrenceId==id })
        assertNull(repo.dao.restoreSettings())
    }
    @Test fun calendarRevisionCancelsFutureAutomaticPeriodsAndPreservesHistory()=runBlocking {
        val first=repo.create(task().copy(repeat=RepeatRule(RepeatKind.WORKDAY,count=3)))
        repo.state(first,TaskState.COMPLETED)
        val second=repo.dao.open().minBy { it.date!! }
        val old=WorkCalendar.default2026()
        val dates=setOf(repo.dao.occurrence(first)!!.date!!,second.date!!)
        val revised=old.copy(version="测试更新",holidays=old.holidays+dates,working=old.working-dates)
        assertTrue(repo.calendarRemovals(revised).any { it.id==second.id })
        repo.importCalendar(revised)
        assertEquals("COMPLETED",repo.dao.occurrence(first)!!.state)
        assertEquals("DELETED",repo.dao.occurrence(second.id)!!.state)
        assertFalse(repo.dao.pendingAlive().any { it.occurrenceId==second.id })
        repo.importCalendar(old)
        assertEquals("OPEN",repo.dao.occurrence(second.id)!!.state)
        assertTrue(repo.dao.pendingAlive().any { it.occurrenceId==second.id })
    }
}
