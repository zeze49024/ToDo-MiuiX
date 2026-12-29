@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package cn.local.todo.ui

import cn.local.todo.i18n.tr

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import cn.local.todo.data.*
import cn.local.todo.domain.TimeKind
import cn.local.todo.ui.GlassState
import java.time.*
import java.time.format.DateTimeFormatter

@Composable fun RecycleGrid(entries: List<TrashEntry>,now: Long,top: Dp,bottom: Dp,margin: Dp,
    header: @Composable ()->Unit,multiSelect: Boolean,checkedIds: Set<String>,locked: Boolean,
    onOpen: (TrashEntry)->Unit,onSelect: (String)->Unit,onLongPress: (String)->Unit,onRestore: (String)->Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().semantics { testTagsAsResourceId=true }.testTag("recycle-grid")) {
        LazyVerticalStaggeredGrid(columns=StaggeredGridCells.Fixed(adaptiveCardColumns(maxWidth)),
            modifier=Modifier.fillMaxSize(),contentPadding=PaddingValues(start=margin,end=margin,top=top,bottom=bottom),
            horizontalArrangement=Arrangement.spacedBy(12.dp),verticalItemSpacing=12.dp) {
            item(span=StaggeredGridItemSpan.FullLine) { Column(verticalArrangement=Arrangement.spacedBy(8.dp)) { header() } }
            if(entries.isEmpty()) item(span=StaggeredGridItemSpan.FullLine) {
                Box(Modifier.fillMaxWidth().heightIn(min=240.dp),contentAlignment=Alignment.Center) {
                    EmptyState(tr("回收站为空"),tr("从本版本起删除的待办将在这里保留 7 天"),Icons.Outlined.DeleteOutline)
                }
            }
            items(entries,key={ it.occurrenceId }) { entry ->
                val before=remember(entry.original) { entry.before() };val task=remember(before.content) { before.task() }
                val wiggle by selectionWiggle(multiSelect,entry.occurrenceId)
                Surface(Modifier.animateItem().graphicsLayer { rotationZ=wiggle }.testTag("trash-card-${entry.occurrenceId}").clip(AppShape.card)
                    .semantics { if(multiSelect) { selected=entry.occurrenceId in checkedIds;role=Role.Checkbox };customActions=if(!multiSelect) listOf(CustomAccessibilityAction(tr("恢复待办")) { if(locked) false else { onRestore(entry.occurrenceId);true } }) else emptyList() }
                    .combinedClickable(onLongClickLabel=tr("选择待办"),enabled=!locked,onClick={ if(multiSelect) onSelect(entry.occurrenceId) else onOpen(entry) },
                        onLongClick={ if(!multiSelect) onLongPress(entry.occurrenceId) }),
                    shape=AppShape.card,color=MaterialTheme.colorScheme.surface,
                    border=if(entry.occurrenceId in checkedIds) BorderStroke(1.5.dp,MaterialTheme.colorScheme.primary) else null) {
                    Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            Text(when(before.state) { "COMPLETED"->tr("已完成");"SKIPPED"->tr("已跳过");else->tr("未完成") },style=AppType.sectionLabel,color=LocalExtra.current.secondary,modifier=Modifier.weight(1f))
                            if(before.pinned) Icon(Icons.Outlined.PushPin,tr("原待办已置顶"),Modifier.size(15.dp),tint=MaterialTheme.colorScheme.primary)
                            if(multiSelect) Checkbox(entry.occurrenceId in checkedIds,{ onSelect(entry.occurrenceId) },enabled=!locked,modifier=Modifier.size(48.dp).semantics { contentDescription=tr("选择：{0}" ,task.title) })
                        }
                        Text(task.title,style=AppType.cardTitle,maxLines=4,overflow=TextOverflow.Ellipsis)
                        if(task.note.isNotBlank()) Text(task.note,style=AppType.taskMeta,color=LocalExtra.current.secondary,maxLines=3,overflow=TextOverflow.Ellipsis)
                        if(before.category.isNotBlank()) Text(before.category,style=AppType.chipLabel,color=MaterialTheme.colorScheme.primary,maxLines=1,overflow=TextOverflow.Ellipsis)
                        HorizontalDivider(color=LocalExtra.current.divider)
                        Text(tr("删除于 ")+trashTime(entry.deletedAt),style=AppType.caption,color=LocalExtra.current.secondary,maxLines=2)
                        Text(TrashPolicy.remaining(entry,now),style=AppType.sectionLabel,color=MaterialTheme.colorScheme.error)
                        if(!multiSelect) AppTextButton({ onRestore(entry.occurrenceId) },Modifier.fillMaxWidth().heightIn(min=44.dp).testTag("trash-restore-${entry.occurrenceId}"),enabled=!locked) {
                            Icon(Icons.Outlined.Restore,null,Modifier.size(17.dp));Spacer(Modifier.width(6.dp));Text(tr("恢复待办"),style=AppType.chipLabel)
                        }
                    }
                }
            }
        }
    }
}
fun trashTime(at: Long)=Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(cn.local.todo.i18n.appDateFormatter("M/d HH:mm"))
@Composable fun RecycleActions(haze: GlassState,count: Int,enabled: Boolean,onRestore: ()->Unit,onDelete: ()->Unit) {
    val feedback=rememberClickFeedback()
    Glass(haze,if(largeText()) AppShape.card else CircleShape,Modifier.widthIn(max=560.dp).fillMaxWidth().semantics { testTagsAsResourceId=true }.testTag("trash-actions")) {
        FlowRow(Modifier.padding(horizontal=12.dp,vertical=6.dp),maxItemsInEachRow=if(largeText()) 1 else 2) {
            AppTextButton({ feedback();onRestore() },Modifier.weight(1f).heightIn(min=48.dp).testTag("trash-batch-restore"),enabled=enabled && count>0) { Icon(Icons.Outlined.Restore,null);Spacer(Modifier.width(6.dp));Text(tr("恢复")) }
            AppTextButton({ feedback();onDelete() },Modifier.weight(1f).heightIn(min=48.dp).testTag("trash-batch-erase"),enabled=enabled && count>0,colors=ButtonDefaults.textButtonColors(contentColor=MaterialTheme.colorScheme.error)) { Icon(Icons.Outlined.DeleteForever,null);Spacer(Modifier.width(6.dp));Text(tr("永久删除")) }
        }
    }
}
@Composable fun RecycleDetails(vm: TodoViewModel,entry: TrashEntry,onClose: ()->Unit,onErase: ()->Unit) {
    val before=remember(entry.original) { entry.before() };val task=before.task()
    FullPage(tr("已删除待办"),onClose) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
            Spacer(Modifier.height(pageTopSpace()))
            Text(task.title,style=AppType.detailTitle)
            ContentSection(tr("删除信息"),Icons.Outlined.DeleteOutline) {
                DetailValue(tr("删除时间"),trashTime(entry.deletedAt));DetailValue(tr("自动清理时间"),Instant.ofEpochMilli(entry.expiresAt).atZone(ZoneId.systemDefault()).format(cn.local.todo.i18n.appDateFormatter("yyyy/M/d HH:mm")))
                ContentHint(tr("恢复保留原状态、分组和置顶信息；过去的提醒不会补发。"))
            }
            if(task.note.isNotBlank()) ContentSection(tr("备注"),Icons.Outlined.Notes) { Text(task.note,style=AppType.body) }
            ContentSection(tr("原安排"),Icons.Outlined.Schedule) {
                DetailValue(tr("状态"),when(before.state) { "COMPLETED"->tr("已完成");"SKIPPED"->tr("已跳过");else->tr("未完成") })
                DetailValue(tr("分组"),task.category.ifBlank { tr("未分类") });DetailValue(tr("时间"),when(task.kind) { TimeKind.NONE->tr("未安排");TimeKind.ALL_DAY->tr("{0} · 全天" ,task.date);TimeKind.RANGE->tr("{0} {1} 至 {2} {3}" ,task.startDate,task.startTime,task.date,task.time);else->"${task.date} ${task.time}" })
                if(task.tags.isNotEmpty()) DetailValue(tr("标签"),task.tags.joinToString(" · "))
            }
            if(task.checklist.isNotEmpty()) ContentSection(tr("清单"),Icons.Outlined.Checklist) {
                task.checklist.forEach { Text((if(it.done) "✓ " else "○ ")+it.text,style=AppType.body) }
            }
            if(task.attachments.isNotEmpty()) ContentSection(tr("附件"),Icons.Outlined.AttachFile) {
                task.attachments.forEach { file -> ActionRow(file.name,tr("点击查看"),Icons.Outlined.AttachFile,onClick={ if(TrashPolicy.restorable(entry,System.currentTimeMillis())) vm.run { AttachmentStore(vm.repo.context).open(file) } }) }
            }
            AppButton({ vm.trashAction(setOf(entry.occurrenceId),true);onClose() },Modifier.fillMaxWidth().heightIn(min=48.dp)) { Text(tr("恢复待办")) }
            AppTextButton(onErase,Modifier.fillMaxWidth(),colors=ButtonDefaults.textButtonColors(contentColor=MaterialTheme.colorScheme.error)) { Text(tr("永久删除")) }
            Spacer(Modifier.height(16.dp))
        }
    }
}
@Composable fun RecycleDeleteDialog(entries: List<TrashEntry>,haze: GlassState,enabled: Boolean,onClose: ()->Unit,onConfirm: ()->Unit) {
    BackHandler(enabled=LocalBackNavigationEnabled.current) { if(enabled) onClose() }
    BoxWithConstraints(Modifier.fillMaxSize().semantics { testTagsAsResourceId=true }.background(Color.Black.copy(alpha=.20f)).pointerInput(enabled) { detectTapGestures { if(enabled) onClose() } }
        .safeDrawingPadding().padding(20.dp),contentAlignment=Alignment.Center) {
        Glass(haze,AppShape.card,Modifier.widthIn(max=440.dp).fillMaxWidth().heightIn(max=maxHeight).testTag("trash-erase-dialog")
            .semantics { dialog();paneTitle=tr("确认永久删除") }.pointerInput(Unit) { detectTapGestures {} }) {
            Column(Modifier.background(if(usesSolidGlassBackground()) solidGlassColor() else LocalExtra.current.glass.copy(alpha=.12f))
                .verticalScroll(rememberScrollState()).padding(22.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                IconTile(Icons.Outlined.DeleteForever,tint=MaterialTheme.colorScheme.error)
                Text(tr("永久删除 {0} 项待办？" ,entries.size),style=AppType.sheetTitle)
                entries.take(4).forEach { Text("• "+it.before().task().title,style=AppType.body,maxLines=2,overflow=TextOverflow.Ellipsis) }
                if(entries.size>4) ContentHint(tr("以及另外 {0} 项" ,entries.size-4))
                Text(tr("删除后无法从回收站恢复。仅处理本次确认的事项，不影响其他待办和后续重复。"),style=AppType.body)
                AppButton(onConfirm,Modifier.fillMaxWidth().heightIn(min=48.dp).testTag("trash-erase-confirm"),enabled=enabled,
                    colors=ButtonDefaults.buttonColors(containerColor=MaterialTheme.colorScheme.error)) { Text(tr("确认永久删除")) }
                AppTextButton(onClose,Modifier.fillMaxWidth(),enabled=enabled) { Text(tr("取消")) }
            }
        }
    }
}
