package com.wy.diary.ui.screen

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wy.diary.activity.WriteActivity
import com.wy.diary.viewmodel.SyncViewModel
import java.text.DateFormat
import java.util.Date

@Composable
fun ArchiveButton(vm: SyncViewModel,enabled: Boolean = true) {
    val context = LocalContext.current
    val loading by vm.importing.collectAsState()
    val error by vm.importError.collectAsState()
    val selected by vm.preview.collectAsState()
    val done by vm.imported.collectAsState()
    val file = selected
    var replace by remember(file) { mutableStateOf(false) }
    var confirm by remember(file) { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        it?.let(vm::chooseArchive)
    }
    TextButton({ picker.launch(arrayOf("application/zip","application/x-zip-compressed","application/octet-stream")) },
        enabled = enabled && !loading) { Text("离线导入 ZIP") }

    when {
        loading -> AlertDialog(onDismissRequest = {},confirmButton = {},
            title = { Text(if (file == null) "正在校验备份" else "正在恢复到本机") },
            text = { LinearProgressIndicator(Modifier.fillMaxWidth()) })
        done -> AlertDialog(onDismissRequest = {},
            title = { Text("本机恢复完成") },
            text = { Text("现在可以离线读写。服务器同步已暂停，请在历史页的同步管理中核对并启用。额外的草稿在本机备份页继续编辑。") },
            confirmButton = { TextButton({
                context.startActivity(Intent(context,WriteActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            }) { Text("进入日记") } })
        error != null -> AlertDialog(onDismissRequest = vm::cancelImport,
            title = { Text("没有完成导入") },text = { Text(error.orEmpty()) },
            confirmButton = { TextButton(vm::cancelImport) { Text("知道了") } })
        file != null -> {
            val info = file.info
            AlertDialog(onDismissRequest = vm::cancelImport,
                title = { Text(if (confirm) "确认完整恢复？" else "备份预览") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(DateFormat.getDateTimeInstance().format(Date(info.time)))
                        Text("${info.diaries} 篇日记 · ${info.drafts} 份草稿 · ${info.todos} 项待办 · ${info.photos} 张照片")
                        if (info.missing > 0) Text("备份缺少 ${info.missing} 张照片，无法离线还原这些原图。",color = MaterialTheme.colorScheme.error)
                        if (file.differentAccount) Text("来源账号或服务器不同，将按当前设备的账号重新建立记录和关联。")
                        Text("仅导入正文、草稿、待办和照片。不会执行旧设备的删除任务。仅导入可信文件。")
                        if (!file.guest && !confirm) {
                            Row {
                                FilterChip(!replace,{ replace = false },{ Text("合并恢复") })
                                Spacer(Modifier.width(10.dp))
                                FilterChip(replace,{ replace = true },{ Text("完整恢复") })
                            }
                        }
                        if (replace) Text("先备份当前状态，再替换本机当前账号的全部日记、草稿、待办和同步队列。服务器不会被清空。",
                            color = MaterialTheme.colorScheme.error)
                        else Text("已有内容会保留，相同记录跳过，有差异的记录另存副本。")
                    }
                },
                confirmButton = { TextButton({
                    if (replace && !confirm) confirm = true else vm.confirmArchive(replace)
                }) { Text(if (confirm) "确认替换" else if (replace) "下一步" else "确认导入") } },
                dismissButton = { TextButton({ if (confirm) confirm = false else vm.cancelImport() }) {
                    Text(if (confirm) "返回" else "取消")
                } })
        }
    }
}
