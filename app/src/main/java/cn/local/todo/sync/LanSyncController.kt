package cn.local.todo.sync

import cn.local.todo.i18n.tr

import android.content.Context
import android.os.Build
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.app
import androidx.room.withTransaction
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.io.File
import java.net.InetSocketAddress
import java.security.SecureRandom
import javax.net.ssl.*

enum class SyncStage { IDLE, CONNECTING, PAIR, SELECT, WAIT, CONFLICTS, PREVIEW, TRANSFER, DONE, ERROR, CANCELLED }
data class LanUi(val stage: SyncStage=SyncStage.IDLE,val message: String="",val invitation: Invitation?=null,
    val devices: List<LanDevice> = emptyList(),val peers: List<SavedPeer> = emptyList(),val peer: SavedPeer?=null,
    val code: String="",val localPairConfirmed: Boolean=false,val peerPairConfirmed: Boolean=false,val initiator: Boolean=false,val mode: SyncMode=SyncMode.BOTH,
    val available: List<SyncRecord> = emptyList(),val conflicts: List<SyncConflict> = emptyList(),
    val plan: SyncPlan?=null,val transferred: Long=0,val total: Long=0,
    val transfer: TransferStatus?=null,val summary: SyncSummary?=null,val localCommitted: Boolean=false,val peerCommitted: Boolean=false,
    val transferStartedAt: Long=0)
@Serializable data class Hello(val protocol: Int=2,val name: String,val nonce: String,val mode: SyncMode,val operation: String,val token: String?=null)
@Serializable data class PlanMessage(val choices: Map<String,Resolution>,val plan: SyncPlan)
@Serializable data class BlobInfo(val hash: String,val size: Long)

