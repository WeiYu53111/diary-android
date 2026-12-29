package com.wy.diary.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wy.diary.data.model.*
import com.wy.diary.data.remote.TodayProgress
import com.wy.diary.data.repository.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.LocalDate
import javax.inject.Inject

data class AgendaState(
    val view: AgendaView = AgendaView.TODAY,
    val day: LocalDate = LocalDate.now(),
    val query: String = "",
    val important: Boolean = false,
    val rows: List<TodoItem> = emptyList(),
    val progress: TodayProgress = TodayProgress(),
    val count: Int = 0,
    val next: Int = 0,
    val more: Boolean = false,
    val loading: Boolean = false,
    val offline: Boolean = false,
    val writing: Boolean = false,
    val error: String? = null,
    val selection: Set<String> = emptySet(),
    val draft: String = "",
    val notice: String? = null,
    val undo: TodoItem? = null
)

@HiltViewModel
class TodoListViewModel @Inject constructor(
    private val todos: TodoRepository,
    private val agenda: AgendaRepository
) : ViewModel() {
    private val state = MutableStateFlow(AgendaState())
    val uiState = state.asStateFlow()
    private var currentOwner: String? = null
    private var reading: Job? = null

    init { refresh() }

    fun refresh() = load()
    fun more() {
        val s = state.value
        if (s.more && !s.loading && !s.writing) load(append = true)
    }

    fun filter(view: AgendaView, query: String, important: Boolean) {
        val debounce = query != state.value.query
        state.update { it.copy(view = view, query = query, important = important,
            rows = emptyList(), selection = emptySet(), more = false, next = 0, count = 0) }
        load(debounce = debounce)
    }

    private fun load(append: Boolean = false, debounce: Boolean = false) {
        reading?.cancel()
        state.update { it.copy(loading = true, error = null) }
        reading = viewModelScope.launch {
            try {
                val owner = agenda.accountOrNull() ?: run {
                    currentOwner = null
                    state.value = AgendaState(error = "请重新登录")
                    return@launch
                }
                ensureActive()
                val switched = currentOwner != null && currentOwner != owner
                if (switched) state.value = AgendaState(loading = true)
                currentOwner = owner
                val old = state.value
                val continuing = append && !switched
                if (debounce) delay(300)
                val rows = if (continuing) old.rows.toMutableList() else mutableListOf()
                var index = if (continuing) old.next else 0
                var offline = continuing && old.offline
                // 刷新已展开的页，避免批量操作后列表跳回顶部。
                while (true) {
                    val page = agenda.page(owner, old.view, LocalDate.now(), old.query.trim(), old.important, index++)
                    ensureActive()
                    rows.addAll(page.records.map { it.record().toTodoItem() })
                    offline = offline || page.offline
                    if (continuing || index >= old.next || !page.hasNext) {
                        val unique = rows.distinctBy { it.todoId }
                        state.update { s -> s.copy(rows = unique, count = page.totalCount,
                            day = LocalDate.parse(page.today), progress = page.progress, next = index,
                            more = page.hasNext, loading = false, offline = offline,
                            selection = s.selection.intersect(unique.map { it.todoId }.toSet())) }
                        break
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                ensureActive()
                if (currentOwner != agenda.accountOrNull()) {
                    state.value = AgendaState(error = "账号已切换，请刷新")
                } else {
                    state.update { it.copy(loading = false, error = "加载失败，请检查网络或登录状态") }
                }
            }
        }
    }

    fun select(ids: Set<String>) = state.update { it.copy(selection = ids) }
    fun draft(title: String) = state.update { it.copy(draft = title) }
    fun dismiss() = state.update { it.copy(notice = null, undo = null) }

    private fun write(message: String, undo: TodoItem? = null, action: suspend () -> Unit) {
        if (state.value.writing) return
        state.update { it.copy(writing = true, notice = null, undo = null) }
        viewModelScope.launch {
            try {
                check(currentOwner == agenda.account())
                action()
                state.update { it.copy(selection = emptySet(), notice = message, undo = undo) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                state.update { it.copy(notice = "操作未全部完成，请检查后重试") }
            } finally {
                state.update { it.copy(writing = false) }
                refresh()
            }
        }
    }

    fun add(date: String?) {
        val title = state.value.draft.trim()
        if (title.isBlank()) return
        write(when {
            date == null -> "已添加到全部待办"
            date > state.value.day.toString() -> "已添加到未来"
            else -> "已添加到今天"
        }) {
            todos.createTodo(TodoRequest(title, plannedDate = date)).getOrThrow()
            draft("")
        }
    }

    fun toggle(row: TodoItem) = write(if (row.isCompleted) "已重新打开" else "已完成",
        row.takeUnless { it.isCompleted }) {
        check(todos.toggleTodoStatus(row.todoId, !row.isCompleted).getOrThrow())
    }

    fun undo(row: TodoItem) = write("已撤销") { agenda.restore(row.todoId, row.status) }

    fun complete() {
        val ids = state.value.selection.toList()
        write("已完成 ${ids.size} 项") { check(todos.batchUpdateTodoStatus(ids, true).getOrThrow()) }
    }

    fun delete(ids: Set<String>) = write("已删除 ${ids.size} 项") {
        check(todos.batchDeleteTodos(ids.toList()).getOrThrow())
    }

    fun postpone(row: TodoItem) = write("计划已移至明天，截止日期保持不变") {
        agenda.postpone(row.todoId, state.value.day.plusDays(1))
    }

    fun source(id: String, open: (DiaryItem) -> Unit) {
        viewModelScope.launch {
            try {
                val entry = agenda.source(id)
                check(currentOwner == agenda.account())
                open(entry)
            }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { state.update { it.copy(notice = "原日记已删除或暂时无法访问", undo = null) } }
        }
    }
}

internal fun filterTodos(
    items: List<TodoItem>, filter: TodoFilterType, query: String, today: LocalDate
): List<TodoItem> {
    val term = query.trim()
    val date = today.toString()
    return items.filter { item ->
        val matches = when (filter) {
            TodoFilterType.ALL -> true
            TodoFilterType.ACTIVE -> !item.isCompleted
            TodoFilterType.COMPLETED -> item.isCompleted
            TodoFilterType.HIGH_PRIORITY -> !item.isCompleted &&
                (item.priority == TodoPriority.HIGH || item.priority == TodoPriority.URGENT)
            TodoFilterType.DUE_TODAY -> !item.isCompleted && item.dueDate == date
            TodoFilterType.OVERDUE -> !item.isCompleted && item.dueDate != null && item.dueDate < date
        }
        matches && (term.isEmpty() || item.title.contains(term, true) ||
            item.description.orEmpty().contains(term, true) || item.category.orEmpty().contains(term, true) ||
            item.tags.any { it.contains(term, true) })
    }
}
