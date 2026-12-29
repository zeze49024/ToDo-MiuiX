package cn.local.todo.sync

import cn.local.todo.i18n.tr

import androidx.room.withTransaction
import cn.local.todo.data.*
import cn.local.todo.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.time.LocalDate
import java.util.UUID

@Serializable data class SavedPeer(val id: String,val name: String,val lastSeen: Long=System.currentTimeMillis())
@Serializable private data class GroupNames(val categories: List<String>,val tags: List<String>)

class SyncStore(val repo: TodoRepository) {
    private val dao get()=repo.dao
    suspend fun peers()=dao.syncMeta().filter { it.key.startsWith("peer:") }.map { Codec.decodeFromString<SavedPeer>(it.value) }
    suspend fun peer(id: String)=dao.syncMeta("peer:$id")?.let { Codec.decodeFromString<SavedPeer>(it.value) }
    suspend fun remember(peer: SavedPeer) { dao.put(SyncMeta("peer:${peer.id}",Codec.encodeToString(peer))) }
    suspend fun forget(id: String) { dao.syncMeta().filter { it.key=="peer:$id" || it.key.startsWith("base:$id:") }.forEach { dao.eraseSyncMeta(it.key) } }
    private suspend fun groups()=dao.syncMeta().filter { it.key.startsWith("group:") }.map { Codec.decodeFromString<SyncRecord>(it.value) }
    /** Caller already holds the repository mutex/transaction. Renames preserve identity. */
    suspend fun groupChange(tag: Boolean,old: String?,next: String?) {
        ensureGroups()
        val existing=groups().firstOrNull { !it.deleted && it.group==GroupValue(tag,old.orEmpty()) }
        val id=existing?.id?:newId()
        val record=if(next==null) SyncRecord(SyncKind.GROUP,id,deleted=true,label=old) else SyncRecord(SyncKind.GROUP,id,group=GroupValue(tag,next))
        dao.put(SyncMeta("group:$id",Codec.encodeToString(record)))
    }
    private suspend fun ensureGroups() {
        val settings=repo.settings.get();val existing=groups()
        (settings.categories.map { GroupValue(false,it) }+settings.tags.map { GroupValue(true,it) }).forEach { g ->
            if(existing.none { !it.deleted && it.group==g }) {
                // UUIDs are device-independent only for initial defaults; later creations use new UUIDs.
                val seed=UUID.nameUUIDFromBytes("todo-initial:${g.tag}:${g.name}".toByteArray()).toString()
                val id=if(existing.any { it.id==seed }) newId() else seed
                dao.put(SyncMeta("group:$id",Codec.encodeToString(SyncRecord(SyncKind.GROUP,id,group=g))))
            }
        }
    }
    suspend fun deleted(item: Occurrence) {
        val r=SyncRecord(SyncKind.TASK,"${item.definitionId}|${item.occurrenceKey}",deleted=true)
        dao.put(SyncMeta("tomb:${r.key}",Codec.encodeToString(r.copy(label=null))))
    }
    private suspend fun snapshotUnsafe(peer: String): SyncSnapshot {
        ensureGroups()
        val meta=dao.syncMeta();val groups=groups();val live=groups.filter { !it.deleted }
        fun category(t: TaskContent)=live.firstOrNull { it.group==GroupValue(false,t.category) }?.id
        fun tags(t: TaskContent)=t.tags.mapNotNull { name -> live.firstOrNull { it.group==GroupValue(true,name) }?.id }.sorted()
        fun stripped(t: TaskContent)=t.copy(category="",tags=emptyList())
        val definitions=dao.definitions().map { d -> val t=d.task();SyncRecord(SyncKind.RULE,d.id,rule=RuleValue(stripped(t),category(t),tags(t),d.active,d.effectiveFrom,d.effectiveUntil,d.created)) }
        val tasks=dao.occurrences().filter { it.state!="DELETED" }.map { o -> val t=o.task();SyncRecord(SyncKind.TASK,"${o.definitionId}|${o.occurrenceKey}",task=TaskValue(stripped(t),category(t),tags(t),o.definitionId,o.occurrenceKey,o.state,o.ended,o.paused,o.snoozeUntil,o.pinned,o.created)) }
        val deletedTitles=dao.trash().filter { it.expiresAt>System.currentTimeMillis() }.associate { val o=it.before();"TASK:${o.definitionId}|${o.occurrenceKey}" to o.task().title }
        val tombstones=meta.filter { it.key.startsWith("tomb:") }.map { Codec.decodeFromString<SyncRecord>(it.value) }.map { it.copy(label=deletedTitles[it.key]) }.filter { tomb -> tasks.none { it.key==tomb.key } }
        val bases=meta.filter { it.key.startsWith("base:$peer:") }.associate { it.key.removePrefix("base:$peer:") to Codec.decodeFromString<SyncBase>(it.value) }
        val calendars=dao.calendars().map { SyncRecord(SyncKind.CALENDAR,it.year.toString(),calendar=it) }
        return SyncSnapshot(groups+definitions+tasks+tombstones+calendars,bases)
    }
    suspend fun snapshot(peer: String)=repo.syncLocked { repo.db.withTransaction { snapshotUnsafe(peer) } }
    fun stamp(s: SyncSnapshot)=digest(s.records.sortedBy { it.key }.joinToString("\n") { "${it.key}:${it.hash()}" })
    /** Only user-selected data, comparison counterparts and their required dependencies leave the device. */
    fun scope(snapshot: SyncSnapshot,keys: Set<String>): SyncSnapshot {
        val records=snapshot.map();val included=keys.toMutableSet()
        fun dependencies(r: SyncRecord) {
            if(r.kind==SyncKind.TASK && r.deleted) included+="RULE:${r.id.substringBefore('|')}"
            r.task?.let { included+="RULE:${it.definitionId}";it.category?.let { g -> included+="GROUP:$g" };included+=it.tags.map { g -> "GROUP:$g" } }
            r.rule?.let { it.category?.let { g -> included+="GROUP:$g" };included+=it.tags.map { g -> "GROUP:$g" }
                if(it.task.repeat.kind==RepeatKind.WORKDAY) included+=snapshot.records.filter { c -> c.kind==SyncKind.CALENDAR }.map { c -> c.key }
            }
        }
        var count=-1
        while(count!=included.size) { count=included.size;included.toList().mapNotNull(records::get).forEach(::dependencies) }
        return SyncSnapshot(included.mapNotNull(records::get),snapshot.bases.filterKeys { it in included })
    }
    suspend fun finishGroups() {
        dao.syncMeta("pending-groups")?.let { marker ->
            val names=Codec.decodeFromString<GroupNames>(marker.value)
            repo.settings.update { it.copy(categories=names.categories,tags=names.tags) }
            dao.eraseSyncMeta(marker.key)
        }
    }
    /** File verification happens before this transaction. A stale preview never overwrites a local edit. */
    suspend fun apply(plan: SyncPlan,initiator: Boolean,peer: String,expected: String): Boolean = withContext(Dispatchers.IO) {
        val records=if(initiator) plan.local else plan.remote
        records.forEach { it.validate() }
        val changedIds=mutableListOf<String>()
        val applied=repo.syncLocked { repo.db.withTransaction {
            if(dao.syncMeta("applied:${plan.operation}")!=null) return@withTransaction false
            require(stamp(snapshotUnsafe(peer))==expected) { tr("预览期间本机数据发生变化，请重新同步") }
            val knownAttachmentIds=(dao.definitions().flatMap { it.task().attachments }+dao.occurrences().flatMap { it.task().attachments }).map { it.id }.toSet()
            val currentGroups=groups().filter { !it.deleted }.associateBy { it.id }.toMutableMap()
            val oldGroups=currentGroups.toMap()
            // Install alias identity while preserving the display name and all local memberships.
            plan.aliases.forEach { (old,id) -> currentGroups.remove(old)?.let { value -> dao.eraseSyncMeta("group:$old");currentGroups[id]=value.copy(id=id) } }
            records.filter { it.kind==SyncKind.GROUP }.forEach { r ->
                if(r.deleted) currentGroups.remove(r.id) else {
                    val g=r.group!!
                    require(currentGroups.values.none { it.id!=r.id && it.group==g }) { tr("分组名称冲突，请重新选择处理方式") }
                    currentGroups[r.id]=r
                }
                dao.put(SyncMeta("group:${r.id}",Codec.encodeToString(r)))
            }
            currentGroups.values.forEach { dao.put(SyncMeta("group:${it.id}",Codec.encodeToString(it))) }
            val removedGroups=(oldGroups.keys-currentGroups.keys)+records.filter { it.kind==SyncKind.GROUP && it.deleted }.map { it.id }
            fun content(task: TaskContent,cat: String?,tags: List<String>): TaskContent {
                cat?.let { require(currentGroups[it]?.group?.tag==false || it in removedGroups) { tr("分类关联缺失") } }
                require(tags.all { currentGroups[it]?.group?.tag==true || it in removedGroups }) { tr("标签关联缺失") }
                return task.copy(category=cat?.let { currentGroups[it]?.group?.name }.orEmpty(),tags=tags.mapNotNull { currentGroups[it]?.group?.name }.distinct())
            }
            fun remap(t: TaskContent): TaskContent {
                val cat=oldGroups.values.firstOrNull { it.group==GroupValue(false,t.category) }?.id
                val tags=t.tags.mapNotNull { name -> oldGroups.values.firstOrNull { it.group==GroupValue(true,name) }?.id }
                fun groupId(id: String): String { val canonical=plan.aliases[id]?:id;return if(initiator) canonical else plan.groupForks[canonical]?:canonical }
                return content(t.copy(category="",tags=emptyList()),cat?.let(::groupId),tags.map(::groupId))
            }
            // Rename/delete a category across all existing tasks, without deleting those tasks.
            dao.definitions().forEach { d -> val t=remap(d.task());if(t!=d.task()) dao.put(d.copy(content=Codec.encodeToString(t))) }
            dao.occurrences().forEach { o -> val t=remap(o.task());if(t!=o.task()) dao.put(o.copy(content=Codec.encodeToString(t),category=t.category)) }
            records.filter { it.kind==SyncKind.CALENDAR }.forEach { r -> require(!r.deleted);dao.put(r.calendar!!) }
            records.filter { it.kind==SyncKind.RULE }.forEach { r ->
                require(!r.deleted);val v=r.rule!!;val t=content(v.task,v.category,v.tags)
                if(t.repeat.kind==RepeatKind.WORKDAY) require(dao.calendars().any { it.year==LocalDate.parse(t.date).year }) { tr("缺少重复规则所需的工作日日历") }
                val old=dao.definition(r.id)
                dao.put(Definition(r.id,Codec.encodeToString(t),(old?.version?:0)+1,v.active,v.effectiveFrom,v.effectiveUntil,old?.created?:v.created,old?.focusSeriesId))
                t.attachments.forEach { a -> if(a.id !in knownAttachmentIds && dao.attachmentOrigins().none { it.attachmentId==a.id }) dao.put(AttachmentOrigin(a.id,"LAN",System.currentTimeMillis())) }
            }
            val existing=dao.occurrences().associateBy { "${it.definitionId}|${it.occurrenceKey}" }
            records.filter { it.kind==SyncKind.TASK }.forEach { r ->
                val old=existing[r.id]
                if(r.deleted) {
                    if(old!=null && old.state!="DELETED") { repo.syncDelete(old);changedIds+=old.id }
                    dao.put(SyncMeta("tomb:${r.key}",Codec.encodeToString(r.copy(label=null))))
                    val parts=r.id.split('|',limit=2);require(parts.size==2);dao.put(RetiredOccurrence(parts[0],parts[1]))
                } else {
                    val v=r.task!!;require(dao.definition(v.definitionId)!=null) { tr("待办规则缺失") }
                    val task=content(v.task,v.category,v.tags);task.validate()
                    task.attachments.forEach { a -> val file=AttachmentStore(repo.context).file(a);require(file.isFile && file.length()==a.size) { tr("附件未完成传输") };if(a.id !in knownAttachmentIds && dao.attachmentOrigins().none { it.attachmentId==a.id }) dao.put(AttachmentOrigin(a.id,"LAN",System.currentTimeMillis())) }
                    val o=Occurrence(old?.id?:newId(),v.definitionId,v.occurrenceKey,Codec.encodeToString(task),(task.title+"\n"+task.note).lowercase(),task.dueMillis(),task.date,task.priority,task.category,v.state,v.ended,(old?.version?:0)+1,v.paused,v.snoozeUntil?.takeIf { it>System.currentTimeMillis() },old?.created?:v.created,v.pinned)
                    dao.cancelEvents(o.id);dao.put(o);dao.deleteTrash(o.id);dao.eraseSyncMeta("tomb:${r.key}")
                    // Retired keys are harmless while an occurrence exists; never reactivate a stopped rule.
                    repo.syncEvents(o)
                    o.snoozeUntil?.takeIf { o.state=="OPEN" && !o.paused }?.let { at -> dao.put(ReminderEvent(newId(),o.id,o.version,at,task.mode.name,"SNOOZE",elapsedAt=android.os.SystemClock.elapsedRealtime()+at-System.currentTimeMillis(),boot=repo.bootCount())) }
                    dao.log(ActionLog(occurrenceId=o.id,action="LAN_SYNC"));changedIds+=o.id
                }
            }
            val names=GroupNames(currentGroups.values.filter { !it.group!!.tag }.map { it.group!!.name }.distinct(),currentGroups.values.filter { it.group!!.tag }.map { it.group!!.name }.distinct())
            dao.put(SyncMeta("pending-groups",Codec.encodeToString(names)))
            dao.put(SyncMeta("applied:${plan.operation}",plan.hash()))
            dao.dirty();true
        } }
        finishGroups()
        if(applied) { repo.syncChanged(changedIds);cn.local.todo.widget.refreshWidgets(repo.context) }
        applied
    }
    suspend fun checkpoint(peer: String,other: SyncSnapshot,keys: Set<String>) {
        repo.syncLocked { repo.db.withTransaction {
            val local=snapshotUnsafe(peer).map();val remote=other.map()
            keys.forEach { key -> dao.put(SyncMeta("base:$peer:$key",Codec.encodeToString(SyncBase(local[key]?.hash(),remote[key]?.hash())))) }
            // Bound operation replay markers; pins and content hashes contain no deleted task contents.
            dao.syncMeta().filter { it.key.startsWith("applied:") }.dropLast(100).forEach { dao.eraseSyncMeta(it.key) }
        } }
    }
}
