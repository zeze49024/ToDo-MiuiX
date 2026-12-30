package cn.local.todo.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private val MiSans = FontFamily(listOf(150, 200, 250, 330, 380, 450, 520, 630, 700).mapIndexed { index, axis ->
    // Android's Normal (400) corresponds to the MiSans VF Regular instance (330).
    val weight = (index + 1) * 100
    androidx.compose.ui.text.font.Font(
        cn.local.todo.R.font.misans_vf, weight = FontWeight(weight),
        variationSettings = androidx.compose.ui.text.font.FontVariation.Settings(
            androidx.compose.ui.text.font.FontVariation.weight(axis)
        )
    )
})

private val miuiText = top.yukonga.miuix.kmp.theme.defaultTextStyles().run {
    copy(
        main = main.copy(fontFamily = MiSans),
        paragraph = paragraph.copy(fontFamily = MiSans),
        body1 = body1.copy(fontFamily = MiSans),
        body2 = body2.copy(fontFamily = MiSans),
        button = button.copy(fontFamily = MiSans),
        footnote1 = footnote1.copy(fontFamily = MiSans),
        footnote2 = footnote2.copy(fontFamily = MiSans),
        headline1 = headline1.copy(fontFamily = MiSans),
        headline2 = headline2.copy(fontFamily = MiSans),
        subtitle = subtitle.copy(fontFamily = MiSans),
        title1 = title1.copy(fontFamily = MiSans),
        title2 = title2.copy(fontFamily = MiSans),
        title3 = title3.copy(fontFamily = MiSans),
        title4 = title4.copy(fontFamily = MiSans),
    )
}

object AppType {
    private fun style(size: Int,line: Int,weight: Int)=TextStyle(fontFamily=MiSans,fontSize=size.sp,lineHeight=line.sp,fontWeight=FontWeight(weight),letterSpacing=0.sp,
        lineBreak=androidx.compose.ui.text.style.LineBreak.Paragraph,hyphens=androidx.compose.ui.text.style.Hyphens.Auto)
    val alarmTitle=style(30,42,700);val alarmTime=style(18,28,500)
    val pageTitle=style(32,44,700);val sheetTitle=style(20,30,500);val sectionTitle=style(18,28,500)
    val taskTitle=style(16,24,500);val inputText=style(16,26,400);val searchText=style(15,20,400)
    val detailTitle=style(26,36,700);val cardTitle=style(16,24,600);val cardTime=style(13,20,500)
    val groupLabel=style(14,20,500);val sectionLabel=style(13,20,600)
    val body=style(16,26,400);val settingsLabel=style(16,24,500);val buttonLabel=style(16,24,500)
    val alarmButtonLabel=style(16,24,500);val taskMeta=style(13,20,400);val chipLabel=style(13,20,500)
    val caption=style(13,20,400);val navLabel=style(12,18,500);val calendarDate=style(14,22,500)
    val calendarTime=style(13,20,400);val calendarEvent=style(13,20,500)
    val calendarMonthTitle=style(24,32,700);val calendarDayTitle=style(22,30,700)
    val calendarSection=style(15,22,600);val calendarAgendaTime=style(17,24,600)
    val widgetTask=style(16,24,500);val widgetMeta=style(13,20,400);val widgetCount=style(24,30,600)
    val dashboardCount=style(30,36,600)
}
object AppShape {
    val card=RoundedCornerShape(24.dp)
    val control=RoundedCornerShape(24.dp)
    val sheet=RoundedCornerShape(topStart=28.dp,topEnd=28.dp)
}
data class ExtraColors(val dark: Boolean,val secondary: Color,val tertiary: Color,val divider: Color,
    val high: Color,val highBg: Color,val medium: Color,val mediumBg: Color,val low: Color,val lowBg: Color,val glass: Color,val glassSecondary: Color)
val LocalExtra=staticCompositionLocalOf { extras(false) }
@Composable internal fun permissionStatusColor(granted: Boolean): Color = if(granted) LocalExtra.current.low
    else if(LocalExtra.current.dark) Color(0xFFFFCF83) else Color(0xFF926800)
