package com.wy.diary.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wy.diary.data.model.*
import com.wy.diary.sync.*
import com.wy.diary.util.toDiaryItems
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import javax.inject.Inject

@HiltViewModel
class DiaryHistoryViewModelWithCache @Inject constructor(
    private val store: JournalStore, private val sync: JournalSync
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
                limit.collectLatest { size ->
                    val dao = store.dao
                    val list = combine(dao.observe(account,size),dao.edits(account)) { entries, edits ->
                        entries.map { row ->
                            val item = store.item(row)
                            if (row.id in edits) item.copy(pendingSync = true, syncLabel = "有本地草稿") else item
                        }
                    }
                    combine(list,dao.count(account),dao.waiting(account),sync.status) { rows,total,waiting,current ->
                        val status = current.takeIf { it.owner == account }
                        DiaryHistoryUIState(diaryItems = rows,totalCount = total,
                            hasMoreData = total > rows.size,
                            syncMessage = listOfNotNull(
                                if (waiting > 0) "$waiting 篇待同步" else null,
                                status?.text?.takeIf { it.isNotEmpty() }
                            ).joinToString(" · "))
                    }.flowOn(Dispatchers.IO).catch { state.value = DiaryHistoryUIState(loadFailed = true) }
                        .collect {
                            state.value = it
                            if (first) {
                                first = false
                                sync.refreshIfIdle()
                            }
                        }
                }
            }
        }
    }

    fun loadMoreData() {
        if (state.value.hasMoreData) limit.update { it + 20 }
    }

    val unmetered = sync.wifiOnly
    fun changeNetwork(value: Boolean) = sync.wifi(value)

    fun refreshData() = sync.request()

    fun deleteDiary(diary: DiaryItem) {
        if (diary.pendingSync) return
        val account = owner
        viewModelScope.launch {
            try { sync.delete(account,diary.diaryId) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { state.update { it.copy(errorMessage = "删除需要连接服务器，请稍后重试") } }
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
