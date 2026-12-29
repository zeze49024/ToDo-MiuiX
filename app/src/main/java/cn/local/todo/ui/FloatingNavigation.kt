package cn.local.todo.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.glass.*
import cn.local.todo.i18n.tr

@Composable fun FloatingNavigation(
    haze:GlassState,selected:Int,onSelected:(Int)->Unit,
    modifier:Modifier=Modifier,enabled:Boolean=true,rail:Boolean=false,expanded:Boolean=false,
) {
    val items=listOf(
        GlassNavigationItem(Icons.Filled.TaskAlt,tr("待办")),
        GlassNavigationItem(Icons.Filled.CalendarMonth,tr("日历")),
        GlassNavigationItem(Icons.Filled.Timer,tr("专注")),
        GlassNavigationItem(Icons.Filled.Folder,tr("分组")),
    )
    val feedback=rememberClickFeedback()
    val choose:(Int)->Unit={ if(enabled) { feedback();onSelected(it) } }
    when {
        rail && expanded && liquidGlassEnabled()->GlassNavigationRail(items,selected,choose,null,modifier,
            expandedWidth=208.dp,state=rememberGlassNavigationRailState(true),showToggle=false,defaultWindowInsetsPadding=false)
        rail->NavigationRail(modifier=modifier,defaultWindowInsetsPadding=false) {
            items.forEachIndexed { i,item->NavigationRailItem(selected==i,{choose(i)},item.icon,item.label.orEmpty(),enabled=enabled) }
        }
        liquidGlassEnabled()->GlassNavigationBar(items,selected,choose,glassBackdrop(haze),modifier,defaultWindowInsetsPadding=false)
        else->NavigationBar(modifier=modifier.clip(CircleShape),color=top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.surfaceContainer,showDivider=false,defaultWindowInsetsPadding=false) {
            items.forEachIndexed { i,item->NavigationBarItem(selected==i,{choose(i)},item.icon,item.label.orEmpty(),enabled=enabled) }
        }
    }
}
