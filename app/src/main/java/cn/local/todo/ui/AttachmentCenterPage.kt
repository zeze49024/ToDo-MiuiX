@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class,androidx.compose.material3.ExperimentalMaterial3Api::class)
package cn.local.todo.ui

import cn.local.todo.i18n.tr

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.widget.WidgetRoute
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.catch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable fun AttachmentCenterPage(vm: TodoViewModel,onClose: ()->Unit) {
    val manager=remember(vm.repo) { AttachmentCenter(vm.repo) };val context=LocalContext.current
    var inventory by remember { mutableStateOf(AttachmentInventory()) };var loaded by remember { mutableStateOf(false) };var failure by remember { mutableStateOf<String?>(null) }
    val busy by vm.busy.collectAsState();val listState=rememberLazyListState()
    var mode by rememberSaveable { mutableStateOf("全部附件") };var type by rememberSaveable { mutableStateOf("所有类型") };var query by rememberSaveable { mutableStateOf("") }
    var focused by rememberSaveable { mutableStateOf<String?>(null) };var selecting by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<String>()) };var deleting by remember { mutableStateOf<List<ManagedAttachment>?>(null) }
    var erasing by remember { mutableStateOf<List<ManagedAttachment>?>(null) };var restoring by remember { mutableStateOf<List<ManagedAttachment>?>(null) }
    var exportFile by remember { mutableStateOf<Attachment?>(null) }
    var previewFile by remember { mutableStateOf<Attachment?>(null) }
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val file=exportFile;exportFile=null;if(uri!=null && file!=null) vm.run { manager.export(file,uri);vm.messages.emit(tr("附件已导出")) }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.run { manager.erase(expiredOnly=true) } }
    LaunchedEffect(manager) {
        manager.observe().catch { failure=it.message?:tr("附件读取失败");loaded=true }.collect { inventory=it;loaded=true;failure=null }
    }
    LaunchedEffect(manager) { while(isActive) { delay(60_000);vm.run { manager.erase(expiredOnly=true) } } }
    val files=inventory.files.filter { f ->
        val visible=when(mode) { "使用中"->f.links.any { !it.deleted };"待办回收站"->f.links.any { it.deleted };"附件回收站"->f.bin.isNotEmpty();else->f.links.isNotEmpty() }
        val category=when { f.attachment.mime.startsWith("image/")->"图片";f.attachment.mime.startsWith("video/")->"视频";f.attachment.mime.startsWith("audio/")->"音频";else->"文档与其他" }
        visible && (type=="所有类型" || type==category) && (query.isBlank() || (f.attachment.name+" "+f.sources.joinToString()+" "+(f.links+f.bin.flatMap { it.references() }).joinToString { it.title+" "+it.category }).contains(query.trim(),true))
    }
    LaunchedEffect(inventory,mode,type,query) { selected=selected.intersect(files.map { it.key }.toSet()) }
    val detail=inventory.files.firstOrNull { it.key==focused }
    fun close() { when { selecting->{selecting=false;selected=emptySet()};focused!=null->focused=null;else->onClose() } }
    fun completed() { selecting=false;selected=emptySet() }
    fun export(a: Attachment) { exportFile=a;export.launch(a.name) }
    FullPage(if(focused!=null) tr("附件详情") else if(selecting) tr("已选 {0} 项" ,selected.size) else "附件中心",::close,action={
        if(selecting) AppTextButton({ selected=if(selected.containsAll(files.map { it.key })) emptySet() else files.map { it.key }.toSet() },enabled=!busy) { Text(tr("全选")) }
        else if(focused==null && files.isNotEmpty()) AppTextButton({ selecting=true },enabled=!busy) { Text(tr("多选")) }
    }) {
        Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId=true }.testTag("attachment-center")) {
            if(focused!=null) {
                if(detail==null) Column(Modifier.fillMaxSize().padding(horizontal=20.dp)) { Spacer(Modifier.height(pageTopSpace()));ContentHint(tr("该附件已被清理或关联已变化。"));AppTextButton({focused=null}) {Text(tr("返回附件中心"))} }
                else AttachmentDetail(detail,mode=="附件回收站",busy,{ export(detail.attachment) },{ vm.run { manager.share(detail.attachment) } },
                    { if(detail.attachment.mime.startsWith("image/")) previewFile=detail.attachment else vm.run { withContext(Dispatchers.Main) { AttachmentStore(context).open(detail.attachment) } } },
                    { id->vm.widgetRequest.value=WidgetRoute("ATTACHMENT_TASK",taskId=id) },{deleting=listOf(detail)},{restoring=listOf(detail)},{erasing=listOf(detail)})
            } else LazyColumn(state=listState,modifier=Modifier.widthIn(max=840.dp).fillMaxSize().align(Alignment.TopCenter).testTag("attachment-list"),
                contentPadding=PaddingValues(start=20.dp,end=20.dp,top=pageTopSpace(),bottom=if(selecting) 140.dp else 40.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                item { FormCard {
                    Text(tr("文件与空间"),style=AppType.sectionLabel)
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(28.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        AttachmentStat(tr("附件"),inventory.files.count { it.links.isNotEmpty() }.toString())
                        AttachmentStat(tr("实际占用"),fileSize(inventory.bytes))
                        AttachmentStat("附件回收站",inventory.files.count { it.bin.isNotEmpty() }.toString())
                    }
                    ContentHint(tr("同一文件合并展示，空间按实际文件去重统计。"))
                } }
                item { OutlinedTextField(query,{query=it},Modifier.fillMaxWidth().testTag("attachment-search"),label={Text(tr("搜索文件、待办或来源"))},leadingIcon={Icon(Icons.Outlined.Search,null)},singleLine=true,shape=AppShape.control) }
                item { Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    listOf("全部附件","使用中","待办回收站","附件回收站").forEach { label-> AttachmentFilter(label,mode==label) { mode=label;completed() } }
                } }
                item { FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Choice(tr("文件类型"),listOf("所有类型","图片","视频","音频","文档与其他"),type) { type=it }
                    Text(tr("{0} 个文件" ,files.size),style=AppType.caption,color=LocalExtra.current.secondary)
                } }
                if(mode=="附件回收站") item { FormCard {
                    ContentHint(tr("解除的关联保留 7 天。到期即不可恢复，系统允许后台运行时清理；仍被其他待办引用的文件保留。"))
                    AppTextButton({ erasing=inventory.files.filter { it.bin.isNotEmpty() } },enabled=!busy && inventory.files.any { it.bin.isNotEmpty() },colors=ButtonDefaults.textButtonColors(contentColor=MaterialTheme.colorScheme.error)) { Text(tr("清空附件回收站")) }
                } }
                if(!loaded) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                failure?.let { error->item { FormCard { Text(error,color=MaterialTheme.colorScheme.error);AppTextButton({vm.run { inventory=manager.snapshot();failure=null }}){Text(tr("重试"))} } } }
                if(loaded && files.isEmpty()) item { FormCard { Text(if(query.isBlank()) tr("暂无附件") else tr("没有匹配的附件"),style=AppType.sectionTitle);ContentHint(tr("在待办中添加图片或文件后，可在这里统一管理。")) } }
                items(files,key={ it.key }) { file -> AttachmentFileRow(file,selecting,file.key in selected,!busy,mode=="附件回收站",
                    { if(selecting) selected=if(file.key in selected) selected-file.key else selected+file.key else focused=file.key },
                    { selecting=true;selected=selected+file.key }) }
            }
            if(selecting && focused==null) Glass(LocalGlassState.current,AppShape.control,Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp).widthIn(max=620.dp).fillMaxWidth()) {
                FlowRow(Modifier.padding(8.dp),horizontalArrangement=Arrangement.Center) {
                    val chosen=files.filter { it.key in selected }
                    if(mode=="附件回收站") AppTextButton({restoring=chosen},enabled=!busy && chosen.isNotEmpty()) { Icon(Icons.Outlined.Restore,null);Text(tr("恢复")) }
                    AppTextButton({if(mode=="附件回收站") erasing=chosen else deleting=chosen},enabled=!busy && chosen.isNotEmpty(),colors=ButtonDefaults.textButtonColors(contentColor=MaterialTheme.colorScheme.error)) { Icon(Icons.Outlined.DeleteOutline,null);Text(if(mode=="附件回收站") tr("永久删除") else tr("删除")) }
                    AppTextButton({completed()},enabled=!busy) {Text(tr("取消"))}
                }
            }
        }
    }
    deleting?.let { rows -> AttachmentDetachDialog(rows,busy,{deleting=null}) { keys -> vm.run {
        val count=manager.detach(keys);withContext(Dispatchers.Main) { deleting=null;completed() };vm.messages.emit(tr("已移除 {0} 处附件关联，可在附件回收站恢复" ,count))
    } } }
    erasing?.let { rows -> AttachmentConfirm(tr("永久删除 {0} 个文件的回收记录？" ,rows.size),busy,{erasing=null},tr("确认永久删除"),{
        Text(tr("此操作不可恢复。仍被待办或重复规则引用的文件保留。"),style=AppType.body)
        rows.take(4).forEach { Text("• ${it.attachment.name}",style=AppType.caption) }
    }) { vm.run {
        val count=manager.erase(rows.flatMap { it.bin }.map { it.id }.toSet());withContext(Dispatchers.Main) { erasing=null;completed() };vm.messages.emit(tr("已永久删除 {0} 条附件回收记录" ,count))
    } } }
    restoring?.let { rows -> AttachmentRestoreDialog(rows,inventory.targets,busy,{restoring=null}) { target -> vm.run {
        val count=manager.restore(rows.flatMap { it.bin }.map { it.id }.toSet(),target)
        withContext(Dispatchers.Main) { restoring=null;completed() }
        vm.messages.emit(if(count>0) tr("已恢复 {0} 处附件关联；无法恢复的记录仍保留，可选择其他待办或导出" ,count) else tr("原待办已不存在，请选择其他待办或导出文件"))
    } } }
    previewFile?.let { a -> AttachmentImagePreview(a) {previewFile=null} }
}

