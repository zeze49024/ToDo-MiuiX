package cn.local.todo

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.reminder.ReminderScheduler
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import java.io.File

class AttachmentCenterTest {
    private lateinit var c: Context;private lateinit var db: TodoDatabase;private lateinit var repo: TodoRepository;private lateinit var center: AttachmentCenter
    private val blobs=mutableListOf<File>()
    @Before fun setup()=runBlocking<Unit> {
        c=ApplicationProvider.getApplicationContext();db=Room.inMemoryDatabaseBuilder(c,TodoDatabase::class.java).build()
        repo=TodoRepository(c,db,SettingsStore(c));repo.scheduler=ReminderScheduler(c,repo);repo.initialize();center=AttachmentCenter(repo)
    }
    @After fun close() { db.close();blobs.forEach { it.delete() } }
    private fun attachment(name: String="文件.txt"): Attachment {
        val seed=File(c.cacheDir,newId()).apply {writeText("附件中心测试-"+newId())};val hash=sha256(seed)
        val file=File(AttachmentStore(c).root,hash);seed.renameTo(file);blobs+=file
        return Attachment(name=name,mime="text/plain",size=file.length(),sha256=hash,path=hash)
    }
    private suspend fun task(a: Attachment,title: String="测试待办")=repo.create(TaskContent(title,kind=TimeKind.NONE,reminders=emptyList(),attachments=listOf(a)))
    @Test fun inventoryMergesPhysicalFilesAndIncludesTrashAndUnknownLegacySources()=runBlocking<Unit> {
        val a=attachment();val one=task(a);val two=task(a.copy(id=newId()),"另一个待办");repo.state(two,TaskState.DELETED)
        val snapshot=center.snapshot();assertEquals(1,snapshot.files.size);assertEquals(a.size,snapshot.bytes)
        val row=snapshot.files.single();assertEquals(2,row.links.size);assertEquals(1,row.links.count {it.deleted});assertTrue(row.sources.single().contains("未知"))
        assertEquals(setOf(one),snapshot.targets.map {it.id}.toSet())
    }
    @Test fun removingSelectedReferencePreservesOtherTaskAndRestoresOriginalState()=runBlocking<Unit> {
        val a=attachment();val one=task(a);val two=task(a,"共享另一项");repo.state(one,TaskState.COMPLETED);repo.pin(setOf(one),true)
        val before=repo.dao.occurrence(one)!!;val key=center.snapshot().files.single().links.first {it.taskId==one}.key
        assertEquals(1,center.detach(setOf(key)));assertTrue(repo.dao.occurrence(one)!!.task().attachments.isEmpty())
        assertEquals(listOf(a),repo.dao.occurrence(two)!!.task().attachments);assertTrue(AttachmentStore(c).file(a).exists())
        val entry=repo.dao.attachmentBin().single();assertEquals(TrashPolicy.RETENTION,entry.expiresAt-entry.deletedAt)
        assertEquals(1,center.restore(setOf(entry.id)));assertEquals(before,repo.dao.occurrence(one));assertTrue(repo.dao.attachmentBin().isEmpty())
    }
    @Test fun taskTrashReferencesAreUpdatedTogetherAndCanRestoreWhileTaskRemainsDeleted()=runBlocking<Unit> {
        val a=attachment();val id=task(a);repo.state(id,TaskState.DELETED)
        val ref=center.snapshot().files.single().links.single();assertTrue(ref.deleted)
        center.detach(setOf(ref.key));assertTrue(repo.dao.trash(id)!!.before().task().attachments.isEmpty());assertTrue(repo.dao.occurrence(id)!!.task().attachments.isEmpty())
        center.restore(repo.dao.attachmentBin().map {it.id}.toSet());assertEquals("DELETED",repo.dao.occurrence(id)!!.state)
        repo.restoreTrash(setOf(id));assertEquals(listOf(a),repo.dao.occurrence(id)!!.task().attachments)
    }
    @Test fun erasedParentDoesNotEraseRetainedAttachmentAndCanReassociateWithoutRecreatingParent()=runBlocking<Unit> {
        val a=attachment();val id=task(a);center.detach(center.snapshot().files.single().links.map {it.key}.toSet())
        val bin=repo.dao.attachmentBin().single();repo.state(id,TaskState.DELETED);repo.eraseTrash(setOf(id))
        assertTrue(AttachmentStore(c).file(a).isFile);assertEquals(0,center.restore(setOf(bin.id)));assertEquals(1,repo.dao.attachmentBin().size)
        val target=repo.create(TaskContent("接收附件",kind=TimeKind.NONE,reminders=emptyList()))
        assertEquals(1,center.restore(setOf(bin.id),target));assertNull(repo.dao.occurrence(id));assertEquals(listOf(a),repo.dao.occurrence(target)!!.task().attachments)
    }
    @Test fun expiryCannotBeExtendedAndPermanentDeletionScrubsRollback()=runBlocking<Unit> {
        val a=attachment();val id=task(a);val start=System.currentTimeMillis()-TrashPolicy.RETENTION-1
        center.detach(center.snapshot().files.single().links.map {it.key}.toSet(),start)
        val bin=repo.dao.attachmentBin().single();assertTrue(center.snapshot().files.isEmpty());assertEquals(0,center.restore(setOf(bin.id)))
        val rollback=File(c.filesDir,"restore-rollback.json")
        val old=BackupData(definitions=listOf(Definition(newId(),Codec.encodeToString(TaskContent("旧快照",attachments=listOf(a))))),occurrences=emptyList(),calendars=emptyList(),logs=emptyList(),settings=AppSettings())
        rollback.writeText(Codec.encodeToString(old))
        try {
            assertEquals(1,center.erase(expiredOnly=true));assertFalse(AttachmentStore(c).file(a).exists());assertNotNull(repo.dao.occurrence(id))
            assertTrue(Codec.decodeFromString<BackupData>(rollback.readText()).definitions.single().task().attachments.isEmpty())
        } finally { rollback.delete() }
    }
    @Test fun permanentRemovalOfBinDoesNotDeleteSharedLiveFile()=runBlocking<Unit> {
        val a=attachment();val one=task(a);val two=task(a)
        center.detach(setOf(center.snapshot().files.single().links.first {it.taskId==one}.key))
        center.erase(repo.dao.attachmentBin().map {it.id}.toSet());assertTrue(AttachmentStore(c).file(a).isFile)
        assertEquals(listOf(a),repo.dao.occurrence(two)!!.task().attachments);assertTrue(repo.dao.occurrence(one)!!.task().attachments.isEmpty())
    }
    @Test fun backupRoundtripIncludesBinBytesAbsoluteExpiryAndRecordsRestoreAcquisition()=runBlocking<Unit> {
        val a=attachment();val id=task(a);repo.dao.put(AttachmentOrigin(a.id,"LOCAL",System.currentTimeMillis()))
        center.detach(center.snapshot().files.single().links.map {it.key}.toSet());val bin=repo.dao.attachmentBin().single()
        val f=File(c.cacheDir,"attachment-roundtrip-${newId()}.todopack");val manager=BackupManager(c,repo)
        try {
            manager.export(Uri.fromFile(f));val prepared=manager.prepare(Uri.fromFile(f));assertEquals(3,prepared.data.formatVersion);assertEquals(listOf(bin),prepared.data.attachmentBin)
            center.restore(setOf(bin.id));manager.restore(prepared);assertEquals(listOf(bin),repo.dao.attachmentBin());assertTrue(repo.dao.occurrence(id)!!.task().attachments.isEmpty())
            assertEquals("BACKUP",repo.dao.attachmentOrigins().single().source);assertEquals(1,center.restore(setOf(bin.id)))
        } finally { f.delete();File(c.filesDir,"restore-rollback.json").delete() }
    }
    @Test fun repeatingRuleReferenceIsExplicitAndRemovingOnePeriodDoesNotChangeFutureRule()=runBlocking<Unit> {
        val a=attachment();val id=repo.create(TaskContent("重复事项",date=java.time.LocalDate.now().plusDays(1).toString(),repeat=RepeatRule(RepeatKind.DAILY,count=2),reminders=emptyList(),attachments=listOf(a)))
        val before=repo.dao.occurrence(id)!!;val row=center.snapshot().files.single();assertEquals(3,row.links.size);assertEquals(1,row.links.count {it.template})
        center.detach(setOf(row.links.first {it.owner=="task:$id"}.key));assertTrue(repo.dao.occurrence(id)!!.task().attachments.isEmpty());assertEquals(listOf(a),repo.dao.definition(before.definitionId)!!.task().attachments)
    }
    @Test fun exportCopiesVerifiedFileBytesWithoutChangingReferences()=runBlocking<Unit> {
        val a=attachment();val id=task(a);val out=File(c.cacheDir,"export-${newId()}.txt")
        try { center.export(a,Uri.fromFile(out));assertEquals(a.sha256,sha256(out));assertEquals(listOf(a),repo.dao.occurrence(id)!!.task().attachments) } finally {out.delete()}
    }
    @Test fun restoreNeverSilentlyDiscardsOldFileWhenAnIdentifierHasBeenReused()=runBlocking<Unit> {
        val original=attachment();val id=task(original)
        center.detach(center.snapshot().files.single().links.map {it.key}.toSet());val bin=repo.dao.attachmentBin().single()
        val replacement=attachment().copy(id=original.id)
        repo.edit(id,repo.dao.occurrence(id)!!.task().copy(attachments=listOf(replacement)),false)
        var rejected=false;try {center.restore(setOf(bin.id))} catch(e: IllegalArgumentException) {rejected=true}
        assertTrue(rejected);assertEquals(listOf(bin),repo.dao.attachmentBin());assertEquals(listOf(replacement),repo.dao.occurrence(id)!!.task().attachments)
        assertTrue(AttachmentStore(c).file(original).exists())
    }
}
