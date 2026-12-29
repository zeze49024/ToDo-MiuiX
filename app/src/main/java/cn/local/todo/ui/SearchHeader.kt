package cn.local.todo.ui

import cn.local.todo.i18n.tr

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

/** One glass surface grows towards the title; its right edge never moves.
 * Keep the input through the reverse trip without accepting outgoing edits. */
@Composable fun SearchHeader(
    title: String,
    titleStyle: TextStyle,
    expanded: Boolean,
    query: String,
    onQueryChange: (String)->Unit,
    onToggle: ()->Unit,
    modifier: Modifier=Modifier,
    enabled: Boolean=true,
    focusAllowed: Boolean=true,
) {
    val progress=remember { Animatable(0f) }
    val focus=remember { FocusRequester() }
    val focusManager=LocalFocusManager.current
    val keyboard=LocalSoftwareKeyboardController.current
    val canFocus by rememberUpdatedState(enabled && focusAllowed)
    var retainedQuery by remember { mutableStateOf(query) }
    SideEffect { if(expanded) retainedQuery=query }
    val interaction=remember { MutableInteractionSource() }
    var activation by remember { mutableIntStateOf(0) }
    val light=glassInteractionLight(interaction,activation,enabled)

    LaunchedEffect(expanded) {
        if(!expanded) {
            keyboard?.hide()
            focusManager.clearFocus()
        }
        // animateTo is cancellable: a rapid reverse continues at the current
        // width rather than swapping to a second surface or jumping to an end.
        progress.animateTo(if(expanded) 1f else 0f,
            tween(if(expanded) AppMotion.Expand else AppMotion.Collapse,easing=AppMotion.Ease))
        if(expanded && canFocus) {
            // The final bounds must be laid out before focus can scroll the
            // field into view and bring up the IME.
            withFrameNanos { }
            if(canFocus) { focus.requestFocus();keyboard?.show() }
        } else if(!expanded) retainedQuery=""
    }
    DisposableEffect(Unit) { onDispose { keyboard?.hide() } }

    val density=LocalDensity.current
    val measurer=rememberTextMeasurer()
    val titleHeight=with(density) { measurer.measure(title,titleStyle,softWrap=false).size.height.toDp() }
    val inputHeight=with(density) { measurer.measure(tr("搜索标题与备注"),AppType.searchText,softWrap=false).size.height.toDp() }
    val expandedHeight=maxOf(48.dp,inputHeight+16.dp)
    val headerHeight=maxOf(48.dp,titleHeight,expandedHeight)
    val p=progress.value
    val titleAlpha=(1f-p/.45f).coerceIn(0f,1f)
    val textAlpha=((p-.55f)/.45f).coerceIn(0f,1f)
    BoxWithConstraints(modifier.height(headerHeight).semantics { testTagsAsResourceId=true }.testTag("search-header")) {
        val availableWidth=maxWidth
        Text(title,Modifier.align(Alignment.CenterStart).fillMaxWidth().padding(end=60.dp)
            .graphicsLayer { alpha=titleAlpha }.testTag("home-header-title")
            .then(if(expanded || p>0f) Modifier.clearAndSetSemantics { } else Modifier),
            style=titleStyle,maxLines=1,overflow=TextOverflow.Ellipsis)
        val width=48.dp+(availableWidth-48.dp)*p
        val height=48.dp+(expandedHeight-48.dp)*p
        Glass(LocalGlassState.current,CircleShape,
            Modifier.align(Alignment.CenterEnd).size(width,height).semantics {
                testTagsAsResourceId=true
                stateDescription=when {
                    expanded && p>=1f->tr("搜索已展开")
                    expanded->tr("搜索正在展开")
                    p>0f->tr("搜索正在收回")
                    else->tr("搜索已收起")
                }
            }.testTag("search-morph-surface"),light=light) {
            Box(Modifier.fillMaxSize()) {
                if(expanded || p>0f) {
                    // Measure input against the final width and reveal it via
                    // the growing capsule's clip. No reflow at each frame.
                    BasicTextField(if(expanded) query else retainedQuery,
                        { if(expanded && enabled) onQueryChange(it) },
                        Modifier.align(Alignment.CenterEnd).requiredWidth((availableWidth-48.dp).coerceAtLeast(0.dp))
                            .padding(start=16.dp,end=8.dp).padding(vertical=8.dp).offset(x=(-48).dp)
                            .focusRequester(focus).graphicsLayer { alpha=textAlpha }
                            .semantics { contentDescription=tr("搜索标题与备注") }.testTag("search-input")
                            .then(if(!expanded || p<1f) Modifier.clearAndSetSemantics { } else Modifier),
                        enabled=enabled && expanded && p>=1f,
                        singleLine=true,textStyle=AppType.searchText.copy(color=MaterialTheme.colorScheme.onSurface),
                        keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
                        keyboardActions=KeyboardActions(onSearch={ keyboard?.hide() }),
                        decorationBox={ field -> Box {
                            if((if(expanded) query else retainedQuery).isBlank()) Text(tr("搜索标题与备注"),style=AppType.searchText,color=LocalExtra.current.secondary)
                            field()
                        } })
                }
                // Recreate only the action semantics on mode changes. Older
                // Android accessibility caches can otherwise retain the old
                // search/close label; the glass surface and progress stay live.
                key(expanded) {
                // The morphing capsule already owns the material. Its action must
                // stay a plain hit target, otherwise LiquidGlass draws a second circle.
                androidx.compose.material3.IconButton({ activation++;onToggle() },Modifier.align(Alignment.CenterEnd).size(48.dp)
                    .semantics { contentDescription=if(expanded) tr("关闭搜索") else tr("搜索待办") }.testTag("search-toggle"),
                    enabled=enabled,interactionSource=interaction,
                    colors=IconButtonDefaults.iconButtonColors(containerColor=Color.Transparent)) {
                    Box(Modifier.size(24.dp)) {
                        Icon(Icons.Outlined.Search,null,Modifier.fillMaxSize().graphicsLayer { alpha=1f-p },tint=LocalExtra.current.glassSecondary)
                        Icon(Icons.Outlined.Close,null,Modifier.fillMaxSize().graphicsLayer { alpha=p },tint=LocalExtra.current.glassSecondary)
                    }
                }
                }
            }
        }
    }
}