private fun extras(dark: Boolean)=if(dark) ExtraColors(true,Color(0xFFB9C8DC),Color(0xFFAABCD3),Color(0xFF31475E),Color(0xFFFFB9B9),Color(0xFF4E2933),Color(0xFFFFCF83),Color(0xFF493E28),Color(0xFF9CDFC4),Color(0xFF234439),Color(0xFF21364C),Color(0xFFE5EFFD)) else ExtraColors(false,Color(0xFF52647C),Color(0xFF5C6D83),Color(0xFFDCE6F3),Color(0xFFB63234),Color(0xFFFFF0EF),Color(0xFF805300),Color(0xFFFFF4D9),Color(0xFF1D6655),Color(0xFFE8F5EE),Color(0xFFFFFFFF),Color(0xFF24344C))
private val appTypography by lazy {
    val defaults = Typography()
    Typography(
            displayLarge=defaults.displayLarge.copy(fontFamily=MiSans),
            displayMedium=defaults.displayMedium.copy(fontFamily=MiSans),
            displaySmall=defaults.displaySmall.copy(fontFamily=MiSans),
            headlineLarge=defaults.headlineLarge.copy(fontFamily=MiSans),
            headlineMedium=defaults.headlineMedium.copy(fontFamily=MiSans),
            headlineSmall=defaults.headlineSmall.copy(fontFamily=MiSans),
            titleLarge=AppType.pageTitle,titleMedium=AppType.sheetTitle,titleSmall=AppType.sectionTitle,
            bodyLarge=AppType.inputText,bodyMedium=AppType.body,bodySmall=AppType.taskMeta,labelLarge=AppType.buttonLabel,labelMedium=AppType.chipLabel,labelSmall=AppType.navLabel)
}

@Composable fun TodoTheme(mode: String="SYSTEM",material: cn.local.todo.data.GlassMaterial=cn.local.todo.data.GlassMaterial.LIQUID,os4:Boolean=material==cn.local.todo.data.GlassMaterial.LIQUID,blur:Boolean=true,smooth:Boolean=true,content: @Composable ()->Unit) {
    val dark=when(mode) { "DARK"->true;"LIGHT"->false;else->isSystemInDarkTheme() }
    val palette=if(dark) top.yukonga.miuix.kmp.theme.darkColorScheme() else top.yukonga.miuix.kmp.theme.lightColorScheme()
    val colors=(if(dark) darkColorScheme() else lightColorScheme()).copy(
        primary=palette.primary,onPrimary=palette.onPrimary,background=palette.surface,
        onBackground=palette.onSurface,surface=palette.surfaceContainer,onSurface=palette.onSurface,
        surfaceContainer=palette.surfaceContainer,surfaceVariant=palette.surfaceContainerHigh,
        error=palette.error,primaryContainer=androidx.compose.ui.graphics.lerp(palette.surfaceContainer,palette.primary,.14f),onPrimaryContainer=palette.primary)
    top.yukonga.miuix.kmp.theme.MiuixTheme(colors=palette, textStyles=miuiText) {
    CompositionLocalProvider(LocalExtra provides extras(dark),LocalGlassMaterial provides if(os4) cn.local.todo.data.GlassMaterial.LIQUID else cn.local.todo.data.GlassMaterial.FROSTED, LocalBlur provides blur,top.yukonga.miuix.kmp.squircle.LocalSquircleEnabled provides smooth) {
        val view=LocalView.current
        val activity=LocalContext.current.findActivity()
        fun updateSystemBars() { activity?.window?.let { window ->
            WindowCompat.getInsetsController(window,window.decorView).apply { isAppearanceLightStatusBars=!dark;isAppearanceLightNavigationBars=!dark }
        } }
        SideEffect { updateSystemBars();view.post { updateSystemBars() } }
        DisposableEffect(view,dark) {
            val listener=android.view.ViewTreeObserver.OnWindowFocusChangeListener { focused -> if(focused) updateSystemBars() }
            view.viewTreeObserver.addOnWindowFocusChangeListener(listener)
            onDispose { if(view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnWindowFocusChangeListener(listener) }
        }
        cn.local.todo.i18n.LanguageEnvironment { MaterialTheme(colorScheme=colors,shapes=Shapes(extraSmall=AppShape.control,small=AppShape.control,medium=AppShape.card,large=RoundedCornerShape(24.dp),extraLarge=RoundedCornerShape(28.dp)),typography=appTypography) {
            top.yukonga.miuix.kmp.basic.Scaffold(containerColor=palette.surface,contentWindowInsets=androidx.compose.foundation.layout.WindowInsets(0,0,0,0)) {
                CompositionLocalProvider(LocalContentColor provides palette.onSurface,content=content)
            }
        }
        } }
    }
}
private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when(this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> if(baseContext!==this) baseContext.findActivity() else null
    else -> null
}
