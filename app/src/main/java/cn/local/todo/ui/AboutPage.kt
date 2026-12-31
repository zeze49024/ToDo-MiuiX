package cn.local.todo.ui

import cn.local.todo.i18n.tr

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import cn.local.todo.BuildConfig
import cn.local.todo.app

internal data class AboutChange(val kind: String,val text: String,val issue: String="")
internal val currentAboutChanges get()=listOf(
    AboutChange("优化",tr("“我的”“设置”“分类与标签”页面的进入动画")),
    AboutChange("重制",tr("使用 MiuiX 重新设计“专注”页面内容区")),
    AboutChange("优化",tr("专注倒计时改为在底部导航栏动态显示")))
private val miuixBeta7Changes get()=listOf(
    AboutChange("优化",tr("统一待办详情与新建待办的文字层级")),
    AboutChange("优化",tr("调整完成和删除待办按钮的样式与位置")),
    AboutChange("优化",tr("新建及编辑待办时使用 MiuiX NumberPicker 选择时间")))
private val miuixBeta6Changes get()=listOf(
    AboutChange("修复",tr("恢复更多菜单的 MiuiX 原生形变动画")))
private val miuixBeta5Changes get()=listOf(
    AboutChange("优化",tr("下调底部悬浮导航栏位置")),
    AboutChange("优化",tr("统一待办详情与新建待办的页面布局")),
    AboutChange("修复",tr("顶栏标题过早收起的问题")),
    AboutChange("修复",tr("更多菜单收起时图标瞬移的问题")))
private val miuixBeta4Changes get()=listOf(
    AboutChange("重制",tr("使用 MiuiX 官方组件重新设计“新建待办”和“待办详情”页面")),
    AboutChange("优化",tr("将应用更新源迁移至 ToDo-MiuiX 仓库")))
private val miuixBeta3Changes get()=listOf(
    AboutChange("优化",tr("搜索栏布局，随页面内容滚动")),
    AboutChange("修复",tr("顶栏渐进模糊错位及边界明显的问题")),
    AboutChange("移除",tr("首次启动引导动画")))
private val miuixBeta2Changes get()=listOf(
    AboutChange("优化",tr("主页顶栏、新建待办入口及搜索布局")),
    AboutChange("优化",tr("更多菜单、圆形图标按钮及日历月周切换")),
    AboutChange("优化",tr("设置页面布局及交互体验")))
private val firstMiuixChanges get()=listOf(
    AboutChange("重制",tr("基于 MiuiX 重做应用界面及交互体验")),
    AboutChange("新增",tr("HyperOS 4、HyperOS 3 两种界面风格，支持在设置中切换")),
    AboutChange("优化",tr("手机与平板设备上的页面布局及导航体验")))
private val stable202Changes get()=listOf(
    AboutChange("优化",tr("专注设置页面")),
    AboutChange("新增",tr("专注时在主页的提醒的视觉元素")),
    AboutChange("优化",tr("在部分搭载4纳米芯片的平板设备上使用LiquidGlass主题时的性能问题")))
