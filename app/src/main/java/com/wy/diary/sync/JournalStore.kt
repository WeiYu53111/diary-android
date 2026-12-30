package com.wy.diary.sync

import android.content.Context
import androidx.datastore.preferences.core.*
import com.wy.diary.util.userDataStore
import android.net.Uri
import androidx.room.withTransaction
import com.google.gson.Gson
import com.wy.diary.data.model.*
import com.wy.diary.data.remote.RetrofitClient
import com.wy.diary.data.repository.*
import com.wy.diary.util.toDiaryItem
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

internal fun JournalEntry.acknowledge(write: JournalWrite, seq: Long) = copy(
    version = seq, sending = null, problem = null,
    operation = operation.takeUnless { it == write.operation }
)

@Singleton
class JournalStore @Inject constructor(
    @ApplicationContext val context: Context,
    private val app: AppRepository
) {
    val protection = ProtectedDatabase(context)
    val database get() = protection.database
    val dao get() = database.journal()
    val gson = Gson()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val profiles = context.userDataStore.profiles(RetrofitClient.BASE_URL)
    val accounts = profiles.map { if (it.active) it.storageKey else "" }
        .catch { error ->
            // 后台调度遇到无法读取的身份时保持关闭，前台通过 owner() 报告错误。
            if (error is java.io.IOException || error is IllegalStateException || error is IllegalArgumentException)
                emit("") else throw error
        }.distinctUntilChanged()

    val bindingChanges = context.userDataStore.data
    suspend fun hasCredential() = app.getToken().isNotEmpty()

    suspend fun generation() = app.generation()
    suspend fun session() = checkNotNull(app.session()) { "请在同步管理中配对设备" }

    suspend fun owner() = app.localIdentity().also { check(it.isNotBlank()) { "请先打开本机空间" } }
    suspend fun verify(owner: String) { check(owner == owner()) { "本机空间已切换" } }

    suspend fun importTarget(): Pair<String,Boolean> {
        if (app.getLoginStatus()) return owner() to false
        val profile = profiles.first()
        return profile.storageKey to !profile.active
    }

    suspend fun openOfflineSpace() {
        context.userDataStore.edit { it.activateOffline(RetrofitClient.BASE_URL) }
    }

    val media = MediaRepository(this)

    fun parse(text: String) = gson.fromJson(text,DiaryRecord::class.java)

    fun item(entry: JournalEntry): DiaryItem {
        val row = parse(entry.body)
        val paths = row.imageUrls.orEmpty().mapNotNull { name ->
            val dest = runCatching { media.file(entry.owner,name) }.getOrNull()
            dest?.takeIf { it.isFile }?.let { Uri.fromFile(it).toString() }
        }
        return row.copy(imageUrls = paths).toDiaryItem().copy(
            pendingSync = entry.operation != null,
            canDiscardLocal = entry.operation != null && entry.version == 0L && entry.sending == null &&
                entry.problem == null,
            syncLabel = entry.problem ?: when {
                entry.operation != null -> "等待同步"
                paths.size < row.imageUrls.orEmpty().size -> "照片待下载"
                else -> null
            })
    }

    suspend fun save(owner: String, slot: String, record: DiaryRecord) = withContext(Dispatchers.IO) {
        verify(owner)
        check(record.imageUrls.orEmpty().all { media.file(owner,it).isFile }) { "照片文件缺失" }
        database.withTransaction {
            val prior = dao.find(owner,record.diaryId)
            if (slot.startsWith(EXTRA_DRAFT)) check(prior == null) { "日记已变化，请重新打开" }
            else if (slot.isNotEmpty()) check(prior != null) { "日记已删除" }
            val row = prior ?: JournalEntry(owner,record.diaryId,record.logTime!!,record.createTime!!,"")
            dao.put(row.copy(body = gson.toJson(record), operation = UUID.randomUUID().toString(), problem = null))
            dao.discard(owner,slot)
        }
    }

    suspend fun merge(owner: String, page: JournalPage) {
        val released = mutableListOf<String>()
        database.withTransaction {
            val previous = dao.cursor(owner)
            val reset = previous != null && previous.epoch != page.epoch
            if (reset) {
                dao.resetSynced(owner)
                dao.prunePhotos(owner)
            }
            var cursor = if (reset) 0L else previous?.seq ?: 0L
            val removed = dao.deletions(owner).map { it.id }.toSet()
            for (change in page.changes) {
                check(change.seq > cursor)
                cursor = change.seq
                val record = change.body
                val id = record.diaryId
                if (id in removed) continue
                val local = dao.find(owner,id)
                if (local?.operation != null) {
                    if (change.deleted) dao.problem(owner,id,DIARY_REMOVED)
                    continue
                }
                if (local != null && local.version > change.seq) continue
                dao.removePhotos(owner,id)
                if (change.deleted) {
                    if (local != null) released.addAll(parse(local.body).imageUrls.orEmpty())
                    dao.remove(owner,id)
                    continue
                }
                insertRemote(owner,change)
            }
            dao.put(JournalCursor(owner,page.epoch,cursor))
        }
        media.release(owner,released)
    }

    internal suspend fun insertRemote(owner: String,change: JournalChange) {
        val record = change.body
        val id = record.diaryId
        dao.put(JournalEntry(owner,id,record.logTime.orEmpty(),record.createTime.orEmpty(),
            gson.toJson(record),change.seq))
        for (name in record.imageUrls.orEmpty()) {
            val dest = runCatching { media.file(owner,name) }.getOrNull() ?: continue
            dao.put(JournalPhoto(owner,name,id,dest.isFile))
        }
    }
}
