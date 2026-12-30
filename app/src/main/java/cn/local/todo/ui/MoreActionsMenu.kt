package cn.local.todo.ui

import cn.local.todo.i18n.tr

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*

import top.yukonga.miuix.kmp.glass.*
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.SearchBar
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalFocusManager

@Composable internal fun HomeSearch(text:String,enabled:Boolean,change:(String)->Unit,modifier:Modifier) {
    val focus=LocalFocusManager.current
    SearchBar(modifier=modifier.fillMaxWidth(),insideMargin=DpSize.Zero,onExpandedChange={},inputField={
        InputField(text,change,{focus.clearFocus()},false,{},label=tr("搜索标题与备注"),
            enabled=enabled,modifier=Modifier.fillMaxWidth().testTag("home-search"))
    }) {}
}

/** Shared by the real top-right menu and UI verification; every row keeps its original action. */
@Composable internal fun MoreActionsMenu(
    expanded: Boolean,onDismiss: ()->Unit,source: GlassState,history: Boolean,showFilter: Boolean,
    onMy: ()->Unit,onFilter: ()->Unit,onHistory: ()->Unit,onGroups: ()->Unit,onSettings: ()->Unit,
    anchor:GlassPopupAnchor=rememberGlassPopupAnchor(),
) {
    Box {
        GlassTransformPopup(show=expanded,onDismissRequest=onDismiss,anchor=anchor,backdrop=glassBackdrop(source),
            anchorContent={Icon(Icons.Outlined.MoreHoriz,null,Modifier.size(24.dp))},
            modifier=Modifier.semantics { testTagsAsResourceId=true }.testTag("more-glass-menu")) {
            GlassPopupItem(tr("我的"),onMy,Modifier.testTag("more-my"),Icons.Outlined.PersonOutline,summary=tr("统计与常用功能"))
            if(showFilter) GlassPopupItem(tr("筛选与排序"),onFilter,Modifier.testTag("more-filter"),Icons.Outlined.FilterList)
            GlassPopupItem(if(history) tr("返回待办") else tr("完成历史"),onHistory,Modifier.testTag("more-history"),Icons.Outlined.History)
            HorizontalDivider(Modifier.padding(horizontal=16.dp,vertical=4.dp))
            GlassPopupItem(tr("管理分类与标签"),onGroups,Modifier.testTag("more-groups"),Icons.Outlined.FolderOpen)
            GlassPopupItem(tr("设置"),onSettings,Modifier.testTag("more-settings"),Icons.Outlined.Settings)
        }
    }
}