internal data class AboutRelease(val version: String,val tag: String,val changes: List<AboutChange>)
/** The current version is separate; keep only the five most recent historical versions. */
internal val historicalAboutReleases get()=listOf(
    AboutRelease("3.0.0-beta7","about-300-beta7",miuixBeta7Changes),
    AboutRelease("3.0.0-beta6","about-300-beta6",miuixBeta6Changes),
    AboutRelease("3.0.0-beta5","about-300-beta5",miuixBeta5Changes),
    AboutRelease("3.0.0-beta4","about-300-beta4",miuixBeta4Changes),
    AboutRelease("3.0.0-beta3","about-300-beta3",miuixBeta3Changes),
    AboutRelease("3.0.0-beta2","about-300-beta2",miuixBeta2Changes),
    AboutRelease("3.0.0-beta1","about-300-beta1",firstMiuixChanges),
    AboutRelease("2.0.2","about-202-release",stable202Changes),
    AboutRelease("2.0.2-beta2","about-202-beta2-release",listOf(AboutChange("优化",tr("“专注设置”页面布局")),AboutChange("优化",tr("专注过程中在应用主页的体现")))),
    AboutRelease("2.0.2-beta1","about-202-beta1-release",listOf(AboutChange("优化",tr("“专注”功能")))),
    AboutRelease("2.0.1.1","about-stable2011-release",stable2011Changes),
    AboutRelease("2.0.1.1-rc2","about-rc2-release",rc2Changes),
    AboutRelease("2.0.1.1-rc1","about-rc1-release",rc1Changes),
    AboutRelease("2.0.1","about-stable201-release",stable201Changes),
    AboutRelease("2.0.1-beta4","about-beta4-release",beta4Changes),
    AboutRelease("2.0.1-beta3","about-beta3-release",beta3Changes),
    AboutRelease("2.0.1-beta2","about-beta2-release",beta2Changes),
    AboutRelease("2.0.1-beta1","about-beta1-release",beta1Changes),
    AboutRelease("2.0.0","about-stable-release",stable200Changes.map {AboutChange("",it)})
).take(5)
private val stable2011Changes get()=listOf(
    AboutChange("修复",tr("解决了在LiquidGlass主题下的部分UI特性及性能问题")),
    AboutChange("修复",tr("解决了在LiquidGlass主题下底栏的跟手控件在特定位置下触发的闪退BUG")))
private val rc2Changes get()=listOf(AboutChange("修复",tr("调整部分UI的显示问题")))
private val rc1Changes get()=listOf(AboutChange("优化",tr("调整部分板块UI")))
private val stable201Changes get()=listOf(
    AboutChange("新增",tr("“待办专注统计”功能")),
    AboutChange("新增",tr("“专注结束后快捷完成待办”功能")),
    AboutChange("新增",tr("“局域网同步历史”功能")),
    AboutChange("新增",tr("繁体中文、英语、日语语言选项")),
    AboutChange("优化",tr("LiquidGlass 材质效果与控件交互动效")),
    AboutChange("优化",tr("“关于”页面")),
    AboutChange("修复",tr("英语界面部分文本大小写及长文本排版问题")))
private val beta4Changes get()=listOf(AboutChange("优化",tr("调整LiquidGlass的效果")))
private val beta3Changes get()=listOf(
    AboutChange("修复",tr("“液态玻璃”主题下主页底部操作栏（四联功能栏）跟手控件边缘的折射效果在选中态时依然存在"),"#B261019003"),
    AboutChange("优化",tr("LiquidGlass效果")),
    AboutChange("修复",tr("英语语言下的部分单词/句子没有正确的显示首字母大写"),"#B261019004"))
private val beta2Changes get()=listOf(
    AboutChange("新增",tr("繁体中文、英语、日语语言选项")),
    AboutChange("修复",tr("“液态玻璃”主题下主页底部操作栏（四联功能栏）跟手控件边缘的折射效果消失的问题"),"#B261019001"))
private val beta1Changes get()=listOf(
    AboutChange(tr("新增"),tr("“待办专注统计”功能")),
    AboutChange(tr("新增"),tr("“专注结束后快捷完成待办”功能")),
    AboutChange(tr("新增"),tr("“局域网同步历史”功能")),
    AboutChange("修复",tr("“液态玻璃”主题下主页底部操作栏（四联功能栏）跟手控件边缘的折射效果消失的问题"),"#B261019001"),
    AboutChange("优化",tr("“关于”页面换新")))
