package com.wy.diary

import com.wy.diary.data.model.*
import com.wy.diary.viewmodel.filterTodos
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class TodoFilterTest {
    private val today = LocalDate.of(2026, 12, 29)
    private val task = TodoItem("1", "整理照片", priority = TodoPriority.HIGH,
        dueDate = today.toString(), createTime = "", updateTime = "", tags = listOf("Trip"))
    private val old = task.copy(todoId = "2", dueDate = "2026-12-28", category = "旅行")
    private val done = old.copy(todoId = "3", isCompleted = true)
    private val items = listOf(task, old, done)

    @Test fun searchCombinesWithFilter() {
        assertEquals(listOf(task), filterTodos(items, TodoFilterType.DUE_TODAY, " trip ", today))
        assertEquals(listOf(old), filterTodos(items, TodoFilterType.ACTIVE, "旅行", today))
        assertEquals(listOf(done), filterTodos(items, TodoFilterType.COMPLETED, "照片", today))
    }

    @Test fun completedAndUndatedItemsAreNeverOverdue() {
        assertEquals(listOf(old), filterTodos(items + task.copy(dueDate = null), TodoFilterType.OVERDUE, "", today))
        assertEquals(listOf(task, old), filterTodos(items, TodoFilterType.HIGH_PRIORITY, "", today))
    }
}
