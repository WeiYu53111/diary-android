package com.wy.diary.activity

/** 保留表单校验提示，把底层网络错误转换为可操作的提示。 */
internal fun String.displayError(): String = when {
    contains("CLEARTEXT", ignoreCase = true) -> "当前地址不允许使用 HTTP，请检查服务器地址和网络配置"
    contains("HTTP 401") -> "登录已失效，请重新登录"
    contains("Unable to resolve host", ignoreCase = true) ||
        contains("Failed to connect", ignoreCase = true) -> "连接不到服务器，请检查网络后重试"
    contains("timeout", ignoreCase = true) -> "请求超时，请稍后重试"
    else -> this
}
