package com.wy.diary.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wy.diary.data.model.DiaryHistoryUIState
import com.wy.diary.data.model.DiaryItem
import com.wy.diary.data.model.DiaryListPagedData
import com.wy.diary.data.repository.DiaryRepository
import com.wy.diary.util.toDiaryItems
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class DiaryHistoryViewModelWithCache @Inject constructor(
    private val diaryRepository: DiaryRepository
) : ViewModel() {
    private val state = MutableStateFlow(DiaryHistoryUIState())
    val uiState = state.asStateFlow()
    private var nextPage = 1
    private var loading: Job? = null
    private var deleting = false
    private val removed = mutableSetOf<String>()

    init { refreshData() }

    fun loadMoreData() {
        if (state.value.hasMoreData) load(nextPage)
    }

    fun refreshData() = load(1)

    private fun load(page: Int) {
        val previous = state.value
        if (previous.isLoading || previous.isRefreshing || deleting) return
        val refreshing = page == 1 && previous.diaryItems.isNotEmpty()
        state.value = previous.copy(isLoading = !refreshing, isRefreshing = refreshing,
            errorMessage = null, loadFailed = false)
        loading = viewModelScope.launch {
            try {
                val updated = withContext(Dispatchers.IO) {
                    val data = diaryRepository.getDiaryList(page, PAGE_SIZE).getOrThrow()
                    previous.withPage(data, page == 1, removed)
                }
                nextPage = page + 1
                state.value = updated
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                state.value = previous.copy(loadFailed = true, retryRefresh = page == 1, errorMessage = "日记加载失败，请稍后重试")
            }
        }
    }

    fun deleteDiary(diaryItem: DiaryItem) {
        if (deleting) return
        deleting = true
        viewModelScope.launch {
            try {
                loading?.join()
                val deleted = diaryRepository.deleteDiary(diaryItem.diaryId, diaryItem.logTime).getOrThrow()
                check(deleted)
                removed += diaryItem.diaryId
                state.value = state.value.copy(
                    diaryItems = state.value.diaryItems.filterNot { it.diaryId in removed },
                    totalCount = (state.value.totalCount - 1).coerceAtLeast(0)
                )
                // 删除改变后续页的偏移量，下一次从上一个页边界补齐。
                nextPage = pageAfterDelete(state.value.diaryItems.size, PAGE_SIZE)
                if (state.value.diaryItems.isEmpty() && state.value.hasMoreData) {
                    deleting = false
                    refreshData()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                state.value = state.value.copy(errorMessage = "删除失败，请稍后重试")
            } finally {
                deleting = false
            }
        }
    }

    fun clearError() { state.value = state.value.copy(errorMessage = null) }

    private companion object { const val PAGE_SIZE = 10 }
}

internal fun pageAfterDelete(remaining: Int, pageSize: Int) = remaining / pageSize + 1

internal fun DiaryHistoryUIState.withPage(
    page: DiaryListPagedData, replace: Boolean, removed: Set<String> = emptySet()
): DiaryHistoryUIState {
    val existing = if (replace) emptyList() else diaryItems
    val ids = existing.mapTo(HashSet()) { it.diaryId }
    val added = page.records.filter { it.diaryId !in removed && ids.add(it.diaryId) }.toDiaryItems()
    return copy(
        diaryItems = existing + added, totalCount = page.totalCount, fromCache = page.fromCache,
        hasMoreData = page.hasNext && added.isNotEmpty(),
        isLoading = false, isRefreshing = false, loadFailed = false, retryRefresh = false, errorMessage = null
    )
}