@Composable private fun AttachmentImagePreview(a: Attachment,onClose: ()->Unit) {
    val c=LocalContext.current;var bitmap by remember(a.sha256) { mutableStateOf<ImageBitmap?>(null) };var loaded by remember {mutableStateOf(false)}
    LaunchedEffect(a.sha256) { bitmap=withContext(Dispatchers.IO) { runCatching {
        val f=AttachmentStore(c).file(a);val bounds=BitmapFactory.Options().apply {inJustDecodeBounds=true};BitmapFactory.decodeFile(f.path,bounds)
        BitmapFactory.decodeFile(f.path,BitmapFactory.Options().apply {inSampleSize=((maxOf(bounds.outWidth,bounds.outHeight)+1599)/1600).coerceAtLeast(1)})?.asImageBitmap()
    }.getOrNull() };loaded=true }
    AttachmentDialog(a.name,false,onClose) {
        bitmap?.let { Image(it,a.name,Modifier.fillMaxWidth().heightIn(min=120.dp,max=460.dp),contentScale=androidx.compose.ui.layout.ContentScale.Fit) }
            ?:if(loaded) ContentHint(tr("无法预览这张图片，可导出后使用其他应用查看。")) else LinearProgressIndicator(Modifier.fillMaxWidth())
        AppTextButton(onClose,Modifier.fillMaxWidth()) {Text(tr("关闭预览"))}
    }
}

