package cn.local.todo.ui

import androidx.compose.runtime.Composable
import cn.local.todo.data.AppSettings
import cn.local.todo.i18n.tr
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference

@Composable internal fun MaterialThemePage(settings:AppSettings,enabled:Boolean,update:((AppSettings)->AppSettings)->Unit) {
    Card {
        for(os4 in listOf(true,false)) RadioButtonPreference(
            title=if(os4) "HyperOS 4" else "HyperOS 3",selected=settings.os4==os4,
            onClick={update { it.copy(os4=os4) }},enabled=enabled)
    }
    val effects=top.yukonga.miuix.kmp.material.isRuntimeShaderSupported() && !lowMemoryGlass()
    Card {
        SwitchPreference(settings.blur && effects,{ v->update { it.copy(blur=v) } },tr("背景模糊"),
            enabled=enabled && effects,summary=if(effects) null else tr("当前设备使用实色背景"))
        SwitchPreference(top.yukonga.miuix.kmp.squircle.isSquircleEnabled(),{ v->update { it.copy(smooth=v) } },
            tr("平滑圆角"),enabled=enabled && top.yukonga.miuix.kmp.material.isRuntimeShaderSupported())
    }
}
