package com.wy.diary.data.repository

import com.google.gson.Gson
import com.wy.diary.data.local.*
import com.wy.diary.data.model.*
import com.wy.diary.data.remote.*
import com.wy.diary.util.toDiaryItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.MessageDigest
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

internal fun accountKey(server: String, token: String): String {
    require(token.isNotBlank()) { "请重新登录" }
    return MessageDigest.getInstance("SHA-256").digest("$server\u0000$token".toByteArray())
        .joinToString("") { "%02x".format(it) }
}

internal fun <T : Any> ApiResponse<T>.required(): T {
    check(isSuccess()) { message }
    return checkNotNull(data) { "服务器未返回数据" }
}

@Singleton
class AgendaRepository @Inject constructor(
    private val api: TodoService,
    private val app: AppRepository,
    private val cache: AgendaCache,
    private val journal: com.wy.diary.sync.JournalStore,
    private val diaries: DiaryRepositoryHttpImpl
) {
    private val gson = Gson()
    internal suspend fun account() = accountKey(RetrofitClient.BASE_URL, app.getToken())
    internal suspend fun accountOrNull(): String? = try { account() }
    catch (e: CancellationException) { throw e }
    catch (_: Exception) { null }

    private val expiry get() = System.currentTimeMillis() - 86_400_000L

    suspend fun page(owner: String, view: AgendaView, day: LocalDate, query: String, important: Boolean, index: Int) =
        withContext(Dispatchers.IO) {
            check(owner == account()) { "账号已切换，请刷新" }
            val scope = "$view/$day/$important/$index"
            val result = try {
                api.page(view.name, index, query, important).required()
            } catch (e: IOException) {
                if (query.isNotEmpty() || account() != owner) throw e
                val snapshot = cache.find(owner, scope, expiry) ?: throw e
                return@withContext gson.fromJson(snapshot.payload, AgendaPage::class.java).copy(offline = true)
            }
            check(owner == account()) { "账号已切换，请刷新" }
            if (query.isEmpty()) {
                try {
                    cache.save(AgendaSnapshot(owner, scope, gson.toJson(result), System.currentTimeMillis()))
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* 缓存失败时仍显示网络结果 */ }
            }
            result
        }

    suspend fun invalidate() {
        try { cache.invalidate(account(), expiry) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* 写操作已在服务端完成 */ }
    }

    suspend fun restore(id: String, status: String) {
        check(api.status(id, status).required())
        invalidate()
    }

    suspend fun postpone(id: String, day: LocalDate) {
        check(api.schedule(id, day.toString()).required())
        invalidate()
    }

    suspend fun suggestions(diaryId: String) = api.analyze(diaryId).required()

    suspend fun source(id: String): DiaryItem {
        val local = withContext(Dispatchers.IO) {
            journal.dao.find(journal.owner(),id)?.let(journal::item)
        }
        if (local != null) return local
        val record = api.diary(id).required()
        return diaries.resolveImages(DiaryListPagedData(listOf(record), 1, 1, false)).records.first().toDiaryItem()
    }
}
