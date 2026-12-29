package cn.local.todo.sync

import cn.local.todo.i18n.tr

import cn.local.todo.data.*
import cn.local.todo.domain.*
import kotlinx.serialization.Serializable
import java.security.MessageDigest

fun digest(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
fun digest(text: String)=digest(text.toByteArray(Charsets.UTF_8))
@Serializable enum class SyncKind { GROUP, RULE, TASK, CALENDAR }
@Serializable enum class SyncMode { BOTH, SEND }
@Serializable enum class Resolution { LOCAL, REMOTE, BOTH }
@Serializable data class GroupValue(val tag: Boolean,val name: String)
@Serializable data class TaskValue(val task: TaskContent,val category: String?=null,val tags: List<String> = emptyList(),
    val definitionId: String,val occurrenceKey: String,val state: String="OPEN",val ended: Long?=null,
    val paused: Boolean=false,val snoozeUntil: Long?=null,val pinned: Boolean=false,val created: Long=0)
@Serializable data class RuleValue(val task: TaskContent,val category: String?=null,val tags: List<String> = emptyList(),
    val active: Boolean=true,val effectiveFrom: String?=null,val effectiveUntil: String?=null,val created: Long=0)
/** Deleted records contain opaque identities only; no erased title, note or file is retained. */
@Serializable data class SyncRecord(val kind: SyncKind,val id: String,val deleted: Boolean=false,
    val label: String?=null,val group: GroupValue?=null,val task: TaskValue?=null,val rule: RuleValue?=null,val calendar: CalendarEntity?=null) {
    val key get()="${kind.name}:$id"
    fun hash(): String = digest(Codec.encodeToString(serializer(),when(kind) {
        SyncKind.TASK -> copy(label=null,task=task?.copy(created=0))
        SyncKind.RULE -> copy(label=null,rule=rule?.copy(created=0))
        else -> copy(label=null)
    }))
    fun title(): String=if(deleted && label!=null) tr("已删除 · {0}" ,label) else if(deleted) tr("已删除的{0} · {1}" ,if(kind==SyncKind.GROUP) tr("分组") else tr("待办"),id.takeLast(8)) else group?.name?:task?.task?.title?:rule?.task?.title?:tr("{0} 年工作日日历" ,calendar?.year)
    fun attachments(): List<Attachment> = task?.task?.attachments?:rule?.task?.attachments?:emptyList()
    fun validate() {
        require(id.isNotBlank() && id.length<=180 && !id.contains('\u0000')) { tr("同步身份无效") }
        require(label==null || label.length<=500)
        if(deleted) { require(group==null && task==null && rule==null && calendar==null);return }
        require(listOf(group,task,rule,calendar).count { it!=null }==1)
        when(kind) {
            SyncKind.GROUP -> require(group!=null && group.name.isNotBlank() && group.name.length<=200 && (group.tag || group.name!="未分类"))
            SyncKind.TASK -> { val t=requireNotNull(task);t.task.validate();require(t.state in listOf("OPEN","COMPLETED","SKIPPED"));require(id=="${t.definitionId}|${t.occurrenceKey}");validateTask(t.task) }
            SyncKind.RULE -> { val r=requireNotNull(rule);r.task.validate();validateTask(r.task);r.effectiveFrom?.let(java.time.LocalDate::parse);r.effectiveUntil?.let(java.time.LocalDate::parse) }
            SyncKind.CALENDAR -> { val c=requireNotNull(calendar);require(id==c.year.toString());Codec.decodeFromString<CalendarYear>(c.data).also { require(it.year==c.year);it.validate() } }
        }
    }
    private fun validateTask(t: TaskContent) {
        require(t.category.isEmpty() && t.tags.isEmpty()) { tr("同步分组必须使用关联身份") }
        require(t.note.length<=100000 && t.checklist.size<=2000 && t.attachments.size<=100)
        require(t.checklist.map { it.id }.distinct().size==t.checklist.size)
        t.attachments.forEach { require(it.sha256.matches(Regex("[0-9a-f]{64}")) && it.path==it.sha256 && it.size in 0..50L*1024*1024 && it.name.length<=500 && it.mime.length<=200) { tr("附件描述无效") } }
    }
}
@Serializable data class SyncBase(val local: String?,val remote: String?)
@Serializable data class SyncOffer(val keys: Set<String> = emptySet())
@Serializable data class SyncSnapshot(val records: List<SyncRecord>,val bases: Map<String,SyncBase> = emptyMap()) {
    fun map()=records.associateBy { it.key }
    fun validate() { require(records.size<=20000 && records.map { it.key }.distinct().size==records.size);records.forEach { it.validate() } }
}
data class SyncConflict(val key: String,val local: SyncRecord,val remote: SyncRecord,val localGroups: Map<String,String> = emptyMap(),val remoteGroups: Map<String,String> = emptyMap())
@Serializable data class SyncPlan(val operation: String=newId(),val mode: SyncMode,
    val local: List<SyncRecord>,val remote: List<SyncRecord>,val considered: Set<String>,
    val aliases: Map<String,String> = emptyMap(),val groupForks: Map<String,String> = emptyMap()) {
    fun hash()=digest(Codec.encodeToString(serializer(),copy(local=local.sortedBy { it.key },remote=remote.sortedBy { it.key },considered=considered.toSortedSet(),aliases=aliases.toSortedMap(),groupForks=groupForks.toSortedMap())))
}

/** Pure three-way merge. Version counters and clock timestamps are not used as conflict winners. */
class SyncPlanner(val local: SyncSnapshot,val remote: SyncSnapshot,val selected: Set<String>,val mode: SyncMode,val operation: String=newId()) {
    private val aliases=linkedMapOf<String,String>()
    private val originalLeft=local.map();private val originalRight=remote.map()
    init {
        local.validate();remote.validate()
        // Independently created same-type/name groups merge; task identities never use their title.
        val groups=(local.records+remote.records).filter { it.kind==SyncKind.GROUP && !it.deleted }.groupBy { it.group }
        groups.values.forEach { group -> val canonical=group.minOf { it.id };group.forEach { if(it.id!=canonical) aliases[it.id]=canonical } }
    }
    private fun normalize(r: SyncRecord): SyncRecord {
        fun id(s: String)=aliases[s]?:s
        return when(r.kind) {
            SyncKind.GROUP -> r.copy(id=id(r.id))
            SyncKind.TASK -> r.copy(task=r.task?.let { it.copy(category=it.category?.let(::id),tags=it.tags.map(::id).distinct().sorted()) })
            SyncKind.RULE -> r.copy(rule=r.rule?.let { it.copy(category=it.category?.let(::id),tags=it.tags.map(::id).distinct().sorted()) })
            else -> r
        }
    }
    val left=local.records.map(::normalize).associateBy { it.key }
    val right=remote.records.map(::normalize).associateBy { it.key }
    val keys=selected.map { key -> if(key.startsWith("GROUP:")) "GROUP:${aliases[key.removePrefix("GROUP:")]?:key.removePrefix("GROUP:")}" else key }.filter { key ->
        !key.startsWith("RULE:") || (left[key]!=null && right[key]!=null) ||
            (left.values+right.values).none { it.deleted && it.kind==SyncKind.TASK && it.id.substringBefore('|')==key.removePrefix("RULE:") && it.key in selected }
    }.toSet()
    private fun winner(key: String): Resolution? {
        val a=left[key];val b=right[key]
        if(a==null) return Resolution.REMOTE
        if(b==null || a.hash()==b.hash()) return Resolution.LOCAL
        val base=local.bases[key] ?: remote.bases[key]?.let { SyncBase(it.remote,it.local) }
        if(base==null) return null
        val ac=a.hash()!=base.local;val bc=b.hash()!=base.remote
        if(!ac && !bc) return Resolution.LOCAL // Known, deliberately retained divergence.
        if(ac && !bc) return Resolution.LOCAL
        if(!ac && bc && mode==SyncMode.BOTH) return Resolution.REMOTE
        return null
    }
    fun conflicts()=keys.mapNotNull { key ->
        val a=left[key];val b=right[key]
        if(a!=null && b!=null && winner(key)==null) SyncConflict(key,a,b,left.values.filter { it.group!=null }.associate { it.id to it.group!!.name },right.values.filter { it.group!=null }.associate { it.id to it.group!!.name }) else null
    }
    fun plan(choices: Map<String,Resolution>): SyncPlan {
        val writesLeft=linkedMapOf<String,SyncRecord>();val writesRight=linkedMapOf<String,SyncRecord>()
        fun put(r: SyncRecord,a: Boolean=true,b: Boolean=true) { if(a && mode==SyncMode.BOTH && left[r.key]?.hash()!=r.hash()) writesLeft[r.key]=r;if(b && right[r.key]?.hash()!=r.hash()) writesRight[r.key]=r }
        val clones=mutableMapOf<String,String>();val groupForks=linkedMapOf<String,String>()
        fun cloneId(key: String)=java.util.UUID.nameUUIDFromBytes("$operation:$key".toByteArray()).toString()
        keys.sortedBy { if(it.startsWith("RULE:")) 0 else if(it.startsWith("GROUP:")) 1 else 2 }.forEach { key ->
            val a=left[key];val b=right[key];val choice=choices[key]?:winner(key)?:error(tr("请先处理全部冲突"))
            if(choice!=Resolution.BOTH) {
                val r=if(choice==Resolution.LOCAL) a else b
                if(r!=null) {
                    val base=local.bases[key]
                    val divergent=base!=null && a?.hash()==base.local && b?.hash()==base.remote && a?.hash()!=b?.hash()
                    if(!divergent) put(r)
                }
            } else {
                require(a!=null && b!=null && a.kind!=SyncKind.CALENDAR) { tr("年度日历只能保留一个版本") }
                put(a)
                if(!b.deleted) {
                    val clone=when(b.kind) {
                        SyncKind.GROUP -> b.copy(id=cloneId(b.key),group=b.group!!.copy(name=b.group.name.take(180)+tr("（副本 {0}）" ,cloneId(b.key).take(6))))
                        SyncKind.RULE -> { val id=cloneId(b.key);clones[b.id]=id;b.copy(id=id) }
                        SyncKind.TASK -> { val t=b.task!!;val id=clones.getOrPut(t.definitionId) { cloneId("RULE:${t.definitionId}") }
                            right["RULE:${t.definitionId}"]?.let { rule -> put(rule.copy(id=id)) }
                            b.copy(id="$id|${t.occurrenceKey}",task=t.copy(definitionId=id)) }
                        else -> error(tr("不支持的副本"))
                    }
                    put(clone)
                    if(b.kind==SyncKind.GROUP) {
                        groupForks[b.id]=clone.id
                        // Existing peer memberships follow its copied group, including unselected tasks.
                        right.values.filter { it.kind==SyncKind.TASK || it.kind==SyncKind.RULE }.forEach { member ->
                            val t=member.task;val r=member.rule
                            if(t?.category==b.id || b.id in t?.tags.orEmpty() || r?.category==b.id || b.id in r?.tags.orEmpty()) {
                                val changed=member.copy(task=t?.copy(category=if(t.category==b.id) clone.id else t.category,tags=t.tags.map { if(it==b.id) clone.id else it }),
                                    rule=r?.copy(category=if(r.category==b.id) clone.id else r.category,tags=r.tags.map { if(it==b.id) clone.id else it }))
                                // Apply only on peer; independently retained local memberships remain unchanged.
                                writesRight[changed.key]=changed
                            }
                        }
                    }
                }
            }
        }
        // Canonical aliases must be installed on both ends even if their display names already match.
        aliases.values.distinct().forEach { id -> (left["GROUP:$id"]?:right["GROUP:$id"])?.let { r -> if(mode==SyncMode.BOTH) writesLeft[r.key]=r;writesRight[r.key]=r } }
        return SyncPlan(operation=operation,mode=mode,local=writesLeft.values.toList(),remote=writesRight.values.toList(),considered=keys,aliases=aliases,groupForks=groupForks)
    }
}
