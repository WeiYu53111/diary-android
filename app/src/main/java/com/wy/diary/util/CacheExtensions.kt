package com.wy.diary.util

import com.wy.diary.data.model.DiaryItem
import com.wy.diary.data.model.DiaryRecord
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

private val serverTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
private val displayTime = DateTimeFormatter.ofPattern("MM月dd日 HH:mm", Locale.CHINESE)

/**
 * 缓存相关扩展函数
 */

/**
 * DiaryRecord 转换为 DiaryItem
 */
fun DiaryRecord.toDiaryItem(): DiaryItem {
    val contentPreview = editorContent?.let { content ->
        if (content.length > 100) {
            content.substring(0, 100) + "..."
        } else {
            content
        }
    } ?: ""

    val createTimeFormatted = createTime?.let { time ->
        try {
            LocalDateTime.parse(time, serverTime).atOffset(ZoneOffset.UTC)
                .atZoneSameInstant(ZoneId.systemDefault()).format(displayTime)
        } catch (_: DateTimeParseException) {
            time
        }
    } ?: ""

    return DiaryItem(
        diaryId = diaryId,
        logTime = logTime ?: "",
        logWeek = logWeek ?: "",
        logLunar = logLunar,
        contentPreview = contentPreview,
        content = editorContent ?: "",
        images = imageUrls ?: emptyList(),
        createTimeFormatted = createTimeFormatted,
        address = address
    )
}

/**
 * DiaryRecord列表转换为DiaryItem列表
 */
fun List<DiaryRecord>.toDiaryItems(): List<DiaryItem> {
    return map { it.toDiaryItem() }
}