private val stable200Changes get()=listOf(
    tr("新增液态玻璃与磨砂玻璃材质主题，Android 13 及以上可在设置中切换；材质预览采用真实组件和柔和流动背景。"),
    tr("新增专注番茄钟，支持自定义时长、关联待办、专注标题、重复轮数、全屏计时、自动阶段切换及专注记录。"),
    tr("新增待办完成热力图，支持查看最近 12 个月的完成情况及每日完成事项。"),
    tr("新增附件中心，统一管理文件来源、关联待办、分享导出和保留 7 天的附件回收站。"),
    tr("优化底栏按压跟手效果、专注页面与更多菜单的布局和交互体验。"),
    tr("调整专注 Live Updates 紧凑信息，专注时显示“专注中”，休息时显示对应状态；展开通知保留剩余倒计时。"),
    tr("Android 13 以下隐藏“材质主题”入口，并固定使用磨砂玻璃主题，继续采用实色兼容外观。"))

@Composable internal fun AboutPage(vm: TodoViewModel,replayGuide: ()->Unit,onClose: ()->Unit) {
    val context=LocalContext.current;val settings by vm.settings.collectAsState()
    var licenses by rememberSaveable {mutableStateOf(false)}
    FullPage("关于",onClose) {
        BoxWithConstraints(Modifier.fillMaxSize().testTag("about-page")) {
            val top=pageTopSpace()
            val wide=maxWidth>=840.dp && !largeText()
            val purple=if(LocalExtra.current.dark) Color(0xFF2C2947) else Color(0xFFE9E8FA)
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
            @Composable fun brand() {
                Column(Modifier.fillMaxWidth().padding(top=24.dp,bottom=28.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    Image(painterResource(settings.logo.artResource),tr("当前应用图标"),Modifier.size(100.dp).clip(RoundedCornerShape(28.dp)))
                    Text(tr("待办"),style=AppType.pageTitle,modifier=Modifier.semantics {heading()})
                    Text(tr("让每一天，更有条理。"),style=AppType.body,color=LocalExtra.current.secondary)
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        Text("V${BuildConfig.VERSION_NAME}",style=AppType.caption,color=LocalExtra.current.secondary)
                        AboutBadge(if(BuildConfig.VERSION_NAME.contains('-')) tr("预发布") else tr("正式版"),MaterialTheme.colorScheme.primary)
                    }
                    AppFilledTonalButton({context.app.updates.check(true)},Modifier.heightIn(min=48.dp).testTag("about-check-update"),
                        colors=ButtonDefaults.filledTonalButtonColors(containerColor=MaterialTheme.colorScheme.primaryContainer,contentColor=MaterialTheme.colorScheme.primary)) {
                        Icon(AppIcons.SystemUpdate,null,Modifier.size(18.dp));Spacer(Modifier.width(8.dp));Text(tr("检查更新"))
                    }
                }
            }
            @Composable fun contents() {
                FormCard(Modifier.testTag("about-release-notes")) {
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {Text(tr("更新日志"),Modifier.weight(1f).semantics {heading()},style=AppType.sectionTitle);Icon(AppIcons.Recent,null,Modifier.size(20.dp),tint=LocalExtra.current.secondary)}
                    AboutDisclosure("V${BuildConfig.VERSION_NAME}","about-current-release",true) {
                        currentAboutChanges.forEach {change ->
                            Row(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.Top) {
                                AboutBadge(tr(change.kind),when(change.kind) {"修复"->if(LocalExtra.current.dark) Color(0xFFE8C38B) else Color(0xFF936018);"优化"->permissionStatusColor(true);else->MaterialTheme.colorScheme.primary})
                                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                    Text(change.text,style=AppType.body)
                                    if(change.issue.isNotEmpty()) Text(change.issue,style=AppType.caption,color=LocalExtra.current.secondary)
                                }
                            }
                        }
                    }
                    FormDivider()
                    historicalAboutReleases.forEach {release->AboutDisclosure("V${release.version}",release.tag) {
                        release.changes.forEach {Text(tr(it.kind)+" · "+it.text,style=AppType.body,color=LocalExtra.current.secondary)}
                    }}
                }
                FormCard {AboutDisclosure(tr("更新设置"),"about-update-settings") {UpdateSettings(compact=true)}}
                FormCard {AboutDisclosure(tr("致谢与开源许可"),"about-credits",true) {
                    Text(tr("特别感谢"),style=AppType.caption,color=LocalExtra.current.secondary)
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        IconTile(AppIcons.Profile)
                        Text(tr("用户 Rihang737"),style=AppType.settingsLabel,modifier=Modifier.testTag("about-thanks-rihang"))
                    }
                    FormDivider()
                    Text(tr("开源项目"),style=AppType.caption,color=LocalExtra.current.secondary)
                    listOf("MiuiX" to "compose-miuix-ui","Jetpack Compose" to "AndroidX","ZXing" to "ZXing / JourneyApps").forEach {(project,author) ->
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(16.dp)) {Text(project,Modifier.weight(1f),style=AppType.taskMeta,color=MaterialTheme.colorScheme.primary);Text(author,Modifier.weight(.65f),style=AppType.caption,color=LocalExtra.current.secondary)}
                    }
                    FormDivider()
                    ActionRow(tr("开源组件与许可"),icon=AppIcons.HtmlViewer,onClick={licenses=true})
                }}
                FormCard {ActionRow(tr("重新观看功能引导"),icon=AppIcons.Start,onClick=replayGuide)}
            }
            @Composable fun footer() {Column(Modifier.fillMaxWidth().padding(vertical=20.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp)) {
                Text(tr("待办 · 用清晰的待办与提醒，安排每一天"),style=AppType.caption,color=LocalExtra.current.secondary)
                Text(tr("数据保存在本机"),style=AppType.caption,color=LocalExtra.current.secondary)
            }}
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(top=top).navigationBarsPadding()) {
                if(wide) Row(Modifier.widthIn(max=1120.dp).align(Alignment.CenterHorizontally),horizontalArrangement=Arrangement.spacedBy(32.dp)) {
                    Box(Modifier.weight(.8f)) {brand()}
                    Column(Modifier.weight(1.25f),verticalArrangement=Arrangement.spacedBy(16.dp)) {contents()}
                } else Column(Modifier.widthIn(max=560.dp).fillMaxWidth().align(Alignment.CenterHorizontally),verticalArrangement=Arrangement.spacedBy(16.dp)) {brand();contents()}
                footer()
            }
        }
    }
    if(licenses) {
        val notice=remember {context.assets.open("THIRD_PARTY_NOTICES.txt").bufferedReader().use {it.readText()}}
        AppAlertDialog(onDismissRequest={licenses=false},title={Text(tr("开源组件与许可"))},text={Text(notice,Modifier.heightIn(max=400.dp).verticalScroll(rememberScrollState()),style=AppType.caption)},confirmButton={AppTextButton({licenses=false}) {Text(tr("关闭"))}})
    }
}

/** The disclosure affordance is part of one accessible click target. */
@Composable private fun AboutDisclosure(title: String,tag: String,initial: Boolean=false,content: @Composable ColumnScope.()->Unit) {
    var open by rememberSaveable(tag) {mutableStateOf(initial)}
    val angle by animateFloatAsState(if(open) 90f else 0f,label="Disclosure $tag")
    Column(Modifier.fillMaxWidth().animateContentSize(AppMotion.page()),verticalArrangement=Arrangement.spacedBy(if(open) 14.dp else 0.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clickable {open=!open}.testTag(tag)
            .semantics {stateDescription=if(open) tr("已展开") else tr("已折叠")},verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(title,Modifier.weight(1f),style=AppType.settingsLabel)
            Icon(AppIcons.ChevronForward,null,Modifier.size(20.dp).graphicsLayer {rotationZ=angle},tint=LocalExtra.current.secondary)
        }
        if(open) content()
    }
}
@Composable private fun AboutBadge(text: String,color: Color) {
    Text(tr(text),Modifier.background(color.copy(alpha=.10f),RoundedCornerShape(6.dp)).padding(horizontal=6.dp,vertical=3.dp),style=AppType.caption,color=color)
}
