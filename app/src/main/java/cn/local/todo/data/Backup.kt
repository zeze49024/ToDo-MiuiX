package cn.local.todo.data

import cn.local.todo.i18n.tr

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.room.withTransaction
import cn.local.todo.domain.*
import cn.local.todo.app
import cn.local.todo.reminder.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.io.*
import java.security.MessageDigest
import java.util.zip.*
internal val BlobLock=Mutex()

fun sha256(file: File): String {
    val md=MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input -> val bytes=ByteArray(65536);while(true) { val n=input.read(bytes);if(n<0) break;md.update(bytes,0,n) } }
    return md.digest().joinToString("") { "%02x".format(it) }
}
class AttachmentStore(private val c: Context) {
    val root=File(c.filesDir,"attachments").apply { mkdirs() }
    suspend fun import(uri: Uri): Attachment = withContext(Dispatchers.IO) {
        BlobLock.withLock {
        var name=tr("附件")
        c.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use { if(it.moveToFirst()) name=it.getString(0)?:name }
        val temp=File(root,".import-${newId()}")
        try {
            c.contentResolver.openInputStream(uri)!!.use { input -> temp.outputStream().use { out -> copyLimited(input,out,50L*1024*1024) } }
            val hash=sha256(temp);val dest=File(root,hash)
            if(dest.exists()) temp.delete() else check(temp.renameTo(dest)) { tr("无法保存附件") }
            val a=Attachment(name=name,mime=c.contentResolver.getType(uri)?:"application/octet-stream",size=dest.length(),sha256=hash,path=hash)
            c.app.database.dao().put(AttachmentOrigin(a.id,"LOCAL",System.currentTimeMillis()))
            a
        } finally { temp.delete() }
        }
    }
    fun file(a: Attachment): File {
        require(a.path.matches(Regex("[a-f0-9]{64}")) && a.path==a.sha256) { tr("附件路径无效") };return File(root,a.path)
    }
    fun open(a: Attachment) {
        val uri=FileProvider.getUriForFile(c,"${c.packageName}.files",file(a))
        c.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(uri,a.mime)
            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    /** Shared/importing/exporting blobs are protected by the same lock. A durable erasure job retries failures. */
    suspend fun eraseDeletedContent(repo: TodoRepository,ids: Set<String>,definitions: Set<String>,hashes: Set<String>) = withContext(Dispatchers.IO) {
        BlobLock.withLock {
            val existing=repo.dao.occurrences().map { it.id }.toSet()
            val removed=ids-existing
            val rollback=File(c.filesDir,"restore-rollback.json")
            if(rollback.exists()) {
                val data=Codec.decodeFromString<BackupData>(rollback.readText())
                val currentDefinitions=repo.dao.definitions().map { it.id }.toSet()
                val next=data.copy(occurrences=data.occurrences.filterNot { it.id in removed },
                    definitions=data.definitions.filterNot { it.id in definitions && it.id !in currentDefinitions },
                    logs=data.logs.filterNot { it.occurrenceId in removed },trash=data.trash.filterNot { it.occurrenceId in removed },
                    retired=data.retired.filterNot { it.definitionId in definitions })
                val temp=File(c.filesDir,"restore-rollback.tmp")
                FileOutputStream(temp).use { out->out.write(Codec.encodeToString(next).toByteArray());out.fd.sync() }
                android.system.Os.rename(temp.path,rollback.path)
            }
            repo.db.withTransaction {
            val live=AttachmentCenter(repo).allReferences()
            val back=if(rollback.exists()) Codec.decodeFromString<BackupData>(rollback.readText()) else null
            val protected=live.map { it.sha256 }.toSet()+back?.let { referencedAttachments(it).map { a->a.sha256 }.toSet() }.orEmpty()
            hashes.filterNot { it in protected }.forEach { hash ->
                require(hash.matches(Regex("[a-f0-9]{64}")))
                val file=File(root,hash)
                check(!file.exists() || file.delete()) { tr("附件清理需重试") }
            }
            }
        }
    }
    suspend fun collectOrphans(repo: TodoRepository) = withContext(Dispatchers.IO) { BlobLock.withLock {
        val live=AttachmentCenter(repo).allReferences()
        val rollback=File(c.filesDir,"restore-rollback.json").takeIf { it.exists() }?.let { file ->
            runCatching { Codec.decodeFromString<BackupData>(file.readText()) }.getOrNull()
        }
        val protected=(live+repo.dao.trash().flatMap { it.before().task().attachments }).map { it.sha256 }.toSet()+rollback?.let { b -> referencedAttachments(b).map { it.sha256 }.toSet() }.orEmpty()
        val cutoff=System.currentTimeMillis()-7*86400000L
        root.listFiles()?.filter { it.lastModified()<cutoff && it.name !in protected }?.forEach { file ->
            if(file.isFile && (file.name.matches(Regex("[a-f0-9]{64}")) || file.name.startsWith(".import-") || file.name.startsWith(".restore-"))) file.delete()
        }
    } }
}
fun copyLimited(input: InputStream,out: OutputStream,max: Long): Long {
    var total=0L;val buffer=ByteArray(65536)
    while(true) { val n=input.read(buffer);if(n<0) break;total+=n;require(total<=max) { tr("文件超过允许大小") };out.write(buffer,0,n) };return total
}
@Serializable data class BackupData(val formatVersion: Int = 3,val createdAt: Long = System.currentTimeMillis(),
    val definitions: List<Definition>,val occurrences: List<Occurrence>,val calendars: List<CalendarEntity>,val logs: List<ActionLog>,val settings: AppSettings,
    val trash: List<TrashEntry> = emptyList(),val retired: List<RetiredOccurrence> = emptyList(),
    val attachmentBin: List<AttachmentBinEntry> = emptyList(),val attachmentOrigins: List<AttachmentOrigin> = emptyList(),
    val focusRecords: List<cn.local.todo.focus.FocusRecordRow> = emptyList())
@Serializable data class BackupManifest(val format: String = "local-todo",val version: Int = 3,val dataSha256: String,val attachments: Map<String,Long>)
data class PreparedBackup(val folder: File,val data: BackupData,val files: List<Attachment>)
class BackupManager(private val c: Context,private val repo: TodoRepository) {
    private val attachments=AttachmentStore(c)
    suspend fun export(uri: Uri) = withContext(Dispatchers.IO) {
        repo.purgeExpiredTrash();AttachmentCenter(repo).erase(expiredOnly=true)
        BlobLock.withLock {
        val snapshot=repo.db.withTransaction { snapshotData() }
        val blobs=referenced(snapshot).distinctBy { it.sha256 }
        val temp=File(c.cacheDir,"backup-${newId()}").apply { mkdirs() }
        try {
            val data=File(temp,"data.json").apply { writeText(Codec.encodeToString(snapshot)) }
            require(data.length()<=32*1024*1024L && blobs.size+2<=20000 && data.length()+blobs.sumOf { it.size }<=498*1024*1024L) { tr("数据超过当前备份格式的大小限制") }
            val manifest=BackupManifest(dataSha256=sha256(data),attachments=blobs.associate { it.sha256 to it.size })
            c.contentResolver.openOutputStream(uri,"wt")!!.use { stream -> ZipOutputStream(BufferedOutputStream(stream)).use { zip ->
                zip.putNextEntry(ZipEntry("manifest.json"));zip.write(Codec.encodeToString(manifest).toByteArray());zip.closeEntry()
                zip.putNextEntry(ZipEntry("data.json"));data.inputStream().use { it.copyTo(zip) };zip.closeEntry()
                blobs.forEach { a -> val file=attachments.file(a);require(file.exists() && file.length()==a.size && sha256(file)==a.sha256) { tr("附件缺失或损坏：{0}" ,a.name) }
                    zip.putNextEntry(ZipEntry("attachments/${a.sha256}"));file.inputStream().use { it.copyTo(zip) };zip.closeEntry() }
            } }
        } finally { temp.deleteRecursively() }
        BackupStatusStore(c).recordSuccess(System.currentTimeMillis())
        }
    }
    suspend fun prepare(uri: Uri): PreparedBackup = withContext(Dispatchers.IO) {
        val temp=File(c.cacheDir,"restore-${newId()}").apply { mkdirs() }
        try {
            var total=0L;val seen=mutableSetOf<String>()
            c.contentResolver.openInputStream(uri)!!.use { stream -> ZipInputStream(BufferedInputStream(stream)).use { zip ->
                while(true) {
                    val entry=zip.nextEntry?:break;val name=entry.name
                    require(!entry.isDirectory && (name in listOf("manifest.json","data.json") || name.matches(Regex("attachments/[a-f0-9]{64}")))) { tr("备份包含非法路径") }
                    require(seen.add(name) && seen.size<=20000) { tr("备份条目重复或过多") }
                    val out=File(temp,name);out.parentFile?.mkdirs()
                    total+=out.outputStream().use { copyLimited(zip,it,if(name=="manifest.json") 2*1024*1024L else if(name=="data.json") 32*1024*1024L else 50*1024*1024L) }
                    require(total<=500*1024*1024L) { tr("备份解压内容超过 500 MB") };zip.closeEntry()
                }
            } }
            val manifest=Codec.decodeFromString<BackupManifest>(File(temp,"manifest.json").readText())
            require(manifest.format=="local-todo" && manifest.version in 1..3) { tr("不支持此备份格式") }
            val json=File(temp,"data.json");require(sha256(json)==manifest.dataSha256) { tr("备份数据校验失败") }
            val data=Codec.decodeFromString<BackupData>(json.readText());require(data.formatVersion in 1..3 && data.formatVersion==manifest.version) { tr("备份版本过新") }
            validate(data)
            val files=referenced(data).distinctBy { it.sha256 }
            require(manifest.attachments.keys==files.map { it.sha256 }.toSet()) { tr("附件清单不一致") }
            require(seen==manifest.attachments.keys.map { "attachments/$it" }.toSet()+setOf("manifest.json","data.json")) { tr("备份包含多余条目") }
            for(a in files) {
                attachments.file(a)
                val f=File(temp,"attachments/${a.sha256}")
                require(f.exists() && f.length()==a.size && manifest.attachments[a.sha256]==a.size && sha256(f)==a.sha256) { tr("附件校验失败：{0}" ,a.name) }
            }
            PreparedBackup(temp,data,files)
        } catch(e:Exception) { temp.deleteRecursively();throw e }
    }
    suspend fun restore(prepared: PreparedBackup) = withContext(Dispatchers.IO) {
        BlobLock.withLock {
        val data=prepared.data
        // Content-addressed blobs are installed before the atomic DB transaction. Old blobs remain
        // available for rollback and are never overwritten with unverified bytes.
        for(a in prepared.files) {
            val dest=attachments.file(a)
            if(!dest.exists() || dest.length()!=a.size || sha256(dest)!=a.sha256) {
                val tmp=File(attachments.root,".restore-${newId()}");File(prepared.folder,"attachments/${a.sha256}").copyTo(tmp)
                android.system.Os.rename(tmp.path,dest.path)
            }
        }
        val rollback=repo.db.withTransaction { snapshotData() }
        val rollbackTemp=File(c.filesDir,"restore-rollback.tmp")
        FileOutputStream(rollbackTemp).use { out -> out.write(Codec.encodeToString(rollback).toByteArray());out.fd.sync() }
        android.system.Os.rename(rollbackTemp.path,File(c.filesDir,"restore-rollback.json").path)
        repo.db.withTransaction {
            repo.dao.clearFocusRecords();repo.dao.clearAttachmentBin();repo.dao.clearAttachmentOrigins();repo.dao.clearSyncMeta();repo.dao.clearTrash();repo.dao.clearRetired();repo.dao.clearEvents();repo.dao.clearOccurrences();repo.dao.clearDefinitions();repo.dao.clearCalendars();repo.dao.clearLogs()
            data.definitions.forEach { repo.dao.put(it) };data.occurrences.forEach { repo.dao.put(it.copy(version=it.version+1,snoozeUntil=null)) }
            data.trash.forEach { repo.dao.put(it) };data.retired.forEach { repo.dao.put(it) }
            data.attachmentBin.forEach { repo.dao.put(it) };data.focusRecords.forEach { row ->
                val record=row.record()
                val item=record.taskId?.let {repo.dao.occurrence(it)}
                val series=item?.let {repo.dao.definition(it.definitionId)?.focusSeriesId?:it.definitionId}
                repo.dao.put(cn.local.todo.focus.FocusRecordRow.from(record.copy(seriesId=record.seriesId?:series)))
            }
            referenced(data).distinctBy { it.id }.forEach { repo.dao.put(AttachmentOrigin(it.id,"BACKUP",System.currentTimeMillis())) }
            data.calendars.forEach { repo.dao.put(it) };data.logs.forEach { repo.dao.log(it) }
            // Vendor background confirmation describes this installation, not portable data.
            repo.dao.put(RestoreSettings(1,Codec.encodeToString(data.settings.forBackupRestore())));repo.dao.dirty()
        }
        finishSettingsRestore(repo)
        c.getSystemService(android.app.NotificationManager::class.java).cancelAll();BootMirror.ringing(c,emptySet());RingingService.refresh(c)
        // Recreate only future points; import never replays old alarms.
        repo.rebuildAfterRestore();c.app.focus.reconcile();repo.dao.clearRestoreSettings();prepared.folder.deleteRecursively()
        }
        repo.purgeExpiredTrash();AttachmentCenter(repo).erase(expiredOnly=true)
    }
    private suspend fun snapshotData()=BackupData(definitions=repo.dao.definitions(),occurrences=repo.dao.occurrences(),calendars=repo.dao.calendars(),logs=repo.dao.logs(),settings=repo.settings.get(),trash=repo.dao.trash(),retired=repo.dao.retired(),attachmentBin=repo.dao.attachmentBin(),attachmentOrigins=repo.dao.attachmentOrigins(),focusRecords=repo.dao.focusRecords())
    private fun referenced(data: BackupData) = referencedAttachments(data)
    private fun validate(data: BackupData) {
        data.settings.focus.validate()
        require(data.focusRecords.size<=100000 && data.focusRecords.map {it.id}.toSet().size==data.focusRecords.size)
        data.focusRecords.forEach {row ->
            val record=row.record();record.validate()
            require(row.id==record.id && row.ended==record.ended && row.duration==record.duration && row.completed==record.completed)
        }
        require(data.definitions.size<=100000 && data.occurrences.size<=100000) { tr("备份任务数量过多") }
        require(data.trash.size<=100000 && data.retired.size<=100000)
        require(data.attachmentBin.size<=100000 && data.attachmentBin.map { it.id }.toSet().size==data.attachmentBin.size)
        data.attachmentBin.forEach { b ->
            require(b.deletedAt>=0 && b.expiresAt==Math.addExact(b.deletedAt,TrashPolicy.RETENTION))
            val refs=b.references();require(refs.isNotEmpty() && refs.size<=100000)
            refs.forEach { link -> require(link.attachment.sha256==b.sha256 && link.owner.matches(Regex("(task|rule):[a-f0-9-]{36}")));attachments.file(link.attachment);require(link.attachment.size in 0..50L*1024*1024) }
        }
        require(data.attachmentOrigins.map { it.attachmentId }.toSet().size==data.attachmentOrigins.size)
        require(data.attachmentOrigins.all { it.source in listOf("LOCAL","LAN","BACKUP") && it.acquiredAt>=0 })
        require(data.trash.map { it.occurrenceId }.toSet().size==data.trash.size)
        val originals=data.occurrences.associateBy { it.id }
        data.trash.forEach { entry ->
            val before=entry.before();val current=originals[entry.occurrenceId]
            require(entry.deletedAt>=0 && entry.expiresAt==Math.addExact(entry.deletedAt,TrashPolicy.RETENTION))
            require(before.id==entry.occurrenceId && before.state in listOf("OPEN","COMPLETED","SKIPPED") && current?.state=="DELETED")
            require(before.definitionId==current.definitionId && before.version<current.version)
            val task=before.task();task.validate()
            require(before.due==task.dueMillis() && before.date==task.date && before.category==task.category && before.priority==task.priority)
        }
        require(data.retired.map { it.definitionId to it.occurrenceKey }.toSet().size==data.retired.size)
        require(data.retired.all { marker->data.definitions.any { it.id==marker.definitionId } })
        val ids=data.definitions.map { it.id }.toSet();require(ids.size==data.definitions.size && data.occurrences.map { it.id }.toSet().size==data.occurrences.size) { tr("任务标识重复") }
        require(data.occurrences.map { it.definitionId to it.occurrenceKey }.toSet().size==data.occurrences.size) { tr("重复实例标识冲突") }
        data.definitions.forEach { require(it.id.matches(Regex("[a-f0-9-]{36}")));it.task().validate() }
        data.occurrences.forEach {
            require(it.definitionId in ids && it.id.matches(Regex("[a-f0-9-]{36}")) && it.state in TaskState.entries.map { s->s.name })
            val task=it.task();task.validate()
            require(it.due==task.dueMillis() && it.date==task.date && it.priority==task.priority && it.category==task.category && it.search==(task.title+"\n"+task.note).lowercase()) { tr("待办索引与内容不一致") }
        }
        data.calendars.forEach { val year=Codec.decodeFromString<CalendarYear>(it.data);year.validate();require(year.year==it.year) }
        require(data.calendars.map { it.year }.toSet().size==data.calendars.size)
        require(data.settings.snooze in 1..10080 && data.settings.theme in listOf("SYSTEM","LIGHT","DARK"));java.time.LocalTime.parse(data.settings.allDayTime)
    }
}
suspend fun finishSettingsRestore(repo: TodoRepository) {
    // The marker stays until all future events have been rebuilt. A killed restore must be
    // recoverable even between the settings commit and the reminder registration.
    repo.dao.restoreSettings()?.let { repo.settings.set(Codec.decodeFromString<AppSettings>(it.data)) }
}

private fun referencedAttachments(data: BackupData)=data.definitions.flatMap { it.task().attachments }+
    data.occurrences.flatMap { it.task().attachments }+data.trash.flatMap { it.before().task().attachments }+data.attachmentBin.flatMap { it.references().map(AttachmentLink::attachment) }
class BackupStatusStore(context: Context) {
    private val prefs=context.getSharedPreferences("backup-status",Context.MODE_PRIVATE)
    fun lastSuccess()=prefs.getLong("last-success",0)
    fun recordSuccess(at: Long) { check(prefs.edit().putLong("last-success",at).commit()) }
}
