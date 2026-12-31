package cn.local.todo.ui

import cn.local.todo.i18n.tr

import androidx.compose.foundation.layout.*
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

@Composable
internal fun MoreMenuGlyph(modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        GlassGlyph(HeaderIcons.More, null, top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.onSurface)
    }
}

/** Shared by the real top-right menu and UI verification; every row keeps its original action. */
@Composable internal fun BoxScope.MoreActionsMenu(
    expanded: Boolean,onDismiss: ()->Unit,source: GlassState,history: Boolean,showFilter: Boolean,
    onMy: ()->Unit,onFilter: ()->Unit,onHistory: ()->Unit,onGroups: ()->Unit,onSettings: ()->Unit,
    anchor:GlassPopupAnchor=rememberGlassPopupAnchor(),
) {
    GlassTransformPopup(show=expanded,onDismissRequest=onDismiss,anchor=anchor,backdrop=glassBackdrop(source),
        anchorContent={ MoreMenuGlyph() },
        modifier=Modifier.semantics { testTagsAsResourceId=true }.testTag("more-glass-menu")) {
        GlassPopupItem(tr("我的"),onMy,Modifier.testTag("more-my"),AppIcons.Profile,summary=tr("统计与常用功能"))
        if(showFilter) GlassPopupItem(tr("筛选与排序"),onFilter,Modifier.testTag("more-filter"),AppIcons.Filter)
        GlassPopupItem(if(history) tr("返回待办") else tr("完成历史"),onHistory,Modifier.testTag("more-history"),AppIcons.Recent)
        HorizontalDivider(Modifier.padding(horizontal=16.dp,vertical=4.dp))
        GlassPopupItem(tr("管理分类与标签"),onGroups,Modifier.testTag("more-groups"),AppIcons.Folder)
        GlassPopupItem(tr("设置"),onSettings,Modifier.testTag("more-settings"),AppIcons.Settings)
    }
}

// Keep the search field mounted in its original lazy container when results replace the body.
class HomeMatches(
    val rows: List<cn.local.todo.data.Occurrence>,
    private val total: Int,
    private val now: Long,
    private val selectedId: String?,
    private val open: (cn.local.todo.data.Occurrence) -> Unit,
    private val complete: (cn.local.todo.data.Occurrence) -> Unit,
    private val filters: @Composable () -> Unit
) {
    @Composable fun Heading() {
        Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            filters()
            Text(tr("{0} 项搜索结果", total), style=AppType.taskMeta, color=LocalExtra.current.secondary)
            if(rows.isEmpty()) EmptyState(tr("没有找到相关待办"), tr("试试其他关键词，或调整筛选条件"))
        }
    }

    @Composable fun Row(item: cn.local.todo.data.Occurrence) {
        TaskRow(item, now, selected=item.id==selectedId, onOpen={open(item)}, onComplete={complete(item)})
    }
}
