package com.wy.diary.data.repository

import com.wy.diary.data.model.ApiResponse
import java.security.MessageDigest

internal fun accountKey(server: String, token: String): String {
    require(token.isNotBlank()) { "请重新登录" }
    return MessageDigest.getInstance("SHA-256").digest("$server\u0000$token".toByteArray())
        .joinToString("") { "%02x".format(it) }
}

internal fun <T : Any> ApiResponse<T>.required(): T {
    check(isSuccess()) { message }
    return checkNotNull(data) { "服务器未返回数据" }
}
