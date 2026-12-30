@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.wy.diary.ui.screen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.wy.diary.components.DiaryNavigation
import com.wy.diary.data.model.*
import com.wy.diary.data.remote.TodayProgress
import com.wy.diary.viewmodel.*
import kotlinx.coroutines.delay
import java.time.LocalDate

@Composable
fun TodoListScreen(
    viewModel: TodoListViewModel,
    onNavigateToCreate: (String, String?) -> Unit,
    onNavigateToEdit: (TodoItem) -> Unit,
    onSource: (DiaryItem) -> Unit,
    onNavigateToWrite: () -> Unit,
    onNavigateToHistory: () -> Unit,
    onSync: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsState()
    LaunchedEffect(Unit) {
        var day = LocalDate.now()
        while (true) {
            delay(30000)
            if (day != LocalDate.now()) {
                day = LocalDate.now()
                viewModel.refresh()
            }
        }
    }
    AgendaContent(state, viewModel, onNavigateToCreate, onNavigateToEdit,
        onSource, onNavigateToWrite, onNavigateToHistory,onSync)
}

@Composable
private fun AgendaContent(
    s: AgendaState, vm: TodoListViewModel? = null,
    create: (String, String?) -> Unit = { _, _ -> }, edit: (TodoItem) -> Unit = {},
    source: (DiaryItem) -> Unit = {}, write: () -> Unit = {}, history: () -> Unit = {},onSync: () -> Unit = {}
) = JournalTheme { dark ->
    val colors = MaterialTheme.colorScheme
    val snack = remember { SnackbarHostState() }
    var searching by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(emptySet<String>()) }
    val multi = s.selection.isNotEmpty()
    val list = rememberLazyListState()
    val keyboard = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    val compact = LocalConfiguration.current.screenHeightDp < 560
    fun closeSearch() {
        searching = false
        vm?.filter(s.view, "", s.important)
    }
    BackHandler(multi || searching) {
        if (multi) vm?.select(emptySet()) else closeSearch()
    }
    LaunchedEffect(s.view, s.query, s.important) { list.scrollToItem(0) }
    LaunchedEffect(s.notice, s.undo) {
        val text = s.notice ?: return@LaunchedEffect
        val result = snack.showSnackbar(text, s.undo?.let { "撤销" }, duration = SnackbarDuration.Short)
        vm?.dismiss()
        if (result == SnackbarResult.ActionPerformed) s.undo?.let { vm?.undo(it) }
    }
    if (deleting.isNotEmpty()) {
        AlertDialog(onDismissRequest = { deleting = emptySet() },
            title = { Text("删除 ${deleting.size} 项待办？") },
            text = { Text("删除后无法恢复，关联的日记会保留。") },
            confirmButton = { TextButton(onClick = { vm?.delete(deleting); deleting = emptySet() }) {
                Text("删除", color = colors.error)
            } },
            dismissButton = { TextButton(onClick = { deleting = emptySet() }) { Text("取消") } })
    }
    Scaffold(containerColor = colors.surface, contentColor = colors.onSurface,
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            Column(Modifier.imePadding()) {
                if (!multi && !searching) QuickEntry(s, vm, create)
                if (!keyboard) DiaryNavigation("todo", onWrite = write,
                    onHistory = history, onRefresh = { vm?.refresh() })
            }
        }) { insets ->
        Column(Modifier.padding(insets).consumeWindowInsets(insets).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                when {
                    multi -> {
                        IconButton({ vm?.select(emptySet()) }) { Icon(Icons.Default.Close, "退出多选") }
                        Text("已选 ${s.selection.size}", Modifier.weight(1f))
                        IconButton({ vm?.select(s.rows.map { it.todoId }.toSet()) }) { Icon(Icons.Default.SelectAll, "选择已加载项") }
                        if (s.view != AgendaView.DONE) IconButton({ vm?.complete() }, enabled = !s.writing) {
                            Icon(Icons.Default.Done, "完成所选")
                        }
                        IconButton({ deleting = s.selection }, enabled = !s.writing) { Icon(Icons.Default.Delete, "删除所选") }
                    }
                    searching -> {
                        OutlinedTextField(s.query, { vm?.filter(s.view, it, s.important) },
                            Modifier.weight(1f), singleLine = true, placeholder = { Text("搜索当前列表") },
                            trailingIcon = { IconButton(::closeSearch) { Icon(Icons.Default.Close, "关闭搜索") } })
                    }
                    else -> {
                        Text("待办", Modifier.weight(1f).padding(start = 8.dp),
                            style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif)
                        FilterChip(s.important, { vm?.filter(s.view, s.query, !s.important) }, { Text("重要") })
                        IconButton({ searching = true }) { Icon(Icons.Default.Search, "搜索") }
                        SettingsButton()
                        IconButton({ vm?.refresh() }) { Icon(Icons.Default.Refresh, "刷新") }
                    }
                }
            }
            if (!compact && !searching && !multi && !keyboard) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                    JournalLandscape(Modifier.fillMaxWidth().height(108.dp), colors.surface, dark, sunrise = true)
                    Column(Modifier.padding(start = 20.dp)) {
                        Text("${s.day.monthValue} 月 ${s.day.dayOfMonth} 日  ·  星期${"一二三四五六日"[s.day.dayOfWeek.value - 1]}",
                            style = MaterialTheme.typography.bodySmall)
                        Text(if (s.progress.total == 0) "今天暂无安排"
                            else if (s.progress.total == s.progress.done) "今天的安排已完成"
                            else "今天还有 ${s.progress.total - s.progress.done} 件事",
                            style = MaterialTheme.typography.titleLarge)
                        if (s.progress.total > 0) Text("已完成 ${s.progress.done} / ${s.progress.total}",
                            style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                AgendaView.values().forEach { view ->
                    val active = view == s.view
                    TextButton({ vm?.filter(view, s.query, s.important) }, Modifier.weight(1f),
                        contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.textButtonColors(
                            containerColor = if (active) colors.primaryContainer else colors.surface,
                            contentColor = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant)) {
                        Text(view.label)
                    }
                }
            }
            if (s.loading || s.writing) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
            if (s.error != null || s.syncMessage != null) {
                TextButton({ if (s.error != null) vm?.refresh() else onSync() }) { Text(s.error ?: s.syncMessage.orEmpty()) }
            }
            if (s.rows.isEmpty() && !s.loading && s.error == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(when {
                        s.query.isNotBlank() || s.important -> "没有匹配的待办"
                        s.view == AgendaView.TODAY -> "今天还没有安排，记下一件小事吧"
                        s.view == AgendaView.FUTURE -> "还没有未来的安排"
                        s.view == AgendaView.DONE -> "完成的待办会保存在这里"
                        else -> "所有待办都已完成"
                    }, color = colors.onSurfaceVariant)
                }
            }
            LazyColumn(state = list, modifier = Modifier.fillMaxSize()) {
                itemsIndexed(s.rows, key = { _, row -> row.todoId }) { index, row ->
                    val group = row.group(s.view, s.day)
                    if (index == 0 || group != s.rows[index - 1].group(s.view, s.day)) {
                        Text(group, Modifier.padding(start = 20.dp, top = 12.dp, bottom = 6.dp),
                            color = colors.primary, style = MaterialTheme.typography.labelLarge)
                    }
                    fun select() {
                        vm?.select(if (row.todoId in s.selection) s.selection - row.todoId else s.selection + row.todoId)
                    }
                    AgendaRow(row, s.day, row.todoId in s.selection, multi, s.writing,
                        toggle = { if (multi) select() else vm?.toggle(row) },
                        open = { if (multi) select() else edit(row) }, select = ::select,
                        original = { row.sourceDiaryId?.let { vm?.source(it, source) } },
                        postpone = { vm?.postpone(row) }, delete = { deleting = setOf(row.todoId) })
                }
                if (s.more) item {
                    TextButton({ vm?.more() }, Modifier.fillMaxWidth(), enabled = !s.loading) {
                        Text("加载更多  ${s.rows.size} / ${s.count}")
                    }
                }
            }
        }
    }
}

