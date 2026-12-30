package com.wy.diary.ui.screen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.accompanist.swiperefresh.SwipeRefresh
import com.google.accompanist.swiperefresh.rememberSwipeRefreshState
import com.wy.diary.components.DiaryCard
import com.wy.diary.components.DiaryNavigation
import com.wy.diary.data.model.DiaryHistoryUIState
import com.wy.diary.data.model.DiaryItem
import com.wy.diary.ui.theme.DiaryAndroidTheme

@Composable
fun DiaryHistoryScreen(
    uiState: DiaryHistoryUIState,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onDiaryClick: (DiaryItem) -> Unit,
    onDeleteClick: (DiaryItem) -> Unit,
    onImageClick: (List<String>, Int) -> Unit,
    onWriteClick: () -> Unit,
    onBackupClick: () -> Unit,
    onNavigateToTodo: () -> Unit,
    unmetered: Boolean = false,
    onNetworkChange: (Boolean) -> Unit = {}
) = JournalTheme { dark ->
    val scroll = rememberLazyListState()
    val loadMore by rememberUpdatedState(onLoadMore)
    val entries = uiState.diaryItems
    var pending by remember { mutableStateOf<DiaryItem?>(null) }
    val colors = MaterialTheme.colorScheme
    val ready = uiState.hasMoreData && !uiState.isLoading && !uiState.isRefreshing && !uiState.loadFailed
    LaunchedEffect(scroll, entries.size, ready) {
        if (!ready || entries.isEmpty()) return@LaunchedEffect
        snapshotFlow { (scroll.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= entries.size - 2 }
            .collect { if (it) loadMore() }
    }
    Scaffold(
        containerColor = colors.surface, contentColor = colors.onSurface,
        bottomBar = { DiaryNavigation("history", onWrite = onWriteClick, onTodo = onNavigateToTodo, onRefresh = onRefresh) }
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(start = 22.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.History, null, Modifier.size(23.dp), tint = colors.primary)
                Spacer(Modifier.width(9.dp))
                Text("日记回顾", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                var settings by remember { mutableStateOf(false) }
                IconButton(onClick = { settings = true }) { Icon(Icons.Outlined.Sync, "同步设置") }
                if (settings) AlertDialog(onDismissRequest = { settings = false },
                    title = { Text("日记同步") },
                    text = {
                        Column {
                            Text(uiState.syncMessage.ifBlank { "日记保存在本机，联网后后台同步正文和照片。" })
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("仅使用非计费网络", Modifier.weight(1f))
                                Switch(checked = unmetered, onCheckedChange = onNetworkChange)
                            }
                        }
                    },
                    confirmButton = { TextButton({ onRefresh(); settings = false }) { Text("立即同步") } },
                    dismissButton = { TextButton({ settings = false }) { Text("关闭") } })
                TextButton(onClick = onBackupClick) {
                    Icon(Icons.Outlined.Backup, null, Modifier.size(19.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("备份")
                }
            }
            if (uiState.syncMessage.isNotBlank()) {
                TextButton(onClick = onRefresh) { Text(uiState.syncMessage) }
            }
            if (uiState.loadFailed && uiState.retryRefresh && entries.isNotEmpty()) {
                TextButton(onClick = onRefresh) { Text("刷新失败，点击重试") }
            }
            SwipeRefresh(
                state = rememberSwipeRefreshState(uiState.isRefreshing),
                onRefresh = onRefresh, modifier = Modifier.widthIn(max = 720.dp).fillMaxSize()
            ) {
                LazyColumn(state = scroll, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    if (entries.isEmpty()) {
                        item {
                            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                JournalLandscape(Modifier.fillMaxWidth().height(140.dp), colors.surface, dark)
                                Spacer(Modifier.height(28.dp))
                                when {
                                    uiState.isLoading || uiState.isRefreshing -> CircularProgressIndicator()
                                    uiState.syncMessage.isNotBlank() -> {
                                        Text("本机暂时没有日记")
                                        Text("首次使用请连接服务器同步历史记录", style = MaterialTheme.typography.bodySmall)
                                        TextButton(onClick = onWriteClick) { Text("写日记") }
                                    }
                                    uiState.loadFailed -> {
                                        Text("暂时无法加载日记")
                                        TextButton(onClick = onRefresh) { Text("重新加载") }
                                    }
                                    else -> {
                                        Text("还没有写过日记", style = MaterialTheme.typography.titleMedium)
                                        Spacer(Modifier.height(16.dp))
                                        Button(onClick = onWriteClick) { Text("写第一篇") }
                                    }
                                }
                            }
                        }
                    }
                    itemsIndexed(entries, key = { _, entry -> entry.diaryId }) { index, entry ->
                        val month = entry.logTime.monthLabel()
                        if (index == 0) {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                                JournalLandscape(Modifier.fillMaxWidth().height(112.dp), colors.surface, dark)
                                Column(Modifier.padding(start = 22.dp)) {
                                    Text(month, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Serif)
                                    val count = "共 ${uiState.totalCount} 篇日记"
                                    Text(count, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                }
                            }
                        } else if (entries[index - 1].logTime.monthLabel() != month) {
                            Text(month, modifier = Modifier.padding(start = 22.dp, top = 24.dp, bottom = 4.dp),
                                style = MaterialTheme.typography.titleLarge, color = colors.primary)
                        }
                        DiaryCard(entry, { onDiaryClick(entry) }, { pending = entry }, onImageClick)
                    }
                    if (entries.isNotEmpty() && !uiState.retryRefresh && (uiState.hasMoreData || uiState.loadFailed)) {
                        item {
                            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                                if (uiState.isLoading) CircularProgressIndicator(Modifier.size(24.dp))
                                else TextButton(onClick = if (uiState.hasMoreData && !uiState.retryRefresh) onLoadMore else onRefresh) {
                                    Text(if (uiState.loadFailed) "加载失败，点击重试" else "加载更多")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    pending?.let { entry ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("删除这篇日记？") },
            text = { Text("将删除 ${entry.logTime} 的这篇日记及其照片。") },
            confirmButton = {
                TextButton(onClick = { pending = null; onDeleteClick(entry) }) { Text("删除", color = colors.error) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("取消") } }
        )
    }
}

internal fun String.monthLabel(): String {
    val year = take(4).toIntOrNull() ?: return "往日记录"
    val month = drop(5).takeWhile { it.isDigit() }.toIntOrNull() ?: return "${year}年"
    return "${year}年${month}月"
}

@Preview(showBackground = true)
@Composable
fun HistoryPreview() {
    val entries = remember {
        List(120) { index ->
            val date = java.time.LocalDate.of(2026, 12, 3).minusDays(index.toLong())
            DiaryItem(index.toString(), date.toString(), date.format(java.time.format.DateTimeFormatter.ofPattern("EEEE", java.util.Locale.CHINA)),
                null, listOf("下班时刚好赶上落日，沿着湖边绕了一圈。", "书店新到了一本散文集，翻开第一页就读到了喜欢的句子。", "周末的早晨，给窗台上的薄荷换了一个花盆。")[index % 3],
                "", emptyList(), "18:40", if (index % 3 == 0) "湖滨公园" else null)
        }
    }
    DiaryAndroidTheme(darkTheme = false, dynamicColor = false) {
        DiaryHistoryScreen(DiaryHistoryUIState(diaryItems = entries, totalCount = entries.size),
            {}, {}, {}, {}, { _, _ -> }, {}, {}, {})
    }
}
