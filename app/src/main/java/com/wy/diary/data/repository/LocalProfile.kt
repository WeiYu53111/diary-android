package com.wy.diary.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.flow.*
import java.util.UUID

// profileId 标识本机身份。storageKey 同时用于 Room、照片、快照，升级时绝不改写。
internal data class LocalProfile(val profileId: String, val storageKey: String, val active: Boolean)
internal data class ServerBinding(val server: String, val remoteUserId: String)

private val profileId = stringPreferencesKey("profile.uuid")
private val storageKey = stringPreferencesKey("profile.storage")
private val active = booleanPreferencesKey("profile.active")
private val endpoint = stringPreferencesKey("binding.server")
internal val bindingGeneration = stringPreferencesKey("binding.generation")
internal val customServer = booleanPreferencesKey("binding.selected")
private val remoteId = stringPreferencesKey("binding.owner")

internal fun Preferences.binding(): ServerBinding? =
    this[endpoint]?.let { ServerBinding(it,checkNotNull(this[remoteId])) }

internal fun Preferences.profile(): LocalProfile? = this[profileId]?.let {
    check(UUID.fromString(it).toString() == it)
    val storage = checkNotNull(this[storageKey])
    check(storage.matches(Regex("[a-f0-9]{64}")))
    LocalProfile(it,storage,checkNotNull(this[active]))
}

internal fun MutablePreferences.ensureProfile(server: String): LocalProfile {
    profile()?.let { return it }
    val previous = asMap().keys.map { it.name }.filter { it.startsWith("space:") }
        .map { it.removePrefix("space:") }
    // 优先保留当前分区；多个旧分区且地址均不匹配时不得猜测账号。
    val origin = when {
        server in previous || previous.isEmpty() -> server
        previous.size == 1 -> previous.single()
        else -> error("有多个旧空间，请先使用原服务器地址升级")
    }
    val old = identity(origin)
    val uuid = UUID.randomUUID().toString()
    this[profileId] = uuid
    this[storageKey] = if (old.isBlank()) accountKey("local-profile",uuid) else accountKey(origin,old)
    this[active] = old.isNotBlank()
    if (old.isNotBlank()) {
        val remote = this[stringPreferencesKey("device_owner:$origin")] ?: old.takeUnless { it == "local-only" }
        if (remote != null) {
            this[endpoint] = origin
            this[remoteId] = remote
        }
    }
    return checkNotNull(profile())
}

internal fun MutablePreferences.activateOffline(server: String) {
    check(!ensureProfile(server).active) { "本机空间已经打开" }
    this[active] = true
}

internal fun MutablePreferences.bind(server: String, owner: String): LocalProfile {
    ensureProfile(server)
    val prior = binding()
    check(prior == null || prior.server == server) { "服务器地址已变化，已保留本机内容并停止同步" }
    pairingIdentity("",prior?.remoteUserId,owner)
    this[endpoint] = server
    this[remoteId] = owner
    this[active] = true
    return checkNotNull(profile())
}

// 首次安装预留未启用的身份，保证 ZIP 预览、确认及意外重启使用同一目录。
internal suspend fun DataStore<Preferences>.initialized(server: String): Preferences {
    val snapshot = data.first()
    if (snapshot.profile() != null) return snapshot
    return edit { it.ensureProfile(server) }
}

internal fun DataStore<Preferences>.profiles(server: String) = flow {
    initialized(server)
    emitAll(data.map { checkNotNull(it.profile()) }.distinctUntilChanged())
}

internal fun MutablePreferences.detach(expected: ServerBinding) {
    check(binding() == expected) { "绑定已变化，请刷新" }
    remove(stringPreferencesKey("device_grant:${expected.server}"))
    remove(stringPreferencesKey("device_owner:${expected.server}"))
    remove(space(expected.server))
    this[bindingGeneration] = UUID.randomUUID().toString()
    remove(customServer)
    remove(endpoint)
    remove(remoteId)
    remove(loggedIn)
    remove(localId)
}
