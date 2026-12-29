package cn.local.todo

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.reminder.ReminderScheduler
import cn.local.todo.sync.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Test
import org.junit.Assert.*
import java.io.File

/** Launch the server runner on one emulator and client runner on the other; actual TLS and file IO. */
class LanTwoDeviceTest {
    @Test fun exchangeSelectedTasksAndAttachmentsBetweenDevices()=runBlocking<Unit> {
        val args=InstrumentationRegistry.getArguments();val role=args.getString("syncRole")?:return@runBlocking
        val c=ApplicationProvider.getApplicationContext<Context>()
        val db=Room.inMemoryDatabaseBuilder(c,TodoDatabase::class.java).build()
        val repo=TodoRepository(c,db,c.app.settings).also { it.scheduler=ReminderScheduler(c,it) }
        repo.initialize()
        val cancelTransfer=args.getString("syncCancel")=="true"
        val missingSource=args.getString("syncMissing")=="true"
        val original=File(c.cacheDir,"lan-$role.txt").apply { if(cancelTransfer) outputStream().use { out -> repeat(256) { out.write(ByteArray(65536) { ((it+if(role=="server") 1 else 2)%251).toByte() }) };out.write(newId().toByteArray()) } else writeText("来自 $role 的附件 · ${newId()}") }
        val attachment=AttachmentStore(c).import(android.net.Uri.fromFile(original))
        repo.create(TaskContent("设备 $role 的待办",kind=TimeKind.NONE,reminders=emptyList(),attachments=listOf(attachment),checklist=listOf(CheckItem(text="核对同步",done=true))))
        val controller=LanSyncController(c,repo)
        val seenCodes=mutableSetOf<String>()
        var switchedLanguage=false
        val reject=args.getString("syncReject")=="true"
        val decisions=launch(Dispatchers.IO) {
            controller.state.collect { ui -> when(ui.stage) {
                SyncStage.PAIR -> if(seenCodes.add(ui.code)) {
                    assertEquals(6,ui.code.length)
                    File(c.getExternalFilesDir(null),"lan-code-$role.txt").writeText(ui.code)
                    if(role=="server") {
                        controller.decide(true)
                        assertEquals(SyncStage.PAIR,controller.state.value.stage)
                        assertTrue(controller.state.value.localPairConfirmed)
                    } else {
                        withTimeout(15000) { controller.state.first { it.peerPairConfirmed } }
                        assertEquals(SyncStage.PAIR,controller.state.value.stage)
                        assertFalse(controller.state.value.localPairConfirmed)
                        assertTrue(controller.state.value.available.isEmpty())
                        delay(800)
                        assertEquals(SyncStage.PAIR,controller.state.value.stage)
                        controller.decide(!reject)
                    }
                }
                SyncStage.SELECT -> controller.choose(ui.available.filterNot { it.deleted }.map { it.key }.toSet())
                SyncStage.CONFLICTS -> controller.resolve(ui.conflicts.associate { it.key to Resolution.BOTH })
                SyncStage.PREVIEW -> {if(missingSource && role=="server") AttachmentStore(c).file(attachment).delete();controller.decide(true)}
                SyncStage.TRANSFER -> {
                    if(args.getString("qaSwitchLanguage")=="true" && !switchedLanguage) {
                        switchedLanguage=true
                        val language=if(role=="server") cn.local.todo.i18n.AppLanguage.TRADITIONAL else cn.local.todo.i18n.AppLanguage.ENGLISH
                        InstrumentationRegistry.getInstrumentation().runOnMainSync {cn.local.todo.i18n.Localizer.select(language)}
                        assertEquals(language,cn.local.todo.i18n.Localizer.choice)
                    }
                    if(cancelTransfer && role=="server" && ui.transfer?.phase==TransferPhase.RECEIVE && ui.transfer?.attachments==true && ui.transfer!!.bytes>0) controller.cancelSession()
                }
                else -> {}
            } }
        }
        try {
            controller.start()
            val ready=withTimeout(30000) { controller.state.first { it.invitation!=null || it.stage==SyncStage.ERROR } }
            assertNotEquals(ready.message,SyncStage.ERROR,ready.stage)
            if(role=="server") File(c.getExternalFilesDir(null),"lan-invitation.txt").writeText(ready.invitation!!.text())
            else {
                val encoded=requireNotNull(args.getString("syncInvite"))
                val invite=Invitation.parse(String(android.util.Base64.decode(encoded,android.util.Base64.NO_WRAP),Charsets.UTF_8))
                controller.connect(invite,SyncMode.BOTH,true)
            }
            val done=withTimeout(180000) { controller.state.first { it.stage in listOf(SyncStage.DONE,SyncStage.ERROR,SyncStage.CANCELLED) } }
            suspend fun history(count: Int): List<SyncHistory> {
                withTimeout(15000) {while(repo.dao.syncHistory().size<count || repo.dao.syncHistory().any {it.record().active})delay(50)}
                val entries=repo.dao.syncHistory().map {it.record()}
                File(c.getExternalFilesDir(null),"v201-history-$role.json").writeText(Codec.encodeToString(entries))
                return entries
            }
            if(missingSource) {
                assertEquals(SyncStage.ERROR,done.stage)
                val record=history(1).single()
                assertEquals(if(role=="server") HistoryOutcome.FAILED else HistoryOutcome.INTERRUPTED,record.outcome)
                assertFalse(record.localCommitted);assertEquals(1,repo.dao.open().size)
                File(c.getExternalFilesDir(null),"lan-missing-$role.txt").writeText("PASS: missing source file rejects synchronization; failure/interruption recorded separately; no task writes")
                return@runBlocking
            }
            if(cancelTransfer) {
                assertEquals(if(role=="server") SyncStage.CANCELLED else SyncStage.ERROR,done.stage)
                assertFalse(done.localCommitted);assertFalse(done.peerCommitted);assertEquals(1,repo.dao.open().size)
                assertEquals(if(role=="server") HistoryOutcome.CANCELLED else HistoryOutcome.INTERRUPTED,history(1).single().outcome)
                withTimeout(10000) { while(controller.state.value.stage!=SyncStage.IDLE) { delay(100);controller.reset() } }
                assertNotNull(controller.state.value.invitation)
                File(c.getExternalFilesDir(null),"lan-cancelled-$role.txt").writeText("PASS: interrupted attachment transfer; no task writes; reset preserves listening invitation")
                return@runBlocking
            }
            if(reject) {
                assertEquals(done.message,SyncStage.ERROR,done.stage)
                assertEquals(1,repo.dao.open().size);assertTrue(SyncStore(repo).peers().isEmpty())
                assertTrue(repo.dao.syncHistory().isEmpty())
                File(c.getExternalFilesDir(null),"lan-rejected-$role.txt").writeText("PASS: one side confirmed, other rejected; no selection, no new pairing, no task writes")
                return@runBlocking
            }
            assertEquals(done.message,SyncStage.DONE,done.stage)
            if(args.getString("qaSwitchLanguage")=="true") assertTrue("Locale switch must occur during transfer",switchedLanguage)
            val firstHistory=history(1).single();assertEquals(HistoryOutcome.SUCCESS,firstHistory.outcome)
            assertTrue(firstHistory.localCommitted);assertTrue(firstHistory.peerCommitted)
            assertEquals(1,firstHistory.sentFiles);assertEquals(1,firstHistory.receivedFiles)
            assertTrue(repo.dao.observeSyncHistoryChanges(firstHistory.id,100).first().any {it.direction=="RECEIVE" && it.kind=="TASK" && it.action=="新增"})
            assertTrue(done.localCommitted);assertTrue(done.peerCommitted)
            assertEquals(1,done.summary!!.sentFiles);assertEquals(1,done.summary!!.receivedFiles)
            assertEquals(1,done.summary!!.sent.tasks.added);assertEquals(1,done.summary!!.received.tasks.added)
            assertTrue(done.summary!!.sentBytes>0);assertTrue(done.summary!!.receivedBytes>0)
            assertEquals(2,repo.dao.open().size)
            repo.dao.open().forEach { o -> assertTrue(o.task().checklist.single().done);o.task().attachments.forEach { assertEquals(it.sha256,sha256(AttachmentStore(c).file(it))) } }
            assertEquals(1,SyncStore(repo).peers().size)
            // Reconnect without QR, edit one shared task on both ends, and preserve both versions.
            val shared=repo.dao.open().first { it.task().title=="设备 server 的待办" }
            repo.edit(shared.id,shared.task().copy(note="$role 的修改"),false)
            delay(250);controller.reset()
            if(role=="client") {
                delay(500)
                val encoded=requireNotNull(args.getString("syncInvite"))
                controller.connect(Invitation.parse(String(android.util.Base64.decode(encoded,android.util.Base64.NO_WRAP),Charsets.UTF_8)),SyncMode.BOTH,false)
            }
            val second=withTimeout(180000) { controller.state.first { it.stage==SyncStage.DONE || it.stage==SyncStage.ERROR } }
            assertEquals(second.message,SyncStage.DONE,second.stage)
            assertTrue(history(2).all {it.outcome==HistoryOutcome.SUCCESS})
            assertEquals(0,second.summary!!.sentFiles);assertEquals(0,second.summary!!.receivedFiles)
            assertEquals(3,repo.dao.open().size)
            assertEquals(setOf("client 的修改","server 的修改"),repo.dao.open().filter { it.task().title=="设备 server 的待办" }.map { it.task().note }.toSet())
            File(c.getExternalFilesDir(null),"lan-transfer-$role.txt").writeText("PASS: actual TLS, mutual certificates, bidirectional selections, both confirmations, 2 verified attachments; second session without QR, remembered peer, conflict keep-both, 3 tasks and both edits retained")
        } finally { decisions.cancel();controller.close();db.close();original.delete() }
    }
}
