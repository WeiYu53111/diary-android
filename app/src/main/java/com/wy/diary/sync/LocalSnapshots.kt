package com.wy.diary.sync

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import androidx.work.*
import com.wy.diary.DiaryApplication
import com.wy.diary.data.repository.AppRepositoryLocalImpl
import com.wy.diary.data.repository.ServerBinding
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.*
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class LocalSnapshot(val owner: String,val id: String,val time: Long,val reason: String,
    val diaries: Int,val todos: Int,val drafts: Int,val photos: Int,val missing: Int) {
    fun day(): LocalDate = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()
}

internal data class Manifest(val info: LocalSnapshot,val schema: Int,val dataHash: String,val objects: Map<String,String>,val generation: String? = null)

@Singleton
class LocalSnapshots @Inject constructor(private val store: JournalStore,private val sync: JournalSync) {
    private val lock = Mutex()
    private val gson get() = store.gson
    val changes = MutableStateFlow(0)
    val damaged get() = store.protection.damaged
    val accounts get() = store.accounts

    val failedOwner = MutableStateFlow("")

    fun schedule() {
        // 周期任务可能在登录前运行，应用重开及切换账号时补一次检查。
        store.scope.launch {
            accounts.collect { owner ->
                if (owner.isNotBlank()) {
                    val work = OneTimeWorkRequestBuilder<LocalBackupWorker>()
                        .setInitialDelay(30,TimeUnit.SECONDS).build()
                    WorkManager.getInstance(store.context).enqueueUniqueWork("snapshot-on-open",ExistingWorkPolicy.KEEP,work)
                }
            }
        }
        val job = PeriodicWorkRequestBuilder<LocalBackupWorker>(24,TimeUnit.HOURS).build()
        WorkManager.getInstance(store.context).enqueueUniquePeriodicWork("local-snapshot-v1",ExistingPeriodicWorkPolicy.KEEP,job)
    }

    private fun root(owner: String): File {
        require(owner.matches(Regex("[a-f0-9]{64}")))
        return File(store.context.noBackupFilesDir,"snapshots/$owner")
    }

    private fun folder(info: LocalSnapshot): File {
        require(UUID.fromString(info.id).toString() == info.id)
        return File(root(info.owner),info.id)
    }

    private fun blob(owner: String,hash: String): File {
        require(hash.matches(Regex("[a-f0-9]{64}")))
        return File(root(owner),"photos/$hash")
    }

    private fun read(dir: File,owner: String): Manifest {
        val index = File(dir,"index.json")
        check(index.sha256() == File(dir,"checksum").readText()) { "快照清单校验失败" }
        val result = gson.fromJson(index.readText(),Manifest::class.java)
        require(result.info.owner == owner && result.info.id == dir.name && result.schema == 2)
        return result
    }

    private fun directories(owner: String) = root(owner).listFiles().orEmpty().filter {
        it.isDirectory && it.name.length == 36 && !it.name.startsWith(".")
    }

