@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package cn.local.todo.ui

import cn.local.todo.i18n.tr
import top.yukonga.miuix.kmp.glass.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

import cn.local.todo.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.semantics.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.ui.*
import kotlinx.coroutines.*
import java.time.*
import java.time.format.DateTimeFormatter

@Composable fun TodoScreen(vm: TodoViewModel,openId: String?,onOpened: ()->Unit) {
    val context=LocalContext.current
    val activeFocus=focusState(context.app.focus)
    var companionHeight by remember {mutableStateOf(56.dp)}
    val guide=LocalFeatureGuide.current
    val taskResults by vm.results.collectAsStateWithLifecycle();val settings by vm.settings.collectAsStateWithLifecycle()
    val storedTasks=taskResults.items
    val allCategories by vm.categories.collectAsStateWithLifecycle()
    val tasks=guide?.items?:storedTasks
    val storedQuery by vm.query.collectAsStateWithLifecycle();val busy by vm.busy.collectAsStateWithLifecycle()
    val query=if(guide==null) storedQuery else Query()
    LaunchedEffect(settings.liveUpdates) {vm.repo.context.app.focus.reconcile()}
    val scope=rememberCoroutineScope();val snack=remember { SnackbarHostState() }
    val selection by vm.selection.collectAsStateWithLifecycle()
    val selecting=guide==null && selection.active
    val batchBusy by vm.batchBusy.collectAsStateWithLifecycle()
    val batchFeedback by vm.batchFeedback.collectAsStateWithLifecycle()
    var batchDeleteItems by remember { mutableStateOf<List<Occurrence>?>(null) }
    var recycleMode by rememberSaveable { mutableStateOf(false) }
    var showMy by rememberSaveable { mutableStateOf(false) }
    var trashDetail by remember { mutableStateOf<TrashEntry?>(null) }
    var trashDeleteItems by remember { mutableStateOf<List<TrashEntry>?>(null) }
    val trashEntries by vm.trash.collectAsStateWithLifecycle()
    val shownTrash=remember(trashEntries,query.text) { trashEntries.filter { entry ->
        query.text.isBlank() || entry.before().let { (it.search+"\n"+it.category).contains(query.text.trim().lowercase()) }
    } }
    LaunchedEffect(trashEntries) { if(trashDetail?.occurrenceId !in trashEntries.map { it.occurrenceId }) trashDetail=null }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { vm.run { vm.repo.purgeExpiredTrash() } }
    val keyboardController=LocalSoftwareKeyboardController.current
    val focusManager=LocalFocusManager.current
    val motion=remember { MotionCoordinator() }
    val saver=remember { Saver<Occurrence?,String>(save={ it?.let(Codec::encodeToString)?:"" },restore={ if(it.isEmpty()) null else Codec.decodeFromString<Occurrence>(it) }) }
    var tab by rememberSaveable { mutableIntStateOf(0) };var showSettings by rememberSaveable { mutableStateOf(false) }
    var editor by rememberSaveable(stateSaver=saver) { mutableStateOf<Occurrence?>(null) };var adding by rememberSaveable { mutableStateOf(false) }
    var addSession by rememberSaveable { mutableStateOf(newId()) }
    var addStrong by rememberSaveable { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(adding,editor?.id,motion.overlayVisible) {
        if(guide==null && !adding && editor==null && !motion.overlayVisible) vm.clearEditor()
    }
    var detail by rememberSaveable(stateSaver=saver) { mutableStateOf<Occurrence?>(null) };var delete by remember { mutableStateOf<Occurrence?>(null) }
    val search=query.text.isNotBlank();var menu by remember { mutableStateOf(false) };var filters by remember { mutableStateOf(false) }
    var history by rememberSaveable { mutableStateOf(false) };var state by rememberSaveable { mutableStateOf("未完成") }
    var date by rememberSaveable { mutableStateOf("全部日期") };var sort by rememberSaveable { mutableStateOf("截止时间") }
    var repeatOnly by rememberSaveable { mutableStateOf(false) };var tag by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf<String?>(null) };var grouping by rememberSaveable { mutableStateOf("分类") }
    var calendarDate by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var newGroup by remember { mutableStateOf(false) };var groupName by remember { mutableStateOf("") }
    var settingSection by rememberSaveable { mutableStateOf("外观") }
    var settingsInitial by rememberSaveable { mutableStateOf<String?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) };var unknownYears by remember { mutableStateOf(emptySet<Int>()) }
    LaunchedEffect(Unit) { if(guide==null) vm.messages.collect { snack.showSnackbar(it) } }
    LaunchedEffect(Unit) { while(true) { delay(30000);now=System.currentTimeMillis() } }
    LaunchedEffect(openId) { if(openId!=null) { vm.exitSelection();motion.cardSource=null;detail=withContext(Dispatchers.IO) { vm.repo.dao.occurrence(openId)?.takeIf { it.state!="DELETED" } };onOpened() } }
    LaunchedEffect(batchFeedback?.token) {
        val feedback=batchFeedback?:return@LaunchedEffect
        feedback.receipt?.let { receipt ->
            vm.exitSelection();batchDeleteItems=null
            val count=receipt.entries.size
            val result=snack.showSnackbar(if(count==0) tr("所选待办已发生变化，没有需要处理的事项") else if(receipt.state==TaskState.COMPLETED) tr("已完成 {0} 项待办" ,count) else tr("已删除 {0} 项待办" ,count),
                actionLabel=if(count>0 && receipt.state==TaskState.COMPLETED) tr("撤销") else null,duration=SnackbarDuration.Long)
            if(result==SnackbarResult.ActionPerformed) vm.undoBatch(receipt)
        } ?: run { batchDeleteItems=null;snack.showSnackbar(feedback.message?:tr("批量操作失败，请重试")) }
        vm.acknowledgeBatch(feedback.token)
    }
    LaunchedEffect(tasks) { detail?.let { old -> tasks.firstOrNull { it.id==old.id }?.let { if(!motion.completing.containsKey(old.id)) detail=it } };if(guide==null) unknownYears=withContext(Dispatchers.IO) { vm.repo.calendarWarnings() } }
    fun closeDetail() {
        motion.cardTargetId=null
        detail=null
    }
    fun finish(item: Occurrence,next: TaskState,future: Boolean=false) {
        if(motion.completing.containsKey(item.id)) return
        motion.completing[item.id]=0f
        scope.launch {
            try {
                if(guide==null) withContext(Dispatchers.IO) { vm.repo.state(item.id,next,future) }
                delete=null
                if(detail?.id==item.id) motion.cardResult=if(next==TaskState.COMPLETED) "已完成" else tr("已删除")
                val feedback=Animatable(0f)
                feedback.animateTo(1f,tween(280,easing=AppMotion.Ease)) { motion.completing[item.id]=value }
                if(detail?.id==item.id) closeDetail()
                motion.completing.remove(item.id)
                if(guide!=null) guide.completed=true
                if(next==TaskState.COMPLETED && snack.showSnackbar(tr("已完成"),tr("撤销"),duration=if(guide!=null) SnackbarDuration.Indefinite else SnackbarDuration.Short)==SnackbarResult.ActionPerformed) {
                    if(guide!=null) guide.completed=false else vm.change(item.id,TaskState.OPEN)
                }
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) { snack.showSnackbar(e.message?:tr("操作失败，请重试")) }
            finally { motion.completing.remove(item.id) }
        }
    }
    fun complete(item: Occurrence) {
        if(item.state!="OPEN") { vm.change(item.id,TaskState.OPEN);return }
        finish(item,TaskState.COMPLETED)
    }
    fun startAdd(strong: Boolean?=null) { addStrong=strong;if(guide==null) vm.clearEditor();addSession=newId();motion.cardTargetId=null;motion.from("add");motion.addButtonOwned=true;detail=null;editor=null;adding=true;showSettings=false }
    fun openTask(item: Occurrence) {
        if(adding || editor!=null) scope.launch { snack.showSnackbar(tr("请先保存或关闭当前编辑")) }
        else {
            if(motion.cardSource?.endsWith(":card:${item.id}")!=true) motion.cardSource=null
            motion.cardResult=null;motion.cardTargetId=item.id;detail=item
        }
    }
    val widgetRequest by vm.widgetRequest.collectAsStateWithLifecycle()
    LaunchedEffect(widgetRequest) {
        val route=widgetRequest?:return@LaunchedEffect
        recycleMode=false;showMy=false;trashDetail=null
        if(guide!=null) return@LaunchedEffect
        if(route.kind=="ATTACHMENT_TASK") {
            val item=withContext(Dispatchers.IO) { vm.repo.dao.occurrence(route.taskId) }
            showSettings=false;adding=false;editor=null;detail=null
            if(item?.state=="DELETED") { recycleMode=true;tab=0;trashDetail=withContext(Dispatchers.IO) { vm.repo.dao.trash(item.id) } }
            else if(item!=null) { detail=item }
            else vm.messages.emit(tr("该待办已不存在"))
            onOpened();vm.widgetRequest.value=null;return@LaunchedEffect
        }
        if(route.kind=="DETAIL") { showSettings=false;adding=false;editor=null;detail=withContext(Dispatchers.IO) { vm.repo.dao.occurrence(route.taskId)?.takeIf { it.state!="DELETED" } };onOpened();vm.widgetRequest.value=null;return@LaunchedEffect }
        vm.exitSelection();history=false;group=null;detail=null;editor=null;adding=false;showSettings=false
        state="未完成";date="全部日期";tag="";repeatOnly=false;tab=0
        vm.query.value=Query(category=route.category)
        when(route.kind) {
            "ADD"->{ startAdd(route.strong);if(route.date.isNotBlank()) { tab=1;calendarDate=route.date } }
            "EDIT"->editor=withContext(Dispatchers.IO) { vm.repo.dao.occurrence(route.taskId)?.takeIf { it.state!="DELETED" } }
            "TODAY"->date="今天"
            "TODAY_OVERDUE"->date="今天及逾期"
            "OVERDUE"->date="逾期"
            "FOCUS"->{ tab=2 }
            "GROUP"->{ tab=3;grouping="分类";group=route.category }
            "MONTH","WEEK"->{ tab=1;calendarDate=LocalDate.now().toString();vm.setting { it.copy(calendarMonth=route.kind=="MONTH") } }
            "HISTORY"->{ history=true;state="全部状态" }
            "SETTINGS"->{ showSettings=true;settingsInitial="提醒默认值" }
        }
        vm.widgetRequest.value=null
    }
    SideEffect {
        guide?.let {
            it.add={ startAdd() }
            it.open={ motion.cardSource="master:0:$calendarDate:card:${FeatureGuideSession.EXAMPLE_ID}";openTask(it.sample) }
            it.close={ closeDetail() }
            it.complete={ complete(it.sample) }
            it.undo={ snack.currentSnackbarData?.performAction() }
        }
    }
    val resolvedState=when(state) { "全部状态"->"";"已完成"->"COMPLETED";"已跳过"->"SKIPPED";else->"OPEN" }
    val selectedDay=LocalDate.parse(calendarDate)
    val calendarStart=if(settings.calendarMonth) monthWeeks(selectedDay).first().first() else selectedDay.minusDays((selectedDay.dayOfWeek.value-1).toLong())
    val calendarEnd=if(settings.calendarMonth) monthWeeks(selectedDay).last().last() else calendarStart.plusDays(6)
    val filtersKey=TaskFilter(tag=tag,repeating=repeatOnly,date=if(tab==1) "全部日期" else date,
        today=LocalDate.now().toString(),now=now,sort=sort,history=history,pinnedFirst=tab!=1,
        from=if(tab==1) calendarStart.toString() else "",through=if(tab==1) calendarEnd.toString() else "")
    LaunchedEffect(filtersKey,resolvedState,tab,recycleMode,storedQuery) {
        if(guide==null && !recycleMode) {
            val old=vm.query.value
            val changed=old.filter.copy(now=0)!=filtersKey.copy(now=0) || old.state!=resolvedState
            vm.query.value=old.copy(state=resolvedState,filter=filtersKey,limit=if(tab==2) 1 else if(tab!=0 || selecting) Int.MAX_VALUE else if(changed) 100 else old.limit)
        }
    }
    val filtered=tasks
    val matchingTotal=if(guide!=null) tasks.size else taskResults.total
    val selectionReady=recycleMode || (taskResults.query==storedQuery && storedQuery.limit==Int.MAX_VALUE)
    val selectionItems=if(recycleMode) shownTrash.map { it.before() } else filtered
    val matchingIds=remember(selectionItems) { selectionItems.map { it.id }.toSet() }
    val chosen=remember(selectionItems,selection.ids) { selectionItems.filter { it.id in selection.ids } }
    LaunchedEffect(selecting,selectionReady,matchingIds) { if(selecting && selectionReady) vm.pruneSelection(matchingIds) }
    fun beginSelection(item: Occurrence) {
        if(guide!=null || tab!=0 || busy || batchBusy || adding || editor!=null || showSettings || (history && !recycleMode)) return
        detail=null;menu=false;filters=false;keyboardController?.hide();focusManager.clearFocus();vm.enterSelection(item.id,loadAll=!recycleMode)
    }
    val density=LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val canExpandRail=maxWidth>=1100.dp && liquidGlassEnabled()
        var railOpen by rememberSaveable { mutableStateOf(true) }
        val expandedRail=canExpandRail && railOpen
        val rail=maxWidth>=840.dp;val wide=rail && tab!=2;val compact=maxHeight<500.dp
        val keyboard=WindowInsets.ime.getBottom(density)>0
        val pane=PaneLayout(wide,compact,if(wide && !keyboard) 100.dp else 0.dp)
        SideEffect {
            motion.cardTargetId=detail?.id
            motion.groupTargetKey=if(tab==3 && group!=null) "$grouping:$group" else null
        }
        val overlay=showSettings || showMy || trashDetail!=null || adding || editor!=null || detail!=null || (tab==3 && group!=null)
        val showCompanion=activeFocus?.active()==true && guide==null && !selecting && !overlay && !motion.overlayVisible && !keyboard && !menu && !filters
        val companionSpace=if(showCompanion) companionHeight+12.dp else 0.dp
        val haze=rememberGlassState()
        CompositionLocalProvider(LocalPaneLayout provides pane,LocalGlassState provides haze,LocalAppMotion provides motion) {
            val destination=when {
                showSettings->MotionPage("settings")
                showMy->MotionPage("my")
                trashDetail!=null->MotionPage("trash-detail",name=trashDetail!!.occurrenceId)
                adding || editor!=null->MotionPage(if(adding) "add" else "edit",editor,name=if(adding) addSession else null)
                else->null
            }
            val groupPage=if(tab==3 && group!=null) MotionPage("group",name=group,groupKind=grouping) else null
            @Composable fun destinationPage(page: MotionPage) {
                when(page.kind) {
                    "my"->PersonalPage(vm,{ showMy=false },{ showMy=false;tab=0;recycleMode=true;history=false;vm.exitSelection();vm.query.value=Query() },{ section ->
                        settingsInitial=section;settingSection=section?:"外观";showSettings=true
                    },onOpen={openTask(it)})
                    "trash-detail"->trashEntries.firstOrNull { it.occurrenceId==page.name }?.let { entry -> RecycleDetails(vm,entry,{ trashDetail=null },{ trashDeleteItems=listOf(entry) }) }
                    "settings"->SettingsSheet(vm,if(wide) settingSection else null,initialSection=settingsInitial) { showSettings=false }
                    "add","edit"->key(page.key) { TaskEditor(vm,page.item,initialCategory=if(tab==3 && grouping=="分类" && group!="未分类") group?:"" else query.category,initialTags=if(tab==3 && grouping=="标签" && group!=null) listOf(group!!) else emptyList(),initialDate=if(tab==1) calendarDate else null,active=adding || editor!=null,editorKey=page.key,initialStrong=if(page.kind=="add") addStrong else null) { adding=false;editor=null } }
                    "group"->key(page.key) { FullPage(page.name!!,{ closeDetail();group=null },translateTitle=page.name=="未分类") {
                        CompositionLocalProvider(LocalCardSource provides "group:${page.groupKind}:${page.name}") {
                        Box(Modifier.fillMaxSize().cardBackdrop("group:${page.groupKind}:${page.name}")) { TasksGrid(filtered.filter { if(page.groupKind=="标签") page.name in it.task().tags else if(page.name=="未分类") it.category.isBlank() else it.category==page.name },now,onOpen={ openTask(it) },onComplete={ complete(it) },onAdd={ startAdd() },top=pageTopSpace(),bottom=0.dp,grouped=false) }
                        }
                    } }
                }
            }
            @Composable fun detailPage(item: Occurrence) {
                key(item.id) { TaskDetails(vm,item,{ closeDetail() },{ closeDetail();editor=item },{ delete=item },{ complete(item) }) }
            }
            @Composable fun idlePane() {
                if(tab==1) GlassSource(rememberGlassState(),Modifier.fillMaxSize().cardBackdrop("calendar-right")
                    .then(if(destination!=null || detail!=null || motion.activePortals["card"]==true) Modifier.clearAndSetSemantics { } else Modifier)) {
                    CompositionLocalProvider(LocalCardSource provides "calendar-right:$calendarDate") {
                    CalendarAgenda(filtered,LocalDate.parse(calendarDate),{ openTask(it) },{ complete(it) },{ startAdd() },top=WindowInsets.statusBars.asPaddingValues().calculateTopPadding()+124.dp,bottom=112.dp+companionSpace,margin=32.dp)
                    }
                } else Box(Modifier.fillMaxSize().statusBarsPadding().padding(bottom=100.dp),contentAlignment=Alignment.Center) { EmptyState(tr("选择一个待办"),tr("在左侧查看安排，右侧处理详情"),AppIcons.Start) }
            }
            @Composable fun categoryTags() {
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    if(guide==null && tab==0) GlassFilter(tr("回收站"),recycleMode,haze,enabled=!selecting && !batchBusy,tone=GlassTone.Red) {
                        recycleMode=true;history=false;date="全部日期";state="未完成";tag="";repeatOnly=false;vm.query.value=Query(text=query.text)
                    }
                    (listOf("全部")+settings.categories+allCategories).distinct().forEach { category ->
                        GlassFilter(if(category=="全部") tr("全部") else category,!recycleMode && (query.category==category || (category=="全部" && query.category.isBlank())),haze,enabled=!selecting && !batchBusy) {
                            recycleMode=false;vm.query.value=query.copy(category=if(category=="全部") "" else category,limit=100)
                        }
                    }
                }
            }
            val switchPage:(Int)->Unit={ index -> tab=index;recycleMode=false;showMy=false;trashDetail=null;history=false;group=null;vm.query.value=Query();date="全部日期";state="未完成";tag="";repeatOnly=false;detail=null;editor=null;adding=false;showSettings=false }
            Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(if(wide) 24.dp else 0.dp)) {
                if(rail) FloatingNavigation(haze,tab,switchPage,Modifier.width(if(expandedRail) 232.dp else 88.dp).fillMaxHeight().systemBarsPadding(),enabled=!selecting && !adding && editor==null && !motion.addButtonOwned,rail=true,expanded=expandedRail,
                    logo=settings.logo, onToggleRail=if(canExpandRail) ({railOpen=!railOpen}) else null)
                Box(Modifier.weight(1f).fillMaxHeight().then(if(batchDeleteItems!=null || trashDeleteItems!=null || (!wide && (overlay || motion.overlayVisible))) Modifier.clearAndSetSemantics { } else Modifier)) {
                    val margin=if(wide) 32.dp else 20.dp
                    val enabled=!adding && editor==null && !motion.addButtonOwned
                    val showSearch=tab!=2 && !showSettings && !selecting
                    val barScroll = key(tab, showSettings, recycleMode, history) {
                        top.yukonga.miuix.kmp.basic.MiuixScrollBehavior()
                    }
                    val scrolled by remember(barScroll) { derivedStateOf { barScroll.state.contentOffset < -1f } }
                    var headerHeight by remember(tab,showSearch,selecting,wide,compact,density,this@BoxWithConstraints.maxWidth) { mutableStateOf(0) }
                    val top=if(headerHeight>0) with(density){headerHeight.toDp()}+8.dp
                        else WindowInsets.statusBars.asPaddingValues().calculateTopPadding()+if(compact || wide) 72.dp else 116.dp
                    val bottom=WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()+112.dp+headerExtra()+companionSpace+if(selecting && largeText()) 112.dp else 0.dp
                    val searchRow: @Composable () -> Unit = {
                        if(showSearch) HomeSearch(query.text,enabled && !menu,{ text ->
                            vm.query.value=vm.query.value.copy(text=text,limit=if(tab==0) 100 else Int.MAX_VALUE)
                        },Modifier)
                    }
                    GlassSource(haze,Modifier.fillMaxSize()) {
                        MotionContent(tab,Modifier.fillMaxSize().cardBackdrop().nestedScroll(barScroll.contentScrollConnection()),direction={ from,to -> if(to>from) 1 else -1 }) { visibleTab ->
                        CompositionLocalProvider(LocalCardSource provides "master:$visibleTab:$calendarDate") {
                        val results = if(search && visibleTab in listOf(1,3)) HomeMatches(
                            filtered, matchingTotal, now, detail?.id, { openTask(it) }, { complete(it) },
                            { categoryTags() }
                        ) else null
                        when {
                            showSettings && wide->SettingsMenu({ settingSection=it },top,settingSection)
                            visibleTab==0 && recycleMode->RecycleGrid(shownTrash,now,top,bottom,margin,header={
                                if(showSearch) { searchRow(); Spacer(Modifier.height(12.dp)) }
                                categoryTags()
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                                    Text(tr("{0} 项 · 删除后保留 7 天" ,shownTrash.size),style=AppType.taskMeta,color=LocalExtra.current.secondary,modifier=Modifier.weight(1f))
                                    AppTextButton({ trashDeleteItems=trashEntries },enabled=trashEntries.isNotEmpty() && !batchBusy && !selecting,modifier=Modifier.testTag("trash-clear")) { Text(tr("清空回收站"),color=MaterialTheme.colorScheme.error,style=AppType.chipLabel) }
                                }
                            },multiSelect=selecting,checkedIds=selection.ids,locked=batchBusy,
                                onOpen={ trashDetail=it },onSelect={ vm.toggleSelection(it) },onLongPress={ id->shownTrash.firstOrNull { it.occurrenceId==id }?.let { beginSelection(it.before()) } },onRestore={ vm.trashAction(setOf(it),true) })
                            visibleTab==2->FocusPage(vm,top,bottom) {settingsInitial="提醒能力检查";settingSection="提醒能力检查";showSettings=true}
                            visibleTab==1->CalendarPage(filtered,settings.calendarMonth,{ vm.setting { s->s.copy(calendarMonth=it) } },{ openTask(it) },{ complete(it) },LocalDate.parse(calendarDate),{ calendarDate=it.toString() },!wide,top,bottom,margin,{ startAdd() },searchRow,results)
                            visibleTab==3->GroupsGrid(filtered,settings,grouping,{ grouping=it;group=null;closeDetail() },group,{ closeDetail();group=it },{ newGroup=true },top,bottom,margin,enabled=!adding && editor==null,searchRow=searchRow,results=results)
                            else->TasksGrid(filtered,now,{ openTask(it) },{ complete(it) },{ startAdd() },top,bottom,margin,grouped=!search && !history && state=="未完成" && sort=="截止时间",header={
                                if(showSearch) { searchRow(); Spacer(Modifier.height(12.dp)) }
                                categoryTags()
                                Text(if(search) tr("{0} 项搜索结果" ,matchingTotal) else LocalDate.now().format(cn.local.todo.i18n.appDateFormatter("M月d日 EEEE"))+tr(" · {0} 项{1}" ,matchingTotal,if(history) tr("历史") else tr("未完成")),style=AppType.taskMeta,color=LocalExtra.current.secondary,modifier=Modifier.padding(top=12.dp))
                                if(query.category.isNotBlank() || query.priority>=0 || date!="全部日期" || state!="未完成" || repeatOnly || tag.isNotBlank()) TextButton({ vm.query.value=Query(text=query.text);date="全部日期";state="未完成";repeatOnly=false;tag="" },enabled=!selecting && !batchBusy,modifier=Modifier.testTag("clear-filters")) { Text(tr("清除筛选")) }
                                if(guide==null && !history && !search) ReminderHealth(vm)
                                if(unknownYears.isNotEmpty()) AppTextButton({ showSettings=true },enabled=!selecting && !batchBusy) { Text(tr("{0} 年工作日未确认 · 导入日历" ,unknownYears.sorted().joinToString("、"))) }
                            },multiSelect=selecting,checkedIds=selection.ids,selectionLocked=batchBusy,onSelect={ vm.toggleSelection(it.id) },onLongPress=if(tab==0 && guide==null && !history) { item -> beginSelection(item) } else null,
                                emptyTitle=if(search) tr("没有找到相关待办") else if(history) tr("暂无完成记录") else tr("暂无待办"),emptyDescription=if(search) tr("试试其他关键词，或调整筛选条件") else if(history) tr("完成或跳过的待办会显示在这里") else tr("添加待办，安排时间与提醒"),selectedId=if(wide) detail?.id?:editor?.id else null,onLoadMore=if(guide==null && !selecting && taskResults.query==storedQuery && storedTasks.size<taskResults.total) ({ vm.loadMore() }) else null,
                                footer={ if(guide==null && storedTasks.size<taskResults.total) {
                                AppOutlinedButton({ vm.loadMore() },Modifier.fillMaxWidth()) { Text(tr("继续加载 · 已显示 {0} / {1} 项" ,storedTasks.size,taskResults.total)) }
                            } })
                        }
                    }
                    }
                    }
                    val anchor=rememberGlassPopupAnchor()
                    val caption=when {
                        showSettings -> tr("设置")
                        recycleMode && tab==0 -> tr("回收站")
                        history -> tr("完成历史")
                        else -> listOf(tr("待办"),tr("日历"),tr("专注"),tr("分组"))[tab]
                    }
                    Box(Modifier.fillMaxWidth().onSizeChanged { headerHeight=maxOf(headerHeight,it.height) }) {
                        if(selecting) {
                            BatchHeader(scrolled,selection.ids.size,matchingIds.isNotEmpty() && selection.ids.containsAll(matchingIds),!batchBusy,selectionReady,
                                { vm.selectAll(matchingIds) },{ vm.exitSelection();batchDeleteItems=null;trashDeleteItems=null })
                        } else {
                            val actions:@Composable RowScope.()->Unit={
                                if(tab==0 && !showSettings && !recycleMode && !history) {
                                    GlassButton(AppIcons.Add,tr("新增待办"),{
                                        focusManager.clearFocus();startAdd()
                                    },modifier=Modifier.semantics { testTagsAsResourceId=true }.testTag("add-glass-button")
                                        .motionAnchor("add",motion).featureGuideAnchor("add")
                                        .graphicsLayer { alpha=if(motion.addButtonOwned) 0f else 1f },
                                        enabled=enabled,haptic=true)
                                    Spacer(Modifier.width(8.dp))
                                }
                                if(tab==2 && !showSettings) {
                                    GlassButton(AppIcons.Recent,tr("专注记录"),{
                                        context.startActivity(android.content.Intent(context,cn.local.todo.focus.FocusHistoryActivity::class.java))
                                    },modifier=Modifier.semantics {testTagsAsResourceId=true}.testTag("focus-history-button"),enabled=enabled)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Box(Modifier.size(HeaderButtonSize).motionAnchor("menu",motion),
                                    contentAlignment=Alignment.Center) {
                                    val opacity by animateFloatAsState(
                                        targetValue=if(menu) 0f else 1f,
                                        animationSpec=tween(durationMillis=80,delayMillis=if(menu) 0 else 100),
                                        label="menu-glyph"
                                    )
                                    GlassIconButton(
                                        onClick={ if(enabled) { focusManager.clearFocus();menu=true } },
                                        modifier=Modifier.size(HeaderButtonSize)
                                            .glassPopupAnchor(anchor,HeaderButtonSize/2,floating=scrolled)
                                            .semantics {
                                                contentDescription=tr("更多")
                                                if(!enabled) disabled()
                                            },
                                        size=HeaderButtonSize,shape=RoundGlassShape,backdrop=glassBackdrop(haze)
                                    ) {}
                                    Box(Modifier.graphicsLayer { alpha=opacity }) {
                                        GlassGlyph(AppIcons.More,null,MiuixTheme.colorScheme.onSurface)
                                    }
                                }
                            }
                            GlassTopAppBar(buttonSize=HeaderButtonSize,buttonShape=RoundGlassShape,progressiveBlur=true,
                                title=caption,isContentScrolled=scrolled,scrollBehavior=barScroll,expandable=!compact && !wide,
                                backdrop=glassBackdrop(haze),actions=actions)
                        }
                    }
                    MoreActionsMenu(menu,{menu=false},haze,history,!recycleMode && tab!=2,anchor=anchor,
                                onMy={menu=false;motion.from("menu");showMy=true},
                                onFilter={menu=false;filters=true},
                                onHistory={menu=false;recycleMode=false;history=!history;tab=0;state="未完成";vm.query.value=Query();date="全部日期";tag="";repeatOnly=false},
                                onGroups={menu=false;motion.from("menu");settingsInitial="分类与标签";settingSection="分类与标签";showSettings=true},
                                onSettings={menu=false;motion.from("menu");settingsInitial=null;settingSection="外观";showSettings=true})
                }
                if(wide) Box(Modifier.weight(1f).fillMaxHeight()) {
                    idlePane()
                    GroupPagePortal(groupPage,motion,Modifier.fillMaxSize().then(if(destination!=null || detail!=null || motion.activePortals["card"]==true) Modifier.clearAndSetSemantics { } else Modifier)) { destinationPage(it) }
                    MotionPortal(destination,motion,Modifier.fillMaxSize()) { destinationPage(it) }
                    CardDetailPortal(detail,motion,Modifier.fillMaxSize()) { detailPage(it) }
                }
            }
            if(!wide) GroupPagePortal(groupPage,motion,Modifier.fillMaxSize().then(if(destination!=null || detail!=null || motion.activePortals["card"]==true) Modifier.clearAndSetSemantics { } else Modifier)) { destinationPage(it) }
            val navigationAlpha by animateFloatAsState(if(!wide && motion.addButtonOwned && adding) 0f else 1f,tween(120),label="Navigation behind expanding button")
            // Keep the origin's layout fixed until the surface returns. The
            // portal owns its visual, preventing a second button or a gap.
            // Recreate footer semantics when the morph releases ownership.
            // Older accessibility caches can otherwise retain its hidden nodes.
            key(motion.addButtonOwned) {
            AnimatedVisibility(showCompanion,Modifier.align(Alignment.BottomCenter),enter=fadeIn(tween(180)),exit=fadeOut(tween(120))) {
                Box(Modifier.navigationBarsPadding().padding(start=20.dp,end=20.dp,bottom=74.dp).widthIn(max=560.dp).fillMaxWidth()) {
                    activeFocus?.takeIf {it.active()}?.let {focus->FocusCompanion(context.app.focus,focus,Modifier.fillMaxWidth().onSizeChanged {companionHeight=with(density) {it.height.toDp()}}) {message->scope.launch {snack.showSnackbar(message)}}}
                }
            }
            AnimatedVisibility(!rail && !selecting && (!overlay || motion.addButtonOwned) && !keyboard,Modifier.align(Alignment.BottomCenter),enter=fadeIn(tween(180))+slideInVertically(tween(180)) { it/8 },exit=fadeOut(tween(120))) { Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start=20.dp,end=20.dp,top=14.dp,bottom=6.dp).widthIn(max=560.dp).fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(16.dp,Alignment.End),verticalAlignment=Alignment.CenterVertically) {
                FloatingNavigation(haze,tab,switchPage,Modifier.weight(1f).graphicsLayer { alpha=navigationAlpha }.then(if(!wide && motion.addButtonOwned) Modifier.clearAndSetSemantics { } else Modifier),enabled=!adding && editor==null && !motion.addButtonOwned)
            }
            }
            AnimatedVisibility(selecting,Modifier.align(Alignment.BottomCenter),enter=fadeIn(tween(180)),exit=fadeOut(tween(120))) {
                Box(Modifier.navigationBarsPadding().padding(horizontal=20.dp,vertical=14.dp).then(if(batchDeleteItems!=null || trashDeleteItems!=null) Modifier.clearAndSetSemantics { } else Modifier)) {
                    if(recycleMode) RecycleActions(haze,chosen.size,!batchBusy && selectionReady,
                        { vm.trashAction(chosen.map { it.id }.toSet(),true) },{ trashDeleteItems=shownTrash.filter { it.occurrenceId in selection.ids } })
                    else BatchActions(haze,chosen.size,chosen.count { it.state=="OPEN" },!batchBusy && selectionReady,
                        { vm.batch(chosen.map { it.id }.toSet(),TaskState.COMPLETED) },{ batchDeleteItems=chosen },allPinned=chosen.isNotEmpty() && chosen.all { it.pinned },onPin={ vm.pin(chosen.map { it.id }.toSet(),!chosen.all { it.pinned }) })
                }
            }
            }
            // On phones the expanding surface must cover the fading bottom
            // controls, never let them appear over the editor's content.
            if(!wide) {
                MotionPortal(destination,motion,Modifier.fillMaxSize()) { destinationPage(it) }
                CardDetailPortal(detail,motion,Modifier.fillMaxSize()) { detailPage(it) }
            }
            SnackbarHost(snack,Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom=if(overlay && !wide) 12.dp else 96.dp+companionSpace)) { data ->
                if(guide==null) Snackbar(data) else Snackbar(action={ data.visuals.actionLabel?.let { label -> AppTextButton({ data.performAction() },Modifier.featureGuideAnchor("undo")) { Text(label) } } }) { Text(data.visuals.message) }
            }
            trashDeleteItems?.let { entries -> RecycleDeleteDialog(entries,haze,!batchBusy,{ trashDeleteItems=null },{
                val ids=entries.map { it.occurrenceId }.toSet();trashDeleteItems=null;trashDetail=null;vm.trashAction(ids,false)
            }) }
            if(busy || batchBusy) LinearProgressIndicator(Modifier.align(Alignment.TopCenter).fillMaxWidth())
            BackHandler(enabled=LocalBackNavigationEnabled.current && !selecting && !overlay && trashDeleteItems==null && (search || history || group!=null || recycleMode)) {
                if(search && keyboard) { keyboardController?.hide();focusManager.clearFocus() }
                else if(search) vm.query.value=query.copy(text="")
                else { history=false;group=null;recycleMode=false;vm.query.value=Query() }
            }
            BackHandler(enabled=LocalBackNavigationEnabled.current && selecting && trashDeleteItems==null) { if(!batchBusy) { vm.exitSelection();batchDeleteItems=null;trashDeleteItems=null } }
            batchDeleteItems?.let { selected -> BatchDeleteDialog(selected,haze,!batchBusy,{ batchDeleteItems=null },{
                vm.batch(selected.map { it.id }.toSet(),TaskState.DELETED)
            }) }
        }
    }
    if(filters && LocalBackNavigationEnabled.current) ModalBottomSheet(onDismissRequest={ filters=false },containerColor=MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp).navigationBarsPadding(),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(tr("筛选与排序"),style=AppType.sheetTitle)
            FormCard {
                FormChoice(tr("状态"),listOf("未完成","已完成","已跳过","全部状态"),state) { state=it;history=false }
                FormChoice(tr("日期"),listOf("全部日期","今天","逾期","未安排"),date) { date=it }
                FormChoice("优先级",listOf(tr("全部优先级"),"高","中","低","未设置"),when(query.priority) { 3->"高";2->"中";1->"低";0->"未设置";else->tr("全部优先级") }) { vm.query.value=query.copy(limit=100,priority=when(it) { "高"->3;"中"->2;"低"->1;"未设置"->0;else->-1 }) }
                FormChoice("标签",listOf("全部标签")+settings.tags,tag.ifBlank { "全部标签" },displayValue={if(it=="全部标签") tr(it) else it}) { tag=if(it=="全部标签") "" else it }
                FormChoice(tr("排序"),listOf("截止时间","优先级","创建时间"),sort) { sort=it }
                Row(verticalAlignment=Alignment.CenterVertically) { Text(tr("只看重复"),Modifier.weight(1f),style=AppType.body);AppSwitch(repeatOnly,{ repeatOnly=it }) }
            }
            AppButton({ filters=false },Modifier.fillMaxWidth().heightIn(min=52.dp)) { Text(tr("完成筛选")) }
        }
    }
    if(newGroup) AppAlertDialog(onDismissRequest={ newGroup=false },title={ Text(if(grouping=="标签") tr("新建标签") else tr("新建分组")) },text={ AppTextField(groupName,{ groupName=it },label={ Text(tr("名称")) }) },confirmButton={ AppTextButton({ val name=groupName.trim();if(name.isNotBlank()) { vm.run { vm.repo.updateGroup(grouping=="标签",null,name) };groupName="";newGroup=false } },enabled=groupName.isNotBlank()) { Text(tr("保存")) } },dismissButton={ AppTextButton({ newGroup=false }) { Text(tr("取消")) } })
    delete?.let { item -> AppAlertDialog(onDismissRequest={ delete=null },title={ Text(tr("删除待办")) },text={ Text(if(item.task().repeat.kind!=RepeatKind.NONE) tr("删除仅影响本期；也可以停止此规则的未来重复。") else tr("删除「{0}」后可在回收站恢复，保留 7 天。" ,item.task().title)) },confirmButton={ AppTextButton({ finish(item,TaskState.DELETED) },enabled=!motion.completing.containsKey(item.id)) { Text(tr("仅删除本期")) } },dismissButton={ Row {
        if(item.task().repeat.kind!=RepeatKind.NONE) AppTextButton({ finish(item,TaskState.DELETED,true) },enabled=!motion.completing.containsKey(item.id)) { Text(tr("停止未来重复")) }
        AppTextButton({ delete=null }) { Text(tr("取消")) }
    } }) }
}

