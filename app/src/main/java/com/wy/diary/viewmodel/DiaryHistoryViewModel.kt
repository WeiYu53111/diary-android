package com.wy.diary.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wy.diary.data.model.*
import com.wy.diary.data.repository.DiaryRepository
import com.wy.diary.util.toDiaryItems
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import javax.inject.Inject

@HiltViewModel
class DiaryHistoryViewModel @Inject constructor(
    private val store: DiaryRepository
) : ViewModel() {
    private val state = MutableStateFlow(DiaryHistoryUIState(isLoading = true))
    val uiState = state.asStateFlow()
    private val limit = MutableStateFlow(20)
    @Volatile private var owner = ""

    init {
        viewModelScope.launch(Dispatchers.IO) {
            store.accounts.collectLatest { account ->
                owner = account
                state.value = DiaryHistoryUIState(isLoading = account.isNotBlank())
                if (account.isBlank()) return@collectLatest
                var first = true
                store.history(account,limit).catch { state.value = DiaryHistoryUIState(loadFailed = true) }
                    .collect {
                        state.value = it
                        if (first) {
                            first = false
                            store.refreshIfIdle()
                        }
                    }
            }
        }
    }

    fun loadMoreData() {
        if (state.value.hasMoreData) limit.update { it + 20 }
    }

    fun refreshData() = store.request()

    fun deleteDiary(diary: DiaryItem) {
        if (diary.pendingSync && !diary.canDiscardLocal) return
        val account = owner
        viewModelScope.launch {
            try { store.delete(account,diary.diaryId) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { state.update { it.copy(errorMessage = "删除未完成，请检查是否有未保存的修改") } }
        }
    }

    fun clearError() { state.update { it.copy(errorMessage = null) } }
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