    suspend fun list(owner: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            store.verify(owner)
            directories(owner).mapNotNull { runCatching { read(it,owner).info }.getOrNull() }
                .sortedByDescending { it.time }
        }
    }

    private fun validate(info: LocalSnapshot): Manifest {
        val dir = folder(info)
        val snapshot = read(dir,info.owner)
        check(snapshot.info == info && File(dir,"rows.jsonl").sha256() == snapshot.dataHash) { "快照数据校验失败" }
        for (hash in snapshot.objects.values.toSet()) {
            val photo = blob(info.owner,hash)
            check(photo.isFile && photo.sha256() == hash) { "备份照片缺失或损坏，已停止恢复" }
        }
        return snapshot
    }

    private suspend fun capture(owner: String,reason: String): Manifest {
        store.verify(owner)
        check(!damaged.value) { "数据库异常，请先恢复" }
        val id = UUID.randomUUID().toString()
        val temp = File(root(owner),".$id")
        check(temp.mkdirs())
        try {
            val names = mutableSetOf<String>()
            val expected = mutableMapOf<String,String>()
            var diaries = 0
            var todos = 0
            var drafts = 0
            val rows = File(temp,"rows.jsonl")
            val db = store.database
            val digest = db.withTransaction {
                SnapshotRows.write(db.openHelper.writableDatabase,owner,rows) { row ->
                    when (row.table) {
                        "JournalEntry" -> diaries++
                        "LocalTodo" -> if (row.get("deleted") == "0") todos++
                        "JournalDraft" -> drafts++
                        "MediaDigest" -> expected[checkNotNull(row.get("name"))] = checkNotNull(row.get("hash"))
                    }
                    if (row.table in listOf("JournalEntry","JournalDraft","JournalDeletion")) {
                        names.addAll(store.parse(checkNotNull(row.get("body"))).imageUrls.orEmpty())
                        row.get("sending")?.let { names.addAll(gson.fromJson(it,JournalWrite::class.java).body.imageUrls.orEmpty()) }
                    }
                }
            }
            check(rows.sha256() == digest)
            val objects = mutableMapOf<String,String>()
            val verified = mutableSetOf<String>()
            for (name in names) {
                currentCoroutineContext().ensureActive()
                val file = store.media.file(owner,name)
                val hash = expected[name] ?: if (file.isFile && file.length() > 0) file.sha256() else continue
                val target = blob(owner,hash)
                if (verified.add(hash)) {
                    if (!target.isFile || target.sha256() != hash) {
                        if (!file.isFile || file.length() == 0L || file.sha256() != hash) {
                            verified.remove(hash)
                            continue
                        }
                        store.media.persist(file.inputStream(),target,hash)
                        check(target.sha256() == hash)
                    }
                }
                objects[name] = hash
            }
            val info = LocalSnapshot(owner,id,System.currentTimeMillis(),reason,diaries,todos,drafts,
                objects.size,names.size - objects.size)
            val result = Manifest(info,2,digest,objects,store.generation())
            val index = File(temp,"index.json")
            index.durableText(gson.toJson(result))
            check(gson.fromJson(index.readText(),Manifest::class.java) == result)
            File(temp,"checksum").durableText(index.sha256())
            store.verify(owner)
            check(temp.renameTo(folder(info)))
            changes.value++
            return result
        } finally {
            if (temp.exists()) temp.deleteRecursively()
        }
    }

    private fun prune(owner: String) {
        // 有清单无法识别时不做垃圾回收，防止误删仍被引用的照片。
        val all = directories(owner).map { read(it,owner) }.sortedByDescending { it.info.time }
        val keep = all.filter { !it.info.day().isBefore(LocalDate.now().minusDays(6)) }.toMutableList()
        all.firstOrNull { it.info.missing == 0 }?.let { if (it !in keep) keep.add(it) }
        for (old in all - keep.toSet()) if (!folder(old.info).deleteRecursively()) return
        val used = keep.flatMap { it.objects.values }.toSet()
        File(root(owner),"photos").listFiles()?.filter { it.isFile && it.name !in used }?.forEach { it.delete() }
    }

    suspend fun save(owner: String,reason: String = "手动备份",daily: Boolean = false) = withContext(Dispatchers.IO) {
        lock.withLock {
            store.verify(owner)
            if (daily && directories(owner).any { dir ->
                runCatching { read(dir,owner).info }.getOrNull()?.let {
                    it.day() == LocalDate.now() && it.reason == "自动备份" && it.missing == 0
                } == true
            }) return@withLock null
            val result = sync.local { capture(owner,reason) }
            runCatching { prune(owner) }
            result.info
        }
    }

    internal suspend fun detach(owner: String,app: AppRepositoryLocalImpl,prior: ServerBinding) {
        lock.withLock {
            sync.local {
                check(app.binding() == prior) { "服务器已变化" }
                val snapshot = capture(owner,"解绑前保护")
                sync.pause(owner)
                store.database.withTransaction {
                    val db = store.database.openHelper.writableDatabase
                    check(SnapshotRows.write(db,owner,null) == snapshot.dataHash) { "本机有新修改，请重试" }
                    resetRemoteState(db,owner)
                }
                app.clearBinding(prior)
                sync.resetSuccess(owner)
            }
        }
    }

    internal suspend fun confirmMerge(plan: MergePreview) {
        lock.withLock {
            sync.local {
                val session = store.session()
                val owner = plan.owner
                check(sync.isPaused(owner) && store.generation() == plan.generation &&
                    session.server == plan.server && session.remoteOwner == plan.account) { "绑定已变化，请重新预览" }
                val before = capture(owner,"合并前保护")
                check(before.dataHash == plan.fingerprint) { "本机内容已变化，请重新预览" }
                store.database.withTransaction {
                    val sql = store.database.openHelper.writableDatabase
                    check(SnapshotRows.write(sql,owner,null) == plan.fingerprint) { "本机内容已变化，请重新预览" }
                    // 首次上传前按 ID 对账，已冻结的请求仍按原幂等键处理。
                    for (table in listOf("JournalEntry","LocalTodo")) {
                        sql.execSQL("""UPDATE $table SET operation='import:'||lower(hex(randomblob(16)))
                            WHERE owner=? AND version=0 AND operation IS NOT NULL
                            AND sending IS NULL AND problem IS NULL""",arrayOf(owner))
                    }
                }
                sync.resume(owner)
            }
        }
    }

    fun extraDrafts(owner: String) = store.dao.extraDrafts(owner)

    internal suspend fun importArchive(preview: ImportPreview,replace: Boolean) = withContext(Dispatchers.IO) {
        lock.withLock {
            sync.local {
                val owner = preview.target
                val guest = preview.guest
                check(store.importTarget() == (owner to guest)) { "账号已变化，请重新选择文件" }
                check(!damaged.value) { "请先处理本机数据库异常" }
                val before = if (!guest) capture(owner,"导入前保护") else null
                val merge = ArchiveMerge(store,owner,preview.archive)
                val paused = sync.isPaused(owner)
                sync.pause(owner)
                try {
                    val db = store.database
                    db.withTransaction {
                        if (guest) check(!store.dao.hasData(owner)) { "本机已有数据，请先登录后再合并" }
                        val sql = db.openHelper.writableDatabase
                        if (before != null) check(SnapshotRows.write(sql,owner,null) == before.dataHash) {
                            "本机内容已变化，请重新导入"
                        }
                        if (replace) SnapshotRows.clear(sql,owner)
                        merge.apply()
                        check(store.importTarget() == (owner to guest)) { "账号已变化，已取消导入" }
                    }
                } catch (e: Exception) {
                    if (e !is CancellationException) {
                        merge.rollbackFiles()
                        if (!paused) sync.resume(owner)
                    }
                    throw e
                }
                if (guest) store.openOfflineSpace()
                sync.resetSuccess(owner)
                changes.value++
            }
        }
        sync.request()
    }

    suspend fun export(info: LocalSnapshot,uri: Uri) = withContext(Dispatchers.IO) {
        lock.withLock {
            store.verify(info.owner)
            val data = validate(info)
            ZipOutputStream(checkNotNull(store.context.contentResolver.openOutputStream(uri,"w")).buffered()).use { out ->
                fun add(file: File,path: String) {
                    out.putNextEntry(ZipEntry(path))
                    file.inputStream().use { it.copyTo(out) }
                    out.closeEntry()
                }
                for (name in listOf("index.json","checksum","rows.jsonl")) add(File(folder(info),name),name)
                for (hash in data.objects.values.toSet()) add(blob(info.owner,hash),"photos/$hash")
            }
        }
    }

    suspend fun restore(owner: String,info: LocalSnapshot?) = withContext(Dispatchers.IO) {
        lock.withLock {
            sync.local {
                store.verify(owner)
                val broken = damaged.value
                require(info?.owner == owner || (broken && info == null))
                val data = info?.let { validate(it) }
                val before = if (!broken) capture(owner,"恢复前保护") else null
                if (data != null) {
                    for ((name,hash) in data.objects) {
                        currentCoroutineContext().ensureActive()
                        val target = store.media.file(owner,name)
                        if (target.isFile) {
                            if (target.sha256() == hash) continue
                            // 原件应不可变。保留校验不一致的文件以便人工核对。
                            val saved = File(root(owner),"quarantine/${UUID.randomUUID()}-$name")
                            check(saved.parentFile!!.isDirectory || saved.parentFile!!.mkdirs())
                            target.copyTo(saved)
                            check(saved.sha256() == target.sha256())
                        }
                        store.media.persist(blob(owner,hash).inputStream(),target,hash)
                        check(target.sha256() == hash)
                    }
                }
                store.verify(owner)
                val differentServer = data != null && data.generation != store.generation()
                if (differentServer) sync.pause(owner)
                suspend fun load(db: AppDatabase) {
                    db.withTransaction {
                        val sql = db.openHelper.writableDatabase
                        if (before != null) check(SnapshotRows.write(sql,owner,null) == before.dataHash) {
                            "备份期间本机内容有变化，已停止恢复"
                        }
                        if (data != null) SnapshotRows.restore(sql,owner,File(folder(data.info),"rows.jsonl"))
                        if (differentServer) resetRemoteState(sql,owner)
                    }
                }
                if (broken) store.protection.rebuild { load(it) } else load(store.database)
                sync.resetSuccess(owner)
                changes.value++
            }
        }
        sync.request(reconnected = true)
    }
}

class LocalBackupWorker(context: Context,params: WorkerParameters) : CoroutineWorker(context,params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as DiaryApplication
        val service = app.snapshots
        var owner = ""
        return try {
            owner = service.accounts.first()
            if (owner.isNotEmpty() && !service.damaged.value) service.save(owner,"自动备份",daily = true)
            service.failedOwner.value = ""
            Result.success()
        } catch (e: CancellationException) { throw e }
          catch (_: Exception) { service.failedOwner.value = owner; Result.retry() }
    }
}
