package com.wy.diary

import com.wy.diary.data.model.*
import com.wy.diary.data.remote.*
import com.wy.diary.data.repository.accountKey
import com.wy.diary.ui.screen.group
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class AgendaTest {
    private val day = LocalDate.of(2026, 12, 31)
    private val item = TodoItem("1", "跨年", createTime = "", updateTime = "",
        plannedDate = "2027-01-03", dueDate = "2026-12-31")

    @Test fun earlierDeadlineAndMidnight() {
        assertEquals("今日安排", item.group(AgendaView.TODAY, day))
        assertEquals("之前的安排", item.group(AgendaView.TODAY, day.plusDays(1)))
        assertEquals("2027-01-03", item.copy(dueDate = null).group(AgendaView.FUTURE, day))
    }

    @Test fun completionUsesActualTime() {
        val done = item.copy(isCompleted = true, completedAt = "2027-01-01T00:01:00")
        assertEquals("2027-01-01", done.group(AgendaView.DONE, day))
        assertEquals("完成时间未知", done.copy(completedAt = null).group(AgendaView.DONE, day))
    }

    @Test fun snapshotIdentity() {
        assertNotEquals(accountKey("host", "one"), accountKey("host", "two"))
        assertNotEquals(accountKey("host", "one"), accountKey("other", "one"))
        assertTrue(runCatching { accountKey("host", "") }.isFailure)
    }

    @Test fun sourceAndSchedule() {
        val row = ServerTodo(7, "工作", null, "IN_PROGRESS", "HIGH", "2027-01-04",
            null, null, null, null, "2027-01-01", null, """["abc"]""", "DIARY")
        val converted = row.record().toTodoItem()
        assertEquals("abc", converted.sourceDiaryId)
        assertEquals("IN_PROGRESS", converted.status)
        assertEquals("2027-01-01", converted.plannedDate)
        assertNull(row.copy(sourceDiaryIds = """["a","b"]""").record().toTodoItem().sourceDiaryId)
        assertTrue(TodoRequest("清空计划").form().updatePlan)
    }
}
