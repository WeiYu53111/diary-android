package com.wy.diary.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.wy.diary.data.model.DiaryItem

@Composable
fun DiaryCard(
    diary: DiaryItem,
    onDiaryClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onImageClick: (List<String>, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val day = diary.logTime.substringAfterLast('-').substringAfterLast('月').removeSuffix("日")
    val address = diary.address.orEmpty().takeUnless { it == "未选择地址" }.orEmpty()
    val metadata = remember(diary.createTimeFormatted, diary.logLunar) {
        val time = diary.createTimeFormatted.substringAfterLast(' ')
        listOf(time, diary.logLunar.orEmpty()).filter { it.isNotBlank() }.joinToString("   ·   ")
    }
    val preview = remember(diary.contentPreview) { diary.contentPreview.trim().replace("\n", " ") }
    var menu by remember { mutableStateOf(false) }

    Row(
        modifier.fillMaxWidth().clickable(onClick = onDiaryClick).padding(start = 18.dp, end = 8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Column(Modifier.width(50.dp).padding(top = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(day.ifBlank { "–" }, color = colors.primary, fontFamily = FontFamily.Serif,
                fontSize = 30.sp, lineHeight = 34.sp, maxLines = 1)
            Text(diary.logWeek, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(diary.syncLabel ?: metadata,
                    style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box {
                    if (!diary.pendingSync || diary.canDiscardLocal) IconButton(onClick = { menu = true }) {
                        Icon(Icons.Outlined.MoreHoriz, "更多操作", tint = colors.onSurfaceVariant)
                    }
                    if (menu) DropdownMenu(expanded = true, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("删除日记", color = colors.error) },
                            leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = colors.error) },
                            onClick = { menu = false; onDeleteClick() }
                        )
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(end = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (preview.isNotEmpty() || diary.images.isEmpty()) {
                    Text(preview.ifBlank { "无正文" }, style = MaterialTheme.typography.bodyLarge,
                        lineHeight = 25.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                if (diary.images.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        repeat(minOf(3, diary.images.size)) { index ->
                            JournalPhoto(diary.images[index], index, Modifier.weight(1f).aspectRatio(1.2f),
                                extra = if (index == 2) diary.images.size - 3 else 0) {
                                onImageClick(diary.images, index)
                            }
                        }
                        repeat((3 - diary.images.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
                    }
                }
                if (address.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.LocationOn, null, Modifier.size(14.dp), tint = colors.primary)
                        Spacer(Modifier.width(4.dp))
                        Text(address, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            HorizontalDivider(Modifier.padding(top = 18.dp, end = 14.dp), color = colors.primary.copy(alpha = .14f))
        }
    }
}

@Composable
fun JournalPhoto(url: String, index: Int, modifier: Modifier, extra: Int = 0, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.primaryContainer)
            .clickable(onClick = onClick), contentAlignment = Alignment.Center
    ) {
        AsyncImage(model = url, contentDescription = "查看第 ${index + 1} 张照片",
            modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop,
            error = rememberVectorPainter(Icons.Outlined.BrokenImage))
        if (extra > 0) {
            Spacer(Modifier.matchParentSize().background(Color.Black.copy(alpha = .46f)))
            Text("+$extra", color = Color.White, style = MaterialTheme.typography.titleMedium)
        }
    }
}
