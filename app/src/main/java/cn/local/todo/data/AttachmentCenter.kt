package cn.local.todo.data

import cn.local.todo.i18n.tr

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.room.*
import cn.local.todo.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.io.File

@Serializable @Entity(tableName="attachment_origins")
data class AttachmentOrigin(@PrimaryKey val attachmentId: String,val source: String,val acquiredAt: Long)
@Serializable @Entity(tableName="attachment_bin",indices=[Index(value=["expiresAt"])])
data class AttachmentBinEntry(@PrimaryKey val id: String,val sha256: String,val links: String,val deletedAt: Long,val expiresAt: Long) {
    fun references()=Codec.decodeFromString<List<AttachmentLink>>(links)
}
@Serializable data class AttachmentLink(val owner: String,val attachment: Attachment,val title: String,val category: String,
    val taskId: String?=null,val deleted: Boolean=false,val template: Boolean=false) {
    val key get()="$owner:${attachment.id}:${attachment.sha256}"
}
data class ManagedAttachment(val attachment: Attachment,val links: List<AttachmentLink>,val bin: List<AttachmentBinEntry>,val sources: List<String>,val bytes: Long,val exists: Boolean) {
    val key get()=attachment.sha256
}
data class AttachmentInventory(val files: List<ManagedAttachment> = emptyList(),val targets: List<Occurrence> = emptyList()) {
    val bytes get()=files.sumOf { it.bytes }
}
fun attachmentSource(source: String)=when(source) { "LOCAL"->tr("本机添加");"LAN"->tr("局域网接收");"BACKUP"->tr("备份恢复");else->tr("来源未知（历史附件）") }

/** Local acquisition metadata is deliberately outside the portable TaskContent / LAN protocol. */
class AttachmentCenter(val repo: TodoRepository) {
    private val dao get()=repo.dao
    private val store=AttachmentStore(repo.context)
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(): Flow<AttachmentInventory> = repo.db.invalidationTracker.createFlow("occurrences","definitions","trash","attachment_bin","attachment_origins")
        .mapLatest { snapshot() }.flowOn(Dispatchers.IO)

    suspend fun snapshot(now: Long=System.currentTimeMillis()): AttachmentInventory = withContext(Dispatchers.IO) {
        repo.db.withTransaction {
            val items=dao.occurrences();val trash=dao.trash().filter { it.expiresAt>now }.associateBy { it.occurrenceId }
            val links=mutableListOf<AttachmentLink>()
            items.forEach { current ->
                val o=if(current.state=="DELETED") trash[current.id]?.before() else current
                o?.let { item -> item.task().attachments.forEach { a -> links+=AttachmentLink("task:${item.id}",a,item.task().title,item.category,item.id,current.state=="DELETED") } }
            }
            // Repeating templates may create new occurrences. Keep these visible as separate references.
            dao.definitions().filter { it.task().repeat.kind!=RepeatKind.NONE }.forEach { d ->
                val t=d.task();t.attachments.forEach { a -> links+=AttachmentLink("rule:${d.id}",a,t.title+tr(" · 重复规则"),t.category,items.firstOrNull { it.definitionId==d.id && it.state!="DELETED" }?.id,template=true) }
            }
            val bin=dao.attachmentBin().filter { it.expiresAt>now };val origins=dao.attachmentOrigins().associateBy { it.attachmentId }
            val liveByHash=links.groupBy { it.attachment.sha256 };val binByHash=bin.groupBy { it.sha256 }
            val all=links+bin.flatMap { it.references() }
            val files=all.groupBy { it.attachment.sha256 }.map { (hash,refs) ->
                val a=refs.first().attachment;val file=store.file(a)
                ManagedAttachment(a,liveByHash[hash].orEmpty(),binByHash[hash].orEmpty(),
                    refs.map { attachmentSource(origins[it.attachment.id]?.source?:"UNKNOWN") }.distinct(),if(file.isFile) file.length() else 0,file.isFile)
            }.sortedBy { it.attachment.name.lowercase() }
            AttachmentInventory(files,items.filter { it.state!="DELETED" }.sortedBy { it.task().title })
        }
    }

