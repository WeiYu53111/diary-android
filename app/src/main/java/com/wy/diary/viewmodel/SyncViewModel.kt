package com.wy.diary.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wy.diary.sync.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import retrofit2.HttpException
import javax.inject.Inject

data class ReviewState(val busy: Boolean = false,val comparison: Comparison? = null,val message: String? = null)

@HiltViewModel
class SyncViewModel @Inject constructor(private val center: SyncCenter) : ViewModel() {
    val panel = center.panel.catch { emit(null) }.stateIn(viewModelScope,SharingStarted.WhileSubscribed(0,0),null)
    val wifi = center.wifi
    val review = MutableStateFlow(ReviewState())
    private var work: Job? = null

    fun network(value: Boolean) = center.wifiOnly(value)
    fun retry() = center.refresh()
    fun clear() {
        work?.cancel()
        review.value = ReviewState()
    }

    private fun run(owner: String,block: suspend () -> ReviewState) {
        if (review.value.busy) return
        review.value = ReviewState(busy = true)
        work = viewModelScope.launch {
            val result = try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                ReviewState(message = when {
                    e is HttpException && e.code() == 404 -> "未找到对应版本，请检查是否重复添加或服务端尚未升级"
                    e is HttpException && e.code() in listOf(401,403) -> "登录失效，请重新登录"
                    e is java.io.IOException -> "无法连接服务器，请检查网络和同步设置"
                    e is IllegalStateException && !e.message.isNullOrEmpty() && e.message!!.first() in '一'..'龥' -> e.message
                    else -> "处理失败，请检查存储空间并重新比较"
                })
            }
            review.value = if (panel.value?.owner == owner) result else ReviewState()
        }
    }

    fun compare(owner: String,issue: SyncIssue) = run(owner) {
        ReviewState(comparison = center.compare(owner,issue))
    }

    fun resolve(view: Comparison,choice: Decision) = run(view.owner) {
        center.resolve(view,choice)
        ReviewState(message = when (choice) {
            Decision.LOCAL -> "本机版本已加入同步队列"
            Decision.COPY -> "已另存副本，等待同步"
            Decision.REMOTE -> "已采用服务器版本"
        })
    }
}
