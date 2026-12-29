package cn.local.todo.ui

import cn.local.todo.i18n.tr

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.local.todo.sync.*
import kotlinx.coroutines.*
import java.time.*
import java.time.format.DateTimeFormatter

@Composable internal fun SyncHistoryDialog(vm: TodoViewModel,onClose: ()->Unit) {
    val scope=rememberCoroutineScope()
    var selected by rememberSaveable {mutableStateOf<String?>(null)}
    var deleting by remember {mutableStateOf<String?>(null)}
    var busy by remember {mutableStateOf(false)}
    var error by remember {mutableStateOf("")}
    var cutoff by remember {mutableLongStateOf(System.currentTimeMillis()-SyncHistoryPolicy.RETENTION)}
    LaunchedEffect(Unit) {while(isActive) {cutoff=System.currentTimeMillis()-SyncHistoryPolicy.RETENTION;vm.repo.dao.pruneSyncHistory(cutoff);delay(60000)}}
    val flow=remember(cutoff) {vm.repo.dao.observeSyncHistory(cutoff)}
    val rows by flow.collectAsStateWithLifecycle(initialValue=emptyList())
    val records=remember(rows) {rows.map {it.record()}}
    val chosen=records.firstOrNull {it.id==selected}
    val glass=rememberGlassState()
    fun back() {if(selected!=null)selected=null else onClose()}
    Dialog(onDismissRequest={back()},properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        CompositionLocalProvider(LocalGlassState provides glass) {
            FullPage(if(selected==null) tr("同步历史") else tr("同步记录"),{back()},action={
                if(records.isNotEmpty()) AppTextButton({deleting=selected?:"ALL"},enabled=!busy) {Text(if(selected==null) tr("清空") else tr("删除"),color=MaterialTheme.colorScheme.error)}
            }) {
                val top=pageTopSpace()
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),contentAlignment=Alignment.TopCenter) {
                    LazyColumn(Modifier.widthIn(max=760.dp).fillMaxSize().glassSource(glass).semantics {testTagsAsResourceId=true}.testTag("sync-history"),
                        contentPadding=PaddingValues(start=20.dp,end=20.dp,top=top,bottom=40.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
                        if(selected==null) {
                            item {ContentHint(tr("记录仅保存在本机，保留最近 90 天；双方实际结果可能不同。删除历史不影响同步数据。"))}
                            if(records.isEmpty()) item {FormCard {Text(tr("暂无同步历史"),style=AppType.sectionTitle);Text(tr("开始同步后，这里会保存本机的实际结果。"),style=AppType.body)}}
                            items(records,key={it.id}) {record -> FormCard {
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                    Column(Modifier.weight(1f).clickable {selected=record.id}.padding(vertical=6.dp)) {
                                        Text(record.peerName,style=AppType.cardTitle)
                                        Text(historyTime(record.at),style=AppType.caption,color=LocalExtra.current.secondary)
                                        Text(historyDirection(record),style=AppType.taskMeta,color=LocalExtra.current.secondary)
                                    }
                                    HistoryTag(record.outcome)
                                }
                                Text(tr(record.message),style=AppType.caption,color=LocalExtra.current.secondary)
                                Row {AppTextButton({selected=record.id}) {Text(tr("查看变更明细"))};Spacer(Modifier.weight(1f));AppTextButton({deleting=record.id}) {Text(tr("删除"),color=MaterialTheme.colorScheme.error)}}
                            } }
                        } else if(chosen!=null) {
                            item {FormCard {
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {Text(chosen.peerName,Modifier.weight(1f),style=AppType.sectionTitle);HistoryTag(chosen.outcome)}
                                DetailValue(tr("开始时间"),historyTime(chosen.at))
                                if(chosen.ended>0) DetailValue(tr("结束时间"),historyTime(chosen.ended))
                                DetailValue(tr("方向"),historyDirection(chosen))
                                DetailValue(tr("本机写入"),if(chosen.localCommitted) tr("已确认保存") else if(chosen.writeStarted) tr("结果未知，请核对") else tr("未执行"))
                                DetailValue(tr("对方写入"),if(chosen.peerCommitted) tr("已确认保存") else if(chosen.writeStarted) tr("结果未知，请核对") else tr("未执行"))
                                DetailValue(tr("附件传输"),tr("发送 {0} 个（{1} KB） · 校验接收 {2} 个（{3} KB）" ,chosen.sentFiles,chosen.sentBytes/1024,chosen.receivedFiles,chosen.receivedBytes/1024))
                                ContentHint(tr("发送字节是本机已发送的数据，不代表对方已保存；接收字节可能包含未校验完成的部分。"))
                                ContentHint(tr(chosen.message))
                            } }
                            item {SyncHistoryChanges(vm,chosen)}
                        } else item {Text(tr("该历史记录已被清理。"),style=AppType.body)}
                        if(error.isNotBlank()) item {Text(error,color=MaterialTheme.colorScheme.error)}
                    }
                }
            }
            deleting?.let {id -> AppAlertDialog(onDismissRequest={if(!busy)deleting=null},title={Text(if(id=="ALL") tr("清空同步历史？") else tr("删除这条历史？"))},
                text={Text(tr("只删除本机的历史记录和变更明细，不影响已同步的待办、分组和附件。此操作无法撤销。"))},
                confirmButton={AppTextButton({busy=true;scope.launch {try {if(id=="ALL")vm.repo.dao.clearSyncHistory() else vm.repo.dao.deleteSyncHistory(id);selected=null;deleting=null} catch(e: Exception) {error=e.message?:tr("清理失败")} finally {busy=false}}},enabled=!busy) {Text(tr("确认删除"),color=MaterialTheme.colorScheme.error)}},
                dismissButton={AppTextButton({deleting=null},enabled=!busy) {Text(tr("取消"))}}) }
        }
    }
}

