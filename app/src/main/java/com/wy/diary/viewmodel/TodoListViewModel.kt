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
    val syncMessage: String? = null,
    val writing: Boolean = false,
    val error: String? = null,
    val selection: Set<String> = emptySet(),
    val draft: String = "",
    val notice: String? = null,
    val undo: TodoItem? = null
)

@HiltViewModel
class TodoListViewModel @Inject constructor(
    private val todos: TodoRepository
) : ViewModel() {
    private val state = MutableStateFlow(AgendaState())
    val uiState = state.asStateFlow()
    private var currentOwner: String? = null
    private var reading: Job? = null

    init { refresh() }

    fun refresh() { load(); todos.refresh() }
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
                if (debounce) delay(250)
                todos.accounts.collectLatest { owner ->
                    if (owner.isBlank()) {
                        currentOwner = null
                        state.value = AgendaState(error = "请重新登录")
                        return@collectLatest
                    }
                    if (currentOwner != null && currentOwner != owner) state.value = AgendaState(loading = true)
                    currentOwner = owner
                    val old = state.value
                    val day = LocalDate.now()
                    val pages = (old.next + if (append) 1 else 0).coerceAtLeast(1)
                    todos.observe(owner,old.view,day.toString(),old.query,old.important,pages * 30).collect { page ->
                        state.update { s -> s.copy(rows = page.rows,count = page.count,day = day,
                            progress = page.progress,next = pages,more = page.rows.size < page.count,
                            loading = false,syncMessage = page.message,error = null,
                            selection = s.selection.intersect(page.rows.map { it.todoId }.toSet())) }
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                state.update { it.copy(loading = false,error = "读取本机待办失败") }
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
                check(currentOwner == todos.account())
                action()
                state.update { it.copy(selection = emptySet(), notice = message, undo = undo) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                state.update { it.copy(notice = "操作未全部完成，请检查后重试") }
            } finally {
                state.update { it.copy(writing = false) }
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

    fun undo(row: TodoItem) = write("已撤销") { todos.restore(row.todoId, row.status) }

    fun complete() {
        val ids = state.value.selection.toList()
        write("已完成 ${ids.size} 项") { check(todos.batchUpdateTodoStatus(ids, true).getOrThrow()) }
    }

    fun delete(ids: Set<String>) = write("已删除 ${ids.size} 项") {
        check(todos.batchDeleteTodos(ids.toList()).getOrThrow())
    }

    fun postpone(row: TodoItem) = write("计划已移至明天，截止日期保持不变") {
        todos.postpone(row.todoId, state.value.day.plusDays(1))
    }

    fun source(id: String, open: (DiaryItem) -> Unit) {
        viewModelScope.launch {
            try {
                val entry = todos.source(id)
                check(currentOwner == todos.account())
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