@Composable internal fun GlassFilter(label: String,selected: Boolean,haze: GlassState,enabled: Boolean=true,tone: GlassTone?=null,tagName: String?=null,onClick: ()->Unit) {
    val interaction=remember { MutableInteractionSource() }
    var activation by remember { mutableIntStateOf(0) }
    val light=glassInteractionLight(interaction,activation,enabled=enabled)
    val density=LocalDensity.current
    val measure=rememberTextMeasurer().measure(label,AppType.groupLabel,softWrap=false)
    val textWidth=with(density) { measure.size.width.toDp() }
    val name=label.trim()
    val singleCharacter=name.codePointCount(0,name.length)==1
    val contentHeight=maxOf(40.dp,with(density) { measure.size.height.toDp()+12.dp })
    val height=if(singleCharacter) maxOf(contentHeight,textWidth+8.dp) else contentHeight
    val width=if(singleCharacter) height else maxOf(textWidth+24.dp,height+16.dp)

    // Only single-character labels are circles; all longer labels are capsules.
    // Keep the touch target at least 48dp while allowing large text to grow.
    val isActive=selected
    Box(Modifier.widthIn(min=48.dp).width(width).heightIn(min=48.dp).clip(CircleShape)
        .semantics { this.selected=isActive;testTagsAsResourceId=true }.testTag(tagName?:if(tone==GlassTone.Red) "recycle-filter" else "group-filter-$label").clickable(interactionSource=interaction,indication=null,enabled=enabled,onClick={ activation++;onClick() }),contentAlignment=Alignment.Center) {
        Glass(haze,CircleShape,Modifier.size(width,height),light=light,tone=if(selected) tone?:GlassTone.Blue else GlassTone.Neutral) {
            Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
                Text(label,style=AppType.groupLabel,color=if(selected) { if(tone==GlassTone.Red) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary } else LocalExtra.current.glassSecondary,maxLines=1)
            }
        }
    }
}

