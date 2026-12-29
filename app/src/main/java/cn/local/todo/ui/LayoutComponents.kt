package cn.local.todo.ui

import cn.local.todo.i18n.tr

import android.annotation.SuppressLint

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.*

/** Shared hierarchy for detail and preference surfaces: heading, body, rows. */
// Preserve the existing icon/subtitle call convention for section surfaces.
@SuppressLint("ModifierParameter")
@Composable fun ContentSection(title: String,icon: ImageVector?=null,subtitle: String?=null,modifier: Modifier=Modifier,content: @Composable ColumnScope.()->Unit) {
    FormCard(modifier) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            if(icon!=null) IconTile(icon,small=true)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                Text(title,Modifier.semantics { heading() },style=AppType.settingsLabel)
                if(subtitle!=null) Text(subtitle,style=AppType.caption,color=LocalExtra.current.secondary)
            }
        }
        content()
    }
}

@Composable fun IconTile(icon: ImageVector,small: Boolean=false,tint: Color=MaterialTheme.colorScheme.primary) {
    Box(Modifier.size(if(small) 32.dp else 36.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh,RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center) {
        Icon(icon,null,Modifier.size(if(small) 18.dp else 20.dp),tint=tint)
    }
}

@Composable fun ContentHint(text: String) {
    Text(text,style=AppType.caption,color=LocalExtra.current.secondary)
}

// valueModifier intentionally targets only the shared text, not its label.
@SuppressLint("ModifierParameter")
@Composable fun DetailValue(label: String,value: String,icon: ImageVector?=null,accent: Boolean=false,valueModifier: Modifier=Modifier) {
    Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        if(icon!=null) Icon(icon,null,Modifier.padding(top=3.dp).size(18.dp),tint=LocalExtra.current.secondary)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text(tr(label),style=AppType.caption,color=LocalExtra.current.secondary)
            Text(value,modifier=valueModifier,style=AppType.settingsLabel,color=if(accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable fun ActionRow(title: String,description: String?=null,icon: ImageVector?=null,value: String?=null,onClick: ()->Unit,danger: Boolean=false,selected: Boolean=false,valueColor: Color=MaterialTheme.colorScheme.primary) {
    val color=if(danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(Modifier.fillMaxWidth().background(if(selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha=.55f) else Color.Transparent,RoundedCornerShape(16.dp))
        .semantics(mergeDescendants=true) {}.clickable(onClickLabel=title,onClick=onClick).heightIn(min=56.dp).padding(horizontal=8.dp,vertical=12.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        if(icon!=null) IconTile(icon,tint=if(danger) color else MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Text(title,style=AppType.settingsLabel,color=color)
            if(description!=null) Text(description,style=AppType.caption,color=LocalExtra.current.secondary)
            if(value!=null && value.isNotBlank()) Text(value,style=AppType.caption,color=valueColor)
        }
        Icon(Icons.Outlined.ChevronRight,null,Modifier.size(18.dp),tint=LocalExtra.current.tertiary)
    }
}

@Composable fun MenuAction(title: String,description: String,icon: ImageVector,onClick: ()->Unit) {
    DropdownMenuItem(text={ Column(verticalArrangement=Arrangement.spacedBy(3.dp)) {
        Text(title,Modifier.semantics { heading() },style=AppType.settingsLabel)
        Text(description,style=AppType.caption,color=LocalExtra.current.secondary)
    } },onClick=onClick,leadingIcon={ IconTile(icon) },contentPadding=PaddingValues(horizontal=16.dp,vertical=10.dp))
}
