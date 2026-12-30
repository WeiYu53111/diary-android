package com.wy.diary.data.repository

import androidx.room.withTransaction
import com.wy.diary.data.model.*
import com.wy.diary.data.remote.*
import com.wy.diary.sync.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class TodoList(val rows: List<TodoItem>,val count: Int,val progress: TodayProgress,val message: String?)

interface TodoRepository {
    val accounts: Flow<String>
    suspend fun account(): String
    fun observe(owner: String,view: AgendaView,day: String,query: String,important: Boolean,limit: Int): Flow<TodoList>
    fun refresh()
    suspend fun createTodo(request: TodoRequest): Result<String>
    suspend fun updateTodo(request: TodoRequest): Result<String>
    suspend fun getTodoDetail(todoId: String): Result<TodoItem>
    suspend fun toggleTodoStatus(id: String,done: Boolean): Result<Boolean>
    suspend fun batchUpdateTodoStatus(ids: List<String>,done: Boolean): Result<Boolean>
    suspend fun batchDeleteTodos(ids: List<String>): Result<Boolean>
    suspend fun restore(id: String,status: String)
    suspend fun postpone(id: String,day: LocalDate)
    suspend fun source(id: String): DiaryItem
    suspend fun suggestions(diaryId: String): List<Suggestion>
}

@Singleton
class TodoRepositoryImpl @Inject constructor(
    private val store: JournalStore,private val sync: JournalSync,private val api: TodoService
) : TodoRepository {
    private val dao get() = store.database.todos()
    override val accounts get() = store.accounts
    override suspend fun account() = store.owner()
    override fun refresh() = sync.refreshIfIdle()

    override fun observe(owner: String,view: AgendaView,day: String,query: String,important: Boolean,limit: Int): Flow<TodoList> {
        val term = query.trim().lowercase()
        val rows = dao.page(owner,view.name,day,important,term,limit).distinctUntilChanged().map { list ->
            list.map { store.gson.fromJson(it,TodoItem::class.java) }
        }
        val status = combine(dao.waiting(owner),dao.issue(owner),sync.status,sync.enabledOwner) { waiting,issue,state,active ->
            if (active != owner) return@combine null
            issue ?: when {
                waiting > 0 -> "$waiting 项待同步"
                state.owner == owner && !state.busy && state.shared -> state.text.ifBlank { null }
                else -> null
            }
        }
        return combine(rows,dao.count(owner,view.name,day,important,term),dao.progress(owner,day),status,::TodoList)
            .flowOn(Dispatchers.IO)
    }

    private suspend fun <T> result(action: suspend () -> T): Result<T> = try {
        Result.success(action())
    } catch (e: CancellationException) { throw e }
      catch (e: Exception) { Result.failure(e) }

    private suspend fun edit(ids: List<String>,create: Boolean = false,transform: (TodoItem?) -> TodoItem?) {
        val owner = account()
        store.database.withTransaction {
            for (id in ids.distinct()) {
                val row = dao.find(owner,id)
                check((row == null) == create && row?.deleted != true)
                val item = transform(row?.item())
                val op = UUID.randomUUID().toString()
                if (item == null) {
                    checkNotNull(row)
                    if (row.version == 0L && row.sending == null) dao.remove(owner,id)
                    else dao.put(row.copy(operation = op,deleted = true,problem = null))
                } else {
                    require(item.title.isNotBlank() && item.title.length <= 255)
                    dao.put(LocalTodo.from(owner,item.copy(updateTime = now())).copy(
                        serverId = row?.serverId,version = row?.version ?: 0,operation = op,sending = row?.sending))
                }
            }
        }
        sync.request()
    }

    private fun now() = LocalDateTime.now().withNano(0).toString()
    private fun TodoRequest.applyTo(item: TodoItem) = item.copy(title = title.trim(),description = description,
        priority = TodoPriority.valueOf(priority.uppercase()),dueDate = dueDate,category = category,
        tags = tags,plannedDate = plannedDate)

    override suspend fun createTodo(request: TodoRequest) = result {
        val id = UUID.randomUUID().toString()
        edit(listOf(id),true) {
            request.applyTo(TodoItem(id,request.title,createTime = now(),updateTime = now(),
                sourceDiaryId = request.sourceDiaryId,sourceType = request.sourceType))
        }
        id
    }
    override suspend fun updateTodo(request: TodoRequest) = result {
        val id = checkNotNull(request.todoId)
        edit(listOf(id)) { request.applyTo(checkNotNull(it)) }
        id
    }
    override suspend fun getTodoDetail(todoId: String) = result {
        checkNotNull(dao.find(account(),todoId)?.takeUnless { it.deleted }).item()
    }
    private suspend fun status(ids: List<String>,status: String) = edit(ids) {
        val done = status == "COMPLETED"
        checkNotNull(it).copy(status = status,isCompleted = done,completedAt = if (done) it.completedAt ?: now() else null)
    }
    override suspend fun toggleTodoStatus(id: String,done: Boolean) = batchUpdateTodoStatus(listOf(id),done)
    override suspend fun batchUpdateTodoStatus(ids: List<String>,done: Boolean) = result {
        status(ids,if (done) "COMPLETED" else "PENDING")
        true
    }
    override suspend fun batchDeleteTodos(ids: List<String>) = result {
        edit(ids) { null }
        true
    }
    override suspend fun restore(id: String,status: String) = status(listOf(id),status)
    override suspend fun postpone(id: String,day: LocalDate) = edit(listOf(id)) {
        checkNotNull(it).copy(plannedDate = day.toString())
    }
    override suspend fun source(id: String) = withContext(Dispatchers.IO) {
        store.item(checkNotNull(store.dao.find(account(),id)))
    }
    override suspend fun suggestions(diaryId: String) = api.analyze(diaryId).required()
}