/** One foreground, explicitly accepted session; this listener never starts with Application startup. */
class LanSyncController(private val context: Context,private val repo: TodoRepository) {
    private val store=SyncStore(repo)
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val mutable=MutableStateFlow(LanUi())
    val state: StateFlow<LanUi> = mutable.asStateFlow()
    private var server: SSLServerSocket?=null
    private var wire: LanWire?=null
    private var discovery: LanDiscovery?=null
    private var job: Job?=null
    private var sessionJob: Job?=null
    @Volatile private var activeSocket: SSLSocket?=null
    @Volatile private var cancelled=false
    @Volatile private var writeStarted=false
    @Volatile private var backgroundInterrupted=false
    private var accept: CompletableDeferred<Boolean>?=null
    private var selected: CompletableDeferred<Set<String>>?=null
    private var resolutions: CompletableDeferred<Map<String,Resolution>>?=null
    private val identity by lazy { LanIdentity(context) }
    private val name="${Build.MANUFACTURER} ${Build.MODEL}".take(60)
    private var invitation: Invitation?=null
    @Volatile private var busy=false
    private val starting=java.util.concurrent.atomic.AtomicBoolean(false)
    private fun reserve(): Boolean=synchronized(this) { if(busy) false else { busy=true;true } }
    fun decide(value: Boolean) { if(accept?.complete(value)==true && mutable.value.stage==SyncStage.PAIR && value) mutable.update { it.copy(localPairConfirmed=true,message=if(it.peerPairConfirmed) tr("双方已确认配对码，正在继续…") else tr("本机已确认，等待对方确认配对码…")) } }
    fun choose(keys: Set<String>) { selected?.complete(keys) }
    fun resolve(choices: Map<String,Resolution>) { resolutions?.complete(choices) }
    fun forget(id: String) { scope.launch { if(!busy) { store.forget(id);mutable.update { it.copy(peers=store.peers()) } } } }
    fun start() { if(server!=null || !starting.compareAndSet(false,true)) return;job=scope.launch {
        try {
            val addresses=lanAddresses();require(addresses.isNotEmpty()) { tr("请连接同一 Wi-Fi、热点或局域网；访客网络可能禁止设备互访") }
            val listener=(identity.ssl().serverSocketFactory.createServerSocket(0) as SSLServerSocket).apply {
                needClientAuth=true;enabledProtocols=supportedProtocols.filter { it in listOf("TLSv1.3","TLSv1.2") }.toTypedArray()
            }
            server=listener
            val token=ByteArray(32).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
            val invite=Invitation(addresses=addresses,port=listener.localPort,identity=identity.id,token=token);invitation=invite
            mutable.value=LanUi(invitation=invite,peers=store.peers(),message=tr("双方打开此页面后连接，每次接收都需要确认。"))
            discovery=LanDiscovery(context,{ device -> mutable.update { it.copy(devices=(it.devices.filterNot { d -> d.invitation.identity==device.invitation.identity }+device).sortedBy { d -> d.name }) } },{ lost -> mutable.update { it.copy(devices=it.devices.filterNot { d -> d.name==lost }) } }).also { runCatching { it.start(name,invite) } }
            while(isActive) {
                val socket=listener.accept() as SSLSocket
                if(!reserve()) { socket.close();continue }
                prepareSession();activeSocket=socket
                sessionJob=scope.launch { runSession(socket,false,null,null) }
            }
        } catch(e: Exception) { if(isActive && !busy) fail(e);starting.set(false) }
    } }
    fun connect(invite: Invitation,mode: SyncMode,qr: Boolean) {
        if(!reserve()) return
        prepareSession()
        sessionJob=scope.launch {
            mutable.update { it.copy(stage=SyncStage.CONNECTING,message=tr("正在连接选中的设备…"),initiator=true,mode=mode) }
            try {
                invite.validate();require(invite.identity!=identity.id) { tr("这是本机二维码，请扫描另一台设备") }
                var connection: SSLSocket?=null
                for(address in invite.addresses) {
                    currentCoroutineContext().ensureActive()
                    val socket=identity.ssl().socketFactory.createSocket() as SSLSocket
                    activeSocket=socket
                    try { socket.connect(InetSocketAddress(address,invite.port),8000);connection=socket;break } catch(e: Exception) { socket.close();currentCoroutineContext().ensureActive() }
                }
                val socket=requireNotNull(connection) { tr("设备无法连接，请检查同一局域网、网络隔离及双方页面是否保持打开") }
                runSession(socket,true,invite,if(qr) invite.token else null,mode)
            } catch(e: Exception) { if(!cancelled) fail(e);busy=false }
        }
    }
    private suspend fun confirmation(stage: SyncStage,message: String): Boolean {
        activeSocket?.soTimeout=10*60*1000
        val deferred=CompletableDeferred<Boolean>();accept=deferred
        mutable.update { it.copy(stage=stage,message=message) }
        return try { withTimeout(10*60*1000L) { deferred.await() } } finally { accept=null }
    }
    private suspend fun confirmPair(transport: LanWire,message: String)=coroutineScope {
        val local=CompletableDeferred<Boolean>();accept=local
        mutable.update { it.copy(stage=SyncStage.PAIR,localPairConfirmed=false,peerPairConfirmed=false,message=message) }
        try {
            val remote=async(Dispatchers.IO) {
                val yes=transport.receive<Boolean>("ACCEPT")
                mutable.update { it.copy(peerPairConfirmed=yes,message=if(!yes) tr("对方取消了配对") else if(it.localPairConfirmed) tr("双方已确认配对码，正在继续…") else tr("对方已确认，请你核对配对码后确认。")) }
                if(!yes) local.complete(false)
                yes
            }
            val yes=withTimeout(10*60*1000L) { local.await() }
            transport.send("ACCEPT",yes)
            require(yes) { tr("已取消配对") }
            mutable.update { it.copy(localPairConfirmed=true,message=if(it.peerPairConfirmed) tr("双方已确认配对码，正在继续…") else tr("本机已确认，等待对方确认配对码…")) }
            require(remote.await()) { tr("对方取消了配对") }
        } catch(e: Exception) { transport.close();throw e } finally { accept=null }
    }
    private suspend fun selection(snapshot: SyncSnapshot,peer: String): Set<String> {
        val deferred=CompletableDeferred<Set<String>>();selected=deferred
        val available=snapshot.records.filter { r -> (r.kind==SyncKind.GROUP && !r.deleted || r.kind==SyncKind.TASK && !r.deleted) || (r.deleted && snapshot.bases[r.key]!=null) }
        mutable.update { it.copy(stage=SyncStage.SELECT,available=available,message=tr("选择本机要发送的内容。删除记录必须单独勾选。")) }
        return try { withTimeout(10*60*1000L) { deferred.await().also { keys -> require(keys.all { k -> available.any { it.key==k } }) } } } finally { selected=null }
    }
    private suspend fun runSession(socket: SSLSocket,client: Boolean,target: Invitation?,token: String?,mode: SyncMode=SyncMode.BOTH) {
        var committed=false
        var history: SyncHistory?=null
        var failure: Exception?=null
        suspend fun checkpointHistory() {
            val saved=history?:return
            val ui=mutable.value;val summary=ui.summary
            history=saved.copy(localCommitted=ui.localCommitted,peerCommitted=ui.peerCommitted,writeStarted=writeStarted,
                sentFiles=summary?.sentFiles?:0,receivedFiles=summary?.receivedFiles?:0,sentBytes=summary?.sentBytes?:0,receivedBytes=summary?.receivedBytes?:0)
            repo.dao.put(history!!.row())
        }
        suspend fun historyPlan(plan: SyncPlan,own: SyncSnapshot,other: SyncSnapshot) {
            val id=history?.id?:return
            val sent=SyncHistoryPolicy.changes(id,if(client) plan.remote else plan.local,other,plan.aliases,"SEND")
            val received=SyncHistoryPolicy.changes(id,if(client) plan.local else plan.remote,own,plan.aliases,"RECEIVE",sent.size)
            repo.db.withTransaction {repo.dao.putHistoryChanges(sent+received)}
        }
        try {
            socket.soTimeout=20000;socket.enabledProtocols=socket.supportedProtocols.filter { it in listOf("TLSv1.3","TLSv1.2") }.toTypedArray();socket.startHandshake()
            val transport=LanWire(socket);wire=transport
            if(target!=null) require(transport.peerId==target.identity) { tr("设备身份不匹配，请重新配对") }
            val own=Hello(name=name,nonce=newId(),mode=mode,operation=newId(),token=token)
            val other: Hello
            if(client) { transport.send("HELLO",own);other=transport.receive("HELLO") } else { other=transport.receive("HELLO");transport.send("HELLO",own) }
            require(other.protocol==2) { tr("请将双方应用升级到 V1.1.0-beta2 或更高版本后重新连接") }
            require(other.name.length in 1..60 && other.nonce.length==36 && other.operation.length==36)
            if(!client && other.token!=null) require(other.token==invitation?.token) { tr("配对二维码已过期，请重新扫描") }
            val peer=SavedPeer(transport.peerId,other.name)
            val trusted=store.peer(peer.id)!=null
            val sessionMode=if(client) mode else other.mode
            val operation=if(client) own.operation else other.operation
            val code=if(client) pairingCode(identity.id,peer.id,own.nonce,other.nonce) else pairingCode(peer.id,identity.id,other.nonce,own.nonce)
            mutable.update { it.copy(peer=peer,code=code,initiator=client,mode=sessionMode) }
            confirmPair(transport,if(trusted) tr("已配对设备也需要双方确认本次配对码。") else tr("请核对两台设备显示的六位配对码一致，再各自点击确认。"))
            store.remember(peer)
            val full=store.snapshot(peer.id);val expected=store.stamp(full)
            val chosen=if(client || sessionMode==SyncMode.BOTH) selection(full,peer.id) else emptySet()
            // Selecting a group explicitly sends its member tasks; dependencies are shown in preview.
            val expanded=chosen.toMutableSet()
            chosen.filter { it.startsWith("GROUP:") }.forEach { key -> val g=key.removePrefix("GROUP:");full.records.filter { it.task?.category==g || g in it.task?.tags.orEmpty() }.forEach { expanded+=it.key } }
            mutable.update { it.copy(stage=SyncStage.WAIT,message=tr("等待对方选择内容…")) }
            val offer: SyncOffer
            if(client) { transport.send("OFFER",SyncOffer(expanded));offer=transport.receive("OFFER") }
            else { offer=transport.receive("OFFER");transport.send("OFFER",SyncOffer(expanded)) }
            require(offer.keys.size<=20000 && offer.keys.all { it.length<=200 })
            val union=expanded+offer.keys
            val ownScope=store.scope(full,union)
            // A pairing alone is not a synchronization attempt. Persist immediately
            // before the first data exchange so process death remains visible.
            context.app.syncHistoryRecovery.await()
            history=SyncHistory(operation,System.currentTimeMillis(),peer.name,peer.id,sessionMode,client)
            repo.dao.put(history!!.row())
            val remote: SyncSnapshot
            if(client) {
                transfer(TransferPhase.SEND,tr("正在发送待办与分组内容…"),recordCounts(ownScope.records));transport.send("SNAPSHOT",ownScope)
                transfer(TransferPhase.RECEIVE,tr("正在接收对方内容…"));remote=transport.receive("SNAPSHOT")
            } else {
                transfer(TransferPhase.RECEIVE,tr("正在接收待办与分组内容…"));remote=transport.receive("SNAPSHOT")
                transfer(TransferPhase.SEND,tr("正在发送本机内容…"),recordCounts(ownScope.records));transport.send("SNAPSHOT",ownScope)
            }
            transfer(TransferPhase.VERIFY,tr("正在比对待办与分组…"),recordCounts(ownScope.records+remote.records))
            remote.validate()
            // Conflict decisions and preview approval are human waits, unlike
            // active data transfer. Restore the longer timeout on both ends.
            socket.soTimeout=10*60*1000
            require(remote.records.all { it.key in union || it.kind in listOf(SyncKind.GROUP,SyncKind.RULE,SyncKind.CALENDAR) }) { tr("对方发送了未选择的待办") }
            val allKeys=(store.scope(ownScope,union).records+store.scope(remote,union).records).map { it.key }.toSet()
            // Never propagate an unchecked deletion merely because the counterpart was selected.
            val deletedKeys=(ownScope.records+remote.records).filter { it.deleted }.map { it.key }.toSet()
            val eligibleDeletes=allKeys-(deletedKeys-union.filter { k -> (k in expanded && ownScope.map()[k]?.deleted==true) || (k in offer.keys && remote.map()[k]?.deleted==true) }.toSet())
            val selectedRules=(expanded.mapNotNull { ownScope.map()[it]?.task?.definitionId }+offer.keys.mapNotNull { remote.map()[it]?.task?.definitionId }).toSet()
            val eligible=eligibleDeletes.filter { k -> !k.startsWith("RULE:") || k.removePrefix("RULE:") in selectedRules || (ownScope.map()[k]!=null && remote.map()[k]!=null) }.toSet()
            val planner=if(client) SyncPlanner(ownScope,remote,eligible,sessionMode,operation) else SyncPlanner(remote,ownScope,eligible,sessionMode,operation)
            val plan: SyncPlan
            if(client) {
                val conflicts=planner.conflicts()
                val choices=if(conflicts.isEmpty()) emptyMap() else {
                    val deferred=CompletableDeferred<Map<String,Resolution>>();resolutions=deferred
                    mutable.update { it.copy(stage=SyncStage.CONFLICTS,conflicts=conflicts,message=tr("比较双方内容，逐项决定冲突处理方式。")) }
                    try { withTimeout(10*60*1000L) { deferred.await() } } finally { resolutions=null }
                }
                plan=planner.plan(choices)
                historyPlan(plan,ownScope,remote)
                mutable.update { it.copy(plan=plan) }
                require(confirmation(SyncStage.PREVIEW,tr("核对本次同步结果，然后发送给对方确认。"))) { tr("已取消同步") }
                transport.send("PLAN",PlanMessage(choices,plan))
                mutable.update { it.copy(stage=SyncStage.WAIT,message=tr("等待对方确认同步预览…")) }
                require(transport.receive<Boolean>("PREVIEW_ACCEPT")) { tr("对方取消了同步，待办尚未写入") }
            } else {
                mutable.update { it.copy(stage=SyncStage.WAIT,message=tr("等待发起方处理冲突…")) }
                val message=transport.receive<PlanMessage>("PLAN")
                plan=planner.plan(message.choices)
                require(plan==message.plan) { tr("同步计划校验失败，未写入数据") }
                historyPlan(plan,ownScope,remote)
                mutable.update { it.copy(plan=plan) }
                val yes=confirmation(SyncStage.PREVIEW,tr("请核对发起方处理后的结果。确认后才传输附件并写入待办。"))
                transport.send("PREVIEW_ACCEPT",yes);require(yes) { tr("已取消同步，待办尚未写入") }
            }
            val fresh=store.stamp(store.snapshot(peer.id))==expected
            if(client) { transport.send("READY",fresh);require(transport.receive<Boolean>("READY") && fresh) { tr("双方有数据变化，请重新同步") } }
            else { val ready=transport.receive<Boolean>("READY");transport.send("READY",fresh && ready);require(fresh && ready) { tr("双方有数据变化，请重新同步") } }
            val incoming=if(client) plan.local else plan.remote
            val outgoing=if(client) plan.remote else plan.local
            mutable.update { it.copy(summary=SyncSummary(appliedCounts(outgoing,remote,plan.aliases),appliedCounts(incoming,full,plan.aliases))) }
            transfer(TransferPhase.VERIFY,tr("正在检查本机附件…"),recordCounts(incoming))
            BlobLock.withLock {
                val stage=File(context.cacheDir,"lan-stage-${newId()}").apply { mkdirs() }
                try {
                    val changes=if(client) plan.local else plan.remote
                    val needed=changes.flatMap { it.attachments() }.distinctBy { it.sha256 }.filter { a -> val f=AttachmentStore(context).file(a);!f.isFile || f.length()!=a.size || f.inputStream().use { hashStream(it) }!=a.sha256 }.map { BlobInfo(it.sha256,it.size) }
                    if(client) { sendBlobs(transport,transport.receive("NEED"),ownScope,outgoing);transport.send("NEED",needed);receiveBlobs(transport,needed,stage,incoming) }
                    else { transport.send("NEED",needed);receiveBlobs(transport,needed,stage,incoming);sendBlobs(transport,transport.receive("NEED"),ownScope,outgoing) }
                    transfer(TransferPhase.VERIFY,tr("正在校验并保存附件…"),recordCounts(incoming))
                    needed.forEach { blob -> val from=File(stage,blob.hash);val to=File(context.filesDir,"attachments/${blob.hash}");to.parentFile!!.mkdirs();require(from.renameTo(to) || (to.isFile && to.length()==blob.size && to.inputStream().use { hashStream(it) }==blob.hash)) { tr("附件保存失败") } }
                    // Each device commits atomically. An interrupted two-device commit is reported honestly.
                    if(client) {
                        writeStarted=true
                        checkpointHistory()
                        transfer(TransferPhase.WAIT_PEER,tr("等待对方保存并确认…"))
                        transport.send("COMMIT",plan.hash())
                        require(transport.receive<String>("COMMITTED")==plan.hash())
                        mutable.update { it.copy(peerCommitted=true) }
                        checkpointHistory()
                        transfer(TransferPhase.SAVE,tr("正在保存本机待办与分组…"),recordCounts(incoming))
                        store.apply(plan,true,peer.id,expected);committed=true
                        mutable.update { it.copy(localCommitted=true) }
                        checkpointHistory()
                        transport.send("COMMITTED",plan.hash())
                    } else {
                        transfer(TransferPhase.WAIT_PEER,tr("等待发起方提交同步…"))
                        require(transport.receive<String>("COMMIT")==plan.hash())
                        writeStarted=true
                        checkpointHistory()
                        transfer(TransferPhase.SAVE,tr("正在保存本机待办与分组…"),recordCounts(incoming))
                        store.apply(plan,false,peer.id,expected);committed=true
                        mutable.update { it.copy(localCommitted=true) }
                        checkpointHistory()
                        transport.send("COMMITTED",plan.hash())
                        transfer(TransferPhase.WAIT_PEER,tr("本机已保存，等待对方确认…"))
                        require(transport.receive<String>("COMMITTED")==plan.hash())
                        mutable.update { it.copy(peerCommitted=true) }
                        checkpointHistory()
                    }
                } finally { stage.deleteRecursively() }
            }
            transfer(TransferPhase.VERIFY,tr("双方已保存，正在核对同步结果…"))
            val after=store.scope(store.snapshot(peer.id),plan.considered+(plan.local+plan.remote).map { it.key })
            val otherAfter: SyncSnapshot
            if(client) { transport.send("AFTER",after);otherAfter=transport.receive("AFTER") } else { otherAfter=transport.receive("AFTER");transport.send("AFTER",after) }
            store.checkpoint(peer.id,otherAfter,after.records.map { it.key }.toSet()+otherAfter.records.map { it.key })
            mutable.update { it.copy(stage=SyncStage.DONE,message=tr("同步完成。已过去的提醒不会补发，未来提醒按本机权限安排。"),peers=store.peers()) }
        } catch(e: Exception) {
            failure=e
            if(scope.isActive && !cancelled) fail(e,committed || writeStarted)
        } finally {
            withContext(NonCancellable+Dispatchers.IO) {runCatching {
                checkpointHistory()
                history?.let { saved ->
                    val outcome=when {
                        mutable.value.stage==SyncStage.DONE -> HistoryOutcome.SUCCESS
                        backgroundInterrupted || !scope.isActive -> HistoryOutcome.INTERRUPTED
                        cancelled || failure?.message?.contains(tr("取消"))==true -> HistoryOutcome.CANCELLED
                        failure is java.io.IOException && failure !is javax.net.ssl.SSLHandshakeException -> HistoryOutcome.INTERRUPTED
                        else -> HistoryOutcome.FAILED
                    }
                    repo.dao.put(saved.copy(outcome=outcome,ended=System.currentTimeMillis(),active=false,
                        message=(if(outcome==HistoryOutcome.INTERRUPTED) tr("同步中断。最后阶段：") else "")+
                            mutable.value.message.ifBlank {failure?.message?:tr("连接未正常结束，请核对双方数据。")}).row())
                }
                repo.dao.pruneSyncHistory(System.currentTimeMillis()-SyncHistoryPolicy.RETENTION)
            }.onFailure {android.util.Log.e("TodoLan","Unable to persist synchronization history",it)} }
            runCatching { socket.close() };activeSocket=null;wire=null;busy=false;accept?.cancel();selected?.cancel();resolutions?.cancel()
        }
    }
    private fun hashStream(input: java.io.InputStream): String { val md=java.security.MessageDigest.getInstance("SHA-256");val b=ByteArray(65536);while(true) { val n=input.read(b);if(n<0) break;md.update(b,0,n) };return md.digest().joinToString("") { "%02x".format(it) } }
    private fun progress(n: Long) { mutable.update { ui ->
        val sending=ui.transfer?.phase==TransferPhase.SEND
        ui.copy(transferred=ui.transferred+n,transfer=ui.transfer?.let { it.copy(bytes=(it.bytes+n).coerceAtMost(it.totalBytes)) },summary=ui.summary?.let {
            if(sending) it.copy(sentBytes=it.sentBytes+n) else it.copy(receivedBytes=it.receivedBytes+n)
        })
    } }
    private fun sendBlobs(w: LanWire,needed: List<BlobInfo>,source: SyncSnapshot,records: List<SyncRecord>) {
        validateBlobs(needed)
        val allowed=source.records.flatMap { it.attachments() }.associateBy { it.sha256 }
        transfer(TransferPhase.SEND,if(needed.isEmpty()) tr("无需发送新附件") else tr("正在发送附件…"),recordCounts(records).copy(attachments=needed.size),true,needed.sumOf { it.size })
        needed.forEach { b -> val a=allowed[b.hash];require(a!=null && a.size==b.size) { tr("对方请求了未选择的附件") }
            val file=AttachmentStore(context).file(a);require(file.isFile && file.inputStream().use { hashStream(it) }==b.hash) { tr("本机附件缺失或损坏，请修复后重试") }
            w.send("BLOB",b);w.sendFile(file,b.size,::progress)
            mutable.update { it.copy(summary=it.summary?.let { s -> s.copy(sentFiles=s.sentFiles+1) }) }
        }
    }
    private fun receiveBlobs(w: LanWire,needed: List<BlobInfo>,stage: File,records: List<SyncRecord>) {
        validateBlobs(needed)
        transfer(TransferPhase.RECEIVE,if(needed.isEmpty()) tr("无需接收新附件") else tr("正在接收并校验附件…"),recordCounts(records).copy(attachments=needed.size),true,needed.sumOf { it.size })
        needed.forEach { b -> require(w.receive<BlobInfo>("BLOB")==b);w.receiveFile(File(stage,b.hash),b.size,b.hash,::progress)
            mutable.update { it.copy(summary=it.summary?.let { s -> s.copy(receivedFiles=s.receivedFiles+1) }) } }
    }
    private fun validateBlobs(blobs: List<BlobInfo>) { require(blobs.size<=2000 && blobs.map { it.hash }.distinct().size==blobs.size && blobs.all { it.size in 0..50L*1024*1024 } && blobs.sumOf { it.size }<=500L*1024*1024) }
    private fun transfer(phase: TransferPhase,message: String,counts: RecordCounts=mutable.value.transfer?.counts?:RecordCounts(),attachments: Boolean=false,total: Long=0) {
        check(!cancelled) { tr("已取消同步") }
        activeSocket?.soTimeout=if(phase==TransferPhase.WAIT_PEER) 60_000 else 30_000
        mutable.update { it.copy(stage=SyncStage.TRANSFER,message=message,transfer=TransferStatus(phase,attachments,counts,totalBytes=total),transferred=0,total=total,
            transferStartedAt=if(it.stage==SyncStage.TRANSFER) it.transferStartedAt else android.os.SystemClock.elapsedRealtime()) }
    }
    private fun prepareSession() { cancelled=false;writeStarted=false;backgroundInterrupted=false;mutable.update { it.copy(transfer=null,summary=null,localCommitted=false,peerCommitted=false,transferStartedAt=0,peer=null,code="",plan=null) } }
    fun cancelSession(background: Boolean=false) {
        if(!busy) return
        backgroundInterrupted=background
        cancelled=true
        runCatching { activeSocket?.close() };runCatching { wire?.close() };sessionJob?.cancel()
        mutable.update { it.copy(stage=SyncStage.CANCELLED,message=(if(background) tr("应用已离开前台，本次同步已停止。") else tr("已取消本次同步。"))+
            if(writeStarted) tr("可能已在一端写入，请重新连接并核对双方数据。") else tr("尚未开始写入待办与分组。")) }
    }
    private fun fail(e: Exception,partial: Boolean=false) { android.util.Log.e("TodoLan","stage=${mutable.value.stage}; ${e.javaClass.simpleName}; ${e.stackTrace.take(5).joinToString()}");mutable.update { it.copy(stage=SyncStage.ERROR,message=(when(e) { is java.net.SocketTimeoutException -> tr("连接超时，请确认对方仍打开同步页面");is javax.net.ssl.SSLHandshakeException -> tr("加密连接校验失败，请检查双方设备时间并重新配对");is SecurityException -> tr("局域网访问被系统拒绝，请检查网络权限");else -> e.message?.takeIf { it!="Failed requirement." }?:tr("同步连接中断或数据校验失败") })+if(partial) tr("。连接可能在一端写入后中断，请重新连接核对结果；不要重复手动导入。") else tr("。确认之前不会写入待办数据。")) } }
    fun reset() { if(!busy) mutable.update { it.copy(stage=SyncStage.IDLE,message=tr("双方打开此页面后连接，每次接收都需要确认。"),plan=null,conflicts=emptyList(),available=emptyList(),transfer=null,summary=null,localCommitted=false,peerCommitted=false) } }
    fun close() { cancelled=true;accept?.complete(false);selected?.cancel();resolutions?.cancel();runCatching { activeSocket?.close() };runCatching { wire?.close() };runCatching { server?.close() };server=null;discovery?.close();scope.cancel() }
}
