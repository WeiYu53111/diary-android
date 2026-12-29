package com.wy.diary.ui.screen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.wy.diary.viewmodel.ReviewViewModel

@Composable
fun ReviewDialog(vm: ReviewViewModel) {
    val state by vm.ui.collectAsState()
    val s = state ?: return
    val selected = s.rows?.filter { it.checked }
    JournalTheme {
        AlertDialog(onDismissRequest = vm::close,
            title = { Text(if (s.rows == null) "从这篇日记提取待办？" else "待办建议") },
            text = {
                Column {
                    if (s.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    s.message?.let { Text(it) }
                    if (s.rows == null) Text("将把这篇日记的日期和正文发送给服务器配置的 AI 服务。只有你确认的建议才会加入待办。")
                    else LazyColumn(Modifier.heightIn(max = 400.dp)) {
                        items(s.rows, key = { it.index }) { row ->
                            val item = row.suggestion
                            Column(Modifier.padding(vertical = 6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(row.checked, { vm.change(row.copy(checked = it)) }, enabled = !s.busy)
                                    OutlinedTextField(item.title,
                                        { vm.change(row.copy(suggestion = item.copy(title = it))) },
                                        enabled = !s.busy, label = { Text("标题") })
                                }
                                if (row.checked) {
                                    OutlinedTextField(item.description.orEmpty(),
                                        { vm.change(row.copy(suggestion = item.copy(description = it))) },
                                        enabled = !s.busy, label = { Text("备注") })
                                    Text(item.dueDate?.let { "计划及截止日期 $it" } ?: "计划今天 · 无截止日期")
                                    TextButton(onClick = {
                                        val levels = listOf("LOW", "MEDIUM", "HIGH", "URGENT")
                                        vm.change(row.copy(suggestion = item.copy(
                                            priority = levels[(levels.indexOf(item.priority) + 1) % levels.size])))
                                    }, enabled = !s.busy) {
                                        Text("优先级 " + when (item.priority) {
                                            "URGENT" -> "紧急"
                                            "HIGH" -> "高"
                                            "LOW" -> "低"
                                            else -> "中"
                                        })
                                    }
                                    if (item.dueDate != null) TextButton(onClick = {
                                        vm.change(row.copy(suggestion = item.copy(dueDate = null)))
                                    }, enabled = !s.busy) { Text("清除截止日期") }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (s.rows?.isEmpty() == true) TextButton(vm::close) { Text("知道了") }
                else TextButton(vm::confirm, enabled = !s.busy && (selected == null ||
                    (selected.isNotEmpty() && selected.all { it.suggestion.title.trim().length in 1..255 }))) {
                    Text(if (selected == null) "开始提取" else "添加 ${selected.size} 项")
                }
            },
            dismissButton = {
                if (s.rows?.isEmpty() != true) TextButton(vm::close, enabled = !s.busy) {
                    Text(if (s.rows == null) "取消" else "忽略剩余建议")
                }
            })
    }
}
