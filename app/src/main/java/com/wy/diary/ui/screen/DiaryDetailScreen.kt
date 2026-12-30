package com.wy.diary.ui.screen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wy.diary.components.JournalPhoto
import com.wy.diary.data.model.DiaryDetailItem
import com.wy.diary.data.model.DiaryDetailUiState
import com.wy.diary.ui.theme.DiaryAndroidTheme

@Composable
fun DiaryDetailScreen(
    uiState: DiaryDetailUiState,
    onBackClick: () -> Unit,
    onImageClick: (List<String>, Int) -> Unit,
    onEdit: () -> Unit,
    onAdd: () -> Unit = {},
    onExtract: () -> Unit = {}
) = JournalTheme { dark ->
    val colors = MaterialTheme.colorScheme
    val diary = uiState.diary
    var enlarged by rememberSaveable { mutableStateOf(false) }
    Scaffold(containerColor = colors.surface, contentColor = colors.onSurface) { insets ->
        Column(Modifier.fillMaxSize().padding(insets), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBackClick) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回历史") }
                Text("日记详情", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { enlarged = !enlarged }) { Text(if (enlarged) "标准字号" else "大字号") }
                if (diary != null && !uiState.isLoading) {
                    TextButton(onClick = onEdit) { Text("编辑") }
                }
            }
            when {
                uiState.isLoading -> CircularProgressIndicator(Modifier.padding(32.dp))
                diary == null -> Text(uiState.errorMessage ?: "找不到这篇日记", Modifier.padding(24.dp))
                else -> {
                    val paragraphs = remember(diary.content) { diary.content.split("\n") }
                    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
                        item {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                                JournalLandscape(Modifier.fillMaxWidth().height(130.dp), colors.surface, dark)
                                Column(Modifier.padding(horizontal = 22.dp)) {
                                    Text(diary.logTime, fontFamily = FontFamily.Serif,
                                        style = MaterialTheme.typography.headlineSmall)
                                    Text(listOf(diary.logWeek, diary.logLunar).filter { it.isNotEmpty() }.joinToString("  ·  "),
                                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                                }
                            }
                        }
                        item {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                OutlinedButton(onClick = onAdd) { Text("添加待办") }
                                if (diary.content.isNotBlank()) {
                                    TextButton(onClick = onExtract) { Text("AI 提取待办") }
                                }
                            }
                        }
                        if (diary.content.isNotBlank()) {
                            items(paragraphs) { paragraph ->
                                Text(paragraph, modifier = Modifier.padding(horizontal = 24.dp),
                                    fontSize = if (enlarged) 21.sp else 17.sp,
                                    lineHeight = if (enlarged) 37.sp else 31.sp)
                            }
                        }
                        items((diary.images.size + 2) / 3) { row ->
                            Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                repeat(3) { column ->
                                    val index = row * 3 + column
                                    if (index < diary.images.size) {
                                        JournalPhoto(diary.images[index], index, Modifier.weight(1f).aspectRatio(1f)) {
                                            onImageClick(diary.images, index)
                                        }
                                    } else Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                        item {
                            Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                HorizontalDivider(color = colors.primary.copy(alpha = .18f))
                                if (diary.address.isNotBlank() && diary.address != "未选择地址") {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Outlined.LocationOn, null, Modifier.size(16.dp), tint = colors.primary)
                                        Spacer(Modifier.width(4.dp))
                                        Text(diary.address, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                                Text(listOf(diary.createTimeFormatted, "${diary.content.length} 字")
                                    .filter { it.isNotBlank() }.joinToString("  ·  "),
                                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 320)
@Composable
fun DiaryDetailPreview() {
    val entry = DiaryDetailItem("1", "2026-12-03", "星期四", "十月廿五",
        "下班时刚好赶上落日，沿着湖边绕了一圈。\n\n走到木桥的时候，一只白鹭从芦苇丛里飞了出来。水面很静，能看到翅膀扫过的倒影。",
        emptyList(), "12月03日 18:40", "湖滨公园")
    DiaryAndroidTheme(darkTheme = false, dynamicColor = false) {
        DiaryDetailScreen(DiaryDetailUiState(isLoading = false, diary = entry), {}, { _, _ -> }, onEdit = {})
    }
}
