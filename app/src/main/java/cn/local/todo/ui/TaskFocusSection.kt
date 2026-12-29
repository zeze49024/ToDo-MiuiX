package cn.local.todo.ui

import cn.local.todo.i18n.tr

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.local.todo.app
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.focus.*
import kotlinx.coroutines.*
import java.time.*
import java.time.format.DateTimeFormatter

@Composable internal fun TaskFocusSection(vm: TodoViewModel,item: Occurrence) {
    val context=LocalContext.current
    val manager=context.app.focus
    val state=focusState(manager);val now=focusClock(manager,state)
    var series by rememberSaveable(item.id) {mutableStateOf(false)}
    var limit by rememberSaveable(item.id,series) {mutableIntStateOf(20)}
    val root by produceState(item.definitionId,item.definitionId) {value=vm.repo.dao.definition(item.definitionId)?.focusSeriesId?:item.definitionId}
    val flow=remember(item.id,root,series,limit) {vm.repo.dao.observeTaskFocus(item.id,root,series,limit)}
    val totalsFlow=remember(item.id,root,series) {vm.repo.dao.observeTaskFocusTotals(item.id,root,series)}
    val totals by totalsFlow.collectAsStateWithLifecycle(initialValue=TaskFocusTotals(0,0,0))
    val rows by flow.collectAsStateWithLifecycle(initialValue=emptyList())
    val records=remember(rows) {rows.map {it.record()}}
    val activeRoot by produceState<String?>(null,state?.taskId,state?.seriesId) {
        value=state?.seriesId?:state?.taskId?.let {vm.repo.dao.occurrence(it)}?.let {vm.repo.dao.definition(it.definitionId)?.focusSeriesId?:it.definitionId}
    }
    ContentSection(tr("待办专注统计"),Icons.Outlined.Timer,modifier=Modifier.testTag("task-focus-stats")) {
        if(item.task().repeat.kind!=RepeatKind.NONE) FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            FilterChip(!series,{series=false},label={Text(tr("当前期次"))},modifier=Modifier.testTag("task-focus-current"))
            FilterChip(series,{series=true},label={Text(tr("整个系列"))},modifier=Modifier.testTag("task-focus-series"))
        }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(28.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Column {Text(durationLabel(totals.duration),style=AppType.dashboardCount,color=MaterialTheme.colorScheme.primary,modifier=Modifier.testTag("task-focus-duration"));Text(tr("累计专注时长"),style=AppType.caption)}
            Column {Text("${totals.completed}",style=AppType.dashboardCount,color=permissionStatusColor(true),modifier=Modifier.testTag("task-focus-count"));Text(tr("完整番茄数"),style=AppType.caption)}
        }
        ContentHint(tr("统计本机已保存记录；不含休息和暂停，中断仅计实际时长。"))
        if(state?.active()==true && (state.taskId==item.id || series && activeRoot==root)) {
            FormDivider()
            Text(if(state.status==FocusStatus.PAUSED) tr("关联专注已暂停") else if(state.phase==FocusPhase.WORK) tr("关联专注进行中") else tr("关联专注正在休息"),style=AppType.cardTitle)
            val unsaved=if(state.phase==FocusPhase.WORK && rows.none {it.id==state.token}) state.spent(now) else 0L
            Text(tr("本阶段尚未入账 · {0}" ,durationLabel(unsaved)),style=AppType.caption,modifier=Modifier.testTag("task-focus-ongoing"))
            AppTextButton({context.startActivity(Intent(context,FocusActivity::class.java))},Modifier.testTag("task-focus-return")) {Text(tr("返回计时"))}
        }
        if(records.isEmpty()) Text(tr("还没有保存的专注记录"),style=AppType.body,color=LocalExtra.current.secondary)
        records.take(limit).forEach {record ->
            FormDivider()
            Text(record.title(),style=AppType.cardTitle)
            Text(Instant.ofEpochMilli(record.started).atZone(ZoneId.systemDefault()).format(cn.local.todo.i18n.appDateFormatter("yyyy年M月d日 HH:mm")),style=AppType.caption,color=LocalExtra.current.secondary)
            Text("${durationLabel(record.duration)} · ${if(record.completed) "已完成" else tr("中断")}",style=AppType.taskMeta,color=if(record.completed) permissionStatusColor(true) else LocalExtra.current.secondary)
        }
        if(totals.records>limit) AppTextButton({limit+=20}) {Text(tr("查看更多记录（{0}）" ,totals.records))}
    }
}

@Composable internal fun FocusQuickComplete(vm: TodoViewModel,state: FocusState) {
    val id=state.taskId?:return
    val flow=remember(id) {vm.repo.dao.observeOccurrence(id)}
    val item by flow.collectAsStateWithLifecycle(initialValue=null)
    var confirm by rememberSaveable(state.sessionId,id) {mutableStateOf(false)}
    var receipt by remember(state.sessionId,id) {mutableStateOf<BatchReceipt?>(null)}
    var busy by remember {mutableStateOf(false)}
    var feedback by remember {mutableStateOf("")}
    val scope=rememberCoroutineScope()
    fun apply(block: suspend ()->Unit) {
        if(busy)return;busy=true
        scope.launch {try {block()} catch(e: CancellationException) {throw e} catch(e: Exception) {feedback=e.message?:tr("操作失败，请重试")} finally {busy=false}}
    }
    if(item?.state=="OPEN") AppOutlinedButton({confirm=true},Modifier.fillMaxWidth().heightIn(min=48.dp).testTag("focus-complete-task"),enabled=!busy) {Text(tr("完成关联待办"))}
    else if(item?.state=="COMPLETED") Text(tr("关联待办已完成"),style=AppType.body,color=permissionStatusColor(true),modifier=Modifier.testTag("focus-task-completed"))
    else if(item==null || item?.state=="DELETED") ContentHint(tr("关联待办已删除或不可用；专注记录已保留。"))
    receipt?.let {saved -> AppTextButton({apply {val count=vm.repo.undoBatch(saved);receipt=null;feedback=if(count>0) tr("已撤销完成") else tr("待办已有其他修改，无法撤销")}},enabled=!busy,modifier=Modifier.testTag("focus-undo-task")) {Text(tr("撤销完成"))} }
    if(feedback.isNotBlank()) Text(feedback,style=AppType.caption)
    if(confirm) AppAlertDialog(onDismissRequest={if(!busy)confirm=false},title={Text(tr("完成关联待办？"))},text={Text(item?.task()?.title?:state.taskTitle)},
        confirmButton={AppTextButton({confirm=false;apply {val result=vm.repo.batchState(setOf(id),TaskState.COMPLETED);receipt=result.takeIf {it.entries.isNotEmpty()};feedback=if(result.entries.isEmpty()) tr("待办状态已变化，未重复完成") else tr("待办已完成，可撤销")}},enabled=!busy) {Text(tr("确认完成"))}},
        dismissButton={AppTextButton({confirm=false}) {Text(tr("取消"))}})
}