@Composable fun TasksGrid(items: List<Occurrence>,now: Long,onOpen: (Occurrence)->Unit,onComplete: (Occurrence)->Unit,onAdd: ()->Unit,top: Dp=0.dp,bottom: Dp=112.dp,margin: Dp=20.dp,grouped: Boolean=true,header: (@Composable ()->Unit)?=null,footer: (@Composable ()->Unit)?=null,selectedId: String?=null,emptyTitle: String=tr("暂无待办"),emptyDescription: String=tr("添加待办，安排时间与提醒"),
    multiSelect: Boolean=false,checkedIds: Set<String> = emptySet(),selectionLocked: Boolean=false,onSelect: (Occurrence)->Unit={},onLongPress: ((Occurrence)->Unit)?=null,onLoadMore: (()->Unit)?=null) {
    val groups=remember(items,grouped,now) {
        if(!grouped) listOf("" to items) else {
            val pinned=items.filter { it.pinned && it.state=="OPEN" }
            val rest=items.filterNot { it.pinned && it.state=="OPEN" }.groupBy { when {
                it.due!=null && it.due<now && it.state=="OPEN"->"逾期"
                it.date==LocalDate.now().toString()->"今天"
                it.date==LocalDate.now().plusDays(1).toString()->tr("明天")
                it.due==null->"未安排";else->tr("以后")
            } }.toList().sortedBy { listOf("逾期","今天",tr("明天"),tr("以后"),"未安排").indexOf(it.first) }
            (if(pinned.isEmpty()) emptyList() else listOf("" to pinned))+rest
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density=LocalDensity.current
        var headerHeight by remember { mutableStateOf(0.dp) }
        val emptyHeight=(maxHeight-top-bottom-headerHeight).coerceAtLeast(0.dp)
        val grid=rememberLazyStaggeredGridState()
        val loadMore by rememberUpdatedState(onLoadMore)
        LaunchedEffect(grid) {
            snapshotFlow { val info=grid.layoutInfo;info.totalItemsCount>0 && (info.visibleItemsInfo.maxOfOrNull { it.index }?:0)>=info.totalItemsCount-5 }
                .collect { nearEnd -> if(nearEnd) loadMore?.invoke() }
        }
        LaunchedEffect(items.size) { val info=grid.layoutInfo;if(info.totalItemsCount>0 && (info.visibleItemsInfo.maxOfOrNull { it.index }?:0)>=info.totalItemsCount-5) loadMore?.invoke() }
        LazyVerticalStaggeredGrid(state=grid,columns=StaggeredGridCells.Fixed(adaptiveCardColumns(maxWidth)),modifier=Modifier.fillMaxSize(),contentPadding=PaddingValues(start=margin,end=margin,top=top,bottom=bottom),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalItemSpacing=12.dp) {
            if(header!=null) item(span=StaggeredGridItemSpan.FullLine) { Column(Modifier.onSizeChanged { headerHeight=with(density) { it.height.toDp() } }) { header() } }
            if(items.isEmpty()) item(span=StaggeredGridItemSpan.FullLine) { Box(Modifier.fillMaxWidth().heightIn(min=emptyHeight),contentAlignment=Alignment.Center) { EmptyState(emptyTitle,emptyDescription) } }
            groups.forEach { (label,rows) ->
                if(label.isNotBlank()) item(key="group:$label",span=StaggeredGridItemSpan.FullLine) { SectionHeading(tr(label),rows.size,label=="逾期") }
                items(rows,key={ it.id }) { item -> TaskRow(item,now,modifier=Modifier.animateItem(fadeInSpec=tween(240),placementSpec=AppMotion.placement(),fadeOutSpec=tween(200)),selected=item.id==selectedId,onOpen={ onOpen(item) },onComplete={ onComplete(item) },multiSelect=multiSelect,checked=item.id in checkedIds,selectionLocked=selectionLocked,onSelect={ onSelect(item) },onLongPress=onLongPress?.let { { it(item) } }) }
            }
            if(footer!=null) item(span=StaggeredGridItemSpan.FullLine) { Column { footer() } }
        }
    }
}

@Composable private fun GroupsGrid(items: List<Occurrence>,settings: AppSettings,kind: String,onKind: (String)->Unit,selected: String?,onOpen: (String)->Unit,onAdd: ()->Unit,top: Dp,bottom: Dp,margin: Dp,enabled: Boolean=true,searchRow: @Composable ()->Unit,results: HomeMatches?) {
    val names=if(kind=="标签") (settings.tags+items.flatMap { it.task().tags }).distinct() else (settings.categories+items.map { it.category }.filter { it.isNotBlank() }+if(items.any { it.category.isBlank() }) listOf("未分类") else emptyList()).distinct()
    val haze=LocalGlassState.current?:rememberGlassState()
    val motion=LocalAppMotion.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        LazyVerticalStaggeredGrid(StaggeredGridCells.Fixed(adaptiveCardColumns(maxWidth)),Modifier.fillMaxSize(),contentPadding=PaddingValues(start=margin,end=margin,top=top,bottom=bottom),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalItemSpacing=12.dp) {
            item(span=StaggeredGridItemSpan.FullLine) { searchRow() }
            if(results!=null) {
                item(span=StaggeredGridItemSpan.FullLine) { results.Heading() }
                items(results.rows,key={it.id}) { results.Row(it) }
                return@LazyVerticalStaggeredGrid
            }
            item(span=StaggeredGridItemSpan.FullLine) { Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) { listOf("分类","标签").forEach { GlassFilter(tr(it),kind==it,haze) { onKind(it) } } } }
            if(names.isEmpty()) item(span=StaggeredGridItemSpan.FullLine) { EmptyState(tr("暂无分组"),tr("为待办建立分组，方便整理"),AppIcons.Folder,tr("添加第一个分组"),onAdd) }
            items(names,key={ it }) { name ->
                val rows=items.filter { if(kind=="标签") name in it.task().tags else if(name=="未分类") it.category.isBlank() else it.category==name }
                val interaction=remember { MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                val pressure by animateFloatAsState(if(pressed && enabled) .985f else 1f,tween(AppMotion.Press),label="Group card press")
                val pressLight by animateFloatAsState(if(pressed && enabled) .08f else 0f,tween(AppMotion.Press),label="Group card light")
                Surface(onClick={ onOpen(name) },enabled=enabled,interactionSource=interaction,modifier=Modifier
                    .semantics { testTagsAsResourceId=true }.testTag("group-card-$kind:$name")
                    .animateItem(fadeInSpec=tween(240),placementSpec=AppMotion.placement(),fadeOutSpec=tween(200))
                    .graphicsLayer { scaleX=pressure;scaleY=pressure }
                    .drawWithContent { drawContent();if(pressLight>0f) drawRoundRect(Color.White.copy(alpha=pressLight),cornerRadius=androidx.compose.ui.geometry.CornerRadius(24.dp.toPx())) },
                    shape=AppShape.card,color=MaterialTheme.colorScheme.surface,border=if(selected==name) BorderStroke(1.dp,MaterialTheme.colorScheme.primary) else null) {
                    val pending=rows.filter { it.state=="OPEN" }
                    val today=pending.count { it.date==LocalDate.now().toString() }
                    val overdue=pending.count { it.due!=null && it.due<System.currentTimeMillis() }
                    Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.Top) {
                            IconTile(if(kind=="标签") AppIcons.Tags else AppIcons.Folder,small=true)
                            Text(if(name=="未分类") tr(name) else name,Modifier.weight(1f),style=AppType.cardTitle,maxLines=3,overflow=TextOverflow.Ellipsis)
                        }
                        Row(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.Bottom) {
                            Text("${pending.size}",style=AppType.dashboardCount,color=MaterialTheme.colorScheme.primary)
                            Text(tr("未完成"),Modifier.padding(bottom=4.dp),style=AppType.caption,color=LocalExtra.current.secondary)
                        }
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                            Text(tr("今日到期 {0}" ,today),style=AppType.caption,color=LocalExtra.current.secondary)
                            if(overdue>0) Text(tr("逾期 {0}" ,overdue),style=AppType.caption,color=MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            item(span=StaggeredGridItemSpan.FullLine) { AppTextButton(onAdd) { Icon(AppIcons.Add,null);Text(if(kind=="标签") tr("新建标签") else tr("新建分组")) } }
        }
    }
}
