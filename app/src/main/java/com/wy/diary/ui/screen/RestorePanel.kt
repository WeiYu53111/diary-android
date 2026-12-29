package com.wy.diary.ui.screen

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wy.diary.data.remote.*
import com.wy.diary.viewmodel.RestoreViewModel

@Composable
fun RestorePanel(vm: RestoreViewModel, restored: () -> Unit) = JournalTheme {
    val s = vm.ui.collectAsState().value
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        if (it.isNotEmpty()) vm.preview(it)
    }
    LaunchedEffect(s.result) { if (s.result != null) restored() }
    OutlinedCard(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text("恢复历史日记", style = MaterialTheme.typography.titleMedium)
            Text("选择的个人备份将上传至当前服务器比对。确认后才写入，已有日记会保留。",
                style = MaterialTheme.typography.bodySmall)
            TextButton({ picker.launch(arrayOf("*/*")) }) { Text("选择本地 ZIP 或年度 JSON") }
            TextButton({ vm.preview(emptyList()) }) { Text("从服务器待下载的个人备份恢复") }
            TextButton(vm::history) { Text("查看恢复记录") }
        }
    }
    if (s == com.wy.diary.viewmodel.RestoreUi()) return@JournalTheme
    val preview = s.preview
    val rows = preview?.rows.orEmpty()
    val selected = rows.filter { it.key in s.selected }
    AlertDialog(onDismissRequest = vm::close,
        title = { Text(when {
            s.busy != null -> "请稍候"
            s.result != null -> "恢复完成"
            s.history != null -> "恢复记录"
            preview != null -> "恢复预览"
            else -> "恢复提示"
        }) },
        text = {
            when {
                s.busy != null -> Column {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(s.busy)
                }
                s.result != null -> ResultText(s.result)
                s.history != null -> LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    if (s.history.isEmpty()) item { Text("暂无恢复记录") }
                    items(s.history, key = { it.taskId }) { ResultText(it) }
                }
                else -> LazyColumn(Modifier.heightIn(max = 440.dp)) {
                    s.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
                    if (preview != null) {
                        item {
                            Text("新增 ${rows.count { it.kind == "NEW" }} 篇 · 已有 ${rows.count { it.kind == "EXISTS" }} 篇")
                            Text("已选 ${selected.size} 项 · 补回 ${selected.sumOf { it.photos }} 张照片")
                            if (selected.any { it.missing > 0 }) Text("部分图片缺失，仍将恢复正文", color = MaterialTheme.colorScheme.error)
                            Text("已删除和冲突项仅能另存副本。预览有效期 30 分钟。", style = MaterialTheme.typography.bodySmall)
                        }
                        items(rows.filter { it.kind != "EXISTS" || it.missing > 0 }, key = { it.key }) { row ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(row.key in s.selected, { vm.toggle(row) }, enabled = row.recommended || row.asCopy)
                                Column(Modifier.padding(vertical = 8.dp)) {
                                    Text(row.day + " · " + when (row.kind) {
                                        "NEW" -> "新增"
                                        "REPAIR" -> "补回照片"
                                        "DELETED" -> "已删除，另存副本"
                                        "CONFLICT" -> "有差异，另存副本"
                                        "IMAGE_CONFLICT" -> "同名图片不同，跳过"
                                        "DUPLICATE" -> "疑似重复，跳过"
                                        else -> "已存在"
                                    })
                                    Text(row.summary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (row.missing > 0) Text("缺少 ${row.missing} 张照片")
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (s.busy == null) {
                if (preview != null) TextButton(vm::confirm, enabled = selected.isNotEmpty()) {
                    Text("确认恢复 ${selected.size} 项")
                } else TextButton(vm::close) { Text("关闭") }
            }
        },
        dismissButton = {
            if (preview != null && s.busy == null) TextButton(vm::close) { Text("取消") }
        })
}

@Composable
private fun ResultText(r: RestoreResult) {
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(r.finishedAt)
        Text("新增 ${r.restored} 篇 · 补回 ${r.photos} 张照片")
        if (r.missing > 0) Text("缺少 ${r.missing} 张照片", color = MaterialTheme.colorScheme.error)
    }
}
