package com.wy.diary.data.repository

import com.wy.diary.data.model.*
import com.wy.diary.data.remote.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flow
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TodoRepositoryHttpImpl @Inject constructor(
    private val service: TodoService,
    private val agenda: AgendaRepository,
    private val appRepository: AppRepository
) : TodoRepository {
    private suspend fun <T> request(block: suspend () -> T): Result<T> = try {
        check(appRepository.getToken().isNotBlank()) { "用户未登录" }
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private fun <T : Any> ApiResponse<T>.value(): T {
        check(isSuccess()) { message }
        return checkNotNull(data) { "服务端未返回待办数据" }
    }

    override suspend fun createTodo(request: TodoRequest) = request {
        service.create(request.form()).value().also { it.toLong() }.also { agenda.invalidate() }
    }

    override suspend fun updateTodo(request: TodoRequest) = request {
        service.update(request.form()).value().also { agenda.invalidate() }
    }

    override suspend fun getTodoDetail(todoId: String) = request {
        service.detail(todoId).value().record().toTodoItem()
    }

    override suspend fun deleteTodo(todoId: String) = request {
        service.delete(todoId).value().also { check(it) }.also { agenda.invalidate() }
    }

    override suspend fun toggleTodoStatus(todoId: String, isCompleted: Boolean) = request {
        service.status(todoId, if (isCompleted) "COMPLETED" else "PENDING").value().also { check(it) }.also { agenda.invalidate() }
    }

    // 旧版服务端返回全量列表。按稳定的 ID 顺序在客户端分页。
    private suspend fun records() = service.list().value()
        .filter { it.status != "CANCELLED" }
        .sortedByDescending { it.id }
        .map { it.record() }

    private fun TodoRecord.matches(filter: TodoFilterType, today: String) = when (filter) {
        TodoFilterType.ALL -> true
        TodoFilterType.ACTIVE -> !isCompleted
        TodoFilterType.COMPLETED -> isCompleted
        TodoFilterType.HIGH_PRIORITY -> !isCompleted && (priority == "high" || priority == "urgent")
        TodoFilterType.DUE_TODAY -> !isCompleted && dueDate == today
        TodoFilterType.OVERDUE -> !isCompleted && dueDate != null && dueDate < today
    }

    private suspend fun page(index: Int, size: Int, filter: TodoFilterType, query: String = "") = request {
        require(index >= 0 && size > 0)
        val all = records()
        val today = LocalDate.now().toString()
        val rows = all.filter {
            it.matches(filter, today) && (it.title.contains(query, true) ||
                it.description.orEmpty().contains(query, true))
        }
        val pages = if (rows.isEmpty()) 0 else (rows.size - 1) / size + 1
        TodoListPagedData(
            if (index >= pages) emptyList() else rows.drop(index * size).take(size),
            rows.size, pages, index + 1 < pages, all.count { !it.isCompleted }
        )
    }

    override suspend fun getTodoList(pageIndex: Int, pageSize: Int, filterType: TodoFilterType) =
        page(pageIndex, pageSize, filterType)

    override suspend fun searchTodos(query: String, pageIndex: Int, pageSize: Int) =
        page(pageIndex, pageSize, TodoFilterType.ALL, query.trim())

    private suspend fun items(filter: TodoFilterType) =
        page(0, Int.MAX_VALUE, filter).map { it.records.map(TodoRecord::toTodoItem) }

    override fun getTodosFlow() = flow { emit(items(TodoFilterType.ALL).getOrThrow()) }
    override fun getTodosByStatusFlow(isCompleted: Boolean) = flow {
        emit(items(if (isCompleted) TodoFilterType.COMPLETED else TodoFilterType.ACTIVE).getOrThrow())
    }

    override suspend fun getTodosForToday() = items(TodoFilterType.DUE_TODAY)
    override suspend fun getOverdueTodos() = items(TodoFilterType.OVERDUE)
    override suspend fun getHighPriorityTodos() = items(TodoFilterType.HIGH_PRIORITY)

    override suspend fun batchUpdateTodoStatus(todoIds: List<String>, isCompleted: Boolean) = request {
        todoIds.forEach { toggleTodoStatus(it, isCompleted).getOrThrow() }
        true
    }

    override suspend fun batchDeleteTodos(todoIds: List<String>) = request {
        todoIds.forEach { deleteTodo(it).getOrThrow() }
        true
    }

    override suspend fun getTodoStatistics() = request {
        val rows = records()
        val today = LocalDate.now().toString()
        fun count(filter: TodoFilterType) = rows.count { it.matches(filter, today) }
        TodoStatistics(rows.size, count(TodoFilterType.ACTIVE), count(TodoFilterType.COMPLETED),
            count(TodoFilterType.OVERDUE), count(TodoFilterType.DUE_TODAY), count(TodoFilterType.HIGH_PRIORITY))
    }

    override suspend fun getActiveTodoCount() = getTodoStatistics().map { it.activeCount }
    override suspend fun syncTodos() = request { records(); true }
    override suspend fun refreshCache() = syncTodos()
}
