package com.wy.diary.ui.screen

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wy.diary.activity.SettingsActivity
import com.wy.diary.viewmodel.SyncViewModel
import java.text.DateFormat
import java.util.Date

@Composable
internal fun SettingsButton() {
    val context = LocalContext.current
    IconButton({ context.startActivity(Intent(context, SettingsActivity::class.java)) }) {
        Icon(Icons.Outlined.Settings, "设置")
    }
}

@Composable
internal fun SettingsScreen(vm: SyncViewModel, back: () -> Unit, serverBackup: () -> Unit) {
    var local by rememberSaveable { mutableStateOf(false) }
    val damaged by vm.damaged.collectAsState()
    val restored by vm.restored.collectAsState()
    if (local || damaged || restored) {
        LocalBackupScreen(vm,damaged,restored) { local = false }
        return
    }
    SyncHost(vm) { openSync ->
        LaunchedEffect(vm) { vm.refreshConnection() }
        val counts by vm.localCounts.collectAsState()
        val snapshots by vm.snapshotList.collectAsState()
        val failure by vm.autoBackupFailure.collectAsState()
        val owner by vm.owner.collectAsState()
        val paired by vm.paired.collectAsState()
        val binding by vm.binding.collectAsState()
        val error by vm.pairing.collectAsState()
        val latest = snapshots.firstOrNull()
        val backup = when {
            owner.isNotEmpty() && failure == owner -> "自动备份失败，请检查可用空间"
            latest == null -> "创建快照、导出或离线导入 ZIP"
            else -> "最近快照 · " + DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT)
                .format(Date(latest.time)) + if (latest.missing > 0) " · 缺图 " + latest.missing else ""
        }
        val connection = when {
            binding == null && error.error != null -> "请检查设备授权"
            binding == null -> "未连接 · 可随时配对"
            !paired -> "需要重新授权或核对地址"
            vm.paused(owner) -> "已配对 · 等待确认合并"
            else -> "已启用 · " + binding?.server.orEmpty()
        }
        JournalTheme {
            var privacy by rememberSaveable { mutableStateOf(false) }
            BackHandler(enabled = privacy) { privacy = false }
            val navigateBack = { if (privacy) privacy = false else back() }
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.safeDrawingPadding().fillMaxSize(),horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        IconButton(navigateBack) { Icon(Icons.Outlined.ArrowBack,"返回") }
                        Text(if (privacy) "隐私与安全" else "设置",style = MaterialTheme.typography.titleLarge)
                    }
                    Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(20.dp),verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        if (privacy) {
                            Text("本机数据",style = MaterialTheme.typography.titleMedium)
                            Text("日记、照片、待办和草稿保存在应用内。请使用系统锁屏保护设备。卸载或清除数据前，请将备份导出到应用之外。")
                            Text("导出文件",style = MaterialTheme.typography.titleMedium)
                            Text("本机 ZIP 包含私人正文、草稿和照片，未加密。请保存在受保护的位置，仅导入可信来源的文件。")
                            Text("服务器访问",style = MaterialTheme.typography.titleMedium)
                            Text("首次配对后需确认合并才开始同步。草稿不会上传。解绑不会删除服务器已保存的内容。手机丢失时请在服务器撤销设备授权。")
                        } else {
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                                Column(Modifier.fillMaxWidth().padding(20.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text("本机存储",style = MaterialTheme.typography.titleMedium)
                                    Text(counts?.let { "${it.diaries} 篇日记  ·  ${it.todos} 条待办  ·  ${it.drafts} 份草稿" }
                                        ?: "暂未读取到本机统计")
                                    Text("离线可用。换机或卸载前，请先导出 ZIP。",style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            SettingsRow(Icons.Outlined.Backup,"本机备份与恢复",backup) { local = true }
                            SettingsRow(Icons.Outlined.Lock,"隐私与安全","本机数据、导出文件和设备授权") { privacy = true }
                            Text("可选服务",style = MaterialTheme.typography.labelLarge,color = MaterialTheme.colorScheme.primary)
                            SettingsRow(Icons.Outlined.Sync,"服务器同步",connection,openSync)
                            if (paired) SettingsRow(Icons.Outlined.CloudDownload,"服务器备份与恢复",
                                "下载个人备份或恢复旧版历史日记",serverBackup)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsRow(icon: ImageVector,title: String,summary: String,open: () -> Unit) {
    OutlinedCard(onClick = open,modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp),verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(icon,null,tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title,style = MaterialTheme.typography.titleMedium)
                Text(summary,style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Outlined.ChevronRight,null)
        }
    }
}
