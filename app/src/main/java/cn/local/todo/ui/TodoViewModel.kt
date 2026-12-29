package cn.local.todo.ui

import cn.local.todo.i18n.tr

import android.app.Application
import androidx.lifecycle.*
import cn.local.todo.app
import cn.local.todo.data.*
import cn.local.todo.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable
import java.time.*

@Serializable data class EditorSnapshot(val key: String,val initial: TaskContent,val draft: TaskContent,
    val future: Boolean=false,val permissionGuide: Boolean=false,val saveAfterGuide: Boolean=false)

data class Query(val text: String="",val category: String="",val priority: Int=-1,val state: String="",val limit: Int=100, val filter: TaskFilter=TaskFilter())
data class TaskResults(val query: Query? = null, val items: List<Occurrence> = emptyList(), val total: Int=0)
data class BatchFeedback(val token: String, val receipt: BatchReceipt? = null, val message: String? = null)
data class MultiSelection(val active: Boolean=false,val ids: Set<String> = emptySet())
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TodoViewModel(application: Application,private val savedState: SavedStateHandle): AndroidViewModel(application) {
    private var editorCache: EditorSnapshot?=savedState.get<String>("editor_snapshot")?.let { runCatching { Codec.decodeFromString<EditorSnapshot>(it) }.getOrNull() }
    fun editorSnapshot(key: String)=editorCache?.takeIf { it.key==key }
    fun rememberEditor(value: EditorSnapshot) {
        if(editorCache!=value) { editorCache=value;savedState["editor_snapshot"]=Codec.encodeToString(value) }
    }
    fun clearEditor() { editorCache=null;savedState.remove<String>("editor_snapshot") }
    val repo=application.app.repository
    val query=MutableStateFlow(Query())
    val results=query.flatMapLatest { q ->
        val f=q.filter.copy(text=q.text,state=q.state,category=q.category,priority=q.priority)
        combine(repo.dao.observeMatching(f.sql(q.limit)),repo.dao.observeMatchingCount(f.sql(count=true))) { rows,total -> TaskResults(q,rows,total) }
    }
        .stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),TaskResults())
    val tasks=results.map { it.items }
        .stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),emptyList())
    val categories=repo.dao.observeCategories().stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),emptyList())
    val tags=repo.dao.observeTagTokens().map { values -> values.flatMap { it.split('|').filter(String::isNotBlank) }.distinct().map { token ->
        token.chunked(2).map { it.toInt(16).toByte() }.toByteArray().toString(Charsets.UTF_8)
    } }.stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),emptyList())
    val reminderModes=repo.dao.observeReminderModes().stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),emptyList())
    val trash=repo.dao.observeTrash().flatMapLatest { entries -> flow {
        while(currentCoroutineContext().isActive) {
            val now=System.currentTimeMillis()
            emit(entries.filter { TrashPolicy.restorable(it,now) })
            val next=entries.filter { it.expiresAt>now }.minOfOrNull { it.expiresAt }?:break
            delay((next-now).coerceIn(1L,60_000L))
        }
    } }.stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),emptyList())
    private val profileClock=flow { while(currentCoroutineContext().isActive) { emit(System.currentTimeMillis());delay(30_000) } }
    val personal=profileClock.flatMapLatest { now ->
        val zone=ZoneId.systemDefault();val today=Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        combine(repo.dao.observePersonalCounts(now),repo.dao.observeCompletionTimes(CompletionHeatmap.start(today).atStartOfDay(zone).toInstant().toEpochMilli(),today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())) { counts,times ->
            PersonalSummary(counts,CompletionHeatmap.from(times,today,zone))
        }.flowOn(Dispatchers.Default)
    }.stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),PersonalSummary())
    fun completedOn(date: LocalDate,limit: Int): Flow<List<Occurrence>> {
        val zone=ZoneId.systemDefault()
        return repo.dao.observeCompletedOnDay(date.atStartOfDay(zone).toInstant().toEpochMilli(),date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),limit)
    }
    fun trashAction(ids: Set<String>,restore: Boolean) {
        if(batchBusy.value || ids.isEmpty()) return
        batchBusy.value=true
        viewModelScope.launch {
            try {
                val count=withContext(Dispatchers.IO) { if(restore) repo.restoreTrash(ids) else repo.eraseTrash(ids) }
                exitSelection()
                messages.emit(if(restore) tr("已恢复 {0} 项待办" ,count) else tr("已永久删除 {0} 项待办" ,count))
                if(restore && count<ids.size) messages.emit(tr("部分待办已到期或状态已变化，未恢复"))
            } catch(e: Exception) { messages.emit(e.message?:tr("回收站操作失败，请重试")) }
            finally { batchBusy.value=false }
        }
    }
    val settings=repo.settings.flow.stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),AppSettings())
    val messages=MutableSharedFlow<String>(extraBufferCapacity=8)
    val busy=MutableStateFlow(false)
    val batchBusy=MutableStateFlow(false)
    val selection=MutableStateFlow(MultiSelection())
    val widgetRequest=MutableStateFlow<cn.local.todo.widget.WidgetRoute?>(null)
    fun pin(ids: Set<String>, pinned: Boolean) {
        if(batchBusy.value || ids.isEmpty()) return
        batchBusy.value=true
        viewModelScope.launch {
            try { val count=withContext(Dispatchers.IO) { repo.pin(ids,pinned) };exitSelection();messages.emit(tr("已{0} {1} 项待办" ,if(pinned) tr("置顶") else tr("取消置顶"),count)) }
            catch(e: Exception) { messages.emit(e.message?:tr("置顶操作失败，请重试")) }
            finally { batchBusy.value=false }
        }
    }
    fun loadMore() {
        val q=query.value
        if(results.value.query==q && results.value.items.size<results.value.total && q.limit<Int.MAX_VALUE)
            query.value=q.copy(limit=(q.limit.toLong()+100).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
    }
    private var limitBeforeSelection=100
    fun enterSelection(id: String,loadAll: Boolean=true) {
        if(selection.value.active || busy.value || batchBusy.value) return
        if(loadAll) { limitBeforeSelection=query.value.limit;query.value=query.value.copy(limit=Int.MAX_VALUE) }
        selection.value=MultiSelection(true,setOf(id))
    }
    fun toggleSelection(id: String) {
        if(!selection.value.active || batchBusy.value) return
        selection.update { it.copy(ids=if(id in it.ids) it.ids-id else it.ids+id) }
    }
    fun selectAll(ids: Set<String>) { selection.update { it.copy(ids=if(ids.isNotEmpty() && it.ids.containsAll(ids)) emptySet() else ids) } }
    fun pruneSelection(ids: Set<String>) { selection.update { it.copy(ids=it.ids.intersect(ids)) } }
    fun exitSelection() { selection.value=MultiSelection();if(query.value.limit==Int.MAX_VALUE) query.value=query.value.copy(limit=limitBeforeSelection) }
    val batchFeedback=MutableStateFlow<BatchFeedback?>(null)
    fun batch(ids: Set<String>, state: TaskState) {
        if(batchBusy.value || ids.isEmpty()) return
        batchBusy.value=true
        viewModelScope.launch {
            try { batchFeedback.value=BatchFeedback(newId(),repo.batchState(ids,state)) }
            catch(e: Exception) { batchFeedback.value=BatchFeedback(newId(),message=e.message?:tr("批量操作失败，请重试")) }
            finally { batchBusy.value=false }
        }
    }
    fun acknowledgeBatch(token: String) { if(batchFeedback.value?.token==token) batchFeedback.value=null }
    fun undoBatch(receipt: BatchReceipt) {
        if(batchBusy.value) return
        batchBusy.value=true
        viewModelScope.launch {
            try { val restored=repo.undoBatch(receipt);messages.emit(tr("已撤销 {0} 项完成{1}" ,restored,if(restored<receipt.entries.size) tr("，已修改的待办保持现状") else "")) }
            catch(e: Exception) { messages.emit(e.message?:tr("撤销失败，请重试")) }
            finally { batchBusy.value=false }
        }
    }
    fun run(block: suspend ()->Unit) { viewModelScope.launch { busy.value=true;try { withContext(Dispatchers.IO) { block() } } catch(e:Exception) { messages.emit(e.message?:tr("操作失败，请重试")) } finally { busy.value=false } } }
    fun change(id: String,state: TaskState,future: Boolean=false)=run { repo.state(id,state,future) }
    fun setting(block: (AppSettings)->AppSettings)=run { repo.settings.update(block) }
}

data class PersonalSummary(val counts: PersonalCounts=PersonalCounts(0,0,0),val heatmap: CompletionHeatmap?=null)