    suspend fun detach(keys: Set<String>,now: Long=System.currentTimeMillis()): Int = withContext(Dispatchers.IO+NonCancellable) {
        val count=BlobLock.withLock { repo.syncLocked { repo.db.withTransaction {
            val selected=snapshot(now).files.flatMap { it.links }.filter { it.key in keys }
            selected.groupBy { it.attachment.sha256 }.forEach { (hash,links) ->
                dao.put(AttachmentBinEntry(newId(),hash,Codec.encodeToString(links),now,Math.addExact(now,TrashPolicy.RETENTION)))
            }
            selected.groupBy { it.owner }.forEach { (owner,links) -> changeLinks(owner,links.map { it.attachment.id }.toSet(),emptyList()) }
            selected.size
        } } }
        schedule();cn.local.todo.widget.refreshWidgets(repo.context);count
    }

    /** Change only attachment references: reminder identities, deadlines, state and pinning stay intact. */
    private suspend fun changeLinks(owner: String,remove: Set<String>,add: List<Attachment>): Boolean {
        fun edit(t: TaskContent): TaskContent {
            require(add.none { a->t.attachments.any { it.id==a.id && it.sha256!=a.sha256 && it.id !in remove } }) { tr("已有关联包含同标识但内容不同的附件，请选择其他待办或导出文件") }
            return t.copy(attachments=(t.attachments.filterNot { it.id in remove }+add.filterNot { a->t.attachments.any { it.id==a.id && it.id !in remove } }).distinctBy { it.id })
        }
        if(owner.startsWith("rule:")) {
            val d=dao.definition(owner.removePrefix("rule:"))?:return false
            val next=edit(d.task());next.validate();dao.put(d.copy(content=Codec.encodeToString(next),version=d.version+1));return true
        }
        val id=owner.removePrefix("task:");val item=dao.occurrence(id)?:return false
        val entry=dao.trash(id)
        if(item.state=="DELETED" && (entry==null || entry.expiresAt<=System.currentTimeMillis())) return false
        val t=edit(item.task());t.validate();dao.put(item.copy(content=Codec.encodeToString(t)))
        entry?.let { e -> val before=e.before();dao.put(e.copy(original=Codec.encodeToString(before.copy(content=Codec.encodeToString(edit(before.task())))))) }
        val d=dao.definition(item.definitionId)
        // Non-repeating definitions are a historical mirror, not an extra user-visible attachment owner.
        if(d!=null && d.task().repeat.kind==RepeatKind.NONE) dao.put(d.copy(content=Codec.encodeToString(edit(d.task()))))
        dao.log(ActionLog(occurrenceId=id,action=if(add.isEmpty()) "ATTACHMENT_REMOVE" else "ATTACHMENT_RESTORE"))
        return true
    }

    suspend fun restore(ids: Set<String>,targetId: String?=null,now: Long=System.currentTimeMillis()): Int = withContext(Dispatchers.IO+NonCancellable) {
        val count=BlobLock.withLock { repo.syncLocked { repo.db.withTransaction {
            val target=targetId?.let { dao.occurrence(it) }
            require(targetId==null || target?.state?.let { it!="DELETED" }==true) { tr("请选择仍存在的待办") }
            var restored=0
            dao.attachmentBin().filter { it.id in ids && it.expiresAt>now }.forEach { entry ->
                val refs=entry.references();val a=refs.first().attachment
                require(store.file(a).isFile && store.file(a).length()==a.size && sha256(store.file(a))==a.sha256) { tr("附件缺失或损坏，无法恢复") }
                val remaining=mutableListOf<AttachmentLink>()
                refs.forEach { link ->
                    if(changeLinks(targetId?.let { "task:$it" }?:link.owner,emptySet(),listOf(link.attachment))) restored++ else remaining+=link
                }
                if(remaining.isEmpty()) dao.eraseAttachmentBin(entry.id) else dao.put(entry.copy(links=Codec.encodeToString(remaining)))
            }
            restored
        } } }
        schedule();cn.local.todo.widget.refreshWidgets(repo.context);count
    }

