package cn.local.todo.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
@Composable fun AppButton(onClick: ()->Unit,modifier: Modifier=Modifier,enabled: Boolean=true,
    shape: Shape=ButtonDefaults.shape,colors: ButtonColors=ButtonDefaults.buttonColors(),
    elevation: ButtonElevation?=ButtonDefaults.buttonElevation(),border: BorderStroke?=null,
    contentPadding: PaddingValues=ButtonDefaults.ContentPadding,interactionSource: MutableInteractionSource?=null,
    content: @Composable RowScope.()->Unit) {
    top.yukonga.miuix.kmp.basic.Button(onClick,modifier,enabled,insideMargin=contentPadding,interactionSource=interactionSource,
        colors=top.yukonga.miuix.kmp.basic.ButtonDefaults.buttonColors(color=colors.containerColor,contentColor=colors.contentColor)) {
        CompositionLocalProvider(LocalContentColor provides (if(enabled) colors.contentColor else colors.disabledContentColor)) { content() }
    }
}

@Composable fun AppTextButton(onClick: ()->Unit,modifier: Modifier=Modifier,enabled: Boolean=true,
    shape: Shape=ButtonDefaults.textShape,colors: ButtonColors=ButtonDefaults.textButtonColors(),
    elevation: ButtonElevation?=null,border: BorderStroke?=null,
    contentPadding: PaddingValues=ButtonDefaults.TextButtonContentPadding,interactionSource: MutableInteractionSource?=null,
    content: @Composable RowScope.()->Unit) {
    top.yukonga.miuix.kmp.basic.Button(onClick,modifier,enabled,insideMargin=contentPadding,interactionSource=interactionSource,
        colors=top.yukonga.miuix.kmp.basic.ButtonDefaults.buttonColors(color=colors.containerColor,contentColor=colors.contentColor)) {
        CompositionLocalProvider(LocalContentColor provides (if(enabled) colors.contentColor else colors.disabledContentColor)) { content() }
    }
}

@Composable fun AppOutlinedButton(onClick: ()->Unit,modifier: Modifier=Modifier,enabled: Boolean=true,
    shape: Shape=ButtonDefaults.outlinedShape,colors: ButtonColors=ButtonDefaults.outlinedButtonColors(),
    elevation: ButtonElevation?=null,border: BorderStroke?=ButtonDefaults.outlinedButtonBorder(enabled),
    contentPadding: PaddingValues=ButtonDefaults.ContentPadding,interactionSource: MutableInteractionSource?=null,
    content: @Composable RowScope.()->Unit) {
    top.yukonga.miuix.kmp.basic.Button(onClick,modifier,enabled,insideMargin=contentPadding,interactionSource=interactionSource,
        colors=top.yukonga.miuix.kmp.basic.ButtonDefaults.buttonColors(color=colors.containerColor,contentColor=colors.contentColor)) {
        CompositionLocalProvider(LocalContentColor provides (if(enabled) colors.contentColor else colors.disabledContentColor)) { content() }
    }
}

@Composable fun AppFilledTonalButton(onClick: ()->Unit,modifier: Modifier=Modifier,enabled: Boolean=true,
    shape: Shape=ButtonDefaults.filledTonalShape,colors: ButtonColors=ButtonDefaults.filledTonalButtonColors(),
    elevation: ButtonElevation?=ButtonDefaults.filledTonalButtonElevation(),border: BorderStroke?=null,
    contentPadding: PaddingValues=ButtonDefaults.ContentPadding,interactionSource: MutableInteractionSource?=null,
    content: @Composable RowScope.()->Unit) {
    top.yukonga.miuix.kmp.basic.Button(onClick,modifier,enabled,insideMargin=contentPadding,interactionSource=interactionSource,
        colors=top.yukonga.miuix.kmp.basic.ButtonDefaults.buttonColors(color=colors.containerColor,contentColor=colors.contentColor)) {
        CompositionLocalProvider(LocalContentColor provides (if(enabled) colors.contentColor else colors.disabledContentColor)) { content() }
    }
}

@Composable fun AppIconButton(onClick: ()->Unit,modifier: Modifier=Modifier,enabled: Boolean=true,
    colors: IconButtonColors=IconButtonDefaults.iconButtonColors(),interactionSource: MutableInteractionSource?=null,
    content: @Composable ()->Unit) {
    top.yukonga.miuix.kmp.glass.GlassIconButton(
        onClick={if(enabled) onClick()},backdrop=glassBackdrop(LocalGlassState.current),
        size=HeaderButtonSize,shape=RoundGlassShape,
        modifier=if(enabled) modifier else modifier.alpha(.38f).semantics {disabled()},content=content)
}

@Composable fun AppSwitch(checked: Boolean,onCheckedChange: ((Boolean)->Unit)?,modifier: Modifier=Modifier,enabled: Boolean=true) {
    top.yukonga.miuix.kmp.basic.Switch(checked,onCheckedChange,modifier,enabled=enabled)
}

@Composable internal fun AppSlider(value: Float,onValueChange: (Float)->Unit,modifier: Modifier=Modifier,
    enabled: Boolean=true,valueRange: ClosedFloatingPointRange<Float> = 0f..1f,steps: Int=0) {
    top.yukonga.miuix.kmp.basic.Slider(snappedSliderValue(value,valueRange,steps),
        {onValueChange(snappedSliderValue(it,valueRange,steps))},modifier,enabled,valueRange,steps)
}
