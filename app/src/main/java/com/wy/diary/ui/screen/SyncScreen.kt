package com.wy.diary.ui.screen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.wy.diary.sync.*
import com.wy.diary.viewmodel.SyncViewModel
import java.text.DateFormat
import java.util.Date

@Composable
fun SyncHost(vm: SyncViewModel,content: @Composable (() -> Unit) -> Unit) {
    var visible by rememberSaveable { mutableStateOf(false) }
    var local by rememberSaveable { mutableStateOf(false) }
    val damaged by vm.damaged.collectAsState()
    val restored by vm.restored.collectAsState()
    if (local || damaged || restored) {
        LocalBackupScreen(vm,damaged,restored) { local = false }
        return
    }
    if (!visible) {
        content { visible = true }
        return
    }
    JournalTheme {
        val panel by vm.panel.collectAsState()
        val state by vm.review.collectAsState()
        val network by vm.wifi.collectAsState()
        val view = state.comparison?.takeIf { it.owner == panel?.owner }
        var choice by remember(view) { mutableStateOf<Decision?>(null) }
        val back = {
            vm.clear()
            if (view == null && !state.busy) visible = false
        }
        BackHandler(onBack = back)
        val colors = MaterialTheme.colorScheme
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().fillMaxSize(),horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = back) { Icon(Icons.Outlined.ArrowBack,"返回") }
                    Text(if (view == null) "同步管理" else "比较版本",style = MaterialTheme.typography.titleLarge)
                }
                val data = panel
                when {
                    data == null -> Text("正在读取本机数据，请确认已登录")
                    state.busy -> {
                        CircularProgressIndicator(Modifier.padding(24.dp))
                        Text("正在核对版本…")
                    }
                    view != null -> ComparePanel(view) { choice = it }
                    else -> LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxWidth(),
                        contentPadding = PaddingValues(20.dp,8.dp,20.dp,32.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = colors.primaryContainer)) {
                                Column(Modifier.fillMaxWidth().padding(20.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(data.status.text.ifBlank {
                                        if (data.diaries + data.todos + data.photos > 0) "等待同步" else "本机暂无待同步项目"
                                    },style = MaterialTheme.typography.titleMedium)
                                    if (data.status.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                                    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
                                        Count("日记待上传",data.diaries)
                                        Count("待办待上传",data.todos)
                                        Count("照片待下载",data.photos)
                                    }
                                    val last = if (data.last == 0L) "暂无记录"
                                        else DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(data.last))
                                    Text("上次完整同步 · $last",style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("仅使用非计费网络",Modifier.weight(1f))
                                Switch(network,vm::network)
                            }
                            var confirmSync by remember(data.owner) { mutableStateOf(false) }
                            if (vm.paused(data.owner)) {
                                Button({ confirmSync = true },Modifier.fillMaxWidth()) { Text("启用服务器同步") }
                                if (confirmSync) AlertDialog(
                                    onDismissRequest = { confirmSync = false },
                                    title = { Text("启用服务器同步？") },
                                    text = { Text("将与本应用配置的服务器账号核对记录，并上传本机新增内容和照片。请确认目标账号和服务器无误。") },
                                    confirmButton = { TextButton({ confirmSync = false; vm.resume(data.owner) }) { Text("启用") } },
                                    dismissButton = { TextButton({ confirmSync = false }) { Text("取消") } })
                            } else Button(vm::retry,Modifier.fillMaxWidth(),enabled = !data.status.busy) { Text("立即同步") }
                            OutlinedButton({ local = true },Modifier.fillMaxWidth()) { Text("本机备份与恢复") }
                        }
                        state.message?.let { item { Text(it,color = colors.primary) } }
                        item {
                            Text("需要处理 · ${data.issues.size}",style = MaterialTheme.typography.titleMedium)
                            if (data.issues.isEmpty()) Text("没有单条记录报错。草稿仅保存在本机。",
                                style = MaterialTheme.typography.bodySmall,color = colors.onSurfaceVariant)
                        }
                        items(data.issues,key = { it.operation }) { issue ->
                            OutlinedCard {
                                Column(Modifier.padding(16.dp).fillMaxWidth()) {
                                    Text((if (issue.todo) "待办 · " else "日记 · ") + issue.label,
                                        style = MaterialTheme.typography.titleSmall,maxLines = 2)
                                    Text(issue.problem,color = colors.error)
                                    if (issue.conflict) TextButton({ vm.compare(data.owner,issue) }) { Text("比较版本") }
                                }
                            }
                        }
                    }
                }
            }
        }
        val selected = choice
        if (selected != null && view != null) AlertDialog(
            onDismissRequest = { choice = null },
            title = { Text(selected.title + "？") },
            text = { Text(when (selected) {
                Decision.LOCAL -> "将按当前服务器版本提交本机内容。另一台设备再次修改时会重新提示冲突。"
                Decision.REMOTE -> if (view.deleted) "会从本机移除这条记录，放弃未上传的修改。" else "服务器内容会替换本机未上传的修改。"
                Decision.COPY -> if (view.issue.todo) "按服务器状态更新原待办，本机内容另存为独立手动待办。" else "按服务器状态更新原日记，本机正文和照片另存为新日记。"
            }) },
            confirmButton = { TextButton({ choice = null; vm.resolve(view,selected) }) { Text("确认") } },
            dismissButton = { TextButton({ choice = null }) { Text("取消") } })
    }
}

@Composable
private fun Count(title: String,count: Int) {
    Column {
        Text(count.toString(),style = MaterialTheme.typography.headlineMedium)
        Text(title,style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun ComparePanel(view: Comparison,choose: (Decision) -> Unit) {
    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxWidth(),contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Version("本机 · 尚未上传",view.local) }
        item { Version("服务器 · 版本 ${view.version}",view.remote) }
        item {
            Button({ choose(Decision.COPY) },Modifier.fillMaxWidth()) { Text(Decision.COPY.title) }
            if (!view.deleted) OutlinedButton({ choose(Decision.LOCAL) },Modifier.fillMaxWidth()) { Text(Decision.LOCAL.title) }
            TextButton({ choose(Decision.REMOTE) },Modifier.fillMaxWidth()) { Text(Decision.REMOTE.title) }
        }
    }
}

@Composable
private fun Version(label: String,body: String) {
    OutlinedCard {
        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(label,color = MaterialTheme.colorScheme.primary,style = MaterialTheme.typography.titleMedium)
            SelectionContainer { Text(body) }
        }
    }
}
