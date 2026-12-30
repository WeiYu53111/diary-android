package com.wy.diary.ui.screen

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.hutool.core.date.ChineseDate
import coil.compose.AsyncImage
import com.wy.diary.components.DiaryNavigation
import com.wy.diary.data.model.DiaryUiState
import com.wy.diary.data.model.SavingStep
import com.wy.diary.ui.theme.DiaryAndroidTheme

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun DiaryScreen(
    uiState: DiaryUiState,
    onAddPhotoClick: () -> Unit,
    onRemovePhoto: (Uri) -> Unit,
    onEditorContentChange: (String) -> Unit,
    onAddressChange: (String) -> Unit,
    onSaveClick: () -> Unit,
    onNavigateToHistory: () -> Unit,
    onNavigateToTodo: () -> Unit
) {
    JournalTheme { dark ->
        val colors = MaterialTheme.colorScheme
        var editingLocation by rememberSaveable { mutableStateOf(false) }
        var ruled by rememberSaveable { mutableStateOf(true) }
        val location = uiState.address.takeUnless { it == "未选择地址" }.orEmpty()
        val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val canSave = !uiState.unavailable && !uiState.importingPhoto && !uiState.isSaving && (uiState.editorContent.isNotBlank() || uiState.photos.isNotEmpty())

        Scaffold(
            containerColor = colors.surface,
            contentColor = colors.onSurface,
            bottomBar = {
                if (!keyboard) {
                    DiaryNavigation("write", onTodo = onNavigateToTodo, onHistory = onNavigateToHistory)
                }
            }
        ) { insets ->
            BoxWithConstraints(
                Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding(),
                contentAlignment = Alignment.TopCenter
            ) {
                val compact = keyboard || maxHeight < 400.dp
                Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 22.dp, end = 18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.AutoStories, null, tint = colors.primary, modifier = Modifier.size(23.dp))
                        Spacer(Modifier.width(9.dp))
                        Text(if (uiState.editing) "编辑日记" else "今日日记", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        SettingsButton()
                        IconToggleButton(checked = ruled, onCheckedChange = { ruled = it }) {
                            Icon(if (ruled) Icons.Outlined.Subject else Icons.Outlined.CropSquare,
                                if (ruled) "隐藏横线" else "显示横线")
                        }
                        Button(
                            onClick = onSaveClick, enabled = canSave,
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                            colors = ButtonDefaults.buttonColors(
                                disabledContainerColor = colors.primaryContainer,
                                disabledContentColor = colors.onSurfaceVariant
                            )
                        ) { Text("保存") }
                    }
                    if (uiState.importingPhoto || uiState.draftSaved || uiState.unavailable) {
                        Text(when {
                            uiState.unavailable -> "无法读取本地数据，请检查登录和存储空间"
                            uiState.importingPhoto -> "正在复制照片到本机…"
                            else -> "草稿已保存到本机"
                        }, Modifier.padding(horizontal = 24.dp), color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall)
                    }
                    if (!compact && !uiState.editing) DateLandscape(dark)
                    Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 24.dp)) {
                        JournalEditor(
                            text = uiState.editorContent, onChange = onEditorContentChange,
                            readOnly = uiState.unavailable || uiState.isSaving, ruled = ruled,
                            modifier = Modifier.fillMaxWidth().weight(1f)
                        )
                        if (uiState.photos.isNotEmpty() && !compact) PhotoStrip(uiState.photos, onRemovePhoto)
                    }
                    HorizontalDivider(color = colors.onSurface.copy(alpha = .11f))
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if (compact) 0.dp else 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onAddPhotoClick) {
                            Icon(Icons.Outlined.Image, null, Modifier.size(21.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (uiState.photos.isEmpty()) "照片" else "照片 ${uiState.photos.size}")
                        }
                        Box(Modifier.weight(1f)) {
                            TextButton(onClick = { editingLocation = true }) {
                                Icon(Icons.Outlined.LocationOn, null, Modifier.size(21.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(location.ifBlank { "地点" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Text("${uiState.editorContent.length} 字", Modifier.padding(end = 10.dp),
                            style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
        if (editingLocation) LocationDialog(location, onAddressChange) { editingLocation = false }
        if (uiState.isSaving) SavingOverlay(uiState.savingStep, uiState.saveProgress)
    }
}

@Composable
private fun JournalEditor(
    text: String, onChange: (String) -> Unit, readOnly: Boolean, ruled: Boolean, modifier: Modifier
) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.bodyLarge.copy(
        color = colors.onSurface, fontSize = 17.sp, lineHeight = 36.sp,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
    )
    BasicTextField(
        value = text, onValueChange = onChange, readOnly = readOnly,
        textStyle = style, cursorBrush = SolidColor(colors.primary),
        modifier = modifier.drawBehind {
            if (ruled) {
                val step = style.lineHeight.toPx()
                var y = step
                while (y <= size.height) {
                    drawLine(colors.primary.copy(alpha = .16f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                    y += step
                }
            }
        },
        decorationBox = { field ->
            Box(Modifier.fillMaxSize()) {
                if (text.isEmpty()) Text("写下今天，哪怕只有一句。", style = style, color = colors.onSurfaceVariant)
                field()
            }
        }
    )
}

@Composable
private fun LocationDialog(location: String, onAddressChange: (String) -> Unit, dismiss: () -> Unit) {
    var draft by rememberSaveable { mutableStateOf(location) }
    AlertDialog(
        onDismissRequest = { dismiss() },
        title = { Text("记录地点") },
        text = {
            OutlinedTextField(
                value = draft, onValueChange = { draft = it }, singleLine = true,
                label = { Text("地点") }, placeholder = { Text("例如，湖边的咖啡馆") },
                trailingIcon = {
                    if (draft.isNotEmpty()) IconButton(onClick = { draft = "" }) {
                        Icon(Icons.Outlined.Clear, "清空地点")
                    }
                }
            )
        },
        confirmButton = {
            TextButton(onClick = {
                onAddressChange(draft.trim().ifBlank { "未选择地址" })
                dismiss()
            }) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = { dismiss() }) { Text("取消") } }
    )
}

@Composable
private fun DateLandscape(dark: Boolean) {
    val today by produceState(LocalDate.now()) {
        while (true) {
            val now = java.time.ZonedDateTime.now()
            value = now.toLocalDate()
            val midnight = value.plusDays(1).atStartOfDay(now.zone)
            kotlinx.coroutines.delay(java.time.Duration.between(now, midnight).toMillis().coerceAtLeast(1))
        }
    }
    val lunar = remember(today) { ChineseDate(java.util.Date()) }
    val weekday = today.format(DateTimeFormatter.ofPattern("EEEE", Locale.CHINESE))
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        JournalLandscape(Modifier.fillMaxWidth().height(if (maxWidth < 360.dp) 126.dp else 154.dp), colors.surface, dark)
        Column(Modifier.padding(start = 24.dp, top = 8.dp, bottom = 12.dp)) {
            Text("${today.year} 年 ${today.monthValue} 月", color = colors.primary,
                style = MaterialTheme.typography.labelLarge, letterSpacing = 1.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("%02d".format(Locale.ROOT, today.dayOfMonth), fontSize = 54.sp,
                    lineHeight = 58.sp, fontFamily = FontFamily.Serif, letterSpacing = (-2).sp)
                Spacer(Modifier.width(13.dp))
                Column {
                    Text(weekday, style = MaterialTheme.typography.titleSmall)
                    Text("农历 ${lunar.chineseMonthName}${lunar.chineseDay}",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun PhotoStrip(photos: List<Uri>, onRemove: (Uri) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(photos) { uri ->
            Box(Modifier.size(76.dp).clip(MaterialTheme.shapes.medium)) {
                AsyncImage(
                    model = uri, contentDescription = "已选照片",
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                )
                IconButton(onClick = { onRemove(uri) }, modifier = Modifier.align(Alignment.TopEnd)) {
                    Icon(Icons.Default.Close, "移除照片", tint = Color.White,
                        modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), CircleShape)
                            .padding(4.dp).size(16.dp))
                }
            }
        }
    }
}

@Composable
fun SavingOverlay(
    step: SavingStep,
    progress: Float
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.5f))
            .clickable(enabled = false) { /* 拦截点击事件 */ },
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier
                .padding(16.dp)
                .width(300.dp),
            shape = RoundedCornerShape(16.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
        ) {
            Column(
                modifier = Modifier
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator()
                
                Spacer(modifier = Modifier.height(24.dp))
                
                Text(
                    text = "正在保存日记",
                    style = MaterialTheme.typography.titleLarge
                )
                
                Spacer(modifier = Modifier.height(8.dp))
                
                Text(
                    text = when(step) {
                        SavingStep.PREPARING -> "正在准备数据..."
                        SavingStep.UPLOADING_IMAGES -> "正在上传图片..."
                        SavingStep.SAVING_CONTENT -> "正在保存日记内容..."
                        SavingStep.FINALIZING -> "正在完成保存..."
                        SavingStep.NONE -> "处理中..."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
                
                Spacer(modifier = Modifier.height(16.dp))
                
                // 线性进度条
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth()
                )
                
                // 显示百分比
                Text(
                    text = "${(progress * 100).toInt()}%",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Preview(name = "浅色信纸", showBackground = true)
@Composable
fun DiaryScreenPreview() = JournalPreview(dark = false)

@Preview(name = "夜间信纸", showBackground = true, widthDp = 320, heightDp = 640)
@Composable
fun DiaryNightPreview() = JournalPreview(dark = true)

@Composable
private fun JournalPreview(dark: Boolean) {
    DiaryAndroidTheme(darkTheme = dark, dynamicColor = false) {
        DiaryScreen(
            uiState = DiaryUiState(editorContent = "傍晚沿着湖边走了一圈。\n风停下来的时候，水面上又多了一座山。", address = "北京市海淀区"),
            onAddPhotoClick = {},
            onRemovePhoto = {},
            onEditorContentChange = {},
            onAddressChange = {},
            onSaveClick = {},
            onNavigateToHistory = {},
            onNavigateToTodo = {}
        )
    }
}
