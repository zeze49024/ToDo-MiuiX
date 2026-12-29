package cn.local.todo.data

import cn.local.todo.i18n.tr

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.room.withTransaction
import cn.local.todo.domain.*
import cn.local.todo.app
import cn.local.todo.reminder.*
import cn.local.todo.widget.refreshWidgets
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.time.*

class TodoRepository(val context: Context,val db: TodoDatabase,val settings: SettingsStore) {
    val dao = db.dao()
    private val mutex = Mutex()
    internal suspend fun <T> syncLocked(block: suspend ()->T): T = mutex.withLock { block() }
    internal suspend fun syncEvents(item: Occurrence) { createEvents(item) }
    internal suspend fun syncDelete(item: Occurrence) { moveToTrash(item) }
    internal suspend fun syncChanged(ids: List<String>) { ids.forEach { Notifications.dismiss(context,it) };RingingService.refresh(context);changed() }
    lateinit var scheduler: ReminderScheduler
    /** Pin this occurrence only. Do not change versions or reschedule its reminders. */
    suspend fun pin(ids: Set<String>, pinned: Boolean): Int {
        val count=mutex.withLock { db.withTransaction {
            var changed=0
            ids.toList().chunked(500).forEach { chunk -> dao.occurrencesByIds(chunk).filter { it.state!="DELETED" && it.pinned!=pinned }.forEach {
                dao.put(it.copy(pinned=pinned));dao.log(ActionLog(occurrenceId=it.id,action=if(pinned) "PIN" else "UNPIN"));changed++
            } };changed
        } }
        refreshWidgets(context);return count
    }
    /** Change organization metadata without recreating occurrences or their reminder events. */
    suspend fun updateGroup(tag: Boolean,old: String?,name: String?) {
        val next=name?.trim()
        require(next==null || next.isNotEmpty()) { tr("名称不能为空") }
        require(tag || next!="未分类") { tr("未分类用于收纳没有分组的待办，请使用其他名称") }
        mutex.withLock {
            val current=settings.get()
            val names=if(tag) current.tags else current.categories
            require(next==null || next==old || next !in names) { tr("这个名称已经存在") }
            fun update(task: TaskContent): TaskContent = if(tag) task.copy(tags=task.tags.mapNotNull { if(it==old) next else it }.distinct()) else if(task.category==old) task.copy(category=next?:"") else task
            db.withTransaction {
                cn.local.todo.sync.SyncStore(this@TodoRepository).groupChange(tag,old,next)
                if(old!=null) {
                    dao.definitions().forEach { def -> val task=def.task();val updated=update(task);if(updated!=task) dao.put(def.copy(content=Codec.encodeToString(updated))) }
                    dao.occurrences().forEach { item -> val task=item.task();val updated=update(task);if(updated!=task) dao.put(item.copy(content=Codec.encodeToString(updated),category=updated.category)) }
                }
                settings.update { value ->
                    val existing=if(tag) value.tags else value.categories
                    val updated=(existing.mapNotNull { if(it==old) next else it }+if(old==null && next!=null) listOf(next) else emptyList()).distinct()
                    if(tag) value.copy(tags=updated) else value.copy(categories=updated)
                }
            }
        }
        if(!tag && old!=null) cn.local.todo.widget.renameWidgetGroup(context,old,next)
        changed()
    }
    suspend fun calendar() = WorkCalendar(dao.calendars().associate { it.year to Codec.decodeFromString<CalendarYear>(it.data) })
    suspend fun initialize() {
        cn.local.todo.sync.SyncStore(this).finishGroups()
        val restoring=dao.restoreSettings()!=null
        finishSettingsRestore(this)
        mutex.withLock { if (dao.calendars().isEmpty()) {
            val year=WorkCalendar.default2026(); dao.put(CalendarEntity(year.year,Codec.encodeToString(year)))
        } }
        if(restoring) {
            context.getSystemService(android.app.NotificationManager::class.java).cancelAll()
            BootMirror.ringing(context,emptySet());RingingService.refresh(context)
            rebuildAfterRestore();context.app.focus.reconcile();dao.clearRestoreSettings()
        } else reconcile()
        purgeExpiredTrash()
        AttachmentCenter(this).erase(expiredOnly=true)
        TrashMaintenance.schedule(context,dao.trash().minOfOrNull { it.expiresAt })
    }
    suspend fun create(content: TaskContent): String {
        content.validate()
        if(content.repeat.kind==RepeatKind.WORKDAY) {
            val year=LocalDate.parse(content.date!!).year
            require(calendar().years.containsKey(year)) { tr("{0} 年工作日安排未确认，请先在设置中导入年度日历" ,year) }
        }
        val def=Definition(newId(),Codec.encodeToString(content))
        var first=""
        mutex.withLock { db.withTransaction {
            dao.put(def)
            if(content.kind==TimeKind.NONE || content.repeat.kind==RepeatKind.NONE) {
                val item=Occurrence.create(def,content,content.date?:"undated");first=item.id;dao.put(item);createEvents(item)
            } else {
                val generated=generate(def); first=generated.firstOrNull()?.id ?: ""
                require(first.isNotEmpty()) { tr("此规则没有有效发生日期，请调整首次日期或结束条件") }
            }
            dao.log(ActionLog(occurrenceId=first,action="CREATE"));dao.dirty()
        } }
        changed(); return first
    }
    suspend fun edit(id: String,content: TaskContent,future: Boolean) {
        content.validate()
        mutex.withLock { db.withTransaction {
            val old=dao.occurrence(id)?.takeIf { it.state!="DELETED" }?:return@withTransaction
            if(future) {
                val def=dao.definition(old.definitionId)!!
                val cutoff=runCatching { LocalDate.parse(old.occurrenceKey).toString() }.getOrNull() ?: old.date ?: LocalDate.now().toString()
                dao.put(def.copy(effectiveUntil=LocalDate.parse(cutoff).minusDays(1).toString()))
                dao.occurrencesForDefinition(def.id).filter { it.state=="OPEN" && it.id!=id && it.occurrenceKey>=cutoff }.forEach {
                    moveToTrash(it)
                }
                val next=Definition(newId(),Codec.encodeToString(content),effectiveFrom=content.date,focusSeriesId=def.focusSeriesId?:def.id)
                dao.put(next)
                val updated=old.copy(definitionId=next.id,occurrenceKey=content.date?:"undated",content=Codec.encodeToString(content),
                    search=(content.title+"\n"+content.note).lowercase(),due=content.dueMillis(),date=content.date,priority=content.priority,category=content.category,version=old.version+1,snoozeUntil=null)
                dao.cancelEvents(id);dao.put(updated);createEvents(updated);generate(next)
            } else {
                val updated=old.copy(content=Codec.encodeToString(content),search=(content.title+"\n"+content.note).lowercase(),due=content.dueMillis(),date=content.date,
                    priority=content.priority,category=content.category,version=old.version+1,snoozeUntil=null)
                dao.cancelEvents(id);dao.put(updated);createEvents(updated)
            }
            dao.log(ActionLog(occurrenceId=id,action=if(future) "EDIT_FUTURE" else "EDIT"));dao.dirty()
        } }
        changed()
    }
    suspend fun state(id: String,state: TaskState,stopFuture: Boolean=false) {
        mutex.withLock { db.withTransaction {
            val item=dao.occurrence(id)?:return@withTransaction
            if(item.state=="DELETED") return@withTransaction
            if(state==TaskState.DELETED) moveToTrash(item)
            else dao.put(item.copy(state=state.name,ended=if(state==TaskState.OPEN) null else System.currentTimeMillis(),version=item.version+1,snoozeUntil=null))
            dao.cancelEvents(id)
            if(state==TaskState.OPEN) createEvents(dao.occurrence(id)!!)
            if(stopFuture) {
                dao.definition(item.definitionId)?.let { dao.put(it.copy(active=false)) }
                dao.occurrencesForDefinition(item.definitionId).filter { it.state=="OPEN" && it.occurrenceKey>item.occurrenceKey }.forEach {
                    moveToTrash(it)
                }
            }
            dao.log(ActionLog(occurrenceId=id,action=state.name));dao.dirty()
        } }
        Notifications.dismiss(context,id); RingingService.refresh(context); changed()
    }
    /** Called only inside the repository's DB transaction; repeated deletion never extends retention. */
    private suspend fun moveToTrash(item: Occurrence,at: Long=System.currentTimeMillis()) {
        if(item.state=="DELETED") return
        cn.local.todo.sync.SyncStore(this).deleted(item)
        dao.put(TrashPolicy.entry(item,at))
        dao.put(item.copy(state="DELETED",ended=at,version=item.version+1,snoozeUntil=null))
        dao.cancelEvents(item.id)
    }
    suspend fun restoreTrash(ids: Set<String>): Int = withContext(Dispatchers.IO + NonCancellable) {
        val restored=mutex.withLock { db.withTransaction {
            val now=System.currentTimeMillis();val changed=mutableListOf<String>()
            for(id in ids) {
                val entry=dao.trash(id)?:continue
                val current=dao.occurrence(id)?.takeIf { it.state=="DELETED" }?:continue
                if(!TrashPolicy.restorable(entry,now)) continue
                val before=entry.before()
                val next=before.copy(version=current.version+1,snoozeUntil=before.snoozeUntil?.takeIf { it>now })
                dao.eraseSyncMeta("tomb:TASK:${next.definitionId}|${next.occurrenceKey}")
                dao.cancelEvents(id);dao.put(next);dao.deleteTrash(id);createEvents(next)
                if(next.state=="OPEN" && !next.paused && next.snoozeUntil!=null) dao.put(ReminderEvent(newId(),id,next.version,
                    next.snoozeUntil,next.task().mode.name,"SNOOZE",elapsedAt=SystemClock.elapsedRealtime()+next.snoozeUntil-now,boot=bootCount()))
                dao.log(ActionLog(occurrenceId=id,action="TRASH_RESTORE"));changed+=id
            }
            if(changed.isNotEmpty()) dao.dirty()
            changed
        } }
        syncBatch(restored);restored.size
    }
    suspend fun purgeExpiredTrash(now: Long=System.currentTimeMillis()): Int = eraseTrash(null,true,now)
    suspend fun eraseTrash(ids: Set<String>?,expiredOnly: Boolean=false,now: Long=System.currentTimeMillis()): Int = withContext(Dispatchers.IO + NonCancellable) {
        val candidates=mutableSetOf<String>();val removedDefinitions=mutableSetOf<String>()
        val erased=mutex.withLock { db.withTransaction {
            val entries=dao.trash().filter { (ids==null || it.occurrenceId in ids) && (!expiredOnly || it.expiresAt<=now) }
            val deleted=mutableListOf<String>();val definitions=mutableSetOf<String>()
            for(entry in entries) {
                val id=entry.occurrenceId;val current=dao.occurrence(id)
                if(current?.state=="DELETED") {
                    candidates+=entry.before().task().attachments.map { it.sha256 }
                    candidates+=current.task().attachments.map { it.sha256 }
                    dao.put(RetiredOccurrence(current.definitionId,current.occurrenceKey))
                    dao.eraseEvents(id);dao.eraseLogs(id);dao.eraseOccurrence(id)
                    definitions+=current.definitionId;deleted+=id
                }
                dao.deleteTrash(id)
            }
            for(id in definitions) {
                val definition=dao.definition(id)?:continue
                if(dao.occurrencesForDefinition(id).isEmpty() && (!definition.active || definition.task().repeat.kind==RepeatKind.NONE)) {
                    candidates+=definition.task().attachments.map { it.sha256 };removedDefinitions+=id
                    dao.eraseDefinition(id);dao.deleteRetired(id)
                }
            }
            if(deleted.isNotEmpty()) { dao.put(ErasureJob(newId(),Codec.encodeToString(TrashErasure(deleted.toSet(),removedDefinitions,candidates))));dao.dirty() }
            deleted
        } }
        if(erased.isNotEmpty()) {
            cn.local.todo.widget.forgetWidgetUndo(context,erased.toSet())
            syncBatch(erased)

        }
        finishErasureJobs()
        erased.size
    }
    suspend fun finishErasureJobs() {
        for(job in dao.erasureJobs()) try {
            val data=Codec.decodeFromString<TrashErasure>(job.data)
            cn.local.todo.widget.forgetWidgetUndo(context,data.ids)
            AttachmentStore(context).eraseDeletedContent(this,data.ids,data.definitions,data.hashes)
            dao.eraseJob(job.id)
        } catch(e: Exception) { android.util.Log.e("TodoTrash","Attachment cleanup will retry",e) }
    }
    /** One transaction for all selected occurrences; definitions and future repetitions stay untouched. */
    suspend fun batchState(ids: Set<String>, state: TaskState): BatchReceipt = withContext(Dispatchers.IO + NonCancellable) {
        require(state == TaskState.COMPLETED || state == TaskState.DELETED)
        val receipt = mutex.withLock { db.withTransaction {
            val changed = mutableListOf<BatchEntry>()
            val ended = System.currentTimeMillis()
            ids.toList().chunked(500).forEach { chunk ->
                dao.occurrencesByIds(chunk).filter { BatchActionPolicy.canApply(it, state) }.forEach { item ->
                    val version = item.version + 1
                    if(state==TaskState.DELETED) moveToTrash(item,ended)
                    else dao.put(item.copy(state = state.name, ended = ended, version = version, snoozeUntil = null))
                    dao.cancelEvents(item.id)
                    dao.log(ActionLog(occurrenceId = item.id, action = "BATCH_${state.name}"))
                    changed += BatchEntry(item, version)
                }
            }
            if(changed.isNotEmpty()) dao.dirty()
            BatchReceipt(state, changed)
        } }
        syncBatch(receipt.entries.map { it.before.id })
        receipt
    }

