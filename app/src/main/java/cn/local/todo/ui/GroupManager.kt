package cn.local.todo.ui

import cn.local.todo.i18n.tr

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable fun GroupManager(vm: TodoViewModel) {
    val settings by vm.settings.collectAsState();val categories by vm.categories.collectAsState();val taskTags by vm.tags.collectAsState()
    val scope=rememberCoroutineScope()
    var tag by remember { mutableStateOf(false) };var old by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") };var edit by remember { mutableStateOf(false) };var remove by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") };var busy by remember { mutableStateOf(false) }
    for(tags in listOf(false,true)) {
        val names=if(tags) (settings.tags+taskTags).distinct() else (settings.categories+categories).distinct()
        ContentSection(if(tags) tr("标签") else tr("分类"),if(tags) Icons.Outlined.Tag else Icons.Outlined.FolderOpen,tr("{0} 个{1}" ,names.size,if(tags) tr("标签") else tr("分类"))) {
            Column {
                names.forEachIndexed { index,value ->
                    if(index>0) FormDivider()
                    Row(Modifier.fillMaxWidth().heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text(value,Modifier.weight(1f),style=AppType.settingsLabel)
                        AppIconButton({ tag=tags;old=value;name=value;error="";edit=true }) { Icon(Icons.Outlined.Edit,tr("编辑 {0}" ,value),Modifier.size(20.dp),tint=LocalExtra.current.secondary) }
                        AppIconButton({ tag=tags;old=value;error="";remove=true }) { Icon(Icons.Outlined.DeleteOutline,tr("删除分组 {0}" ,value),Modifier.size(20.dp),tint=MaterialTheme.colorScheme.error) }
                    }
                }
                if(names.isEmpty()) ContentHint(if(tags) tr("为待办添加标签，方便查找。") else tr("建立分类，整理不同场景的安排。"))
                ActionRow(if(tags) tr("新建标签") else tr("新建分组"),icon=Icons.Outlined.Add,onClick={ tag=tags;old=null;name="";error="";edit=true })
            }
        }
    }
    fun save(value: String?) { scope.launch {
        busy=true;error=""
        try { withContext(Dispatchers.IO) { vm.repo.updateGroup(tag,old,value) };edit=false;remove=false }
        catch(e: Exception) { error=e.message?:tr("操作失败") } finally { busy=false }
    } }
    if(edit) AppAlertDialog(onDismissRequest={ if(!busy) edit=false },title={ Text(if(old==null) tr("新建{0}" ,if(tag) tr("标签") else tr("分组")) else tr("编辑{0}" ,if(tag) tr("标签") else tr("分组"))) },text={ Column {
        AppTextField(name,{ name=it },label={ Text(tr("名称")) },singleLine=true)
        if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error,style=AppType.taskMeta)
    } },confirmButton={ AppTextButton({ save(name) },enabled=!busy && name.isNotBlank()) { Text(tr("保存")) } },dismissButton={ AppTextButton({ edit=false },enabled=!busy) { Text(tr("取消")) } })
    if(remove) AppAlertDialog(onDismissRequest={ if(!busy) remove=false },title={ Text(tr("删除「{0}」？" ,old)) },text={ Column {
        Text(if(tag) tr("移除这个标签，已有待办仍然保留。") else tr("分组中的待办将移至未分类，已有提醒与历史保留。"))
        if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
    } },confirmButton={ AppTextButton({ save(null) },enabled=!busy) { Text(tr("删除")) } },dismissButton={ AppTextButton({ remove=false },enabled=!busy) { Text(tr("取消")) } })
}
