package com.wy.diary.viewmodel

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wy.diary.data.remote.*
import com.wy.diary.data.repository.required
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okio.BufferedSink
import javax.inject.Inject

data class RestoreUi(
    val busy: String? = null,
    val preview: RestorePreview? = null,
    val selected: Set<String> = emptySet(),
    val result: RestoreResult? = null,
    val history: List<RestoreResult>? = null,
    val error: String? = null
)

@HiltViewModel
class RestoreViewModel @Inject constructor(
    private val api: BackupApi, @ApplicationContext private val context: Context
) : ViewModel() {
    private val state = MutableStateFlow(RestoreUi())
    val ui = state.asStateFlow()

    fun close() {
        val s = state.value
        if (s.busy != null) return
        state.value = RestoreUi()
        val id = s.preview?.taskId ?: s.result?.taskId ?: return
        viewModelScope.launch {
            try { api.discardPreview(id) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* 服务器在预览过期后清理文件 */ }
        }
    }

    private fun runTask(title: String, block: suspend () -> RestoreUi) {
        if (state.value.busy != null) return
        state.value = state.value.copy(busy = title, error = null)
        viewModelScope.launch {
            state.value = try { withContext(Dispatchers.IO) { block() } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                val message = when {
                    e is IllegalStateException -> e.message ?: "预览失败"
                    e is retrofit2.HttpException && e.code() == 413 -> "备份过大，请使用本机恢复工具"
                    else -> "请求未完成，请检查网络、登录状态和文件权限。提交后可先查看恢复记录。"
                }
                state.value.copy(busy = null, error = message)
            }
        }
    }

    fun preview(uris: List<Uri>) = runTask("正在校验备份并比对历史日记") {
        check(uris.size <= 10) { "一次最多选择 10 个文件" }
        var total = 0L
        for (uri in uris) {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst() && !it.isNull(0)) {
                    val size = it.getLong(0)
                    total += size
                    check(size <= 256L * 1024 * 1024) { "单个文件超过 256 MB，请使用服务器本机恢复工具" }
                }
            }
        }
        check(total < 300L * 1024 * 1024) { "备份合计过大，请分批选择" }
        val response = if (uris.isEmpty()) api.latest() else api.preview(uris.map(::part))
        val data = response.required()
        RestoreUi(preview = data, selected = data.rows.filter { it.recommended }.map { it.key }.toSet())
    }

    fun toggle(row: RestoreRow) {
        if (!row.recommended && !row.asCopy) return
        state.update { s ->
            s.copy(selected = if (row.key in s.selected) s.selected - row.key else s.selected + row.key)
        }
    }

    fun confirm() {
        val s = state.value
        val task = s.preview ?: return
        if (s.selected.isEmpty()) return
        runTask("正在恢复所选日记和照片") {
            RestoreUi(result = api.confirm(task.taskId, s.selected).required())
        }
    }

    fun history() = runTask("正在读取恢复记录") { RestoreUi(history = api.restores().required()) }

    private fun part(uri: Uri): MultipartBody.Part {
        val resolver = context.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "backup.zip"
        check(name.endsWith(".json", true) || name.endsWith(".zip", true)) { "请选择 ZIP 或年度 JSON 文件" }
        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun writeTo(sink: BufferedSink) {
                checkNotNull(resolver.openInputStream(uri)) { "无法打开备份文件" }.use { input ->
                    val buffer = ByteArray(65536)
                    var bytes = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n == -1) break
                        bytes += n
                        if (bytes > 256L * 1024 * 1024) throw java.io.IOException("文件超过 256 MB")
                        sink.write(buffer, 0, n)
                    }
                }
            }
        }
        return MultipartBody.Part.createFormData("files", name, body)
    }
}
