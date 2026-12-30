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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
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

data class JournalStatus(val owner: String = "", val text: String = "", val busy: Boolean = false)

@Singleton
class JournalSync @Inject constructor(private val store: JournalStore) {
    private val context get() = store.context
    private val dao get() = store.dao
    private val work get() = WorkManager.getInstance(context)
    private val preferences by lazy { context.getSharedPreferences("journal-sync",Context.MODE_PRIVATE) }
    private val lock = Mutex()
    val status = MutableStateFlow(JournalStatus())
    val wifiOnly by lazy { MutableStateFlow(preferences.getBoolean("wifiOnly",false)) }

    private fun api(token: String): JournalApi {
        // 令牌固定在一次同步，账号切换不会把旧队列交给新用户。
        val client = RetrofitClient.getOkHttpClient().newBuilder()
            .connectTimeout(6,TimeUnit.SECONDS).readTimeout(30,TimeUnit.SECONDS)
            .callTimeout(120,TimeUnit.SECONDS)
            .addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("Authorization","Bearer $token").build())
            }.build()
        return Retrofit.Builder().baseUrl(RetrofitClient.BASE_URL).client(client)
            .addConverterFactory(GsonConverterFactory.create()).build().create(JournalApi::class.java)
    }

    private val network get() = context.getSystemService(ConnectivityManager::class.java)

    // 局域网可连 Docker 时 Android 仍可能未通过公网验证。由 Worker 自行检查路由。
    fun monitor() {
        network.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            private var previous = this@JournalSync.network.activeNetwork
            override fun onAvailable(network: Network) {
                if (previous != network) request()
                previous = network
            }
            override fun onLost(network: Network) {
                store.scope.launch {
                    val account = store.accounts.first()
                    if (account.isNotEmpty() && this@JournalSync.network.activeNetwork == null)
                        status.value = JournalStatus(account,"离线 · 仅查看本机数据")
                }
            }
        })
    }

    fun periodic() {
        work.enqueueUniquePeriodicWork("journal-periodic",ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<JournalWorker>(6,TimeUnit.HOURS).setInitialDelay(6,TimeUnit.HOURS).build())
    }

    fun wifi(value: Boolean) {
        preferences.edit().putBoolean("wifiOnly",value).apply()
        wifiOnly.value = value
        periodic()
        request()
    }

    fun refreshIfIdle() {
        if (!status.value.busy) request()
    }

    fun request() {
        store.scope.launch {
            val owner = try { store.owner() } catch (_: IllegalStateException) { return@launch }
            val network = context.getSystemService(ConnectivityManager::class.java)
            if (network.activeNetwork == null || (wifiOnly.value && network.isActiveNetworkMetered)) {
                status.value = JournalStatus(owner,if (wifiOnly.value) "等待非计费网络" else "离线 · 仅查看本机数据")
            }
            val task = OneTimeWorkRequestBuilder<JournalWorker>()
                .setInputData(workDataOf("account" to owner))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build()
            work.enqueueUniqueWork("journal-$owner",ExistingWorkPolicy.REPLACE,task)
        }
    }

    suspend fun delete(owner: String, id: String) = withContext(Dispatchers.IO) {
        val token = store.token()
        check(owner == store.key(token))
        check(dao.find(owner,id)?.operation == null)
        check(api(token).delete(mapOf("diaryId" to id)).required())
        store.database.withTransaction {
            dao.remove(owner,id)
            dao.removePhotos(owner,id)
        }
        request()
    }

    private suspend fun verifyNetwork(owner: String) {
        store.verify(owner)
        if (network.activeNetwork == null || (wifiOnly.value && network.isActiveNetworkMetered))
            throw java.io.IOException("网络发生变化")
    }

    private suspend fun upload(owner: String,id: String, api: JournalApi) {
        while (true) {
            verifyNetwork(owner)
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
                val file = store.file(owner,name)
                check(file.isFile) { "本地照片缺失" }
                val part = MultipartBody.Part.createFormData("file",name,file.asRequestBody("application/octet-stream".toMediaType()))
                check(api.upload(id,name,part).required() == name)
                dao.put(JournalPhoto(owner,name,id,true))
            }
            verifyNetwork(owner)
            val version = api.save(id,write).required()
            store.database.withTransaction {
                val row = checkNotNull(dao.find(owner,id))
                dao.put(row.acknowledge(write,version))
            }
        }
    }

    suspend fun run(expected: String?): Boolean = lock.withLock {
        val token = try { store.token() } catch (_: IllegalStateException) { return@withLock false }
        val owner = store.key(token)
        if (expected != null && expected != owner) return@withLock false
        if (network.activeNetwork == null || (wifiOnly.value && network.isActiveNetworkMetered)) {
            status.value = JournalStatus(owner,if (wifiOnly.value) "等待非计费网络" else "离线 · 仅查看本机数据")
            return@withLock true
        }
        val api = api(token)
        var blocked = false
        var missing = false
        status.value = JournalStatus(owner,"正在同步",true)
        try {
            for (row in dao.outbox(owner)) {
                try { upload(owner,row.id,api) }
                catch (e: HttpException) {
                    if (e.code() !in listOf(400,409,413,422)) throw e
                    if (e.code() == 422) dao.removePhotos(owner,row.id)
                    dao.problem(owner,row.id,if (e.code()==409) "版本冲突，本机内容已保留" else "上传失败，请检查内容")
                    blocked = true
                } catch (e: CancellationException) { throw e }
                catch (e: IllegalStateException) { dao.problem(owner,row.id,"未同步，请检查内容"); blocked = true }
            }
            do {
                verifyNetwork(owner)
                val cursor = dao.cursor(owner)
                val page = api.changes(cursor?.seq ?: 0L,cursor?.epoch.orEmpty()).required()
                verifyNetwork(owner)
                store.merge(owner,page)
            } while (page.more)
            val photos = dao.missing(owner)
            for ((i,photo) in photos.withIndex()) {
                verifyNetwork(owner)
                status.value = JournalStatus(owner,"正在下载照片 ${i+1}/${photos.size}",true)
                try {
                    val dest = store.file(owner,photo.name)
                    if (!dest.exists()) api.download(photo.name).use { store.persist(it.byteStream(),dest) }
                    dao.put(photo.copy(downloaded = true))
                    if (i % 6 == 0 || i == photos.lastIndex) dao.photoReady(owner,photo.diary)
                } catch (e: HttpException) {
                    if (e.code() != 404) throw e
                    missing = true
                }
            }
            status.value = JournalStatus(owner,when {
                blocked -> "有日记未同步，点击重试"
                missing -> "部分照片暂不可用"
                else -> ""
            })
            false
        } catch (e: CancellationException) {
            status.value = JournalStatus(owner,"等待同步")
            throw e
        } catch (e: Exception) {
            val auth = e is HttpException && e.code() in listOf(401,403)
            status.value = JournalStatus(owner,if (auth) "登录失效，请重新登录" else "同步暂停 · 点击重试")
            !auth
        }
    }
}

class JournalWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context,params) {
    override suspend fun doWork(): Result = try {
        val sync = (applicationContext as DiaryApplication).journalSync
        if (sync.run(inputData.getString("account"))) Result.retry() else Result.success()
    } catch (e: CancellationException) { throw e }
      catch (_: Exception) { Result.retry() }
}
