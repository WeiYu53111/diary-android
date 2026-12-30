package com.wy.diary.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wy.diary.data.remote.*
import com.wy.diary.data.repository.BackupRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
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
    private val repository: BackupRepository
) : ViewModel() {
    private val state = MutableStateFlow(RestoreUi())
    val ui = state.asStateFlow()

    fun close() {
        val s = state.value
        if (s.busy != null) return
        state.value = RestoreUi()
        val id = s.preview?.taskId ?: s.result?.taskId ?: return
        viewModelScope.launch {
            try { repository.discardPreview(id) }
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
        val data = repository.preview(uris)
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
            RestoreUi(result = repository.confirm(task.taskId, s.selected))
        }
    }

    fun history() = runTask("正在读取恢复记录") { RestoreUi(history = repository.restores()) }
}
