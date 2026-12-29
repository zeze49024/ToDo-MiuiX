package cn.local.todo.ui

import cn.local.todo.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

/** Shared by the real top-right menu and UI verification; every row keeps its original action. */
@Composable internal fun MoreActionsMenu(
    expanded: Boolean,onDismiss: ()->Unit,source: GlassState,history: Boolean,showFilter: Boolean,
    onMy: ()->Unit,onFilter: ()->Unit,onHistory: ()->Unit,onGroups: ()->Unit,onSettings: ()->Unit,
) {
    val width=(LocalConfiguration.current.screenWidthDp.dp-32.dp).coerceIn(200.dp,312.dp)
    DropdownMenu(expanded,onDismiss,modifier=Modifier.width(width).semantics {testTagsAsResourceId=true}
        .testTag("more-glass-menu"),shape=AppShape.card,
        containerColor=MaterialTheme.colorScheme.surface,tonalElevation=0.dp,shadowElevation=6.dp) {
        Column(Modifier.padding(horizontal=10.dp,vertical=4.dp)) {
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primary.copy(alpha=.08f),RoundedCornerShape(18.dp))
                .semantics(mergeDescendants=true) {role=Role.Button}.testTag("more-my")
                .clickable(onClickLabel=tr("打开我的"),onClick=onMy).heightIn(min=76.dp).padding(12.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                IconTile(Icons.Outlined.PersonOutline)
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                    Text(tr("我的"),style=AppType.cardTitle)
                    Text(tr("统计与常用功能"),style=AppType.caption,color=LocalExtra.current.secondary)
                }
                Icon(Icons.Outlined.ChevronRight,null,Modifier.size(18.dp),tint=LocalExtra.current.tertiary)
            }
            MenuSectionLabel(tr("待办工具"))
            if(showFilter) CompactMenuRow(tr("筛选与排序"),Icons.Outlined.FilterList,"more-filter",onFilter)
            CompactMenuRow(if(history) tr("返回待办") else tr("完成历史"),Icons.Outlined.History,"more-history",onHistory)
            HorizontalDivider(Modifier.padding(horizontal=10.dp,vertical=6.dp),color=LocalExtra.current.divider)
            MenuSectionLabel(tr("管理与设置"))
            CompactMenuRow(tr("管理分类与标签"),Icons.Outlined.FolderOpen,"more-groups",onGroups)
            CompactMenuRow(tr("设置"),Icons.Outlined.Settings,"more-settings",onSettings)
        }
    }
}

@Composable private fun MenuSectionLabel(title: String) {
    Text(title,Modifier.padding(start=12.dp,end=12.dp,top=12.dp,bottom=6.dp).semantics {heading()},
        style=AppType.sectionLabel,color=LocalExtra.current.secondary)
}

@Composable private fun CompactMenuRow(title: String,icon: ImageVector,tag: String,onClick: ()->Unit) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants=true) {role=Role.Button}.testTag(tag)
        .clickable(onClickLabel=title,onClick=onClick).heightIn(min=56.dp).padding(horizontal=10.dp,vertical=10.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(34.dp).background(MaterialTheme.colorScheme.primary.copy(alpha=.07f),RoundedCornerShape(11.dp)),contentAlignment=Alignment.Center) {
            Icon(icon,null,Modifier.size(20.dp),tint=MaterialTheme.colorScheme.primary)
        }
        Text(title,Modifier.weight(1f),style=AppType.settingsLabel)
        Icon(Icons.Outlined.ChevronRight,null,Modifier.size(16.dp),tint=LocalExtra.current.tertiary)
    }
}
