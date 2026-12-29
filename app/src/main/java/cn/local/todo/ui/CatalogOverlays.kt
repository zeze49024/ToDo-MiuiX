package cn.local.todo.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*

/** Modal content keeps the original callbacks and system back handling. */
@Composable fun AppAlertDialog(onDismissRequest: ()->Unit,confirmButton: @Composable ()->Unit,
    modifier: Modifier=Modifier,dismissButton: (@Composable ()->Unit)?=null,icon: (@Composable ()->Unit)?=null,
    title: (@Composable ()->Unit)?=null,text: (@Composable ()->Unit)?=null,
    shape: Shape=AlertDialogDefaults.shape,containerColor: Color=AlertDialogDefaults.containerColor,
    iconContentColor: Color=AlertDialogDefaults.iconContentColor,titleContentColor: Color=AlertDialogDefaults.titleContentColor,
    textContentColor: Color=AlertDialogDefaults.textContentColor,tonalElevation: Dp=AlertDialogDefaults.TonalElevation,
    properties: DialogProperties=DialogProperties()) {
    val height=(LocalConfiguration.current.screenHeightDp.dp-96.dp).coerceAtLeast(160.dp)
    val body:@Composable ()->Unit={
            Column(Modifier.fillMaxWidth().heightIn(max=height).semantics { dialog() },verticalArrangement=Arrangement.spacedBy(16.dp)) {
                if(icon!=null) CompositionLocalProvider(LocalContentColor provides iconContentColor) {icon()}
                if(title!=null) ProvideTextStyle(AppType.sectionTitle) {CompositionLocalProvider(LocalContentColor provides titleContentColor) {title()}}
                if(text!=null) Box(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState())) {
                    ProvideTextStyle(AppType.body) {CompositionLocalProvider(LocalContentColor provides textContentColor) {text()}}
                }
                FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.End),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    dismissButton?.invoke();confirmButton()
                }
            }
    }
    if(!properties.dismissOnBackPress || !properties.dismissOnClickOutside) {
        Dialog(onDismissRequest,properties) {
            top.yukonga.miuix.kmp.basic.Card(modifier,insideMargin=PaddingValues(24.dp)) { body() }
        }
    } else if(liquidGlassEnabled()) {
        top.yukonga.miuix.kmp.glass.GlassDialog(onDismissRequest,true,glassBackdrop(LocalGlassState.current),modifier,content=body)
    } else top.yukonga.miuix.kmp.overlay.OverlayDialog(show=true,modifier=modifier,onDismissRequest=onDismissRequest,content=body)
}
@Composable fun AppDropdownMenu(expanded: Boolean,onDismissRequest: ()->Unit,modifier: Modifier=Modifier,
    offset: DpOffset=DpOffset(0.dp,0.dp),scrollState: ScrollState=rememberScrollState(),
    properties: PopupProperties=PopupProperties(focusable=true),shape: Shape=MenuDefaults.shape,
    containerColor: Color=MenuDefaults.containerColor,tonalElevation: Dp=3.dp,shadowElevation: Dp=3.dp,
    content: @Composable ColumnScope.()->Unit) {
    androidx.compose.material3.DropdownMenu(expanded,onDismissRequest,
        modifier,offset,scrollState,properties,shape,
        MaterialTheme.colorScheme.surface,tonalElevation,shadowElevation,content=content)
}
