package com.wy.diary.sync

import com.wy.diary.data.model.*
import java.io.File
import java.util.UUID

internal const val IMPORT_PREFIX = "import:"
internal fun portableId(target: String,source: String,key: String) =
    UUID.nameUUIDFromBytes("diary-zip-v2|$target|$source|$key".toByteArray()).toString()

internal const val EXTRA_DRAFT = "zip:"
internal fun TodoItem.sameContent(other: TodoItem) =
    copy(createTime = other.createTime,updateTime = other.updateTime) == other

// 仅在目标账号的事务中调用。永远不导入外部 SQL、版本、操作、游标或删除指令。
internal class ArchiveMerge(
    private val store: JournalStore, private val owner: String,private val archive: PortableArchive
) {
    private val dao get() = store.dao
    private val todos get() = store.database.todos()
    private val sameOwner = archive.info.owner == owner
    private val ids = mutableMapOf<String,String>()
    private val files = mutableListOf<File>()
    private val planned = mutableMapOf<String,String>()
    private val written = mutableSetOf<String>()
    private val removed = mutableSetOf<String>()
    private val reserved = mutableSetOf<String>()
    private fun stable(key: String) = portableId(owner,archive.info.owner,key)
    private fun original(kind: String,id: String) =
        if (sameOwner && runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)) id
        else stable("$kind|$id")

    private fun photos(record: DiaryRecord,id: String): DiaryRecord {
        val names = record.imageUrls.orEmpty().mapNotNull { name ->
            val hash = archive.manifest.objects[name] ?: return@mapNotNull null
            val suffix = stable("photo|$name|$hash")
            val fresh = "${name.take(4)}_${id}_$suffix.${name.substringAfterLast('.')}"
            val original = store.media.file(owner,name)
            val destName = if (sameOwner && record.diaryId == id &&
                (!original.exists() || original.sha256() == hash)) name else fresh
            val plannedHash = planned.put(destName,hash)
            check(plannedHash == null || plannedHash == hash) { "备份包含冲突的照片文件" }
            destName
        }
        return record.copy(diaryId = id,imageUrls = names)
    }

    // 先决定冲突副本的最终 ID，再写入文件，避免留下无人引用的原图。
    private suspend fun persistPhotos(item: DiaryRecord) {
        for (name in item.imageUrls.orEmpty()) {
            if (!written.add(name)) continue
            val hash = checkNotNull(planned[name])
            val dest = store.media.file(owner,name)
            if (!dest.exists()) {
                store.media.persist(File(archive.folder,hash).inputStream(),dest,hash)
                files.add(dest)
            } else check(dest.sha256() == hash) { "同名照片不一致，已停止恢复" }
            store.media.remember(owner,name)
        }
    }

    private suspend fun diary(input: DiaryRecord) {
        var id = if (sameOwner && input.diaryId.matches(Regex("[A-Za-z0-9_-]{1,64}")))
            input.diaryId else original("entry",input.diaryId)
        val alias = stable("entry|${input.diaryId}")
        if (id == input.diaryId && dao.find(owner,id) == null && dao.find(owner,alias) != null) id = alias
        var item = photos(input,id)
        var copy = 0
        while (true) {
            val prior = dao.find(owner,id)
            if (prior == null && id !in removed && id !in reserved && dao.draft(owner,id) == null) {
                dao.put(JournalEntry(owner,id,item.logTime.orEmpty(),item.createTime.orEmpty(),
                    store.gson.toJson(item),operation = IMPORT_PREFIX + UUID.randomUUID()))
                break
            }
            if (prior != null && store.parse(prior.body) == item) break
            check(++copy <= 100)
            id = stable("entry-copy|$copy|${store.gson.toJson(input)}")
            item = photos(input,id)
        }
        persistPhotos(item)
        ids[input.diaryId] = id
    }

    private suspend fun draft(input: DiaryRecord,slot: String) {
        val parent = ids[input.diaryId]
        var target = if (slot.isEmpty()) "" else parent ?: EXTRA_DRAFT + stable("slot|$slot")
        var id = if (target == parent) checkNotNull(parent) else original("draft",input.diaryId)
        if (target != parent && (dao.find(owner,id) != null || id in removed))
            id = stable("orphan|$slot|${input.diaryId}")
        var copy = 0
        while (true) {
            val item = photos(input,id)
            val existing = dao.draft(owner,target)
            if (existing != null && store.parse(existing.body) == item) return persistPhotos(item)
            if (existing == null && (target == parent || (dao.find(owner,id) == null && id !in removed && id !in reserved))) {
                persistPhotos(item)
                dao.put(JournalDraft(owner,target,store.gson.toJson(item)))
                reserved.add(id)
                return
            }
            check(++copy <= 100)
            id = stable("draft-copy|$copy|$slot|${store.gson.toJson(input)}")
            target = EXTRA_DRAFT + id
        }
    }

    private suspend fun todo(input: TodoItem) {
        var id = original("todo",input.todoId)
        val source = input.sourceDiaryId?.let(ids::get)
        val item = input.copy(sourceDiaryId = source,sourceType = when {
            source == null -> "MANUAL"
            sameOwner && input.sourceType == "AI" -> "AI"
            else -> "DIARY"
        })
        var copy = 0
        while (true) {
            val prior = todos.find(owner,id)
            val next = item.copy(todoId = id)
            if (prior == null) {
                todos.put(LocalTodo.from(owner,next).copy(operation = IMPORT_PREFIX + UUID.randomUUID()))
                return
            }
            if (!prior.deleted && prior.item().sameContent(next)) return
            check(++copy <= 100)
            id = stable("todo-copy|$copy|${store.gson.toJson(input)}")
        }
    }

    suspend fun apply() {
        removed.addAll(dao.deletions(owner).map { it.id })
        // 导出中的表顺序不参与信任判断。先确定原日记的新标识，再恢复引用。
        archive.rows { row -> if (row.slot == null) row.diary?.let { diary(it) } }
        archive.rows { row ->
            row.slot?.let { draft(checkNotNull(row.diary),it) }
            row.todo?.let { todo(it) }
        }
    }

    fun rollbackFiles() { files.forEach { it.delete() } }
}
