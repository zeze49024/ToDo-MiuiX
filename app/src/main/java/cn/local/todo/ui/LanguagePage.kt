package cn.local.todo.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cn.local.todo.i18n.*

@Composable fun LanguagePage() {
    val selected=Localizer.choice
    var error by remember {mutableStateOf<String?>(null)}
    ContentSection(tr("应用语言"),Icons.Outlined.Language) {
        Text(tr("切换后立即生效，专注计时和局域网同步不会中断。"),style=AppType.caption,color=LocalExtra.current.secondary)
        AppLanguage.entries.forEach {language ->
            ActionRow(if(language==AppLanguage.SYSTEM) tr("跟随系统") else language.nativeName,
                description=if(language==AppLanguage.SYSTEM) tr("不支持的系统语言使用简体中文") else null,
                value=if(selected==language) tr("正在使用") else null,
                selected=selected==language,onClick={runCatching {Localizer.select(language);error=null}.onFailure {error=tr("保存失败")}},
                icon=Icons.Outlined.Language)
        }
        error?.let {Text(it,color=MaterialTheme.colorScheme.error,style=AppType.caption)}
    }
}