@Composable private fun AttachmentStat(label: String,value: String) { Column(verticalArrangement=Arrangement.spacedBy(4.dp)) { Text(value,style=AppType.dashboardCount,color=MaterialTheme.colorScheme.primary);Text(tr(label),style=AppType.caption,color=LocalExtra.current.secondary) } }
@Composable private fun AttachmentFilter(label: String,selected: Boolean,onClick: ()->Unit) {
    Glass(LocalGlassState.current,AppShape.control,tone=if(selected) GlassTone.Blue else GlassTone.Neutral) {
        AppTextButton(onClick,Modifier.heightIn(min=44.dp).semantics { this.selected=selected }.testTag("attachment-filter-$label")) { Text(label,style=AppType.groupLabel,color=if(selected) MaterialTheme.colorScheme.primary else LocalExtra.current.secondary) }
    }
}
@Composable private fun AttachmentThumbnail(a: Attachment) {
    val c=LocalContext.current;var bitmap by remember(a.sha256) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(a.sha256) { if(a.mime.startsWith("image/")) bitmap=withContext(Dispatchers.IO) { runCatching {
        val file=AttachmentStore(c).file(a);val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true };BitmapFactory.decodeFile(file.path,bounds)
        BitmapFactory.decodeFile(file.path,BitmapFactory.Options().apply { inSampleSize=(maxOf(bounds.outWidth,bounds.outHeight)/180).coerceAtLeast(1) })?.asImageBitmap()
    }.getOrNull() } }
    Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),contentAlignment=Alignment.Center) {
        bitmap?.let { Image(it,null,Modifier.fillMaxSize(),contentScale=androidx.compose.ui.layout.ContentScale.Crop) }?:Icon(when {a.mime.startsWith("image/")->Icons.Outlined.Image;a.mime.startsWith("video/")->Icons.Outlined.Videocam;a.mime.startsWith("audio/")->Icons.Outlined.MusicNote;else->Icons.Outlined.Description},null,tint=MaterialTheme.colorScheme.primary)
    }
}
@Composable private fun AttachmentFileRow(file: ManagedAttachment,selecting: Boolean,checked: Boolean,enabled: Boolean,bin: Boolean,onClick: ()->Unit,onLong: ()->Unit) {
    Surface(shape=AppShape.card,color=MaterialTheme.colorScheme.surface,border=if(checked) BorderStroke(1.dp,MaterialTheme.colorScheme.primary) else null,
        modifier=Modifier.fillMaxWidth().clip(AppShape.card).combinedClickable(enabled=enabled,onClick=onClick,onLongClick=onLong,onLongClickLabel=tr("多选附件"))
            .semantics { if(selecting) { selected=checked;role=Role.Checkbox } }.testTag("attachment-file-${file.key}")) {
        Row(Modifier.padding(14.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.Top) {
            AttachmentThumbnail(file.attachment)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                Text(file.attachment.name,style=AppType.cardTitle,maxLines=if(largeText()) Int.MAX_VALUE else 2,overflow=TextOverflow.Ellipsis)
                Text("${fileSize(file.attachment.size)} · ${file.sources.joinToString(" / ")}",style=AppType.caption,color=LocalExtra.current.secondary)
                if(!file.exists) Text(tr("文件缺失，可移除关联"),style=AppType.caption,color=MaterialTheme.colorScheme.error)
                if(bin) Text(tr("{0} 条回收记录 · 最早 {1} 清理" ,file.bin.size,attachmentDate(file.bin.minOf { it.expiresAt })),style=AppType.caption,color=MaterialTheme.colorScheme.error)
                else { Text(file.links.firstOrNull()?.let { "${it.title} · ${it.category.ifBlank { "未分类" }}" }.orEmpty(),style=AppType.caption,color=LocalExtra.current.secondary,maxLines=2,overflow=TextOverflow.Ellipsis)
                    Text(tr("{0} 处关联" ,file.links.size)+if(file.links.any { it.deleted }) tr(" · 含待办回收站") else "",style=AppType.chipLabel,color=MaterialTheme.colorScheme.primary) }
            }
            if(selecting) Icon(if(checked) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,if(checked) tr("已选中") else tr("未选中"),tint=MaterialTheme.colorScheme.primary,modifier=Modifier.padding(top=4.dp).size(24.dp))
        }
    }
}
@Composable private fun AttachmentDetail(file: ManagedAttachment,bin: Boolean,busy: Boolean,onExport: ()->Unit,onShare: ()->Unit,onOpen: ()->Unit,onTask: (String)->Unit,onDelete: ()->Unit,onRestore: ()->Unit,onErase: ()->Unit) {
    LazyColumn(Modifier.widthIn(max=840.dp).fillMaxSize().testTag("attachment-detail"),contentPadding=PaddingValues(start=20.dp,end=20.dp,top=pageTopSpace(),bottom=40.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
        item { FormCard { AttachmentThumbnail(file.attachment);Text(file.attachment.name,style=AppType.detailTitle);DetailValue(tr("文件信息"),"${fileSize(file.attachment.size)} · ${file.attachment.mime}");DetailValue(tr("获取方式"),file.sources.joinToString(" / "));if(!file.exists) Text(tr("文件已缺失"),color=MaterialTheme.colorScheme.error) } }
        item { FormCard {
            ActionRow(tr("预览／打开"),icon=Icons.Outlined.OpenInNew,onClick={if(file.exists && !busy) onOpen()})
            FormDivider();ActionRow(tr("分享附件"),icon=Icons.Outlined.Share,onClick={if(file.exists && !busy) onShare()})
            FormDivider();ActionRow(tr("导出到设备"),icon=Icons.Outlined.FileDownload,onClick={if(file.exists && !busy) onExport()})
        } }
        if(file.links.isNotEmpty()) {
            item { Text(tr("当前关联 · {0} 处" ,file.links.size),style=AppType.sectionTitle) }
            items(file.links,key={it.key}) { link -> FormCard {
                ActionRow(link.title,"${link.category.ifBlank { "未分类" }} · ${if(link.deleted) "待办回收站" else if(link.template) tr("重复规则") else "使用中"}",Icons.Outlined.Assignment,onClick={link.taskId?.let(onTask)})
                if(link.template && link.taskId==null) ContentHint(tr("当前没有可定位的待办期次；可在删除关联时单独管理此规则的附件。"))
            } }
        }
        if(bin) {
            items(file.bin,key={it.id}) { entry-> ContentSection(tr("已移除的关联"),Icons.Outlined.DeleteOutline) {
                ContentHint(tr("删除于 {0} · {1} 到期" ,attachmentDate(entry.deletedAt),attachmentDate(entry.expiresAt)))
                entry.references().take(8).forEach { Text("${it.title} · ${it.category.ifBlank { "未分类" }}",style=AppType.body) }
                if(entry.references().size>8) ContentHint(tr("另有 {0} 处关联，恢复时一并处理。" ,entry.references().size-8))
            } }
            item { AppButton(onRestore,Modifier.fillMaxWidth().heightIn(min=48.dp),enabled=!busy && file.exists) {Text(tr("恢复附件关联"))}
                AppTextButton(onErase,Modifier.fillMaxWidth(),enabled=!busy,colors=ButtonDefaults.textButtonColors(contentColor=MaterialTheme.colorScheme.error)) {Text(tr("永久删除回收记录"))} }
        } else item { FormCard { ActionRow(tr("删除附件关联"),icon=Icons.Outlined.DeleteOutline,danger=true,onClick={if(!busy) onDelete()}) } }
    }
}
@Composable private fun AttachmentDialog(title: String,busy: Boolean,onClose: ()->Unit,content: @Composable ColumnScope.()->Unit) {
    Dialog(onDismissRequest={if(!busy) onClose()},properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Glass(null,AppShape.card,Modifier.padding(20.dp).widthIn(max=520.dp).fillMaxWidth().heightIn(max=680.dp).semantics {testTagsAsResourceId=true}.testTag("attachment-dialog")) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) { Text(title,style=AppType.sheetTitle);content() }
        }
    }
}
@Composable private fun AttachmentDetachDialog(rows: List<ManagedAttachment>,busy: Boolean,onClose: ()->Unit,onConfirm: (Set<String>)->Unit) {
    val links=remember(rows) { rows.flatMap { it.links } };var checked by remember(rows) { mutableStateOf(links.filter { !it.deleted && !it.template }.map { it.key }.toSet()) }
    AttachmentDialog(tr("删除附件关联"),busy,onClose) {
        Text(tr("选择受影响的待办或重复规则。删除后可在附件回收站恢复，保留 7 天。未勾选的关联不变。"),style=AppType.body)
        AppTextButton({ checked=if(checked.size==links.size) emptySet() else links.map { it.key }.toSet() },enabled=!busy) { Text(if(checked.size==links.size) tr("取消全选") else tr("选择全部关联（含待办回收站）")) }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max=280.dp)) { items(links,key={it.key}) { link-> Row(Modifier.fillMaxWidth().toggleableAttachment(link.key in checked,!busy) { checked=if(link.key in checked) checked-link.key else checked+link.key },verticalAlignment=Alignment.CenterVertically) {
            Checkbox(link.key in checked,null,enabled=!busy);Column(Modifier.weight(1f).padding(vertical=8.dp)) {Text(link.title,style=AppType.settingsLabel);Text("${link.attachment.name} · ${if(link.deleted) "待办回收站" else if(link.template) tr("后续重复规则") else "使用中"}",style=AppType.caption,color=LocalExtra.current.secondary)}
        } } }
        AppButton({onConfirm(checked)},Modifier.fillMaxWidth().testTag("attachment-detach-confirm"),enabled=!busy && checked.isNotEmpty()) {Text(tr("移除 {0} 处关联" ,checked.size))}
        AppTextButton(onClose,Modifier.fillMaxWidth(),enabled=!busy) {Text(tr("取消"))}
    }
}
@Composable private fun AttachmentConfirm(title: String,busy: Boolean,onClose: ()->Unit,confirm: String,body: @Composable ColumnScope.()->Unit,onConfirm: ()->Unit) {
    AttachmentDialog(title,busy,onClose) { body();AppButton(onConfirm,Modifier.fillMaxWidth().testTag("attachment-erase-confirm"),enabled=!busy,colors=ButtonDefaults.buttonColors(containerColor=MaterialTheme.colorScheme.error)) {Text(confirm)};AppTextButton(onClose,Modifier.fillMaxWidth(),enabled=!busy){Text(tr("取消"))} }
}
@Composable private fun AttachmentRestoreDialog(rows: List<ManagedAttachment>,targets: List<Occurrence>,busy: Boolean,onClose: ()->Unit,onConfirm: (String?)->Unit) {
    var target by remember { mutableStateOf<String?>(null) };var search by remember { mutableStateOf("") };var choose by remember { mutableStateOf(false) }
    AttachmentDialog(tr("恢复附件关联"),busy,onClose) {
        Text(tr("默认恢复原关联，保留待办原状态。原待办已永久删除时，可选择其他待办；也可返回详情导出文件。"),style=AppType.body)
        AppTextButton({choose=!choose},enabled=!busy) {Text(if(choose) tr("改为恢复原关联") else tr("选择其他待办"))}
        if(choose) {
            OutlinedTextField(search,{search=it},Modifier.fillMaxWidth(),label={Text(tr("搜索目标待办"))},singleLine=true)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max=220.dp)) {
                items(targets.filter { it.task().title.contains(search,true) },key={it.id}) { item->Row(Modifier.fillMaxWidth().toggleableAttachment(target==item.id,!busy){target=item.id},verticalAlignment=Alignment.CenterVertically) {RadioButton(target==item.id,null);Text(item.task().title,style=AppType.body,modifier=Modifier.weight(1f).padding(vertical=8.dp))} }
            }
        }
        ContentHint(tr("本次 {0} 个文件；缺失或超过保留期的文件不能恢复。" ,rows.size))
        AppButton({onConfirm(if(choose) target else null)},Modifier.fillMaxWidth().testTag("attachment-restore-confirm"),enabled=!busy && (!choose || target!=null)) {Text(tr("确认恢复"))}
        AppTextButton(onClose,Modifier.fillMaxWidth(),enabled=!busy){Text(tr("取消"))}
    }
}
private fun Modifier.toggleableAttachment(checked: Boolean,enabled: Boolean,onClick: ()->Unit)=this.toggleable(value=checked,enabled=enabled,role=Role.Checkbox,onValueChange={onClick()})
fun fileSize(bytes: Long): String = when { bytes<1024->"$bytes B";bytes<1024*1024->String.format(java.util.Locale.ROOT,"%.1f KB",bytes/1024.0);bytes<1024L*1024*1024->String.format(java.util.Locale.ROOT,"%.1f MB",bytes/1048576.0);else->String.format(java.util.Locale.ROOT,"%.2f GB",bytes/1073741824.0) }
private fun attachmentDate(at: Long)=Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(cn.local.todo.i18n.appDateFormatter("M月d日 HH:mm"))
