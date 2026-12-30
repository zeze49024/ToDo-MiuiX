package cn.local.todo.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Log1
import top.yukonga.miuix.kmp.symbol.toImageVector
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.glass.*
import cn.local.todo.i18n.tr
import cn.local.todo.data.AppLogo
import cn.local.todo.R
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable fun FloatingNavigation(
    haze:GlassState,selected:Int,onSelected:(Int)->Unit,
    modifier:Modifier=Modifier,enabled:Boolean=true,rail:Boolean=false,expanded:Boolean=false,
    logo:AppLogo=AppLogo.C,onToggleRail:(()->Unit)?=null,
) {
    val tasksIcon = if (rail) Icons.Filled.TaskAlt else remember { MiuixIcons.Symbol.Log1.toImageVector() }
    val items=listOf(
        GlassNavigationItem(tasksIcon,tr("待办")),
        GlassNavigationItem(Icons.Filled.CalendarMonth,tr("日历")),
        GlassNavigationItem(Icons.Filled.Timer,tr("专注")),
        GlassNavigationItem(Icons.Filled.Folder,tr("分组")),
    )
    val feedback=rememberClickFeedback()
    val choose:(Int)->Unit={ if(enabled) { feedback();onSelected(it) } }
    when {
        rail && expanded && liquidGlassEnabled()->Box(modifier) {
            // The library's collapsed mode is horizontal. Use a compact vertical rail instead.
            GlassNavigationRail(items,selected,choose,null,Modifier.fillMaxSize(),
                expandedWidth=208.dp,state=rememberGlassNavigationRailState(true),
                showToggle=false,defaultWindowInsetsPadding=false)
            Row(Modifier.padding(horizontal=GlassNavigationRailDefaults.Margin+12.dp,
                vertical=GlassNavigationRailDefaults.CollapsedTop).fillMaxWidth().height(64.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Image(painterResource(logo.artResource),null,Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)))
                Text(stringResource(R.string.app_name),Modifier.weight(1f).padding(start=10.dp),
                    fontSize=18.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis,
                    color=MiuixTheme.colorScheme.onSurface)
                if(onToggleRail!=null) RailToggleButton(true,onToggleRail)
            }
        }
        rail->NavigationRail(modifier=modifier,defaultWindowInsetsPadding=false,
            header=if(onToggleRail!=null) {{ RailToggleButton(false,onToggleRail) }} else null) {
            items.forEachIndexed { i,item->NavigationRailItem(selected==i,{choose(i)},item.icon,item.label.orEmpty(),enabled=enabled) }
        }
        liquidGlassEnabled()->GlassNavigationBar(items,selected,choose,glassBackdrop(haze),modifier,defaultWindowInsetsPadding=false)
        else->NavigationBar(modifier=modifier.clip(CircleShape),color=top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.surfaceContainer,showDivider=false,defaultWindowInsetsPadding=false) {
            items.forEachIndexed { i,item->NavigationBarItem(selected==i,{choose(i)},item.icon,item.label.orEmpty(),enabled=enabled) }
        }
    }
}

@Composable private fun RailToggleButton(expanded:Boolean,onClick:()->Unit) {
    AppIconButton(onClick=onClick,modifier=Modifier.size(HeaderButtonSize)) {
        Icon(if(expanded) Icons.Filled.MenuOpen else Icons.Filled.Menu,
            stringResource(if(expanded) R.string.collapse_rail else R.string.expand_rail),
            modifier=Modifier.size(24.dp),tint=MiuixTheme.colorScheme.onSurface)
    }
}
