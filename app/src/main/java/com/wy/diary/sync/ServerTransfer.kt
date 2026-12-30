package com.wy.diary.sync

import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.wy.diary.data.repository.*
import kotlinx.coroutines.*
import javax.inject.Inject

// 只保留可见内容，旧服务器的确认、删除和上传状态均不可在新服务器重放。
internal fun resetRemoteState(db: SupportSQLiteDatabase,owner: String) {
    val args = arrayOf(owner)
    db.execSQL("DELETE FROM JournalCursor WHERE owner IN (?,?)",arrayOf(owner,"todo:$owner"))
    db.execSQL("DELETE FROM JournalDeletion WHERE owner=?",args)
    db.execSQL("DELETE FROM LocalTodo WHERE owner=? AND deleted=1",args)
    db.execSQL("DELETE FROM JournalPhoto WHERE owner=?",args)
    for (table in listOf("JournalEntry","LocalTodo")) {
        val clearId = if (table == "LocalTodo") ",serverId=NULL" else ""
        db.execSQL("""UPDATE $table SET version=0, sending=NULL, problem=NULL,
            operation='import:'||lower(hex(randomblob(16))) $clearId WHERE owner=?""",args)
    }
}

data class MergePreview(
    val owner: String,val server: String,val account: String,val generation: String?,
    val localDiaries: Int,val localTodos: Int,val localPhotos: Int,
    val remoteDiaries: Int,val remoteTodos: Int,val remotePhotos: Int,
    val same: Int,val conflicts: Int,val fingerprint: String,
    val diaryEpoch: String,val diarySeq: Long,val todoEpoch: String,val todoSeq: Long
)

private data class LocalStats(val digest: String,val diaries: Int,val todos: Int,val photos: Int)

private suspend fun JournalStore.stats(owner: String): LocalStats = database.withTransaction {
    var diaries = 0
    var todos = 0
    var photos = 0
    val digest = SnapshotRows.write(database.openHelper.writableDatabase,owner,null) { row ->
        when (row.table) {
            "JournalEntry" -> {
                diaries++
                photos += parse(checkNotNull(row.get("body"))).imageUrls.orEmpty().size
            }
            "LocalTodo" -> if (row.get("deleted") == "0") todos++
        }
    }
    LocalStats(digest,diaries,todos,photos)
}

class ServerTransfer @Inject constructor(
    private val app: AppRepositoryLocalImpl, private val store: JournalStore,
    private val sync: JournalSync, private val snapshots: LocalSnapshots
) {
    suspend fun pair(code: String,address: String) = sync.pair(app,code,address)

    suspend fun disconnect(): Boolean = withContext(Dispatchers.IO) {
        val before = checkNotNull(app.binding())
        val owner = store.owner()
        val prior = app.session()
        snapshots.detach(owner,app,before)
        // 本机已安全解绑，即使旧服务不可用也允许继续离线使用。
        if (prior == null) return@withContext false
        try {
            deviceApi(prior.server).revoke("Bearer " + prior.token).required()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { false }
    }

    suspend fun preview(): MergePreview = withContext(Dispatchers.IO) {
        val owner = store.owner()
        check(sync.isPaused(owner)) { "同步状态已变化" }
        val session = store.session()
        val generation = store.generation()
        val api = sync.api(session)
        val local = store.stats(owner)
        var diaries = 0
        var todos = 0
        var photos = 0
        var same = 0
        var conflicts = 0
        var seq = 0L
        var epoch = ""
        do {
            sync.verifyNetwork(owner)
            val page = api.changes(seq,epoch).required()
            check(epoch.isEmpty() || page.epoch == epoch) { "服务器已重置，请重新预览" }
            epoch = page.epoch
            check(!page.more || page.changes.isNotEmpty())
            for (change in page.changes) {
                check(change.seq > seq)
                seq = change.seq
                if (!change.deleted) {
                    diaries++
                    photos += change.body.imageUrls.orEmpty().size
                }
                val row = store.dao.find(owner,change.body.diaryId) ?: continue
                if (!change.deleted && store.parse(row.body) == change.body) same++ else conflicts++
            }
        } while (page.more)
        var todoSeq = 0L
        var todoEpoch = ""
        do {
            sync.verifyNetwork(owner)
            val page = api.todos(todoSeq,todoEpoch).required()
            check(todoEpoch.isEmpty() || page.epoch == todoEpoch) { "服务器已重置，请重新预览" }
            todoEpoch = page.epoch
            check(!page.more || page.changes.isNotEmpty())
            for (change in page.changes) {
                check(change.seq > todoSeq)
                todoSeq = change.seq
                if (!change.deleted) todos++
                val row = store.database.todos().find(owner,change.clientId) ?: continue
                if (row.deleted) continue
                if (change.local(owner)?.item()?.sameContent(row.item()) == true) same++ else conflicts++
            }
        } while (page.more)
        check(store.generation() == generation && store.stats(owner) == local) { "数据已变化，请重新预览" }
        MergePreview(owner,session.server,session.remoteOwner,generation,local.diaries,local.todos,local.photos,
            diaries,todos,photos,same,conflicts,local.digest,epoch,seq,todoEpoch,todoSeq)
    }

    suspend fun confirm(plan: MergePreview) = withContext(Dispatchers.IO) {
        val session = store.session()
        check(session.server == plan.server && session.remoteOwner == plan.account &&
            store.generation() == plan.generation) { "服务器已变化，请重新预览" }
        val api = sync.api(session)
        val diary = api.changes(plan.diarySeq,plan.diaryEpoch).required()
        val todo = api.todos(plan.todoSeq,plan.todoEpoch).required()
        check(diary.epoch == plan.diaryEpoch && todo.epoch == plan.todoEpoch &&
            diary.changes.isEmpty() && todo.changes.isEmpty()) { "服务器内容已变化，请重新预览" }
        snapshots.confirmMerge(plan)
    }
}
