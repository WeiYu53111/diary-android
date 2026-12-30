package com.wy.diary.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import androidx.room.withTransaction
import androidx.work.*
import com.wy.diary.DiaryApplication
import com.wy.diary.data.remote.RetrofitClient
import com.wy.diary.data.repository.required
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class JournalStatus(val owner: String = "", val text: String = "", val busy: Boolean = false, val shared: Boolean = true)

@Singleton
class JournalSync @Inject constructor(private val store: JournalStore, private val todos: TodoSyncHandler) {
    private val context get() = store.context
    private val dao get() = store.dao
    private val work get() = WorkManager.getInstance(context)
    private val preferences by lazy { context.getSharedPreferences("journal-sync",Context.MODE_PRIVATE) }
    private val lock = Mutex()
    @Volatile private var activeQueue = ""
    val status = MutableStateFlow(JournalStatus())
    val wifiOnly by lazy { MutableStateFlow(preferences.getBoolean("wifiOnly",false)) }

    internal suspend fun <T> local(action: suspend () -> T) = lock.withLock { action() }

    internal fun resetSuccess(owner: String) {
        preferences.edit().remove("success-$owner").apply()
        status.value = JournalStatus(owner,"恢复完成，等待同步")
    }

    private val scheduling = MutableStateFlow(0L)
    private val active = MutableStateFlow("")
    val enabledOwner = active.asStateFlow()

    fun isPaused(owner: String) = preferences.getBoolean("import-paused-$owner",false)
    internal fun pause(owner: String) {
        check(preferences.edit().putBoolean("import-paused-$owner",true).commit())
        scheduling.value++
    }
    suspend fun pair(app: com.wy.diary.data.repository.AppRepositoryLocalImpl,code: String,address: String) =
        withContext(Dispatchers.IO) {
            local {
                // 在发布首个有效凭据前暂停，防止后台任务抢先上传。
                if (app.session() == null) pause(store.importTarget().first)
                app.pair(code,address)
            }
        }

    suspend fun startOffline() = withContext(Dispatchers.IO) {
        local {
            val (owner, guest) = store.importTarget()
            check(guest) { "本机空间已经打开" }
            // 先暂停再公开本机空间，后续首次配对也不自动上传已有内容。
            pause(owner)
            store.openOfflineSpace()
            status.value = JournalStatus(owner,"仅本机 · 同步已暂停")
        }
    }

    fun resume(owner: String) {
        preferences.edit().remove("import-paused-$owner").apply()
        scheduling.value++
    }

    fun lastSuccess(owner: String) = preferences.getLong("success-$owner",0)

    internal suspend fun <T> exclusive(owner: String,action: suspend (JournalApi) -> T): T =
        lock.withLock {
            check(!isPaused(owner)) { "请先在同步管理中启用同步" }
            verifyNetwork(owner)
            val session = store.session()
            store.verify(owner)
            action(api(session))
        }

