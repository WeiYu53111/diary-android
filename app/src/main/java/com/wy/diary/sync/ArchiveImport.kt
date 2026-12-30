package com.wy.diary.sync

import android.net.Uri
import androidx.room.withTransaction
import com.wy.diary.data.repository.required
import com.wy.diary.data.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.io.File
import java.util.UUID
import javax.inject.Inject

class ImportPreview internal constructor(
    internal val archive: PortableArchive,internal val target: String,val guest: Boolean
) {
    val info get() = archive.info
    val differentAccount get() = target != info.owner
    fun discard() { archive.folder.deleteRecursively() }
}

class ArchiveImport @Inject constructor(private val store: JournalStore,private val snapshots: LocalSnapshots) {
    suspend fun preview(uri: Uri) = withContext(Dispatchers.IO) {
        val (owner,guest) = store.importTarget()
        val dir = File(store.context.cacheDir,"diary-zip-${UUID.randomUUID()}")
        check(dir.mkdir())
        try {
            val input = checkNotNull(store.context.contentResolver.openInputStream(uri)) { "无法读取所选文件" }
            val archive = PortableArchive.unpack(input,dir)
            ImportPreview(archive,owner,guest)
        } catch (e: Throwable) {
            dir.deleteRecursively()
            throw e
        }
    }

    suspend fun apply(preview: ImportPreview,replace: Boolean) = snapshots.importArchive(preview,replace)
}

// 首次同步导入记录时只查询服务端现状。已有同一记录时不使用归档携带的版本号写回。
internal suspend fun JournalStore.reconcileDiary(owner: String,row: JournalEntry,api: JournalApi) {
    val remote = try { api.currentDiary(row.id).required() }
        catch (e: HttpException) { if (e.code() == 404) null else throw e }
    database.withTransaction {
        if (dao.find(owner,row.id)?.operation != row.operation) return@withTransaction
        when {
            remote == null -> prepareImportedDiary(row)
            remote.deleted -> dao.problem(owner,row.id,DIARY_REMOVED)
            remote.body == parse(row.body) -> insertRemote(owner,remote)
            else -> dao.problem(owner,row.id,DIARY_CONFLICT)
        }
    }
}

internal suspend fun JournalStore.reconcileTodo(owner: String,row: LocalTodo,api: JournalApi) {
    val remote = try { api.currentTodo(row.id).required() }
        catch (e: HttpException) { if (e.code() == 404) null else throw e }
    database.withTransaction {
        val todos = database.todos()
        if (todos.find(owner,row.id)?.operation != row.operation) return@withTransaction
        val server = remote?.local(owner)
        when {
            remote == null -> todos.put(row.copy(operation = UUID.randomUUID().toString()))
            server != null && server.item().sameContent(row.item()) -> todos.put(server)
            else -> todos.put(row.copy(problem = TODO_CONFLICT))
        }
    }
}

// 历史日记可能使用短 ID。仅在服务端确认不存在时改用新接口接受的 UUID。
internal suspend fun JournalStore.prepareImportedDiary(row: JournalEntry) {
    val owner = row.owner
    val old = row.id
    val id = if (runCatching { UUID.fromString(old).toString() == old }.getOrDefault(false))
        old else portableId(owner,owner,"entry|$old")
    val copied = mutableMapOf<String,String>()
    suspend fun convert(body: String): String {
        val record = parse(body)
        val photos = record.imageUrls.orEmpty().map { name ->
            val prefix = "${name.take(4)}_${id}_"
            if (name.startsWith(prefix)) return@map name
            copied[name]?.let { return@map it }
            check(media.intact(owner,name,true)) { "本地照片缺失或损坏" }
            val hash = media.file(owner,name).sha256()
            val suffix = portableId(owner,owner,"photo|$name|$hash")
            val next = "$prefix$suffix.${name.substringAfterLast('.')}"
            val target = media.file(owner,next)
            if (target.exists()) check(target.sha256() == hash)
            else media.persist(media.file(owner,name).inputStream(),target,hash)
            media.remember(owner,next)
            copied[name] = next
            next
        }
        return gson.toJson(record.copy(diaryId = id,imageUrls = photos))
    }
    if (id != old) {
        check(dao.find(owner,id) == null && dao.draft(owner,id) == null && dao.deletions(owner).none { it.id == id })
        check(dao.replacePending(owner,old,checkNotNull(row.operation)) == 1)
        dao.removePhotos(owner,old)
        val todoDao = database.todos()
        for (key in todoDao.pending(owner)) {
            val task = todoDao.find(owner,key) ?: continue
            val item = task.item()
            if (item.sourceDiaryId == old && task.version == 0L && task.sending == null) {
                todoDao.put(task.copy(body = gson.toJson(item.copy(sourceDiaryId = id))))
            }
        }
    }
    dao.draft(owner,old)?.let {
        dao.discard(owner,old)
        dao.put(JournalDraft(owner,id,convert(it.body)))
    }
    dao.put(row.copy(id = id,body = convert(row.body),operation = UUID.randomUUID().toString()))
}
