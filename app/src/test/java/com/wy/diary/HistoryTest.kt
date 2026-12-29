package com.wy.diary

import com.wy.diary.data.model.*
import com.wy.diary.data.remote.DiaryService
import com.wy.diary.data.repository.AppRepository
import com.wy.diary.data.repository.DiaryRepositoryHttpImpl
import com.wy.diary.ui.screen.monthLabel
import com.wy.diary.viewmodel.withPage
import com.wy.diary.viewmodel.pageAfterDelete
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class HistoryTest {
    private fun record(id: String) = DiaryRecord(id, "2026-12-01", "星期二", null, "内容", null, "2026-12-01 12:00:00", null)
    private fun page(vararg ids: String) = DiaryListPagedData(ids.map(::record), 24, 3, true)

    @Test fun incrementalPagesKeepStableKeysAndDoNotRestoreDeletedRows() {
        val first = DiaryHistoryUIState().withPage(page("a","b"), true)
        val next = first.withPage(page("b","c","c","d"), false, setOf("d"))
        assertEquals(listOf("a","b","c"), next.diaryItems.map { it.diaryId })
        assertSame(first.diaryItems.first(), next.diaryItems.first())
        assertEquals(24, next.totalCount)
    }

    @Test fun emptyRefreshStopsPaginationAndClearsOldContent() {
        val current = DiaryHistoryUIState().withPage(page("a"), true)
        val refreshed = current.withPage(page().copy(totalCount = 0), true)
        assertTrue(refreshed.diaryItems.isEmpty())
        assertFalse(refreshed.hasMoreData)
    }

    @Test fun repeatedPageNeverStartsAnEndlessLoad() {
        val first = DiaryHistoryUIState().withPage(page("a","b"), true)
        val unchanged = first.withPage(page("a","b"), false)
        assertFalse(unchanged.hasMoreData)
        assertEquals(first.diaryItems, unchanged.diaryItems)
    }

    @Test fun deletingLastRowOfLoadedPagesRefillsTheGap() {
        assertEquals(1, pageAfterDelete(9, 10))
        assertEquals(2, pageAfterDelete(19, 10))
        val current = DiaryHistoryUIState().withPage(page("1","2","3"), true)
        val filled = current.withPage(page("3","4"), false)
        assertEquals(listOf("1","2","3","4"), filled.diaryItems.map { it.diaryId })
    }

    @Test fun monthSupportsBothStoredFormats() {
        assertEquals("2026年2月", "2026-02-01".monthLabel())
        assertEquals("2026年2月", "2026年2月1日".monthLabel())
        assertEquals("往日记录", "".monthLabel())
    }

    @Test fun oneIdentityLookupForAnEntirePhotoPage() = runBlocking {
        var calls = 0
        val app = object : AppRepository {
            override suspend fun getToken(): String { calls++; return "example" }
            override suspend fun getLoginStatus() = true
            override suspend fun saveLoginStatus(value: Boolean) {}
            override suspend fun saveToken(value: String) {}
        }
        val type = DiaryService::class.java
        val service = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, _, _ -> error("Unexpected HTTP request") } as DiaryService
        val repo = DiaryRepositoryHttpImpl(service, app)
        val rows = List(10) { record(it.toString()).copy(imageUrls = List(9) { n -> "$n.png" } + "https://example.org/p") }
        val result = repo.resolveImages(DiaryListPagedData(rows, 10, 1, false))
        assertEquals(1, calls)
        assertTrue(result.records.last().imageUrls!!.first().endsWith("file=0.png"))
        assertEquals("https://example.org/p", result.records.first().imageUrls!!.last())
        assertEquals(result, repo.resolveImages(result))
        assertEquals(1, calls)
    }
}
