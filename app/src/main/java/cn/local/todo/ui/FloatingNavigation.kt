package cn.local.todo.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import cn.local.todo.app
import cn.local.todo.focus.*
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
    logo:AppLogo=AppLogo.C,onToggleRail:(()->Unit)?=null,focus:FocusState?=null,
) {
    val tasksIcon = AppIcons.Log1
    val expandedGlass=rail && expanded && liquidGlassEnabled()
    val timer=if(focus!=null && focus.active()) {
        val phase=when {
            focus.status==FocusStatus.PAUSED -> tr("已暂停")
            focus.phase==FocusPhase.WORK -> tr("专注中")
            else -> tr("休息中")
        }
        val slot=when {
            rail -> NavigationRailDefaults.IconSize
            liquidGlassEnabled() -> GlassNavigationBarDefaults.IconSize
            else -> NavigationBarDefaults.IconSize
        }
        val blank=remember(slot) { ImageVector.Builder("Countdown",slot,slot,24f,24f).build() }
        GlassNavigationItem(blank,if(expandedGlass) null else phase,contentDescription=phase,badge={
            CountdownGlyph(focus,slot,if(expandedGlass) phase else null)
        })
    } else GlassNavigationItem(AppIcons.Timer,tr("专注"))
    val items=listOf(
        GlassNavigationItem(tasksIcon,tr("待办")),
        GlassNavigationItem(AppIcons.Date,tr("日历")),
        timer,
        GlassNavigationItem(AppIcons.FolderFill,tr("分组")),
    )
    val feedback=rememberClickFeedback()
    val choose:(Int)->Unit={ if(enabled) { feedback();onSelected(it) } }
    when {
        rail && expanded && liquidGlassEnabled()->Box(modifier) {
            // The library's collapsed mode is horizontal. Use a compact vertical rail instead.
            // Recreate vector painters on the idle/active boundary, including the
            // first Room emission after a configuration change. Preserve rail state.
            val railState=rememberGlassNavigationRailState(true)
            key(timer.badge!=null) {
                GlassNavigationRail(items,selected,choose,null,Modifier.fillMaxSize(),
                    expandedWidth=208.dp,state=railState,
                    showToggle=false,defaultWindowInsetsPadding=false)
            }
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
            items.forEachIndexed { i,item->key(i,item.badge!=null) {
                NavigationRailItem(selected==i,{choose(i)},item.icon,item.label.orEmpty(),enabled=enabled,badge=item.badge)
            }}
        }
        liquidGlassEnabled()->GlassNavigationBar(items,selected,choose,glassBackdrop(haze),modifier,defaultWindowInsetsPadding=false)
        else->NavigationBar(modifier=modifier.clip(CircleShape),color=top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.surfaceContainer,showDivider=false,defaultWindowInsetsPadding=false) {
            items.forEachIndexed { i,item->key(i,item.badge!=null) {
                NavigationBarItem(selected==i,{choose(i)},item.icon,item.label.orEmpty(),enabled=enabled,badge=item.badge)
            }}
        }
    }
}

@Composable private fun RailToggleButton(expanded:Boolean,onClick:()->Unit) {
    AppIconButton(onClick=onClick,modifier=Modifier.size(HeaderButtonSize)) {
        Icon(if(expanded) AppIcons.SidebarCollapse else AppIcons.SidebarExpand,
            stringResource(if(expanded) R.string.collapse_rail else R.string.expand_rail),
            modifier=Modifier.size(24.dp),tint=MiuixTheme.colorScheme.onSurface)
    }
}


// MiuiX accepts only ImageVector in the icon slot. Keep the native selection,
// gestures and label, and place live text in its BadgedBox content slot.
@Composable private fun CountdownGlyph(state:FocusState,slot:androidx.compose.ui.unit.Dp,inlineLabel:String?) {
    val now=focusClock(LocalContext.current.app.focus,state)
    val text=FocusNotifications.format(state.remaining(now))
    val color=if(state.status==FocusStatus.PAUSED) LocalExtra.current.secondary else focusAccent(state)
    // rc07 anchors an 8dp badge 12dp from the end and 14dp below the top.
    val dx=if(inlineLabel==null) 8.dp-slot/2 else 40.dp
    val dy=slot/2-10.dp
    val scale=LocalDensity.current.fontScale.coerceAtLeast(1f)
    Box(Modifier.size(8.dp).offset(dx,dy).wrapContentSize(Alignment.Center,unbounded=true)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(text,Modifier.testTag("focus-nav-time"),color=color,
                style=AppType.dashboardCount.copy(fontSize=((if(text.length>5) 15f else 17f)/scale).sp,
                    lineHeight=(22f/scale).sp,fontWeight=FontWeight.SemiBold,letterSpacing=(-0.35).sp,
                    fontFeatureSettings="tnum"),maxLines=1,softWrap=false)
            if(inlineLabel!=null) Text(inlineLabel,Modifier.padding(start=10.dp).widthIn(max=82.dp),
                fontSize=15.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
    }
}