    /** Undo only still-unmodified completions; preserve edits such as checklist changes. */
    suspend fun undoBatch(receipt: BatchReceipt): Int = withContext(Dispatchers.IO + NonCancellable) {
        require(receipt.state == TaskState.COMPLETED)
        val restored = mutex.withLock { db.withTransaction {
            val ids = mutableListOf<String>()
            val now = System.currentTimeMillis()
            receipt.entries.forEach { entry ->
                val current = dao.occurrence(entry.before.id)
                if(current != null && BatchActionPolicy.canUndo(current, entry)) {
                    val next = current.copy(state = entry.before.state, ended = entry.before.ended,
                        version = current.version + 1, snoozeUntil = entry.before.snoozeUntil?.takeIf { it > now })
                    dao.cancelEvents(current.id); dao.put(next); createEvents(next)
                    if(!next.paused && next.snoozeUntil != null) dao.put(ReminderEvent(newId(), next.id, next.version,
                        next.snoozeUntil, next.task().mode.name, "SNOOZE", elapsedAt = SystemClock.elapsedRealtime() + (next.snoozeUntil - now), boot = bootCount()))
                    dao.log(ActionLog(occurrenceId = current.id, action = "BATCH_UNDO")); ids += current.id
                }
            }
            if(ids.isNotEmpty()) dao.dirty()
            ids
        } }
        syncBatch(restored)
        restored.size
    }
    private suspend fun syncBatch(ids: List<String>) {
        if(ids.isEmpty()) return
        ids.forEach { id -> runCatching { Notifications.dismiss(context, id) } }
        // The committed dirty operation remains recoverable if an OEM rejects reminder synchronization.
        runCatching { RingingService.refresh(context); changed() }
            .onFailure { android.util.Log.e("Todo", "Batch reminder synchronization will retry", it) }
    }
    suspend fun checklist(id: String,checkId: String) {
        mutex.withLock { db.withTransaction {
            val old=dao.occurrence(id)?.takeIf { it.state!="DELETED" }?:return@withTransaction
            val task=old.task();dao.put(old.copy(content=Codec.encodeToString(task.copy(checklist=task.checklist.map { if(it.id==checkId) it.copy(done=!it.done) else it }))))
        } }; refreshWidgets(context)
    }
    suspend fun stopRing(id: String) {
        mutex.withLock { db.withTransaction {
            dao.eventsForOccurrence(id).filter { it.state in listOf("RINGING","NOTIFIED","DISPATCHING") }.forEach { dao.eventState(it.id,"HANDLED") }
            dao.log(ActionLog(occurrenceId=id,action="STOP_RING"));dao.dirty()
        } };Notifications.dismiss(context,id);RingingService.refresh(context);changed()
    }
    suspend fun pause(id: String) {
        mutex.withLock { db.withTransaction {
            val old=dao.occurrence(id)?.takeIf { it.state!="DELETED" }?:return@withTransaction
            dao.put(old.copy(paused=true,version=old.version+1));dao.cancelEvents(id);dao.log(ActionLog(occurrenceId=id,action="STOP_FUTURE_REMINDERS"));dao.dirty()
        } };Notifications.dismiss(context,id);RingingService.refresh(context);changed()
    }
    suspend fun resume(id: String) {
        mutex.withLock { db.withTransaction {
            val old=dao.occurrence(id)?.takeIf { it.state!="DELETED" }?:return@withTransaction
            val next=old.copy(paused=false,version=old.version+1);dao.put(next);createEvents(next);dao.dirty()
        } };changed()
    }
    suspend fun snooze(id: String,minutes: Int,untilOverride: Long?=null) {
        require(minutes in 1..10080)
        val now=System.currentTimeMillis()
        require(untilOverride==null || untilOverride>now && untilOverride-now<=10080*60000L) { tr("指定延后时间需在未来 7 天内") }
        mutex.withLock { db.withTransaction {
            val old=dao.occurrence(id)?.takeIf { it.state!="DELETED" }?:return@withTransaction
            if(old.state!="OPEN") return@withTransaction
            dao.eventsForOccurrence(id).filter { it.state in listOf("RINGING","NOTIFIED","DISPATCHING") || it.kind=="SNOOZE" }.forEach { dao.eventState(it.id,"HANDLED") }
            val until=untilOverride?:now+minutes*60000L
            dao.put(old.copy(snoozeUntil=until,paused=false));dao.clearOverdue(id)
            dao.put(ReminderEvent(newId(),id,old.version,until,old.task().mode.name,"SNOOZE",elapsedAt=SystemClock.elapsedRealtime()+(until-now),boot=bootCount()))
            ensureOverdue(old.copy(snoozeUntil=until),now)
            dao.log(ActionLog(occurrenceId=id,action="SNOOZE:$minutes"));dao.dirty()
        } }; settings.update { it.copy(snooze=minutes) }; Notifications.dismiss(context,id);RingingService.refresh(context);changed()
    }
    suspend fun calendarRemovals(year: CalendarYear): List<Occurrence> {
        year.validate()
        return mutex.withLock { calendarChanges(year).first }
    }
    suspend fun importCalendar(year: CalendarYear) {
        year.validate()
        mutex.withLock { db.withTransaction {
            val (removed,restored)=calendarChanges(year)
            dao.put(CalendarEntity(year.year,Codec.encodeToString(year)))
            removed.forEach { item ->
                dao.cancelEvents(item.id)
                moveToTrash(item)
                dao.log(ActionLog(occurrenceId=item.id,action="CALENDAR_REMOVE"))
            }
            restored.forEach { item ->
                val next=item.copy(state="OPEN",version=item.version+1)
                dao.deleteTrash(item.id);dao.put(next);createEvents(next)
                dao.log(ActionLog(occurrenceId=item.id,action="CALENDAR_RESTORE"))
            }
            dao.dirty()
        } }
        reconcile()
    }
    private suspend fun calendarChanges(year: CalendarYear): Pair<List<Occurrence>,List<Occurrence>> {
        val cal=calendar().let { WorkCalendar(it.years+(year.year to year)) }
        val now=System.currentTimeMillis()
        val ringing=dao.ringing().map { it.occurrenceId }.toSet()
        val lastActions=dao.logs().sortedBy { it.at }.associate { it.occurrenceId to it.action }
        val removed=mutableListOf<Occurrence>();val restored=mutableListOf<Occurrence>()
        dao.definitions().filter { it.active && it.task().repeat.kind==RepeatKind.WORKDAY }.forEach { def ->
            val task=def.task();val anchor=LocalDate.parse(task.date!!)
            val items=dao.occurrencesForDefinition(def.id)
            val end=items.mapNotNull { runCatching { LocalDate.parse(it.occurrenceKey) }.getOrNull() }.maxOrNull()?:anchor
            val from=maxOf(anchor,def.effectiveFrom?.let(LocalDate::parse)?:anchor)
            val rule=def.effectiveUntil?.let { limit -> task.repeat.copy(until=minOf(limit,task.repeat.until?:limit)) }?:task.repeat
            val expected=RecurrenceEngine.generate(anchor,rule,from,end,cal,10000).dates.map { it.date.toString() }.toSet()
            items.filter { (it.due?:0)>now && it.id !in ringing && !it.paused && it.snoozeUntil==null }.forEach { item ->
                val date=runCatching { LocalDate.parse(item.occurrenceKey) }.getOrNull()?:return@forEach
                val snapshot=item.task()
                val canonical=snapshot.copy(checklist=snapshot.checklist.map { it.copy(done=false) })==task.onDate(date)
                val action=lastActions[item.id]
                if(canonical && item.state=="OPEN" && action in listOf(null,"CREATE","CALENDAR_RESTORE") && item.occurrenceKey !in expected) removed+=item
                if(canonical && item.state=="DELETED" && action=="CALENDAR_REMOVE" && item.occurrenceKey in expected && dao.trash(item.id)?.let { TrashPolicy.restorable(it,now) }!=false) restored+=item
            }
        }
        return removed to restored
    }
    suspend fun calendarWarnings(): Set<Int> {
        val cal=calendar();val today=LocalDate.now()
        return dao.definitions().filter { it.active && it.task().repeat.kind==RepeatKind.WORKDAY }.mapNotNull { def ->
            val task=def.task();val anchor=LocalDate.parse(task.date)
            RecurrenceEngine.generate(anchor,task.repeat,maxOf(anchor,today),maxOf(anchor,today).plusDays(90),cal,400).unknownYear
        }.toSet()
    }
    suspend fun rebuildAfterRestore() {
        mutex.withLock { db.withTransaction { for(item in dao.open()) createEvents(item);dao.dirty() } };reconcile()
    }
    suspend fun reconcile() {
        val liveEnabled=settings.get().liveUpdates
        mutex.withLock { db.withTransaction {
            for(def in dao.definitions().filter { it.active }) generate(def)
            for(item in dao.open()) {
                ensureOverdue(item,System.currentTimeMillis())
                ensureLiveDeadline(item,System.currentTimeMillis(),liveEnabled)
            }
            dao.dirty()
        } };changed()
    }
    private suspend fun generate(def: Definition): List<Occurrence> {
        val task=def.task()
        val anchor=task.date?.let(LocalDate::parse)?:return emptyList()
        val zone=ZoneId.of(task.zone);val today=LocalDate.now(zone)
        val from=maxOf(anchor,def.effectiveFrom?.let(LocalDate::parse)?:anchor)
        // Include the longest lead time, then explicitly persist the next occurrence beyond the UI window.
        val maximumLead=task.reminders.maxOfOrNull { point -> maxOf(point.beforeMinutes,point.absoluteAt?.let { ((task.reminderAnchor(point.anchor)?:it)-it)/60000L }?:0L) }?:0L
        val window=maxOf(from,today.plusDays(90+maximumLead/1440))
        val until=def.effectiveUntil?.let(LocalDate::parse)
        val rule=if(until!=null) task.repeat.copy(until=minOf(until,task.repeat.until?.let(LocalDate::parse)?:until).toString()) else task.repeat
        val cal=calendar()
        val dates=RecurrenceEngine.generate(anchor,rule,from,minOf(window,from.plusYears(100)),cal,10000).dates.toMutableList()
        if(rule.kind!=RepeatKind.NONE) dates+=RecurrenceEngine.generate(anchor,rule,maxOf(from,window.plusDays(1)),maxOf(from,today).plusYears(100),cal,1).dates
        val existing=(dao.occurrenceKeys(def.id)+dao.retiredKeys(def.id)).toSet()
        return dates.distinctBy { it.date }.filter { it.date.toString() !in existing }.map {
            Occurrence.create(def,task.onDate(it.date),it.date.toString()).also { item -> dao.put(item);createEvents(item) }
        }
    }
    private suspend fun createEvents(item: Occurrence) {
        if(item.state!="OPEN" || item.paused) return
        val now=System.currentTimeMillis();val task=item.task()
        task.reminders.distinct().forEachIndexed { index,point ->
            task.reminderAnchor(point.anchor)?.let { base ->
                val at=point.absoluteAt?:base-point.beforeMinutes*60000L
                dao.put(ReminderEvent("${item.id}:${item.version}:$index",item.id,item.version,at,task.mode.name,state=if(at<=now) "MISSED" else "PLANNED"))
            }
        }
        ensureLiveDeadline(item,now,settings.get().liveUpdates)
        ensureOverdue(item,now)
    }
    private suspend fun ensureLiveDeadline(item: Occurrence,now: Long,enabled: Boolean) {
        val id="${item.id}:${item.version}:live-due"
        val existing=dao.event(id)
        val due=item.due
        if(!enabled || !LiveUpdatePolicy.eligible(item)) {
            if(existing?.state in listOf("PLANNED","REGISTERED")) dao.eventState(id,"CANCELLED")
            return
        }
        if(due==null || due<=now) return // Never replay historical deadlines during upgrade/recovery.
        // A configured reminder at the real deadline already covers this trigger; do not duplicate it.
        if(dao.eventsForOccurrence(item.id).any { it.version==item.version && it.kind=="POINT" && it.fireAt==due }) return
        if(existing==null || existing.state=="CANCELLED")
            dao.put(ReminderEvent(id,item.id,item.version,due,ReminderMode.NOTIFICATION.name,LiveUpdatePolicy.DEADLINE_KIND))
    }
    suspend fun setLiveUpdates(enabled: Boolean) {
        settings.update { it.copy(liveUpdates=enabled) }
        reconcile()
    }
    private suspend fun ensureOverdue(item: Occurrence,now: Long) {
        val minutes=item.task().overdueMinutes
        if(item.paused || item.state!="OPEN" || minutes==0 || item.due==null) return
        if(dao.hasOverdue(item.id)) return
        val step=minutes*60000L
        val after=maxOf(item.due,item.snoozeUntil?:item.due)
        val next=if(after+step>now) after+step else after+((now-after)/step+1)*step
        dao.put(ReminderEvent("${item.id}:${item.version}:overdue:$next",item.id,item.version,next,item.task().mode.name,"OVERDUE"))
    }
    fun bootCount() = Settings.Global.getInt(context.contentResolver,Settings.Global.BOOT_COUNT,0)
    private suspend fun changed() { scheduler.reschedule();LiveUpdates.reconcile(context);refreshWidgets(context);TrashMaintenance.schedule(context,dao.trash().minOfOrNull { it.expiresAt }) }
}
