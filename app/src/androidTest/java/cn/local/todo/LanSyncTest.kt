package cn.local.todo

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.reminder.*
import cn.local.todo.sync.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import javax.net.ssl.*

@RunWith(AndroidJUnit4::class) class LanSyncTest {
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private lateinit var a: TodoRepository;private lateinit var b: TodoRepository
    private lateinit var before: AppSettings
    @Before fun setup()=runBlocking<Unit> {
        before=c.app.settings.get()
        fun repo()=TodoRepository(c,Room.inMemoryDatabaseBuilder(c,TodoDatabase::class.java).build(),c.app.settings).also { it.scheduler=ReminderScheduler(c,it) }
        a=repo();b=repo();a.initialize();b.initialize()
    }
    @After fun cleanup()=runBlocking<Unit> { a.db.close();b.db.close();c.app.settings.set(before) }
    private fun task(title: String="同步事项")=TaskContent(title,kind=TimeKind.NONE,reminders=emptyList())
    private suspend fun synchronize(choices: Map<String,Resolution> = emptyMap(),keys: Set<String>?=null): SyncPlan {
        val sa=SyncStore(a);val sb=SyncStore(b);val left=sa.snapshot("b");val right=sb.snapshot("a")
        val selected=keys?:left.records.filter { it.kind==SyncKind.TASK && !it.deleted }.map { it.key }.toSet()
        val x=sa.scope(left,selected);val y=sb.scope(right,selected)
        val p=SyncPlanner(x,y,(x.records+y.records).map { it.key }.toSet(),SyncMode.BOTH).plan(choices)
        sb.apply(p,false,"a",sb.stamp(right));sa.apply(p,true,"b",sa.stamp(left))
        val afterA=sa.snapshot("b");val afterB=sb.snapshot("a");sa.checkpoint("b",afterB,p.considered);sb.checkpoint("a",afterA,p.considered)
        return p
    }
    @Test fun importPreservesPinChecklistAndDoesNotReplayPastReminders()=runBlocking {
        val id=a.create(TaskContent("历史提醒",date="2020-01-01",time="09:00",checklist=listOf(CheckItem(text="子项",done=true))))
        a.pin(setOf(id),true);synchronize()
        val row=b.dao.occurrences().single();assertTrue(row.pinned);assertTrue(row.task().checklist.single().done)
        assertTrue(b.dao.pendingAlive().isEmpty());assertEquals("历史提醒",row.task().title)
    }
    @Test fun attachmentAcquisitionIsLocalMetadataAndReceivingDoesNotRewriteExistingUnknownOrigins()=runBlocking {
        val source=java.io.File(c.cacheDir,"lan-origin-${newId()}.txt").apply {writeText("来源测试-"+newId())}
        val attachment=AttachmentStore(c).import(android.net.Uri.fromFile(source));source.delete()
        try {
            a.create(task().copy(attachments=listOf(attachment)));a.dao.put(AttachmentOrigin(attachment.id,"LOCAL",System.currentTimeMillis()))
            synchronize()
            assertEquals("LOCAL",a.dao.attachmentOrigins().single().source)
            assertEquals("LAN",b.dao.attachmentOrigins().single().source)
            assertEquals(attachment,b.dao.occurrences().single().task().attachments.single())
            synchronize();assertEquals(1,b.dao.attachmentOrigins().size)
        } finally { AttachmentStore(c).file(attachment).delete() }
    }
    @Test fun newFutureReminderUsesReceiverLocalOccurrenceId()=runBlocking {
        val future=java.time.ZonedDateTime.now().plusDays(1)
        a.create(TaskContent("未来提醒",date=future.toLocalDate().toString(),time=future.toLocalTime().withNano(0).toString()))
        synchronize();val o=b.dao.open().single()
        assertTrue(b.dao.pendingAlive().any { it.occurrenceId==o.id });assertTrue(b.dao.pendingAlive().all { it.fireAt>System.currentTimeMillis() })
    }
    @Test fun importIsIdempotentAndRejectsStalePreview()=runBlocking {
        a.create(task());val p=synchronize();val store=SyncStore(b);val stamp=store.stamp(store.snapshot("a"));val before=b.dao.occurrences()
        assertFalse(store.apply(p,false,"a",stamp));assertEquals(before,b.dao.occurrences())
        val left=SyncStore(a).snapshot("b");val right=store.snapshot("a");val next=SyncPlan(mode=SyncMode.BOTH,local=emptyList(),remote=emptyList(),considered=emptySet())
        b.create(task("预览后的编辑"))
        try { store.apply(next,false,"a",store.stamp(right));fail() } catch(e: IllegalArgumentException) { assertTrue(e.message!!.contains("数据发生变化")) }
        assertEquals(2,b.dao.occurrences().size)
    }
    @Test fun sameTitleNeverDeduplicatesAndSharedIdsRemainStable()=runBlocking {
        a.create(task());b.create(task());synchronize()
        assertEquals(2,b.dao.open().size)
        val target=b.dao.open().first { it.definitionId==a.dao.open().single().definitionId }
        a.pin(setOf(a.dao.open().single().id),true);synchronize()
        assertEquals(target.id,b.dao.occurrences().first { it.definitionId==target.definitionId }.id)
        assertTrue(b.dao.occurrence(target.id)!!.pinned)
    }
    @Test fun deletionStaysOpaqueAfterPermanentErasureAndPropagatesToTrash()=runBlocking {
        val id=a.create(task("删除后不能留存秘密内容"));synchronize();val key="TASK:${a.dao.occurrence(id)!!.definitionId}|undated"
        a.state(id,TaskState.DELETED);a.eraseTrash(setOf(id))
        val s=SyncStore(a).snapshot("b");assertTrue(s.map()[key]!!.deleted)
        assertFalse(a.dao.syncMeta().joinToString { it.value }.contains("删除后不能留存秘密内容"))
        synchronize(keys=setOf(key));assertEquals("DELETED",b.dao.occurrences().single().state);assertEquals(1,b.dao.trash().size)
    }
    @Test fun stoppedRuleRemainsStoppedAfterSyncAndRestore()=runBlocking {
        val tomorrow=java.time.LocalDate.now().plusDays(1)
        val id=a.create(TaskContent("停止未来重复",date=tomorrow.toString(),repeat=RepeatRule(RepeatKind.DAILY,count=2)))
        synchronize();a.state(id,TaskState.DELETED,true)
        val deletes=SyncStore(a).snapshot("b").records.filter { it.kind==SyncKind.TASK && it.deleted }.map { it.key }.toSet()
        synchronize(keys=deletes);assertFalse(b.dao.definitions().single().active)
        b.restoreTrash(setOf(b.dao.trash().first().occurrenceId));assertFalse(b.dao.definitions().single().active)
    }
    @Test fun missingAttachmentRejectsTransactionWithoutPartialWrites()=runBlocking {
        val file=File(c.cacheDir,"lan-attachment-source.txt").apply { writeText("附件内容") }
        val attachment=AttachmentStore(c).import(android.net.Uri.fromFile(file));a.create(task().copy(attachments=listOf(attachment)))
        val sa=SyncStore(a);val sb=SyncStore(b);val left=sa.snapshot("b");val right=sb.snapshot("a");val keys=left.records.filter { it.kind==SyncKind.TASK }.map { it.key }.toSet()
        val x=sa.scope(left,keys);val p=SyncPlanner(x,sb.scope(right,keys),x.records.map { it.key }.toSet(),SyncMode.SEND).plan(emptyMap())
        AttachmentStore(c).file(attachment).delete()
        try { sb.apply(p,false,"a",sb.stamp(right));fail() } catch(e: IllegalArgumentException) {}
        assertTrue(b.dao.definitions().isEmpty());assertTrue(b.dao.occurrences().isEmpty());file.delete();Unit
    }
    @Test fun futureGeneratedOccurrencesHaveSameSyncIdentityDespiteDifferentLocalIds()=runBlocking {
        val tomorrow=java.time.LocalDate.now().plusDays(1)
        a.create(TaskContent("重复",date=tomorrow.toString(),repeat=RepeatRule(RepeatKind.DAILY,count=3)))
        val first=SyncStore(a).snapshot("b").records.first { it.kind==SyncKind.TASK }
        synchronize(keys=setOf(first.key));b.reconcile()
        val left=SyncStore(a).snapshot("b");val right=SyncStore(b).snapshot("a")
        assertEquals(left.records.filter { it.kind==SyncKind.TASK }.map { it.key }.toSet(),right.records.filter { it.kind==SyncKind.TASK }.map { it.key }.toSet())
        assertNotEquals(a.dao.occurrences().first().id,b.dao.occurrences().first().id)
    }
    @Test fun pairedDeviceRememberAndForgetDoNotTouchTasks()=runBlocking {
        a.create(task());val s=SyncStore(a);s.remember(SavedPeer("a".repeat(64),"平板"));assertEquals("平板",s.peers().single().name)
        s.forget("a".repeat(64));assertTrue(s.peers().isEmpty());assertEquals(1,a.dao.open().size)
    }
    @Test fun groupKeepBothPreservesPeerUnselectedMemberships()=runBlocking {
        val name=before.categories.first()
        val id=b.create(task("未选中但在对方分组内").copy(category=name))
        val store=SyncStore(b);val before=store.snapshot("a")
        val group=before.records.first { it.group==GroupValue(false,name) }
        val local=group.copy(group=GroupValue(false,"本机改名"))
        val plan=SyncPlanner(SyncSnapshot(listOf(local)),SyncSnapshot(listOf(group)),setOf(group.key),SyncMode.BOTH).plan(mapOf(group.key to Resolution.BOTH))
        store.apply(plan,false,"a",store.stamp(before))
        assertTrue(b.dao.occurrence(id)!!.category.startsWith(name+"（副本"))
        assertEquals(1,b.dao.open().size);assertTrue(b.settings.get().categories.contains("本机改名"))
    }
    @Test fun groupDeletionMovesTasksToUnclassifiedWithoutDeletingThem()=runBlocking {
        val name=before.categories.first();val id=b.create(task().copy(category=name))
        val store=SyncStore(b);val snapshot=store.snapshot("a");val group=snapshot.records.first { it.group==GroupValue(false,name) }
        val plan=SyncPlan(mode=SyncMode.SEND,local=emptyList(),remote=listOf(SyncRecord(SyncKind.GROUP,group.id,deleted=true)),considered=setOf(group.key))
        store.apply(plan,false,"a",store.stamp(snapshot))
        assertEquals("OPEN",b.dao.occurrence(id)!!.state);assertEquals("",b.dao.occurrence(id)!!.category);assertFalse(b.settings.get().categories.contains(name))
    }
    @Test fun groupRenameKeepsSyncIdentityAndDoesNotModifyTaskFingerprint()=runBlocking {
        val name=before.categories.first();a.create(task().copy(category=name))
        val store=SyncStore(a);val old=store.snapshot("b");val group=old.records.first { it.group==GroupValue(false,name) };val task=old.records.first { it.kind==SyncKind.TASK }
        a.updateGroup(false,name,"稳定身份改名测试")
        val next=store.snapshot("b");assertEquals(group.id,next.records.first { it.group?.name=="稳定身份改名测试" }.id)
        assertEquals(task.hash(),next.map()[task.key]!!.hash())
    }
    @Test fun systemTlsMutualIdentityAndStreamingRejectTamperedBlob()=runBlocking {
        val ia=LanIdentity(c,"lan-test-client-tls");val ib=LanIdentity(c,"lan-test-server-tls")
        val server=ib.ssl().serverSocketFactory.createServerSocket(0) as SSLServerSocket;server.needClientAuth=true
        val file=File(c.cacheDir,"lan-tls.txt").apply { writeText("加密流式附件") };val received=File(c.cacheDir,"lan-received.txt")
        try {
            val receiver=async(Dispatchers.IO) { val socket=server.accept() as SSLSocket;socket.soTimeout=10000;socket.startHandshake();LanWire(socket).use { w ->
                assertEquals(ia.id,w.peerId);val b=w.receive<BlobInfo>("BLOB");w.receiveFile(received,b.size,b.hash) {};assertEquals(file.readText(),received.readText());w.send("RESULT",true)
                val bad=w.receive<BlobInfo>("BLOB");var rejected=false
                try { w.receiveFile(received,bad.size,bad.hash) {} } catch(e: IllegalArgumentException) { rejected=true }
                w.send("REJECTED",rejected)
            } }
            withContext(Dispatchers.IO) { val socket=ia.ssl().socketFactory.createSocket("127.0.0.1",server.localPort) as SSLSocket;socket.soTimeout=10000;socket.startHandshake();LanWire(socket).use { w -> assertEquals(ib.id,w.peerId);w.send("BLOB",BlobInfo(sha256(file),file.length()));w.sendFile(file,file.length()) {};assertTrue(w.receive<Boolean>("RESULT"));w.send("BLOB",BlobInfo("0".repeat(64),file.length()));w.sendFile(file,file.length()) {};assertTrue(w.receive<Boolean>("REJECTED")) } }
            withTimeout(15000) { receiver.await() }
        } finally { server.close();file.delete();received.delete() }
    }
}