    suspend fun erase(ids: Set<String>?=null,expiredOnly: Boolean=false,now: Long=System.currentTimeMillis()): Int = withContext(Dispatchers.IO+NonCancellable) {
        val count=BlobLock.withLock { repo.syncLocked { repo.db.withTransaction {
            val selected=dao.attachmentBin().filter { (ids==null || it.id in ids) && (!expiredOnly || it.expiresAt<=now) }
            selected.forEach { dao.eraseAttachmentBin(it.id) }
            val protected=allReferences().map { it.sha256 }.toSet()
            val removable=selected.map { it.sha256 }.toSet()-protected
            scrubRollback(removable)
            removable.forEach { hash -> val f=File(store.root,hash);require(hash.matches(Regex("[a-f0-9]{64}")));check(!f.exists() || f.delete()) { tr("附件清理失败，将稍后重试") } }
            selected.size
        } } }
        schedule();count
    }
    suspend fun allReferences(): List<Attachment> = dao.definitions().flatMap { it.task().attachments }+
        dao.occurrences().flatMap { it.task().attachments }+dao.trash().flatMap { it.before().task().attachments }+
        dao.attachmentBin().flatMap { it.references().map(AttachmentLink::attachment) }

    private fun scrubRollback(hashes: Set<String>) {
        val file=File(repo.context.filesDir,"restore-rollback.json");if(hashes.isEmpty() || !file.exists()) return
        val old=Codec.decodeFromString<BackupData>(file.readText())
        fun content(value: String): String { val t=Codec.decodeFromString<TaskContent>(value);return Codec.encodeToString(t.copy(attachments=t.attachments.filterNot { it.sha256 in hashes })) }
        val next=old.copy(definitions=old.definitions.map { it.copy(content=content(it.content)) },occurrences=old.occurrences.map { it.copy(content=content(it.content)) },
            trash=old.trash.map { it.copy(original=Codec.encodeToString(it.before().let { o->o.copy(content=content(o.content)) })) },attachmentBin=old.attachmentBin.filterNot { it.sha256 in hashes })
        val tmp=File(file.parentFile,"restore-rollback.tmp")
        java.io.FileOutputStream(tmp).use { out->out.write(Codec.encodeToString(next).toByteArray());out.fd.sync() };android.system.Os.rename(tmp.path,file.path)
    }
    suspend fun schedule() { AttachmentMaintenance.schedule(repo.context,dao.attachmentBin().minOfOrNull { it.expiresAt }) }

    suspend fun export(a: Attachment,uri: Uri) = withContext(Dispatchers.IO) { BlobLock.withLock {
        val f=store.file(a);require(f.isFile) { tr("附件文件已不存在") }
        repo.context.contentResolver.openOutputStream(uri,"wt")!!.use { out->f.inputStream().use { it.copyTo(out) } }
    } }
    /** Share a short-lived copy with the original display name, never the private blob path. */
    suspend fun share(a: Attachment) = withContext(Dispatchers.IO) {
        val dir=File(repo.context.cacheDir,"attachment-share").apply { mkdirs() }
        dir.listFiles()?.filter { it.lastModified()<System.currentTimeMillis()-86400000L }?.forEach { it.deleteRecursively() }
        val folder=File(dir,newId()).apply { mkdirs() }
        val name=a.name.substringAfterLast('/').substringAfterLast('\\').replace(Regex("[\\p{Cntrl}]"),"_").take(180).ifBlank { tr("附件") }
        val copy=File(folder,name)
        BlobLock.withLock { store.file(a).copyTo(copy) }
        val uri=FileProvider.getUriForFile(repo.context,"${repo.context.packageName}.files",copy)
        withContext(Dispatchers.Main) {
            val send=Intent(Intent.ACTION_SEND).setType(a.mime).putExtra(Intent.EXTRA_STREAM,uri)
                .apply { clipData=ClipData.newRawUri(a.name,uri) }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            repo.context.startActivity(Intent.createChooser(send,tr("分享附件")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
