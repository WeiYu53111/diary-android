package com.wy.diary.sync

import androidx.room.withTransaction
import com.wy.diary.data.model.*
import com.wy.diary.data.repository.required
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject

internal const val DIARY_CONFLICT = "版本冲突，本机内容已保留"
internal const val DIARY_REMOVED = "服务器已删除，本机内容已保留"
internal const val TODO_CONFLICT = "待办版本冲突，本机修改已保留"
internal fun isConflict(message: String?) =
    message == DIARY_CONFLICT || message == DIARY_REMOVED || message == TODO_CONFLICT

data class SyncIssue(val id: String,val operation: String,val problem: String,val todo: Boolean,val label: String) {
    val conflict get() = isConflict(problem)
}

data class SyncPanel(
    val owner: String,val diaries: Int,val todos: Int,val photos: Int,
    val issues: List<SyncIssue>,val last: Long,val status: JournalStatus
)

data class Comparison(
    val owner: String,val issue: SyncIssue,val local: String,val remote: String,
    val version: Long,val deleted: Boolean,val snapshot: String
)

enum class Decision(val title: String) {
    LOCAL("保留本机版本"), REMOTE("采用服务器版本"), COPY("另存本机副本")
}

internal fun Comparison.validate(current: Comparison,choice: Decision) {
    check(this == current) { "版本已变化，请重新比较" }
    check(!deleted || choice != Decision.LOCAL) { "服务器已删除，请另存副本" }
}

class SyncCenter @Inject constructor(private val store: JournalStore,private val sync: JournalSync) {
    private val db get() = store.database
    private val dao get() = store.dao
    fun localCounts(owner: String) = dao.localCounts(owner)
    val wifi get() = sync.wifiOnly
    fun wifiOnly(value: Boolean) = sync.wifi(value)
    fun paused(owner: String) = sync.isPaused(owner)
    fun refresh() = sync.request(reconnected = true)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val panel = store.accounts.flatMapLatest { owner ->
        if (owner.isEmpty()) return@flatMapLatest flowOf(null)
        combine(dao.waiting(owner),db.todos().waiting(owner),dao.missingCount(owner),
            dao.issues(owner),sync.status) { diaries,todos,photos,issues,status ->
            SyncPanel(owner,diaries,todos,photos,issues,sync.lastSuccess(owner),
                status.takeIf { it.owner == owner } ?: JournalStatus())
        }
    }.flowOn(Dispatchers.IO)

    private fun diaryText(record: DiaryRecord) = with(record) {
        listOfNotNull(logTime,address,editorContent,imageUrls?.takeIf { it.isNotEmpty() }
            ?.joinToString("\n",prefix = "照片 · ${imageUrls.size} 张\n")).filter { it.isNotBlank() }.joinToString("\n")
    }

    private fun todoText(item: TodoItem) = with(item) {
        listOfNotNull(title,description,priority.displayName + "优先级",
            when (status) { "COMPLETED" -> "已完成"; "IN_PROGRESS" -> "进行中"; else -> "待完成" },
            plannedDate?.let { "计划 $it" }, dueDate?.let { "截止 $it" },completedAt,category,tags.joinToString(" · "))
            .filter { it.isNotBlank() }.joinToString("\n")
    }

    private suspend fun read(owner: String,issue: SyncIssue,api: JournalApi): Comparison {
        check(issue.conflict)
        if (issue.todo) {
            val local = checkNotNull(db.todos().find(owner,issue.id))
            check(local.operation == issue.operation && !local.deleted) { "本机内容已变化，请重新比较" }
            val change = api.currentTodo(issue.id).required()
            check(change.clientId == issue.id)
            return Comparison(owner,issue,todoText(local.item()),change.local(owner)?.let { todoText(it.item()) }
                ?: "服务器已删除",change.seq,change.deleted,store.gson.toJson(change))
        }
        val local = checkNotNull(dao.find(owner,issue.id))
        check(local.operation == issue.operation) { "本机内容已变化，请重新比较" }
        val change = api.currentDiary(issue.id).required()
        check(change.body.diaryId == issue.id)
        return Comparison(owner,issue,diaryText(store.parse(local.body)),
            if (change.deleted) "服务器已删除" else diaryText(change.body),
            change.seq,change.deleted,store.gson.toJson(change))
    }

    suspend fun compare(owner: String,issue: SyncIssue) = withContext(Dispatchers.IO) {
        sync.exclusive(owner) { read(owner,issue,it) }
    }

    suspend fun resolve(view: Comparison,choice: Decision) = withContext(Dispatchers.IO) {
        sync.exclusive(view.owner) { api ->
            view.validate(read(view.owner,view.issue,api),choice)
            store.verify(view.owner)
            if (view.issue.todo) resolveTodo(view,choice) else resolveDiary(view,choice)
        }
        sync.request(reconnected = true)
    }

    private fun uuid() = UUID.randomUUID().toString()

    private suspend fun resolveTodo(view: Comparison,choice: Decision) = db.withTransaction {
        val todos = db.todos()
        val owner = view.owner
        val id = view.issue.id
        val row = checkNotNull(todos.find(owner,id))
        check(row.operation == view.issue.operation) { "待办已变化，请重新比较" }
        val change = store.gson.fromJson(view.snapshot,TodoChange::class.java)
        if (choice == Decision.LOCAL) {
            todos.put(row.copy(version = change.seq,serverId = change.body.id,
                operation = uuid(),sending = null,problem = null))
        } else {
            if (choice == Decision.COPY) {
                val copy = row.item().copy(todoId = uuid(),sourceType = "MANUAL",sourceDiaryId = null)
                todos.put(LocalTodo.from(owner,copy).copy(operation = uuid()))
            }
            val remote = change.local(owner)
            if (remote == null) todos.remove(owner,id) else todos.put(remote)
        }
    }

    private suspend fun resolveDiary(view: Comparison,choice: Decision) {
        val owner = view.owner
        val issue = view.issue
        val row = checkNotNull(dao.find(owner,issue.id))
        val remote = store.gson.fromJson(view.snapshot,JournalChange::class.java)
        val created = mutableListOf<File>()
        try {
            val copy = if (choice == Decision.COPY) {
                val id = uuid()
                val local = store.parse(row.body)
                val names = local.imageUrls.orEmpty().map { name ->
                    check(store.media.intact(owner,name,force = true)) { "原图缺失或损坏，未替换本机内容" }
                    val source = store.media.file(owner,name)
                    val next = "${name.take(4)}_${id}_${uuid()}.${source.extension}"
                    val target = store.media.file(owner,next)
                    created.add(target)
                    store.media.persist(source.inputStream(),target)
                    next
                }
                JournalEntry(owner,id,row.day,row.created,store.gson.toJson(local.copy(diaryId = id,imageUrls = names)),
                    operation = uuid())
            } else null
            db.withTransaction {
                check(dao.draft(owner,issue.id) == null) { "这篇日记还有草稿，请先保存后再比较" }
                check(dao.replacePending(owner,issue.id,issue.operation) == 1) { "日记已变化，请重新比较" }
                if (choice == Decision.LOCAL) {
                    dao.put(row.copy(version = remote.seq,operation = uuid(),sending = null,problem = null))
                } else {
                    if (copy != null) dao.put(copy)
                    dao.removePhotos(owner,issue.id)
                    if (!remote.deleted) store.insertRemote(owner,remote)
                }
            }
        } catch (e: Exception) {
            // 取消可能发生在事务刚提交时，此时保留文件。
            if (e !is kotlinx.coroutines.CancellationException) created.forEach { it.delete() }
            throw e
        }
    }
}