@Composable private fun SyncHistoryChanges(vm: TodoViewModel,history: SyncHistory) {
    var limit by rememberSaveable(history.id) {mutableIntStateOf(100)}
    val flow=remember(history.id,limit) {vm.repo.dao.observeSyncHistoryChanges(history.id,limit)}
    val changes by flow.collectAsStateWithLifecycle(initialValue=emptyList())
    val sentFlow=remember(history.id) {vm.repo.dao.observeSyncHistoryCount(history.id,"SEND")}
    val receivedFlow=remember(history.id) {vm.repo.dao.observeSyncHistoryCount(history.id,"RECEIVE")}
    val sent by sentFlow.collectAsStateWithLifecycle(initialValue=0)
    val received by receivedFlow.collectAsStateWithLifecycle(initialValue=0)
    ContentSection(tr("变更明细"),Icons.Outlined.CompareArrows,modifier=Modifier.testTag("sync-history-changes")) {
        Text(tr("发送 {0} {1} 项 · 接收 {2} {3} 项" ,history.progress("SEND"),sent,history.progress("RECEIVE"),received),style=AppType.body)
        if(changes.isEmpty()) ContentHint(tr("尚未生成可写入的变更计划，或本次没有待办与分组变更。"))
        if(history.outcome!=HistoryOutcome.SUCCESS) ContentHint(tr("以下是计划中的有效变更，逐项状态以双方写入确认结果为准。"))
        changes.forEach {change ->
            FormDivider()
            Text("${tr(change.action)} · ${if(change.kind=="TASK") tr("待办") else tr("分组")}",style=AppType.caption,color=MaterialTheme.colorScheme.primary)
            Text(change.title,style=AppType.body)
            Text("${if(change.direction=="SEND") tr("本机发送") else tr("本机接收")} · ${history.progress(change.direction)}",style=AppType.caption,color=LocalExtra.current.secondary)
        }
        if(sent+received>limit) AppTextButton({limit+=100}) {Text(tr("继续加载（{0} / {1}）" ,changes.size,sent+received))}
    }
}
@Composable internal fun HistoryTag(outcome: HistoryOutcome) {
    val color=when(outcome) {
        HistoryOutcome.SUCCESS->permissionStatusColor(true)
        HistoryOutcome.FAILED->MaterialTheme.colorScheme.error
        HistoryOutcome.CANCELLED->LocalExtra.current.secondary
        HistoryOutcome.INTERRUPTED->if(LocalExtra.current.dark) Color(0xFFF1C573) else Color(0xFF8C600C)
    }
    Text(outcome.label,Modifier.background(color.copy(alpha=.12f),RoundedCornerShape(8.dp)).padding(horizontal=9.dp,vertical=4.dp),style=AppType.caption,color=color)
}
private fun historyTime(at: Long)=Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(cn.local.todo.i18n.appDateFormatter("yyyy年M月d日 HH:mm:ss"))
private fun historyDirection(record: SyncHistory)=if(record.mode==SyncMode.BOTH) tr("双向同步") else if(record.initiator) tr("仅发送至对方") else tr("接收对方发送")
