package cn.local.todo.ui

import cn.local.todo.i18n.tr

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.semantics.*

@Composable fun ContentInput(value: String,onValueChange: (String)->Unit,label: String,placeholder: String,maxLines: Int=6) {
    BasicTextField(value,onValueChange,modifier=Modifier.fillMaxWidth().heightIn(min=34.dp).padding(vertical=4.dp).semantics { contentDescription=tr(label) },textStyle=AppType.inputText.copy(color=MaterialTheme.colorScheme.onSurface),maxLines=maxLines,decorationBox={ field -> androidx.compose.foundation.layout.Box {
        if(value.isBlank()) Text(placeholder,style=AppType.inputText,color=LocalExtra.current.tertiary)
        field()
    } })
}

@Composable fun MetaPill(text: String,icon: ImageVector?=null,color: Color=LocalExtra.current.secondary) {
    Surface(shape=AppShape.control,color=MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.padding(horizontal=9.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            if(icon!=null) Icon(icon,null,Modifier.size(14.dp),tint=color)
            Text(text,style=AppType.chipLabel,color=color)
        }
    }
}

@Composable fun InfoPanel(icon: ImageVector,label: String,content: @Composable ColumnScope.()->Unit) {
    Surface(shape=AppShape.card,color=MaterialTheme.colorScheme.surface,border=BorderStroke(.5.dp,LocalExtra.current.divider.copy(alpha=.65f))) {
        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Icon(icon,null,Modifier.size(18.dp),tint=MaterialTheme.colorScheme.primary)
                Text(label,style=AppType.sectionTitle)
            }
            content()
        }
    }
}

@Composable fun SectionHeading(title: String,count: Int?=null,error: Boolean=false) {
    Row(Modifier.fillMaxWidth().padding(top=12.dp,bottom=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        
        Text(title,style=AppType.sectionTitle,color=if(error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        if(count!=null) Text("$count",style=AppType.caption,color=LocalExtra.current.tertiary)
        
    }
}

@Composable fun AppTextField(
    value: String,onValueChange: (String)->Unit,modifier: Modifier=Modifier,
    label: @Composable (()->Unit)?=null,placeholder: @Composable (()->Unit)?=null,
    singleLine: Boolean=false,minLines: Int=1,maxLines: Int=if(singleLine) 1 else Int.MAX_VALUE,
    keyboardOptions: KeyboardOptions=KeyboardOptions.Default,textStyle: TextStyle=AppType.inputText,
    enabled: Boolean=true
) {
    TextField(value,onValueChange,modifier=modifier,label=label,placeholder=placeholder,
        singleLine=singleLine,minLines=minLines,maxLines=maxLines,keyboardOptions=keyboardOptions,textStyle=textStyle,enabled=enabled,
        shape=AppShape.control,colors=TextFieldDefaults.colors(
            unfocusedContainerColor=MaterialTheme.colorScheme.surface,
            focusedContainerColor=MaterialTheme.colorScheme.surface,
            unfocusedIndicatorColor=Color.Transparent,
            focusedIndicatorColor=Color.Transparent,
            unfocusedLabelColor=LocalExtra.current.secondary,
            focusedLabelColor=MaterialTheme.colorScheme.primary))
}
