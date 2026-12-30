package com.wy.diary.ui.screen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.wy.diary.data.model.LoginUiState
import com.wy.diary.sync.MergePreview
import com.wy.diary.sync.SyncPanel
import com.wy.diary.viewmodel.SyncViewModel

@Composable
internal fun ServerSettings(vm: SyncViewModel,data: SyncPanel) {
    val bound by vm.binding.collectAsState()
    val paired by vm.paired.collectAsState()
    val mismatch by vm.serverMismatch.collectAsState()
    val grant by vm.pairing.collectAsState()
    val busy by vm.transferBusy.collectAsState()
    val plan by vm.merging.collectAsState()
    val message by vm.transferMessage.collectAsState()
    var pairing by rememberSaveable { mutableStateOf(false) }
    var unlink by remember { mutableStateOf(false) }
    val enabled = !busy && !grant.isLoading
    LaunchedEffect(grant) { if (grant.isLoginSuccess) pairing = false }
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("服务器设置",style = MaterialTheme.typography.titleMedium)
        val binding = bound
        if (binding != null) {
            Text(binding.server)
            Text("账号 · " + binding.remoteUserId,style = MaterialTheme.typography.bodySmall)
            if (mismatch) Text("地址与旧绑定不同，同步已暂停。请核对原地址或先解绑。")
            if (!pairing) ServerProbe(binding.server)
        } else if (!pairing) Text("仅本机保存。连接服务器后，确认合并才会上传日记和待办。")
        if (pairing) {
            PairForm(grant,vm::pair,binding?.server)
            TextButton({ pairing = false },enabled = enabled) { Text("取消") }
        } else {
            if (paired && vm.paused(data.owner)) {
                Button(vm::previewMerge,Modifier.fillMaxWidth(),enabled = enabled) { Text("预览并启用同步") }
            } else if (paired) {
                Button(vm::retry,Modifier.fillMaxWidth(),enabled = enabled && !data.status.busy) { Text("立即同步") }
            }
            OutlinedButton({
                vm.pairing.value = LoginUiState()
                pairing = true
            },Modifier.fillMaxWidth(),enabled = enabled) {
                Text(if (binding == null) "连接我的服务器" else "重新配对设备")
            }
            if (binding != null) TextButton({ unlink = true },enabled = enabled) { Text("解除绑定或更换服务器") }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (message.isNotBlank()) Text(message)
        if (unlink) AlertDialog(onDismissRequest = { unlink = false },
            title = { Text("解除当前服务器绑定？") },
            text = { Text("先创建本机保护快照，再清除旧同步进度和删除队列，并尝试撤销此设备授权。本机内容与服务器数据保留。未下载的照片不会随设备迁移。解绑后可重新配对其他服务器。") },
            confirmButton = { TextButton({ unlink = false; vm.disconnect() }) { Text("备份并解绑") } },
            dismissButton = { TextButton({ unlink = false }) { Text("取消") } })
        plan?.let { preview ->
            MergeDialog(preview,busy,{ vm.merging.value = null },{ vm.confirmMerge(preview) })
        }
    }
}

@Composable
private fun MergeDialog(plan: MergePreview,busy: Boolean,cancel: () -> Unit,confirm: () -> Unit) {
    AlertDialog(onDismissRequest = { if (!busy) cancel() },
        title = { Text("合并预览") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(plan.server)
                Text("目标账号 · " + plan.account)
                fun number(value: Int) = value.toString()
                for (row in listOf(
                    listOf("内容","本机","服务器"),
                    listOf("日记",number(plan.localDiaries),number(plan.remoteDiaries)),
                    listOf("照片引用",number(plan.localPhotos),number(plan.remotePhotos)),
                    listOf("待办",number(plan.localTodos),number(plan.remoteTodos))
                )) Row(Modifier.fillMaxWidth()) { row.forEach { Text(it,Modifier.weight(1f)) } }
                Text("相同记录 " + plan.same + " 条 · 冲突 " + plan.conflicts + " 条")
                Text("按记录 ID 核对。确认后先备份，再双向同步。相同内容跳过，冲突保留本机修改供比较。草稿不会上传。")
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(confirm,enabled = !busy) { Text("确认合并") } },
        dismissButton = { TextButton(cancel,enabled = !busy) { Text("暂不同步") } })
}
