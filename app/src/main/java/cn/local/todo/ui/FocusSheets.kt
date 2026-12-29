package cn.local.todo.ui

import cn.local.todo.i18n.tr
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.local.todo.data.*
import cn.local.todo.focus.*
import kotlinx.coroutines.launch

/** Own backdrop and window coordinates: controls never sample the underlying page. */
@Composable internal fun FocusSheet(title: String,onClose: ()->Unit,onSave: (()->Unit)?=null,dismissGestures: Boolean=false,content: @Composable ColumnScope.()->Unit) {
    Dialog(onClose,properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        val backdrop=rememberGlassState()
        CompositionLocalProvider(LocalGlassState provides backdrop) {
            BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                val height=maxHeight
                val density=LocalDensity.current
                val drag=remember {Animatable(0f)};val scope=rememberCoroutineScope()
                var offset by remember {mutableFloatStateOf(0f)}
                var panelBounds by remember {mutableStateOf(Rect.Zero)}
                var handleCoordinates by remember {mutableStateOf<LayoutCoordinates?>(null)}
                val dismiss by rememberUpdatedState(onClose)
                if(dismissGestures) Box(Modifier.fillMaxSize().semantics {testTagsAsResourceId=true;contentDescription=tr("关闭专注设置");onClick {dismiss();true}}.testTag("focus-settings-scrim")
                    .pointerInput(Unit) {detectTapGestures {point->if(!panelBounds.contains(point))dismiss()}})
                Glass(null,AppShape.sheet,Modifier.align(Alignment.BottomCenter).graphicsLayer {translationY=offset+drag.value}.widthIn(max=580.dp).fillMaxWidth().heightIn(max=height)
                    .onGloballyPositioned {panelBounds=it.boundsInParent()}
                    .semantics {testTagsAsResourceId=true;dialog()}.testTag("focus-sheet")) {
                    GlassSource(backdrop) {
                        Column(Modifier.fillMaxWidth().padding(horizontal=20.dp)) {
                            Box(Modifier.fillMaxWidth().height(28.dp).onGloballyPositioned {handleCoordinates=it}.testTag("focus-sheet-handle")
                                .then(if(dismissGestures) Modifier.semantics {contentDescription=tr("下拉关闭");customActions=listOf(CustomAccessibilityAction(tr("关闭")) {dismiss();true})}
                                    .pointerInput(density) {var startY=0f;detectVerticalDragGestures(onDragStart={point->startY=handleCoordinates?.localToWindow(point)?.y?:point.y},onVerticalDrag={change,_->
                                        change.consume();val y=handleCoordinates?.localToWindow(change.position)?.y?:change.position.y
                                        offset=(y-startY).coerceAtLeast(0f)
                                    },onDragEnd={
                                        if(offset>=with(density) {56.dp.toPx()}) {dismiss();offset=0f}
                                        else {val from=offset;offset=0f;scope.launch {drag.snapTo(from);drag.animateTo(0f,tween(180))}}
                                    },onDragCancel={val from=offset;offset=0f;scope.launch {drag.snapTo(from);drag.animateTo(0f,tween(180))}})} else Modifier),contentAlignment=Alignment.Center) {
                                Box(Modifier.size(34.dp,4.dp).background(LocalExtra.current.divider,CircleShape))
                            }
                            Row(Modifier.fillMaxWidth().padding(bottom=14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                Text(title,Modifier.weight(1f).semantics {heading()},style=AppType.sheetTitle)
                                if(onSave!=null) GlassButton(Icons.Outlined.Check,tr("保存设置"),onSave,Modifier.testTag("focus-settings-save"),size=48.dp,tone=GlassTone.Blue)
                                else AppIconButton(onClose,Modifier.testTag("focus-sheet-close")) {Icon(Icons.Outlined.Close,tr("关闭"))}
                            }
                            Column(Modifier.fillMaxWidth().weight(1f,fill=false).verticalScroll(rememberScrollState()).padding(bottom=24.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                                content()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable internal fun FocusSettingsSheet(initial: FocusPreferences,initialTab: Int,onClose: ()->Unit,onSave: (FocusPreferences)->Unit) {
    var tab by rememberSaveable {mutableIntStateOf(initialTab)}
    var work by rememberSaveable {mutableIntStateOf(initial.work)}
    var short by rememberSaveable {mutableIntStateOf(initial.short)}
    var long by rememberSaveable {mutableIntStateOf(initial.long)}
    var every by rememberSaveable {mutableIntStateOf(initial.every)}
    var rounds by rememberSaveable {mutableIntStateOf(initial.rounds)}
    val plan=FocusPreferences(work,short,long,every,rounds)
    FocusSheet(tr("专注设置"),onClose,onSave={onSave(plan)},dismissGestures=true) {
        when(tab) {
            0->FocusSlider(tr("专注时长（分钟）"),work,{work=it},FocusConfiguration.work,"focus-work")
            1->{
                FocusSlider(tr("短休息（分钟）"),short,{short=it},FocusConfiguration.short,"focus-short")
                FocusSlider(tr("长休息（分钟）"),long,{long=it},FocusConfiguration.long,"focus-long")
                FocusSlider(tr("长休息间隔 / 轮"),every,{every=it},FocusConfiguration.rounds,"focus-every")
            }
            2->FocusSlider(tr("本次总轮数"),rounds,{rounds=it},FocusConfiguration.rounds,"focus-rounds-input")
        }
        Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp),color=MaterialTheme.colorScheme.primaryContainer) {
            Column(Modifier.padding(13.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Text(tr("共 {0} 轮 · {1} 专注",rounds,durationLabel(work*rounds*60000L)),style=AppType.taskMeta,color=MaterialTheme.colorScheme.onPrimaryContainer)
                Text(tr("含休息预计 {0}",durationLabel(FocusConfiguration.plannedMinutes(plan)*60000L)),style=AppType.caption,color=MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        GlassCapsuleTabs(LocalGlassState.current,tab,{tab=it},listOf(CapsuleTab(tr("专注"),tag="focus-settings-work-tab"),CapsuleTab(tr("休息"),tag="focus-settings-rest-tab"),CapsuleTab(tr("轮数"),tag="focus-settings-rounds-tab")),
            Modifier.fillMaxWidth().testTag("focus-settings-tabs"),minHeight=44.dp,allowVerticalScroll=true)
    }
}

@Composable internal fun FocusArrangementSheet(vm: TodoViewModel,initialTitle: String,initialId: String?,initialTaskTitle: String,onClose: ()->Unit,onSave: (String,String?,String)->Unit) {
    var title by rememberSaveable {mutableStateOf(initialTitle)}
    var taskId by rememberSaveable {mutableStateOf(initialId)}
    var taskTitle by rememberSaveable {mutableStateOf(initialTaskTitle)}
    var tasks by rememberSaveable {mutableStateOf(false)}
    FocusSheet(tr("本次安排"),onClose) {
        OutlinedTextField(title,{if(it.length<=80) title=it},Modifier.fillMaxWidth().testTag("focus-title-input"),label={Text(tr("专注标题（选填）"))},
            placeholder={Text(tr("留空使用关联待办标题"))},shape=RoundedCornerShape(16.dp),maxLines=3,
            colors=OutlinedTextFieldDefaults.colors(unfocusedBorderColor=LocalExtra.current.divider))
        Row(Modifier.fillMaxWidth().heightIn(min=56.dp).clip(RoundedCornerShape(14.dp)).clickable {tasks=true}.testTag("focus-task-picker").padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.Link,null,Modifier.size(20.dp),tint=MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Text(tr("关联待办（选填）"),style=AppType.caption,color=LocalExtra.current.secondary)
                Text(taskTitle.ifBlank {tr("不关联，独立专注")},style=AppType.body)
            }
            Icon(Icons.Outlined.ChevronRight,null,Modifier.size(18.dp))
        }
        if(taskId!=null) AppTextButton({taskId=null;taskTitle=""},Modifier.testTag("focus-task-unlink")) {Text(tr("取消关联待办"))}
        AppButton({onSave(title.trim(),taskId,taskTitle)},Modifier.fillMaxWidth().heightIn(min=52.dp).testTag("focus-arrangement-save")) {Text(tr("保存安排"))}
    }
    if(tasks) FocusTaskSheet(vm,{tasks=false}) {item->taskId=item?.id;taskTitle=item?.task()?.title.orEmpty();tasks=false}
}

@Composable internal fun FocusTaskSheet(vm: TodoViewModel,onClose: ()->Unit,onPick: (Occurrence?)->Unit) {
    var query by rememberSaveable {mutableStateOf("")};var limit by remember {mutableIntStateOf(50)}
    val flow=remember(query,limit) {vm.repo.dao.observe(q=query.lowercase(),state="OPEN",limit=limit)}
    val tasks by flow.collectAsStateWithLifecycle(initialValue=emptyList())
    FocusSheet(tr("关联待办"),onClose) {
        OutlinedTextField(query,{query=it;limit=50},Modifier.fillMaxWidth(),label={Text(tr("搜索未完成待办"))},singleLine=true,shape=RoundedCornerShape(16.dp))
        AppTextButton({onPick(null)},Modifier.fillMaxWidth().testTag("focus-pick-none")) {Text(tr("不关联待办，独立专注"))}
        LazyColumn(Modifier.fillMaxWidth().heightIn(max=340.dp)) {
            items(tasks,key={it.id}) {item->
                Row(Modifier.fillMaxWidth().heightIn(min=56.dp).clickable(role=Role.Button) {onPick(item)}.testTag("focus-pick-${item.id}").padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.RadioButtonUnchecked,null,Modifier.size(20.dp),tint=LocalExtra.current.secondary)
                    Text(item.task().title,Modifier.weight(1f),style=AppType.body)
                }
                FormDivider()
            }
            if(tasks.isEmpty()) item {ContentHint(tr("没有找到未完成待办。"))}
            if(tasks.size==limit) item {AppTextButton({limit+=50}) {Text(tr("加载更多"))}}
        }
    }
}

@Composable internal fun FocusSlider(label: String,value: Int,onValue: (Int)->Unit,range: FocusValueRange,
    tag: String,modifier: Modifier=Modifier,enabled: Boolean=true) {
    Column(modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(3.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(label,Modifier.weight(1f),style=AppType.taskMeta,color=LocalExtra.current.secondary)
            Text(value.toString(),Modifier.testTag("$tag-value"),style=AppType.sectionTitle.copy(fontSize=24.sp,lineHeight=30.sp,fontFeatureSettings="tnum"),color=MaterialTheme.colorScheme.primary)
        }
        AppSlider(value.toFloat(),{onValue(range.normalize(it.toInt()))},Modifier.fillMaxWidth().testTag(tag).semantics {contentDescription=label},enabled=enabled,
            valueRange=range.min.toFloat()..range.max.toFloat(),steps=range.sliderSteps)
        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),horizontalArrangement=Arrangement.SpaceBetween) {
            Text(range.min.toString(),style=AppType.caption,color=LocalExtra.current.secondary)
            Text(range.max.toString(),style=AppType.caption,color=LocalExtra.current.secondary)
        }
    }
}

@Composable internal fun FocusRoundsDialog(state: FocusState,onClose: ()->Unit,externalError: String,busy: Boolean,onSave: (Int,Boolean)->Unit) {
    var rounds by rememberSaveable {mutableIntStateOf(FocusConfiguration.rounds.normalize(state.total))}
    var confirm by rememberSaveable {mutableStateOf<Int?>(null)}
    FocusSheet(if(confirm!=null) tr("提前结束本组？") else tr("调整重复轮数"),{if(!busy)onClose()}) {
        if(externalError.isNotBlank()) Text(externalError,style=AppType.caption,color=MaterialTheme.colorScheme.error)
        if(confirm!=null) {
            Text(tr("已完成 {0} 轮，总轮数将改为 {1} 轮。确认后立即结束本组，当前未完成的专注按实际时长保存为中断。",state.done,confirm),style=AppType.body)
            AppButton({onSave(confirm!!,true)},Modifier.fillMaxWidth().testTag("focus-rounds-end-confirm"),enabled=!busy,colors=ButtonDefaults.buttonColors(containerColor=MaterialTheme.colorScheme.error)) {Text(tr("确认提前结束"))}
            AppTextButton({confirm=null},Modifier.fillMaxWidth(),enabled=!busy) {Text(tr("返回修改"))}
        } else {
            FocusSlider(tr("本次总轮数"),rounds,{rounds=it},FocusConfiguration.rounds,"focus-rounds-edit-input",enabled=!busy)
            ContentHint(tr("已完成 {0} 轮。调整总轮数不会重置当前阶段和剩余时间。",state.done))
            if(state.total !in 1..20) ContentHint(tr("原计划为 {0} 轮，仅在点击应用后才会修改。",state.total))
            AppButton({if(rounds<=state.done)confirm=rounds else onSave(rounds,false)},Modifier.fillMaxWidth().testTag("focus-rounds-save"),enabled=!busy) {Text(tr("应用"))}
        }
    }
}
