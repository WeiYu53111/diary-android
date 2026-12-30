package com.wy.diary.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wy.diary.data.model.LoginUiState
import com.wy.diary.sync.JournalSync
import com.wy.diary.data.repository.AppRepositoryLocalImpl
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LoginViewModel @Inject constructor(private val app: AppRepositoryLocalImpl, private val sync: JournalSync) : ViewModel() {
    val uiState = MutableStateFlow(LoginUiState(isLoading = true))

    init {
        viewModelScope.launch {
            uiState.value = try { LoginUiState(isLoginSuccess = app.getLoginStatus()) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { LoginUiState(error = if (e is IllegalStateException) e.message else "无法读取本机空间") }
        }
    }

    fun startOffline() {
        if (uiState.value.isLoading) return
        viewModelScope.launch {
            uiState.value = LoginUiState(isLoading = true)
            uiState.value = try {
                sync.startOffline()
                LoginUiState(isLoginSuccess = true)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { LoginUiState(error = "无法打开本机空间，请检查存储空间后重试") }
        }
    }

    var justPaired = false
        private set

    fun pair(code: String,address: String) {
        if (uiState.value.isLoading) return
        viewModelScope.launch {
            uiState.value = LoginUiState(isLoading = true)
            uiState.value = try {
                sync.pair(app,code,address)
                justPaired = true
                LoginUiState(isLoginSuccess = true)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { LoginUiState(error = pairingError(e)) }
        }
    }
}

internal fun pairingError(e: Exception): String = when {
    e is java.io.IOException -> "无法完成配对，请检查网络和服务器地址。若配对码已使用请重新生成"
    e is IllegalStateException && e.message?.firstOrNull()?.let { it in '一'..'龥' } == true -> e.message.orEmpty()
    else -> "无法保存设备授权，请检查服务器与本机存储后重新生成配对码"
}
