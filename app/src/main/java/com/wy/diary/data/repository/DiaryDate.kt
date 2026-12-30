package com.wy.diary.data.repository
import cn.hutool.core.date.ChineseDate
import com.wy.diary.data.model.DateInfo
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal fun getCurrentDateInfo(): DateInfo {
    val calendar = Calendar.getInstance()
    val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    val weekDayFormat = SimpleDateFormat("EEEE", Locale.CHINESE)
    val date = dateFormat.format(calendar.time)
    val weekday = weekDayFormat.format(calendar.time)

    val chineseDate = ChineseDate(calendar.time)
    val lunarDate = "${chineseDate.chineseMonthName}${chineseDate.chineseDay}"

    val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    sdf.timeZone = TimeZone.getTimeZone("UTC")  // 关键步骤：强制UTC时区
    val utcTime = sdf.format(Date())  // 输出真实的UTC时间

    return DateInfo(
        createTime = utcTime,
        logTime = date,
        logWeek = weekday,
        logLunar = lunarDate
    )
}