internal fun TodoItem.group(view: AgendaView, day: LocalDate): String {
    val date = listOfNotNull(plannedDate, dueDate).minOrNull()
    return when (view) {
        AgendaView.FUTURE -> date ?: "未安排"
        AgendaView.DONE -> completedAt?.take(10) ?: "完成时间未知"
        AgendaView.ALL -> "未完成"
        AgendaView.TODAY -> when {
            isCompleted -> "今天已完成"
            date != null && date < day.toString() -> "之前的安排"
            else -> "今日安排"
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AgendaRow(row: TodoItem, day: LocalDate, selected: Boolean, multi: Boolean, busy: Boolean,
    toggle: () -> Unit, open: () -> Unit, select: () -> Unit, original: () -> Unit,
    postpone: () -> Unit, delete: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val overdue = !row.isCompleted && row.dueDate != null && row.dueDate < day.toString()
    Row(Modifier.fillMaxWidth().background(if (selected) colors.primaryContainer else colors.surface)
        .pointerInput(multi) {
            if (!multi) {
                var distance = 0f
                detectHorizontalDragGestures(onDragStart = { distance = 0f },
                    onDragEnd = { if (distance < -48.dp.toPx()) menu = true }) { _, dx -> distance += dx }
            }
        }.combinedClickable(onClick = open, onLongClick = select).padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val checked = if (multi) selected else row.isCompleted
        IconButton(toggle, enabled = !busy) {
            Icon(if (checked) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                if (multi) "选择" else if (checked) "重新打开" else "完成", tint = colors.primary)
        }
        Column(Modifier.weight(1f)) {
            Text(row.title, maxLines = 3, overflow = TextOverflow.Ellipsis,
                color = if (row.isCompleted) colors.onSurfaceVariant else colors.onSurface,
                textDecoration = if (row.isCompleted) TextDecoration.LineThrough else null)
            val meta = listOfNotNull(
                row.priority.takeIf { it == TodoPriority.HIGH || it == TodoPriority.URGENT }?.let { "★ ${it.displayName}" },
                row.plannedDate?.takeIf { it != day.toString() }?.let { "计划 $it" },
                row.dueDate?.let { if (overdue) "已逾期 $it" else "截止 $it" },
                row.category?.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
            if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodySmall,
                color = if (overdue) colors.error else colors.onSurfaceVariant)
            if (row.sourceDiaryId != null && !multi) Text(
                if (row.sourceType == "AI") "AI 提取 · 查看原日记" else "来自日记 · 查看原文",
                Modifier.clickable(onClick = original).padding(vertical = 6.dp),
                color = colors.primary, style = MaterialTheme.typography.labelLarge)
        }
        if (!multi) Box {
            IconButton({ menu = true }) { Icon(Icons.Default.MoreHoriz, "更多操作") }
            DropdownMenu(menu, { menu = false }) {
                if (!row.isCompleted) DropdownMenuItem({ Text("计划移至明天") }, { menu = false; postpone() }, enabled = !busy)
                DropdownMenuItem({ Text("编辑") }, { menu = false; open() })
                DropdownMenuItem({ Text("多选") }, { menu = false; select() })
                DropdownMenuItem({ Text("删除", color = colors.error) }, { menu = false; delete() }, enabled = !busy)
            }
        }
    }
    HorizontalDivider(Modifier.padding(start = 54.dp, end = 18.dp), color = colors.outlineVariant.copy(alpha = .5f))
}

@Composable
private fun QuickEntry(s: AgendaState, vm: TodoListViewModel?, create: (String, String?) -> Unit) {
    var option by rememberSaveable { mutableIntStateOf(0) }
    val date = when (option) { 0 -> s.day.toString(); 1 -> s.day.plusDays(1).toString(); else -> null }
    val focus = LocalFocusManager.current
    fun submit() {
        if (s.draft.isNotBlank() && !s.writing) {
            vm?.add(date)
            focus.clearFocus()
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(s.draft, { vm?.draft(it) }, Modifier.weight(1f), singleLine = true,
            enabled = !s.writing, shape = RoundedCornerShape(20.dp), placeholder = { Text("记一件事") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { submit() }),
            trailingIcon = { TextButton({ option = (option + 1) % 3 }) {
                Text(listOf("今天", "明天", "无日期")[option])
            } })
        IconButton({ create(s.draft, date) }) { Icon(Icons.Default.Edit, "详细新建") }
        FilledIconButton(::submit, enabled = s.draft.isNotBlank() && !s.writing) { Icon(Icons.Default.Add, "添加") }
    }
}

@Preview
@Composable
fun TodoPreview() {
    val day = LocalDate.now().toString()
    val rows = remember { List(1000) { i ->
        TodoItem(i.toString(), listOf("给家人打个电话", "整理旅行照片", "去图书馆还书", "傍晚沿湖散步")[i % 4],
            createTime = "", updateTime = "", plannedDate = day, sourceDiaryId = if (i % 4 == 1) "1" else null,
            priority = if (i % 4 == 0) TodoPriority.HIGH else TodoPriority.MEDIUM)
    } }
    com.wy.diary.ui.theme.DiaryAndroidTheme(darkTheme = false, dynamicColor = false) {
        AgendaContent(AgendaState(rows = rows, progress = TodayProgress(1000, 0)))
    }
}

@Preview
@Composable
fun SmallDarkTodoPreview() {
    com.wy.diary.ui.theme.DiaryAndroidTheme(darkTheme = true, dynamicColor = false) {
        Box(Modifier.size(320.dp, 568.dp)) {
            val tomorrow = LocalDate.now().plusDays(1).toString()
            AgendaContent(AgendaState(view = AgendaView.FUTURE, rows = listOf(
                TodoItem("1", "周末一起去公园散步，记得带上相机和野餐垫", createTime = "", updateTime = "",
                    plannedDate = tomorrow, dueDate = tomorrow, sourceDiaryId = "2", sourceType = "AI"))))
        }
    }
}
