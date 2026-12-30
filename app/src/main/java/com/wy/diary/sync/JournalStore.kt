package com.wy.diary.sync

import android.content.Context
import androidx.datastore.preferences.core.*
import com.wy.diary.util.userDataStore
import android.net.Uri
import androidx.room.Room
import androidx.room.withTransaction
import com.google.gson.Gson
import com.wy.diary.data.model.*
import com.wy.diary.data.remote.RetrofitClient
import com.wy.diary.data.repository.AppRepository
import com.wy.diary.data.repository.accountKey
import com.wy.diary.util.toDiaryItem
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.*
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
    val database by lazy {
        Room.databaseBuilder(context,JournalDatabase::class.java,"journal-v1.db").build()
    }
    val dao get() = database.journal()
    val gson = Gson()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val accounts = context.userDataStore.data.map {
        val token = it[stringPreferencesKey("user_token")].orEmpty()
        if (it[booleanPreferencesKey("login")] == true && token.isNotBlank()) key(token) else ""
    }.distinctUntilChanged()

    suspend fun token(): String {
        check(app.getLoginStatus()) { "请先登录" }
        return app.getToken().also { check(it.isNotBlank()) { "请先登录" } }
    }
    fun key(token: String) = accountKey(RetrofitClient.BASE_URL,token)
    suspend fun owner() = key(token())
    suspend fun verify(owner: String) { check(owner == owner()) { "账号已切换" } }

    fun file(owner: String, name: String): File {
        require(name.matches(Regex("[0-9]{4}[A-Za-z0-9_-]{1,190}\\.[a-zA-Z0-9]{1,8}")))
        return File(context.noBackupFilesDir, "journal/$owner/$name")
    }

    fun persist(input: InputStream, dest: File) {
        input.use { source ->
            val parent = checkNotNull(dest.parentFile)
            parent.mkdirs()
            val part = File.createTempFile("part-", ".tmp", parent)
            try {
                FileOutputStream(part).use { stream ->
                    val buffer = ByteArray(65536)
                    var total = 0L
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        check(total <= 50L * 1024 * 1024) { "照片超过 50 MB" }
                        stream.write(buffer,0,count)
                    }
                    check(total > 0)
                    stream.fd.sync()
                }
                check(part.renameTo(dest))
            } finally { part.delete() }
        }
    }

    suspend fun importPhoto(owner: String, id: String, year: String, uri: Uri): Uri = withContext(Dispatchers.IO) {
        verify(owner)
        val resolver = context.contentResolver
        val ext = when (resolver.getType(uri)) {
            "image/jpeg", null -> "jpg"
            "image/png" -> "png"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            "image/heic", "image/heif" -> "heic"
            "image/avif" -> "avif"
            "image/bmp" -> "bmp"
            else -> error("不支持该照片格式")
        }
        val dest = file(owner,"${year}_${id}_${UUID.randomUUID()}.$ext")
        persist(checkNotNull(resolver.openInputStream(uri)),dest)
        Uri.fromFile(dest)
    }

    fun parse(text: String) = gson.fromJson(text,DiaryRecord::class.java)

    fun item(entry: JournalEntry): DiaryItem {
        val row = parse(entry.body)
        val paths = row.imageUrls.orEmpty().mapNotNull { name ->
            val dest = runCatching { file(entry.owner,name) }.getOrNull()
            dest?.takeIf { it.isFile }?.let { Uri.fromFile(it).toString() }
        }
        return row.copy(imageUrls = paths).toDiaryItem().copy(
            pendingSync = entry.operation != null,
            syncLabel = entry.problem ?: when {
                entry.operation != null -> "等待同步"
                paths.size < row.imageUrls.orEmpty().size -> "照片待下载"
                else -> null
            })
    }

    suspend fun save(owner: String, slot: String, record: DiaryRecord) = withContext(Dispatchers.IO) {
        verify(owner)
        check(record.imageUrls.orEmpty().all { file(owner,it).isFile }) { "照片文件缺失" }
        database.withTransaction {
            val prior = dao.find(owner,record.diaryId)
            if (slot.isNotEmpty()) check(prior != null) { "日记已删除" }
            val row = prior ?: JournalEntry(owner,record.diaryId,record.logTime!!,record.createTime!!,"")
            dao.put(row.copy(body = gson.toJson(record), operation = UUID.randomUUID().toString(), problem = null))
            dao.discard(owner,slot)
        }
    }

    suspend fun merge(owner: String, page: JournalPage) {
        database.withTransaction {
            val previous = dao.cursor(owner)
            val reset = previous != null && previous.epoch != page.epoch
            if (reset) dao.resetSynced(owner)
            var cursor = if (reset) 0L else previous?.seq ?: 0L
            for (change in page.changes) {
                check(change.seq > cursor)
                cursor = change.seq
                val record = change.body
                val id = record.diaryId
                val local = dao.find(owner,id)
                if (local?.operation != null) {
                    if (change.deleted) dao.problem(owner,id,"服务器已删除，本机内容已保留")
                    continue
                }
                if (local != null && local.version > change.seq) continue
                dao.removePhotos(owner,id)
                if (change.deleted) {
                    dao.remove(owner,id)
                    continue
                }
                dao.put(JournalEntry(owner,id,record.logTime.orEmpty(),record.createTime.orEmpty(),
                    gson.toJson(record),change.seq))
                for (name in record.imageUrls.orEmpty()) {
                    val dest = runCatching { file(owner,name) }.getOrNull() ?: continue
                    dao.put(JournalPhoto(owner,name,id,dest.isFile))
                }
            }
            dao.put(JournalCursor(owner,page.epoch,cursor))
        }
    }
}
