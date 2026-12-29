package cn.local.todo.ui

import cn.local.todo.i18n.tr

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import cn.local.todo.R
import cn.local.todo.data.AppLogo

internal val AppLogo.artResource: Int get() = when(this) {
    AppLogo.A -> R.drawable.logo_a_art; AppLogo.B -> R.drawable.logo_b_art
    AppLogo.C -> R.drawable.logo_c_art; AppLogo.D -> R.drawable.logo_d_art
    AppLogo.E -> R.drawable.logo_e_art
}
val AppLogo.launcherResource: Int get() = when(this) {
    AppLogo.A -> R.mipmap.logo_a; AppLogo.B -> R.mipmap.logo_b
    AppLogo.C -> R.mipmap.logo_c; AppLogo.D -> R.mipmap.logo_d
    AppLogo.E -> R.mipmap.logo_e
}

@Composable internal fun LogoPicker(selected: AppLogo,enabled: Boolean,onSelect: (AppLogo)->Unit) {
    ContentSection(tr("应用图标"),Icons.Outlined.Apps,tr("当前使用 {0} · {1}" ,selected.name,selected.title)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = adaptiveCardColumns(maxWidth+40.dp)
            Column(Modifier.fillMaxWidth().selectableGroup(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                AppLogo.entries.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        row.forEach { logo ->
                            val chosen = selected == logo
                            val background by animateColorAsState(if(chosen) MaterialTheme.colorScheme.primaryContainer.copy(alpha=.65f) else MaterialTheme.colorScheme.surfaceContainerLow,label="logo-choice")
                            val shape = RoundedCornerShape(18.dp)
                            Surface(Modifier.weight(1f).testTag("app-logo-${logo.name}").clip(shape)
                                .selectable(chosen,enabled=enabled,role=Role.RadioButton,onClick={ if(!chosen) onSelect(logo) }),
                                shape=shape,color=background,
                                border=BorderStroke(if(chosen) 1.5.dp else 1.dp,if(chosen) MaterialTheme.colorScheme.primary.copy(alpha=.7f) else LocalExtra.current.divider)) {
                                Column(Modifier.padding(12.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                    LogoPreview(logo)
                                    Text("${logo.name} · ${logo.title}",style=AppType.groupLabel)
                                    Text(if(chosen) tr("正在使用") else if(logo==AppLogo.C) tr("默认方案") else tr("点击切换"),style=AppType.navLabel,
                                        color=if(chosen) MaterialTheme.colorScheme.primary else LocalExtra.current.secondary)
                                }
                            }
                        }
                        repeat(columns-row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/** Match the fractional safe inset on Android's adaptive icon canvas. */
@Composable private fun LogoPreview(logo: AppLogo) {
    Box(Modifier.size(76.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xFFEEF6FF)),contentAlignment=Alignment.Center) {
        Image(painterResource(logo.artResource),contentDescription=null,modifier=Modifier.fillMaxSize().padding(76.dp/6))
    }
}
