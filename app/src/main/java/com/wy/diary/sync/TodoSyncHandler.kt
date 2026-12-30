package com.wy.diary.sync

import androidx.room.withTransaction
import com.wy.diary.data.model.toTodoItem
import com.wy.diary.data.remote.ServerTodo
import com.wy.diary.data.repository.required
import retrofit2.HttpException
import javax.inject.Inject

data class TodoPage(val epoch: String,val changes: List<TodoChange>,val more: Boolean)
data class TodoChange(val clientId: String,val seq: Long,val deleted: Boolean,val body: ServerTodo)
data class TodoWrite(val base: Long,val operation: String,val deleted: Boolean,val body: TodoPayload?)
data class TodoPayload(
    val title: String,val description: String?,val categoryLabel: String?,val tagsJson: String,
    val priority: String,val status: String,val plannedDate: String?,val dueDate: String?,
    val completedAt: String?,val sourceDiaryId: String?,val sourceType: String
)

internal fun LocalTodo.acknowledge(write: TodoWrite, change: TodoChange): LocalTodo? {
    check(change.clientId == id && change.seq > version)
    if (operation != write.operation)
        return copy(version = change.seq, serverId = change.body.id, sending = null, problem = null)
    return change.local(owner)
}

internal fun TodoChange.local(owner: String): LocalTodo? {
    if (deleted) return null
    val item = body.record().toTodoItem().copy(todoId = clientId)
    return LocalTodo.from(owner,item).copy(serverId = body.id, version = seq)
}

class TodoSyncHandler @Inject constructor(private val store: JournalStore) {
    private val db get() = store.database
    private val dao get() = db.todos()

    private suspend fun freeze(owner: String,id: String) = db.withTransaction {
        val row = dao.find(owner,id) ?: return@withTransaction null
        if (isConflict(row.problem)) return@withTransaction null
        val op = row.operation ?: return@withTransaction null
        row.sending?.let { return@withTransaction store.gson.fromJson(it,TodoWrite::class.java) }
        val body = if (row.deleted) null else with(row.item()) {
            TodoPayload(title,description,category,store.gson.toJson(tags),priority.name,status,
                plannedDate,dueDate,completedAt,sourceDiaryId,sourceType)
        }
        TodoWrite(row.version,op,row.deleted,body).also {
            dao.put(row.copy(sending = store.gson.toJson(it)))
        }
    }

    suspend fun run(owner: String,api: JournalApi,verify: suspend () -> Unit): Boolean {
        var deletionCancelled = false
        for (id in dao.pending(owner)) {
            while (true) {
                verify()
                val current = dao.find(owner,id) ?: break
                if (isConflict(current.problem)) break
                if (current.operation?.startsWith(IMPORT_PREFIX) == true) {
                    store.reconcileTodo(owner,current,api)
                    continue
                }
                val write = freeze(owner,id) ?: break
                val change = try { api.todo(id,write).required() }
                catch (e: HttpException) {
                    val problem = when (e.code()) {
                        409 -> TODO_CONFLICT
                        422 -> "待办来源日记尚不可用"
                        400,413 -> "待办上传失败，请检查内容"
                        else -> throw e
                    }
                    // 单条删除冲突不能重置整个账号的游标，否则断网会使未拉回的待办消失。
                    val latest = if (write.deleted && e.code() == 409) {
                        verify()
                        api.currentTodo(id).required().also { check(it.clientId == id) }
                    } else null
                    db.withTransaction {
                        val row = dao.find(owner,id) ?: return@withTransaction
                        if (latest != null && row.operation == write.operation) {
                            val restored = latest.local(owner)
                            if (restored == null) dao.remove(owner,id)
                            else {
                                dao.put(restored)
                                deletionCancelled = true
                            }
                        } else dao.put(row.copy(problem = problem, sending = null))
                    }
                    break
                }
                db.withTransaction {
                    val row = checkNotNull(dao.find(owner,id))
                    val next = row.acknowledge(write,change)
                    if (next == null) dao.remove(owner,id) else dao.put(next)
                }
            }
        }
        val key = "todo:$owner"
        do {
            verify()
            val cursor = store.dao.cursor(key)
            val page = api.todos(cursor?.seq ?: 0,cursor?.epoch.orEmpty()).required()
            verify()
            db.withTransaction {
                val reset = cursor != null && cursor.epoch != page.epoch
                if (reset) dao.reset(owner)
                var seq = if (reset) 0L else cursor?.seq ?: 0L
                for (change in page.changes) {
                    check(change.seq > seq)
                    seq = change.seq
                    val row = dao.find(owner,change.clientId)
                    if (row != null && (row.operation != null || row.version > seq)) continue
                    val next = change.local(owner)
                    if (next == null) dao.remove(owner,change.clientId) else dao.put(next)
                }
                store.dao.put(JournalCursor(key,page.epoch,seq))
            }
        } while (page.more)
        return deletionCancelled
    }
}