    internal fun api(session: com.wy.diary.data.repository.ServerSession): JournalApi {
        // 令牌固定在一次同步，账号切换不会把旧队列交给新用户。
        val client = RetrofitClient.getOkHttpClient().newBuilder()
            .connectTimeout(6,TimeUnit.SECONDS).readTimeout(30,TimeUnit.SECONDS)
            .callTimeout(120,TimeUnit.SECONDS)
            .addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("Authorization","Bearer ${session.token}").build())
            }.build()
        return Retrofit.Builder().baseUrl(session.server).client(client)
            .addConverterFactory(GsonConverterFactory.create()).build().create(JournalApi::class.java)
    }

    private val network get() = context.getSystemService(ConnectivityManager::class.java)

    // 局域网可连 Docker 时 Android 仍可能未通过公网验证。由 Worker 自行检查路由。
    fun monitor() {
        store.scope.launch {
            combine(store.bindingChanges,scheduling) { _,_ ->
                val owner = store.accounts.first()
                if (owner.isBlank() || isPaused(owner) || !store.hasCredential()) "" else owner
            }.catch { error ->
                if (error is java.io.IOException) emit("") else throw error
            }.distinctUntilChanged().collectLatest { owner ->
                active.value = owner
                if (owner.isBlank()) {
                    work.cancelUniqueWork("journal-periodic")
                    val local = store.accounts.first()
                    if (local.isNotBlank()) {
                        for (queue in listOf("online","requested","follow-up"))
                            work.cancelUniqueWork("journal-$local-$queue")
                    }
                    return@collectLatest
                }
                periodic()
                val callback = networkListener()
                network.registerDefaultNetworkCallback(callback)
                try {
                    request(reconnected = true)
                    awaitCancellation()
                } finally {
                    network.unregisterNetworkCallback(callback)
                }
            }
        }
    }

    private fun networkListener() = object : ConnectivityManager.NetworkCallback() {
        // 进程停止期间可能已恢复网络，首次可用通知也要唤醒待同步队列。
        private var previous: Network? = null
        override fun onAvailable(network: Network) {
            if (previous != network) request(reconnected = true)
            previous = network
        }
        override fun onLost(network: Network) {
            if (previous == network) previous = null
            store.scope.launch {
                val account = store.accounts.first()
                if (account.isNotEmpty() && this@JournalSync.network.activeNetwork == null)
                    status.value = JournalStatus(account,"离线 · 修改保存在本机")
            }
        }
    }

    private fun periodic() {
        work.enqueueUniquePeriodicWork("journal-periodic",ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<JournalWorker>(6,TimeUnit.HOURS).setInitialDelay(6,TimeUnit.HOURS).build())
    }

    fun wifi(value: Boolean) {
        preferences.edit().putBoolean("wifiOnly",value).apply()
        wifiOnly.value = value
        request()
    }

    fun refreshIfIdle() {
        if (!status.value.busy) request()
    }

    fun request(reconnected: Boolean = false) {
        if (active.value.isEmpty()) return
        store.scope.launch {
            val owner = try { store.owner() } catch (_: IllegalStateException) { return@launch }
            if (owner != active.value || isPaused(owner)) return@launch
            val network = context.getSystemService(ConnectivityManager::class.java)
            if (network.activeNetwork == null || (wifiOnly.value && network.isActiveNetworkMetered)) {
                status.value = JournalStatus(owner,if (wifiOnly.value) "等待非计费网络" else "离线 · 修改保存在本机")
            }
            // 合并同类请求，网络恢复时可越过退避中的任务。所有 Worker 共用同一把锁。
            val queue = when {
                activeQueue == "requested" || activeQueue == "online" -> "follow-up"
                reconnected -> "online"
                else -> "requested"
            }
            val task = OneTimeWorkRequestBuilder<JournalWorker>()
                .setInputData(workDataOf("account" to owner,"queue" to queue))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build()
            work.enqueueUniqueWork("journal-$owner-$queue",ExistingWorkPolicy.KEEP,task)
        }
    }

    suspend fun delete(owner: String, id: String) = withContext(Dispatchers.IO) {
        store.verify(owner)
        val discarded = store.database.withTransaction {
            val row = checkNotNull(dao.find(owner,id))
            check(dao.draft(owner,id) == null)
            val local = row.operation != null
            if (local) {
                check(row.version == 0L && row.sending == null && row.problem == null)
                check(dao.replacePending(owner,id,checkNotNull(row.operation)) == 1)
                dao.removePhotos(owner,id)
                store.parse(row.body).imageUrls.orEmpty()
            } else {
                dao.put(JournalDeletion(owner,id,row.version,row.body))
                dao.remove(owner,id)
                null
            }
        }
        if (discarded != null) store.media.release(owner,discarded) else request()
    }

    internal suspend fun deleteRemote(row: JournalDeletion,api: JournalApi,verify: suspend () -> Unit): Boolean {
        verify()
        val latest = try {
            check(api.delete(row.id,row.base).required())
            null
        } catch (e: HttpException) {
            if (e.code() != 409) throw e
            // 排队删除期间增量游标可能已经越过该记录。单独读取，失败时保留删除队列。
            verify()
            api.currentDiary(row.id).required().also { check(it.body.diaryId == row.id) }
        }
        store.database.withTransaction {
            dao.removePhotos(row.owner,row.id)
            if (latest != null && !latest.deleted) store.insertRemote(row.owner,latest)
            dao.clear(row)
        }
        store.media.release(row.owner,store.parse(row.body).imageUrls.orEmpty())
        return latest != null && !latest.deleted
    }

    internal suspend fun verifyNetwork(owner: String) {
        store.verify(owner)
        if (network.activeNetwork == null || (wifiOnly.value && network.isActiveNetworkMetered))
            throw java.io.IOException("网络发生变化")
    }

    private suspend fun upload(owner: String,id: String, api: JournalApi) {
        while (true) {
            verifyNetwork(owner)
            val current = dao.find(owner,id) ?: return
            if (isConflict(current.problem)) return
            if (current.operation?.startsWith(IMPORT_PREFIX) == true) {
                store.reconcileDiary(owner,current,api)
                if (dao.find(owner,id) == null) {
                    val alias = portableId(owner,owner,"entry|$id")
                    if (dao.find(owner,alias)?.operation != null) upload(owner,alias,api)
                    return
                }
                continue
            }
            val write = store.database.withTransaction {
                val row = dao.find(owner,id) ?: return@withTransaction null
                val op = row.operation ?: return@withTransaction null
                if (row.sending != null) store.gson.fromJson(row.sending,JournalWrite::class.java)
                else JournalWrite(row.version,op,store.parse(row.body)).also {
                    dao.put(row.copy(sending = store.gson.toJson(it),problem = null))
                }
            } ?: return
            for (name in write.body.imageUrls.orEmpty()) {
                if (dao.photo(owner,name)?.downloaded == true) continue
                verifyNetwork(owner)
                val file = store.media.file(owner,name)
                check(store.media.intact(owner,name,force = true)) { "本地照片缺失或损坏" }
                val part = MultipartBody.Part.createFormData("file",name,file.asRequestBody("application/octet-stream".toMediaType()))
                check(api.upload(id,name,part).required() == name)
                dao.put(JournalPhoto(owner,name,id,true))
            }
            verifyNetwork(owner)
            val version = try {
                api.save(id,write).required()
            } catch (e: HttpException) {
                if (e.code() in listOf(400,413,422)) {
                    // 只有明确未受理的写入可以解除冻结；超时仍须按原操作重放。
                    store.database.withTransaction {
                        val current = dao.find(owner,id) ?: return@withTransaction
                        dao.put(current.copy(sending = null))
                        if (e.code() == 422) dao.removePhotos(owner,id)
                    }
                }
                throw e
            }
            store.database.withTransaction {
                val row = checkNotNull(dao.find(owner,id))
                dao.put(row.acknowledge(write,version))
            }
        }
    }

    private suspend fun uploadAndPull(owner: String,api: JournalApi): Boolean {
        var blocked = false
        for (row in dao.outbox(owner)) {
            if (isConflict(row.problem)) {
                blocked = true
                continue
            }
            try {
                try { upload(owner,row.id,api) }
                catch (e: HttpException) {
                    if (e.code() != 422) throw e
                    upload(owner,row.id,api)
                }
            }
            catch (e: HttpException) {
                if (e.code() !in listOf(400,409,413,422)) throw e
                dao.problem(owner,row.id,when (e.code()) {
                    409 -> DIARY_CONFLICT
                    422 -> "服务器缺少照片，等待重新上传"
                    413 -> "内容或照片过大"
                    else -> "上传失败，请检查内容"
                })
                blocked = true
            } catch (e: CancellationException) { throw e }
            catch (e: IllegalStateException) { dao.problem(owner,row.id,if (e.message == "本地照片缺失或损坏") e.message else "未同步，请检查内容"); blocked = true }
        }
        do {
            verifyNetwork(owner)
            val cursor = dao.cursor(owner)
            val page = api.changes(cursor?.seq ?: 0L,cursor?.epoch.orEmpty()).required()
            verifyNetwork(owner)
            store.merge(owner,page)
        } while (page.more)
        return blocked
    }

    private suspend fun downloadPhotos(owner: String,api: JournalApi): Boolean {
        var missing = false
        val photos = dao.missing(owner)
        for ((i,photo) in photos.withIndex()) {
            verifyNetwork(owner)
            status.value = JournalStatus(owner,"正在下载照片 ${i+1}/${photos.size}",true)
            try {
                api.download(photo.name).use { store.media.receive(photo,it.byteStream()) }
                if (i % 6 == 0 || i == photos.lastIndex) dao.photoReady(owner,photo.diary)
            } catch (e: java.io.IOException) {
                if (network.activeNetwork == null) throw e
                missing = true
            } catch (e: HttpException) {
                if (e.code() != 404) throw e
                missing = true
            }
        }
        return missing
    }

    suspend fun run(expected: String?,queue: String?): Boolean = lock.withLock {
        val owner = try { store.owner() } catch (_: IllegalStateException) { return@withLock false }
        if (store.protection.damaged.value || isPaused(owner)) return@withLock false
        if (expected != null && expected != owner) return@withLock false
        val session = try { store.session() } catch (_: IllegalStateException) {
            status.value = JournalStatus(owner,"仅本机 · 请在同步管理中配对设备")
            return@withLock false
        }
        if (network.activeNetwork == null || (wifiOnly.value && network.isActiveNetworkMetered)) {
            status.value = JournalStatus(owner,if (wifiOnly.value) "等待非计费网络" else "离线 · 修改保存在本机")
            return@withLock true
        }
        store.verify(owner)
        activeQueue = queue.orEmpty()
        val api = api(session)
        var blocked = false
        var deletionConflict = false
        var todoDeletionConflict = false
        status.value = JournalStatus(owner,"正在同步",true)
        try {
            var journalFailure: Exception? = null
            try {
                for (row in dao.deletions(owner)) {
                    if (deleteRemote(row,api) { verifyNetwork(owner) }) deletionConflict = true
                }
                blocked = uploadAndPull(owner,api)
            } catch (e: CancellationException) { throw e }
              catch (e: Exception) { journalFailure = e }
            try {
                todoDeletionConflict = todos.run(owner,api) { verifyNetwork(owner) }
            } catch (e: CancellationException) { throw e }
              catch (e: Exception) { if (journalFailure == null) journalFailure = e }
            store.media.checkMedia(owner)
            val missing = downloadPhotos(owner,api)
            journalFailure?.let { throw it }
            if (!blocked && !missing && dao.waiting(owner).first() == 0 &&
                store.database.todos().waiting(owner).first() == 0) {
                preferences.edit().putLong("success-$owner",System.currentTimeMillis()).apply()
            }
            status.value = JournalStatus(owner,when {
                todoDeletionConflict && deletionConflict -> "其他设备已修改日记和待办，已取消删除"
                todoDeletionConflict -> "其他设备已修改待办，已取消删除"
                deletionConflict -> "其他设备已修改日记，已取消删除"
                blocked -> "有日记未同步，点击查看"
                missing -> "部分照片暂不可用"
                else -> ""
            }, shared = todoDeletionConflict)
            missing
        } catch (e: CancellationException) {
            status.value = JournalStatus(owner,"等待同步")
            throw e
        } catch (e: Exception) {
            val auth = e is HttpException && e.code() in listOf(401,403)
            status.value = JournalStatus(owner,if (auth) "设备授权失效，请重新配对" else "同步暂停 · 点击重试")
            !auth
        } finally { activeQueue = "" }
    }
}

class JournalWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context,params) {
    override suspend fun doWork(): Result = try {
        val sync = (applicationContext as DiaryApplication).journalSync
        if (sync.run(inputData.getString("account"),inputData.getString("queue"))) Result.retry() else Result.success()
    } catch (e: CancellationException) { throw e }
      catch (_: Exception) { Result.retry() }
}
