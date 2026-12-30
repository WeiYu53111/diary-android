package com.wy.diary.ui.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.BackHandler
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.wy.diary.R
import com.wy.diary.data.model.LoginUiState
import com.wy.diary.data.remote.RetrofitClient
import com.wy.diary.data.repository.*
import com.wy.diary.BuildConfig
import kotlinx.coroutines.*

@Composable
fun LoginScreen(uiState: LoginUiState, onOffline: () -> Unit, onLoginClick: (String,String) -> Unit, importButton: @Composable () -> Unit) {
    var connecting by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = connecting && !uiState.isLoading) { connecting = false }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState())
        .padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp,Alignment.CenterVertically)) {
        Image(painterResource(R.drawable.logo),null,Modifier.size(88.dp))
        if (connecting) {
            Text("连接我的服务器",style = MaterialTheme.typography.headlineMedium)
            PairForm(uiState,onLoginClick)
            TextButton({ connecting = false },enabled = !uiState.isLoading) { Text("返回") }
        } else {
            Text("我的日记",style = MaterialTheme.typography.headlineMedium)
            Text("日记和照片先保存在这台设备上。以后可以从「历史 → 同步管理」连接服务器。请定期导出备份。",
                style = MaterialTheme.typography.bodyMedium)
            uiState.error?.let { Text(it,color = MaterialTheme.colorScheme.error) }
            Button(onOffline,Modifier.fillMaxWidth().height(52.dp),enabled = !uiState.isLoading) {
                Text("直接开始记录")
            }
            OutlinedButton({ connecting = true },Modifier.fillMaxWidth().height(52.dp),enabled = !uiState.isLoading) {
                Text("连接我的服务器")
            }
            importButton()
        }
    }
}

@Composable
internal fun PairForm(state: LoginUiState, submit: (String,String) -> Unit, locked: String? = null) {
    var address by rememberSaveable(locked) { mutableStateOf(locked ?: RetrofitClient.BASE_URL) }
    var code by remember { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val send = {
        if (code.isNotBlank() && !state.isLoading) {
            focus.clearFocus()
            submit(code,address)
            code = ""
        }
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(address,{ address = it.trim() },Modifier.fillMaxWidth(),
            enabled = !state.isLoading && locked == null, label = { Text("服务器地址") },
            placeholder = { Text("https://diary.example.com") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        ServerProbe(address)
        Text("在服务器运行 python3 scripts/device.py pair，粘贴 10 分钟内有效的一次性配对码。",
            style = MaterialTheme.typography.bodyMedium)
        if (address.startsWith("http://")) {
            Text("当前为明文连接，仅限可信开发环境。",color = MaterialTheme.colorScheme.error)
        }
        OutlinedTextField(code,{ code = it.trim() },Modifier.fillMaxWidth(),
            enabled = !state.isLoading,label = { Text("一次性配对码") },singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password,imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { send() }),
            visualTransformation = PasswordVisualTransformation())
        state.error?.let { Text(it,color = MaterialTheme.colorScheme.error) }
        Button(send,Modifier.fillMaxWidth().height(50.dp),
            enabled = !state.isLoading && code.isNotBlank()) {
            Text(if (state.isLoading) "正在连接…" else "配对此设备")
        }
    }
}

@Composable
internal fun ServerProbe(address: String) {
    key(address) {
        val scope = rememberCoroutineScope()
        var running by remember { mutableStateOf(false) }
        var result by remember { mutableStateOf("") }
        var ok by remember { mutableStateOf(false) }
        TextButton(onClick = {
            running = true
            result = ""
            scope.launch {
                try {
                    val server = serverOrigin(address,BuildConfig.DEBUG)
                    val info = deviceApi(server).info().required()
                    check(info.service == "diary-server" && info.protocol == 1)
                    ok = true
                    result = "连接成功 · 支持设备配对"
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    ok = false
                    result = e.message?.takeIf { it.firstOrNull()?.let { c -> c in '一'..'龥' } == true }
                        ?: "连接失败，请检查地址、网络权限及服务器版本"
                } finally { running = false }
            }
        },enabled = !running && address.isNotBlank()) { Text(if (running) "连接中…" else "测试连接") }
        if (result.isNotEmpty()) Text(result,color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
    }
}
