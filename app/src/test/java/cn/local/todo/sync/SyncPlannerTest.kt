package cn.local.todo.sync

import cn.local.todo.domain.*
import org.junit.Test
import org.junit.Assert.*

class SyncPlannerTest {
    private fun task(id: String="rule",title: String="买牛奶",pinned: Boolean=false)=SyncRecord(SyncKind.TASK,"$id|undated",task=TaskValue(TaskContent(title,kind=TimeKind.NONE,reminders=emptyList()),definitionId=id,occurrenceKey="undated",pinned=pinned))
    private fun snap(vararg r: SyncRecord)=SyncSnapshot(r.toList())
    @Test fun independentSameTitleTasksRemainIndependent() {
        val a=task("a");val b=task("b")
        val p=SyncPlanner(snap(a),snap(b),setOf(a.key,b.key),SyncMode.BOTH)
        assertTrue(p.conflicts().isEmpty());assertEquals(listOf(b),p.plan(emptyMap()).local);assertEquals(listOf(a),p.plan(emptyMap()).remote)
    }
    @Test fun bothModificationsConflictRatherThanPickingNewestClock() {
        val a=task(title="本机");val b=task(title="对方").copy(task=task(title="对方").task!!.copy(created=9999999999999))
        val p=SyncPlanner(snap(a),snap(b),setOf(a.key),SyncMode.BOTH)
        assertEquals(1,p.conflicts().size);assertEquals(a,p.plan(mapOf(a.key to Resolution.LOCAL)).remote.single())
    }
    @Test fun oneChangedSinceCheckpointAutomaticallyWins() {
        val before=task();val a=task(title="修改")
        val p=SyncPlanner(SyncSnapshot(listOf(a),mapOf(a.key to SyncBase(before.hash(),before.hash()))),snap(before),setOf(a.key),SyncMode.BOTH)
        assertTrue(p.conflicts().isEmpty());assertEquals(a,p.plan(emptyMap()).remote.single())
    }
    @Test fun receiverModificationIsConflictInSendOnlyMode() {
        val a=task();val b=task(title="接收方编辑")
        val p=SyncPlanner(SyncSnapshot(listOf(a),mapOf(a.key to SyncBase(a.hash(),a.hash()))),snap(b),setOf(a.key),SyncMode.SEND)
        assertEquals(1,p.conflicts().size);assertTrue(p.plan(mapOf(a.key to Resolution.REMOTE)).local.isEmpty());assertTrue(p.plan(mapOf(a.key to Resolution.REMOTE)).remote.isEmpty())
    }
    @Test fun pinChangesAreDetectedWithoutVersionCounter() {
        val a=task();val b=task(pinned=true)
        assertNotEquals(a.hash(),b.hash())
        val p=SyncPlanner(SyncSnapshot(listOf(a),mapOf(a.key to SyncBase(a.hash(),a.hash()))),snap(b),setOf(a.key),SyncMode.BOTH)
        assertEquals(b,p.plan(emptyMap()).local.single())
    }
    @Test fun timestampsDoNotCreateFalseTaskConflicts() {
        val a=task();val b=a.copy(task=a.task!!.copy(created=123456))
        assertEquals(a.hash(),b.hash());assertTrue(SyncPlanner(snap(a),snap(b),setOf(a.key),SyncMode.BOTH).plan(emptyMap()).remote.isEmpty())
    }
    @Test fun sameNameGroupsOfDifferentTypesNeverMerge() {
        val a=SyncRecord(SyncKind.GROUP,"a",group=GroupValue(false,"生活"));val b=SyncRecord(SyncKind.GROUP,"b",group=GroupValue(true,"生活"))
        val p=SyncPlanner(snap(a),snap(b),setOf(a.key,b.key),SyncMode.BOTH).plan(emptyMap());assertTrue(p.aliases.isEmpty())
    }
    @Test fun sameTypeNameGroupsMergeAndTaskReferencesFollowAlias() {
        val a=SyncRecord(SyncKind.GROUP,"a",group=GroupValue(false,"生活"));val b=a.copy(id="b");val t=task().copy(task=task().task!!.copy(category="b"))
        val p=SyncPlanner(snap(a),snap(b,t),setOf(a.key,b.key,t.key),SyncMode.BOTH).plan(emptyMap())
        assertEquals("a",p.aliases["b"]);assertEquals("a",p.local.first { it.kind==SyncKind.TASK }.task!!.category)
    }
    @Test fun groupRenamePreservesIdentityAndCreatesConflictWhenBothRename() {
        val a=SyncRecord(SyncKind.GROUP,"g",group=GroupValue(false,"生活"));val b=a.copy(group=GroupValue(false,"旅行"))
        assertEquals(1,SyncPlanner(snap(a),snap(b),setOf(a.key),SyncMode.BOTH).conflicts().size)
    }
    @Test fun deleteVersusEditCreatesExplicitConflict() {
        val a=task();val deletion=SyncRecord(SyncKind.TASK,a.id,deleted=true)
        val p=SyncPlanner(snap(deletion),snap(task(title="已修改")),setOf(a.key),SyncMode.BOTH)
        assertEquals(1,p.conflicts().size);assertTrue(p.plan(mapOf(a.key to Resolution.LOCAL)).remote.single().deleted)
    }
    @Test fun unselectedRecordsNeverBecomePlanChanges() {
        val a=task("a");val b=task("b")
        val p=SyncPlanner(snap(a,b),snap(),setOf(a.key),SyncMode.BOTH).plan(emptyMap());assertEquals(listOf(a),p.remote)
    }
    @Test fun keepBothTaskCopiesUseNewSeriesIdentityAndAreDeterministic() {
        val a=task(title="本机");val b=task(title="对方")
        val x=SyncPlanner(snap(a),snap(b),setOf(a.key),SyncMode.BOTH,"operation").plan(mapOf(a.key to Resolution.BOTH))
        val y=SyncPlanner(snap(a),snap(b),setOf(a.key),SyncMode.BOTH,"operation").plan(mapOf(a.key to Resolution.BOTH))
        assertEquals(x,y);assertEquals(2,x.remote.size);assertNotEquals(a.id,x.local.single().id)
    }
    @Test fun intentionallyDifferentPairBaselineDoesNotRepeatConflict() {
        val a=task(title="本机");val b=task(title="对方")
        val p=SyncPlanner(SyncSnapshot(listOf(a),mapOf(a.key to SyncBase(a.hash(),b.hash()))),snap(b),setOf(a.key),SyncMode.BOTH)
        assertTrue(p.conflicts().isEmpty());assertTrue(p.plan(emptyMap()).remote.isEmpty())
    }
    @Test fun deletedRecordCannotCarryOldContent() {
        try { task().copy(deleted=true).validate();fail() } catch(e: IllegalArgumentException) {}
        SyncRecord(SyncKind.TASK,"opaque|undated",deleted=true).validate()
    }
    @Test fun attachmentTraversalAndOversizeAreRejected() {
        val a=Attachment(name="文件",mime="text/plain",size=1,sha256="a".repeat(64),path="../outside")
        try { task().let { it.copy(task=it.task!!.copy(task=it.task.task.copy(attachments=listOf(a)))) }.validate();fail() } catch(e: IllegalArgumentException) {}
        try { task().let { it.copy(task=it.task!!.copy(task=it.task.task.copy(attachments=listOf(a.copy(path=a.sha256,size=51L*1024*1024))))) }.validate();fail() } catch(e: IllegalArgumentException) {}
    }
    @Test fun pairingInvitationRejectsPublicAddressAndForeignLinks() {
        val invitation=Invitation(addresses=listOf("192.168.1.2"),port=4567,identity="a".repeat(64),token="b".repeat(64))
        assertEquals(invitation,Invitation.parse(invitation.text()))
        try { invitation.copy(addresses=listOf("8.8.8.8")).validate();fail() } catch(e: IllegalArgumentException) {}
        try { Invitation.parse("https://example.com");fail() } catch(e: IllegalArgumentException) {}
    }
    @Test fun pairingCodeBindsBothIdentitiesAndBothNonces() {
        val a=pairingCode("a","b","1","2");assertEquals(6,a.length);assertEquals(a,pairingCode("a","b","1","2"));assertNotEquals(a,pairingCode("a","c","1","2"))
    }
    @Test fun planDigestDoesNotDependOnSetOrMapInsertionOrder() {
        val a=SyncPlan(operation="op",mode=SyncMode.BOTH,local=emptyList(),remote=emptyList(),considered=linkedSetOf("TASK:a","TASK:b"),aliases=linkedMapOf("a" to "1","b" to "2"))
        val b=a.copy(considered=linkedSetOf("TASK:b","TASK:a"),aliases=linkedMapOf("b" to "2","a" to "1"))
        assertEquals(a,b);assertEquals(a.hash(),b.hash())
    }
    @Test fun erasingLastTaskCannotCopyItsRuleContentBackFromPeer() {
        val tomb=SyncRecord(SyncKind.TASK,"a|undated",deleted=true)
        val rule=SyncRecord(SyncKind.RULE,"a",rule=RuleValue(TaskContent("已永久删除的秘密",kind=TimeKind.NONE,reminders=emptyList())))
        val p=SyncPlanner(snap(tomb),snap(task("a"),rule),setOf(tomb.key,rule.key),SyncMode.BOTH).plan(mapOf(tomb.key to Resolution.LOCAL))
        assertTrue(p.local.isEmpty());assertEquals(listOf(tomb),p.remote)
    }
    @Test fun legacyQrCannotBypassMutualConfirmationInProtocolTwo() {
        val legacy=Invitation(protocol=1,addresses=listOf("192.168.1.2"),port=4567,identity="a".repeat(64),token="b".repeat(64))
        try { Invitation.parse(legacy.text());fail("Old handshake must not silently auto-confirm") } catch(e: IllegalArgumentException) { assertTrue(e.message!!.contains("beta2")) }
    }

}
