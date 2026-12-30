package com.wy.diary.sync

import com.google.gson.Gson
import com.wy.diary.data.model.DiaryRecord
import com.wy.diary.data.model.TodoItem
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.*
import java.util.zip.ZipFile

private const val MB = 1024L * 1024
private val digestPattern = Regex("[a-f0-9]{64}")
private val photoPattern = Regex("[0-9]{4}[a-zA-Z0-9_-]{1,190}\\.(jpg|jpeg|png|gif|webp|bmp|heic|heif|avif)",RegexOption.IGNORE_CASE)

internal suspend fun InputStream.copyBounded(out: OutputStream,limit: Long): Long {
    var size = 0L
    val buffer = ByteArray(65536)
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = read(buffer)
        if (count < 0) break
        size += count
        require(size <= limit) { "备份超过大小限制" }
        out.write(buffer,0,count)
    }
    return size
}

internal data class PortableRow(val diary: DiaryRecord? = null,val slot: String? = null,val todo: TodoItem? = null)

// 外部文件不调用 SnapshotRows.restore。只识别当前版本的固定字段，重新构造业务对象。
internal class PortableArchive(val folder: File,val manifest: Manifest) {
    val info get() = manifest.info
    private val gson = Gson()
    private val fields = mapOf(
        "JournalEntry" to "owner id day created body version operation sending problem",
        "JournalDraft" to "owner slot body",
        "JournalDeletion" to "owner id base body",
        "JournalCursor" to "owner epoch seq",
        "JournalPhoto" to "owner name diary downloaded",
        "LocalTodo" to "owner id body search actionDay done completed priority created serverId version operation sending deleted problem",
        "MediaDigest" to "owner name size modified hash"
    ).mapValues { it.value.split(" ").toSet() }

    suspend fun rows(consume: suspend (PortableRow) -> Unit) {
        val seen = hashSetOf<String>()
        var entries = 0
        var tasks = 0
        var drafts = 0
        val file = File(folder,"rows.jsonl")
        check(file.sha256() == manifest.dataHash) { "备份数据校验失败" }
        file.bufferedReader().use { reader ->
            val buffer = CharArray(16384)
            val line = StringBuilder()
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = reader.read(buffer)
                if (n < 0) break
                for (i in 0 until n) {
                    if (buffer[i] != '\n') {
                        require(line.length < 2 * MB)
                        line.append(buffer[i])
                        continue
                    }
                    val row = gson.fromJson(line.toString(),SnapshotRow::class.java)
                    line.setLength(0)
                    val columns = requireNotNull(fields[row.table])
                    require(row.columns.size == columns.size && row.columns.toSet() == columns &&
                        row.values.size == columns.size)
                    require(row.get("owner") == info.owner ||
                        (row.table == "JournalCursor" && row.get("owner") == "todo:${info.owner}"))
                    if (row.table !in listOf("JournalEntry","JournalDraft","LocalTodo")) continue
                    val draft = row.table == "JournalDraft"
                    val key = requireNotNull(row.get(if (draft) "slot" else "id"))
                    require(key.length <= 200 && (draft || key.isNotBlank()) && seen.add(row.table + "/" + key))
                    require(seen.size <= 100000)
                    val raw = requireNotNull(row.get("body"))
                    require(raw.toByteArray().size <= MB)
                    if (row.table == "LocalTodo") {
                        if (row.get("deleted") == "1") continue
                        require(row.get("deleted") == "0")
                        val task = gson.fromJson(raw,TodoItem::class.java)
                        require(task.todoId == key && task.title.isNotBlank() && task.title.length <= 255 &&
                            task.status in listOf("PENDING","IN_PROGRESS","COMPLETED") &&
                            task.isCompleted == (task.status == "COMPLETED") &&
                            task.tags.all { it.length <= 65536 } && task.priority.ordinal >= 0)
                        requireNotNull(task.createTime)
                        requireNotNull(task.updateTime)
                        tasks++
                        consume(PortableRow(todo = task))
                    } else {
                        val record = gson.fromJson(raw,DiaryRecord::class.java)
                        require(record.diaryId.isNotBlank() && record.diaryId.length <= 200 &&
                            (draft || record.diaryId == key) && !record.logTime.isNullOrBlank() &&
                            record.imageUrls.orEmpty().all { photoPattern.matches(it) })
                        if (draft) drafts++ else entries++
                        consume(PortableRow(record,if (draft) key else null))
                    }
                }
            }
            require(line.isEmpty())
        }
        require(entries == info.diaries && tasks == info.todos && drafts == info.drafts)
    }

    companion object {
        suspend fun unpack(input: InputStream,folder: File): PortableArchive {
            val source = File(folder,"source.zip")
            input.use { src -> source.outputStream().use { src.copyBounded(it,2048 * MB) } }
            val archive = ZipFile(source).use { zip ->
                val names = hashSetOf<String>()
                val entries = zip.entries()
                var remaining = 4096 * MB
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val name = entry.name
                    require(!entry.isDirectory && names.add(name) && names.size <= 50003)
                    // 只将白名单中的文件写到新建的私有临时目录。
                    val (dest,limit) = when (name) {
                        "checksum" -> File(folder,name) to 64L
                        "index.json" -> File(folder,name) to 16 * MB
                        "rows.jsonl" -> File(folder,name) to 256 * MB
                        else -> {
                            check(name.startsWith("photos/") && digestPattern.matches(name.removePrefix("photos/"))) {
                                "不是本机备份 ZIP。旧版备份请使用服务器恢复入口"
                            }
                            File(folder,name.removePrefix("photos/")) to 50 * MB
                        }
                    }
                    require(entry.size in 0..minOf(limit,remaining))
                    val count = zip.getInputStream(entry).use { src ->
                        dest.outputStream().use { src.copyBounded(it,entry.size) }
                    }
                    require(count == entry.size)
                    remaining -= count
                    if (name.startsWith("photos/")) check(count > 0 && dest.sha256() == dest.name) {
                        "照片校验失败"
                    }
                }
                check(names.containsAll(listOf("checksum","index.json","rows.jsonl"))) { "缺少本机备份清单或数据" }
                val index = File(folder,"index.json")
                check(index.sha256() == File(folder,"checksum").readText()) { "清单校验失败" }
                val manifest = Gson().fromJson(index.readText(),Manifest::class.java)
                check(manifest.schema == 2) { "不支持此备份版本" }
                val info = manifest.info
                require(digestPattern.matches(info.owner) && info.photos == manifest.objects.size &&
                    info.missing >= 0 && manifest.objects.keys.all { photoPattern.matches(it) })
                val photos = manifest.objects.values.toSet()
                require(names.size == photos.size + 3 && photos.all { digestPattern.matches(it) && "photos/$it" in names })
                val archive = PortableArchive(folder,manifest)
                val referenced = hashSetOf<String>()
                archive.rows { referenced.addAll(it.diary?.imageUrls.orEmpty()) }
                require(referenced.count { it !in manifest.objects } <= info.missing)
                archive
            }
            source.delete()
            return archive
        }
    }
}
