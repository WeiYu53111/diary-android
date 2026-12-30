package com.wy.diary.data.repository

import android.content.Context
import androidx.datastore.preferences.core.*
import com.wy.diary.BuildConfig
import com.wy.diary.data.remote.RetrofitClient
import com.wy.diary.util.userDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import retrofit2.HttpException
import javax.inject.Inject

// v0.3 的 user_token 只作为本机分区标识。任何网络请求都不能回退到该值。
internal val localId = stringPreferencesKey("user_token")
internal val loggedIn = booleanPreferencesKey("login")
internal fun space(server: String) = stringPreferencesKey("space:$server")
internal fun Preferences.identity(server: String): String =
    this[space(server)] ?: if (this[loggedIn] == true) this[localId].orEmpty() else ""

internal fun pairingIdentity(local: String, bound: String?, remote: String): String {
    require(remote.matches(Regex("[a-zA-Z0-9_-]{1,64}")) && remote != "local-only")
    check((bound == null || bound == remote) && (local.isEmpty() || local == "local-only" || local == remote)) {
        "服务器账号与本机数据不一致，已停止配对"
    }
    return local.ifEmpty { remote }
}

class AppRepositoryLocalImpl @Inject constructor(@ApplicationContext context: Context): AppRepository {
    private val data = context.userDataStore
    private val server = RetrofitClient.BASE_URL
    private fun credential(origin: String) = stringPreferencesKey("device_grant:$origin")
    internal suspend fun binding() = data.initialized(server).binding()
    internal suspend fun clearBinding(expected: ServerBinding) {
        data.edit { it.detach(expected) }
    }

    override suspend fun generation() = data.data.first()[bindingGeneration]
    override suspend fun getLoginStatus() = localIdentity().isNotBlank()
    override suspend fun localIdentity() = data.initialized(server).profile()
        ?.takeIf { it.active }?.storageKey.orEmpty()

    suspend fun serverMismatch(): Boolean {
        val prefs = data.initialized(server)
        return prefs[customServer] != true && prefs.binding()?.server?.let { it != server } == true
    }

    override suspend fun getToken() = session()?.token.orEmpty()

    override suspend fun session(): ServerSession? = withContext(Dispatchers.IO) {
        val prefs = data.initialized(server)
        val profile = prefs.profile()?.takeIf { it.active } ?: return@withContext null
        val bound = prefs.binding() ?: return@withContext null
        if (prefs[customServer] != true && bound.server != server) return@withContext null
        val encrypted = prefs[credential(bound.server)] ?: return@withContext null
        try {
            val origin = serverOrigin(bound.server,BuildConfig.DEBUG)
            val token = DeviceVault.open(encrypted,scope(profile,bound.remoteUserId))
            ServerSession(origin,bound.remoteUserId,token)
        } catch (_: Exception) { null }
    }

    private fun scope(profile: LocalProfile,owner: String) = profile.storageKey + ":" + owner

    suspend fun pair(code: String,address: String = server) = withContext(Dispatchers.IO) {
        val origin = serverOrigin(address,BuildConfig.DEBUG)
        val prior = binding()
        check(prior == null || serverOrigin(prior.server,BuildConfig.DEBUG) == origin) {
            "请先解除旧服务器绑定"
        }
        val input = code.trim().lowercase()
        check(input.matches(Regex("[a-f0-9]{32}"))) { "请输入完整的 32 位配对码" }
        val grant = try {
            deviceApi(origin).pair(mapOf("code" to input)).required()
        } catch (e: HttpException) {
            if (e.code() == 401) error("配对码无效、已使用或已过期，请重新生成")
            error("服务器配对失败，请检查服务版本和数据库升级")
        }
        check(grant.token.matches(Regex("dev_[a-f0-9]{64}")))
        data.edit { prefs ->
            check(prefs.binding() == prior) { "绑定已变化，请重试" }
            val selected = prior?.server ?: origin
            val profile = prefs.bind(selected,grant.owner)
            prefs[customServer] = true
            prefs[credential(selected)] = DeviceVault.seal(grant.token,scope(profile,grant.owner))
            prefs.remove(localId)
            prefs.remove(loggedIn)
        }
        Unit
    }
}
