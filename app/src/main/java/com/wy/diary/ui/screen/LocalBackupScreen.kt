package com.wy.diary.ui.screen

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wy.diary.activity.LoginActivity
import com.wy.diary.sync.LocalSnapshot
import com.wy.diary.viewmodel.SyncViewModel
import java.text.DateFormat
import java.util.Date

@Composable
internal fun LocalBackupScreen(vm: SyncViewModel,damaged: Boolean,restored: Boolean,back: () -> Unit) = JournalTheme {
    val context = LocalContext.current
    val account by vm.owner.collectAsState()
    val list by vm.snapshotList.collectAsState()
    val drafts by vm.drafts.collectAsState()
    val failed by vm.autoBackupFailure.collectAsState()
    val busy by vm.backupBusy.collectAsState()
    val message by vm.backupMessage.collectAsState()
    var selection by remember(account) { mutableStateOf<LocalSnapshot?>(null) }
    var action by remember(account) { mutableStateOf("") }
    var exportId by rememberSaveable { mutableStateOf("") }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val item = list.find { it.owner == account && it.id == exportId }
        if (item != null && uri != null) vm.exportSnapshot(item,uri)
        exportId = ""
    }
    BackHandler(enabled = busy || restored || !damaged) { if (!busy && !restored) back() }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().fillMaxSize(),horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (!damaged && !restored) IconButton(onClick = back,enabled = !busy) {
                    Icon(Icons.Outlined.ArrowBack,"返回")
                }
                Text(if (damaged) "本机数据库异常" else "本机备份与恢复",
                    Modifier.padding(horizontal = 12.dp),style = MaterialTheme.typography.titleLarge)
            }
            if (restored) {
                Text("已切换到恢复后的数据，请重新进入应用。",Modifier.padding(20.dp))
                Button({
                    context.startActivity(Intent(context,LoginActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                }) { Text("重新进入") }
                return@Column
            }
            if (account.isNotEmpty() && account == failed) Text("自动备份未完成，请检查可用空间，系统将重试。",color = MaterialTheme.colorScheme.error)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (message.isNotBlank()) Text(message,Modifier.padding(12.dp))
            if (!damaged) ArchiveButton(vm,!busy)
            LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxWidth(),contentPadding = PaddingValues(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item {
                    Card {
                        Column(Modifier.padding(18.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (damaged) {
                                Text("原文件已保留",style = MaterialTheme.typography.titleMedium)
                                Text("请选择可用快照。也可以在独立新库中同步服务器数据，未上传的内容和草稿只能从本机找回。")
                                OutlinedButton({ selection = null; action = "server" },
                                    enabled = !busy && account.isNotEmpty()) { Text("从服务器重新同步") }
                            } else {
                                Text("每天自动备份 · 保留最近 7 天",style = MaterialTheme.typography.titleMedium)
                                Text("包含日记、草稿、待办、同步队列和本机已有的照片。卸载应用或清除数据会删除本机备份。")
                                Button(vm::saveSnapshot,Modifier.fillMaxWidth(),enabled = !busy && account.isNotEmpty()) {
                                    Text("立即备份")
                                }
                            }
                        }
                    }
                }
                items(drafts.filter { it.owner == account },key = { it.slot }) { draft ->
                    OutlinedButton({
                        context.startActivity(Intent(context,com.wy.diary.activity.WriteActivity::class.java)
                            .putExtra("pending_id",draft.slot))
                    },enabled = !busy) { Text("继续编辑导入草稿 · " + draft.slot.takeLast(6)) }
                }
                val itemsForOwner = list.filter { it.owner == account }
                item {
                    Text("可选快照 · ${itemsForOwner.size}",style = MaterialTheme.typography.titleMedium)
                    if (itemsForOwner.isEmpty()) Text(if (account.isEmpty()) "请先登录" else "暂无可读取的快照")
                }
                items(itemsForOwner,key = { it.id }) { item ->
                    OutlinedCard {
                        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(item.reason,style = MaterialTheme.typography.titleMedium)
                            Text(DateFormat.getDateTimeInstance().format(Date(item.time)))
                            Text("${item.diaries} 篇日记 · ${item.drafts} 份草稿 · ${item.todos} 项待办 · ${item.photos} 张照片")
                            if (item.missing > 0) Text("缺少 ${item.missing} 张原图",color = MaterialTheme.colorScheme.error)
                            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.End) {
                                TextButton({ selection = item; action = "export" },enabled = !busy) { Text("导出") }
                                TextButton({ selection = item; action = "restore" },enabled = !busy) { Text("恢复") }
                            }
                        }
                    }
                }
            }
        }
    }
    if (action.isNotEmpty()) AlertDialog(
        onDismissRequest = { action = "" },
        title = { Text(when (action) {
            "export" -> "导出未加密的 ZIP？"
            "server" -> "在新库中重新同步？"
            else -> "恢复所选快照？"
        }) },
        text = { Text(when (action) {
            "export" -> "文件包含私人正文和照片，请选择可信的保存位置。可在新手机登录页或本机备份页离线导入。"
            "server" -> "损坏的数据库将原样保留。新库需要联网才能取回服务器数据，其他账号重新登录后也需同步。"
            else -> (if (damaged) "保留故障库，在新库恢复当前账号。" else "先备份当前状态，再替换当前账号的本机数据。") +
                "快照中的待上传修改和删除将继续同步。恢复后需要重新进入应用。"
        }) },
        confirmButton = { TextButton({
            if (action == "export") selection?.let {
                exportId = it.id
                create.launch("diary-${it.time}.zip")
            } else vm.restoreSnapshot(selection)
            action = ""
        }) { Text("确认") } },
        dismissButton = { TextButton({ action = "" }) { Text("取消") } })
}
