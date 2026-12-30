package com.wy.diary.viewmodel

import android.net.Uri
import androidx.lifecycle.*
import com.wy.diary.data.model.*
import com.wy.diary.data.repository.DiaryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import javax.inject.Inject

@HiltViewModel
class DiaryViewModel @Inject constructor(
    private val store: DiaryRepository,
    saved: SavedStateHandle
) : ViewModel() {
    private val slot = saved.get<String>("pending_id").orEmpty()
    private var owner = ""
    private lateinit var original: DiaryRecord
    private val state = MutableStateFlow(DiaryUiState(isSaving = true))
    val uiState = state.asStateFlow()
    private var debounce: Job? = null
    private var checkpoint: Job? = null
    private var writtenGeneration = 0L
    private val writes = Mutex()
    @Volatile private var generation = 0L
    private var changed = false
    private var importing = 0

    init {
        viewModelScope.launch {
            try {
                owner = store.owner()
                original = store.open(owner,slot)
                state.value = DiaryUiState(editorContent = original.editorContent.orEmpty(),
                    address = original.address.orEmpty(), editing = slot.isNotEmpty(),
                    photos = original.imageUrls.orEmpty().map { store.photo(owner,it) })
                store.refreshIfIdle()
                store.accounts.collect { active ->
                    if (active != owner) {
                        generation++
                        changed = false
                        state.value = DiaryUiState(unavailable = true)
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { state.value = DiaryUiState(unavailable = true,error = "本地日记无法打开，请检查登录或存储空间") }
        }
    }

    private fun snapshot(): DiaryRecord {
        val s = state.value
        return original.copy(editorContent = s.editorContent,address = s.address,
            imageUrls = s.photos.map { File(checkNotNull(it.path)).name })
    }

    private fun edit(transform: (DiaryUiState) -> DiaryUiState) {
        if (state.value.isSaving || state.value.unavailable) return
        val next = transform(state.value)
        if (next == state.value) return
        if (!changed && slot.isEmpty() && state.value.editorContent.isEmpty() && state.value.photos.isEmpty()) {
            original = store.blank().copy(diaryId = original.diaryId)
        }
        changed = true
        generation++
        state.value = next
        debounce?.cancel()
        debounce = viewModelScope.launch { delay(5_000); flush() }
        // 连续输入时只启动一个定时任务，避免一直等不到停笔。
        if (checkpoint == null) {
            checkpoint = viewModelScope.launch { delay(30_000); flush() }
        }
    }

    private fun cancelTimers() {
        debounce?.cancel()
        checkpoint?.cancel()
        debounce = null
        checkpoint = null
    }

    fun updateEditorContent(content: String) = edit { it.copy(editorContent = content) }
    fun updateAddress(address: String) = edit { it.copy(address = address) }
    fun removePhoto(uri: Uri) = edit { it.copy(photos = it.photos - uri) }

    fun addPhoto(uri: Uri) {
        if (state.value.isSaving || state.value.unavailable) return
        importing++
        state.update { it.copy(importingPhoto = true) }
        viewModelScope.launch {
            try {
                val local = store.importPhoto(owner,original.diaryId,original.logTime!!.take(4),uri)
                edit { it.copy(photos = it.photos + local) }
                flush()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { state.update { it.copy(error = "照片未能保存，请检查权限、格式和可用空间") } }
            finally {
                importing--
                state.update { it.copy(importingPhoto = importing > 0) }
            }
        }
    }

    fun flush() {
        cancelTimers()
        if (!changed || state.value.isSaving) return
        val record = snapshot()
        val ticket = generation
        // 退到后台或 Activity 结束时，最后一次写入不依赖页面协程。
        store.scope.launch {
            try {
                writes.withLock {
                    if (ticket != generation || ticket == writtenGeneration) return@withLock
                    store.draft(owner,slot,record)
                    writtenGeneration = ticket
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { state.update { it.copy(error = "草稿未保存，请检查可用空间") } }
        }
    }

    fun saveDiary() {
        val s = state.value
        if (s.isSaving || s.importingPhoto || s.unavailable || (s.editorContent.isBlank() && s.photos.isEmpty())) return
        state.update { it.copy(isSaving = true,error = null) }
        val record = snapshot()
        generation++
        cancelTimers()
        store.scope.launch {
            try {
                writes.withLock { store.save(owner,slot,record) }
                withContext(Dispatchers.Main.immediate) {
                    changed = false
                    original = store.blank()
                    state.value = DiaryUiState(isSaveSuccess = true,editing = slot.isNotEmpty())
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                state.update { it.copy(isSaving = false,error = "本机保存失败，请检查账号、照片或存储空间") }
            }
        }
    }

    fun clearSaveSuccessFlag() { state.update { it.copy(isSaveSuccess = false) } }
    fun clearError() { state.update { it.copy(error = null) } }
}
