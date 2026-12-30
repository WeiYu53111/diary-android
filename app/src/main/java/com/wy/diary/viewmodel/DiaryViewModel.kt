package com.wy.diary.viewmodel

import android.net.Uri
import androidx.lifecycle.*
import com.wy.diary.data.model.*
import com.wy.diary.data.repository.DiaryRepositoryHttpImpl
import com.wy.diary.sync.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class DiaryViewModel @Inject constructor(
    private val dates: DiaryRepositoryHttpImpl,
    private val store: JournalStore,
    private val sync: JournalSync,
    saved: SavedStateHandle
) : ViewModel() {
    private val slot = saved.get<String>("pending_id").orEmpty()
    private var owner = ""
    private lateinit var original: DiaryRecord
    private val state = MutableStateFlow(DiaryUiState(isSaving = true))
    val uiState = state.asStateFlow()
    private var debounce: Job? = null
    private val writes = Mutex()
    @Volatile private var generation = 0L
    private var changed = false
    private var importing = 0

    private fun blank(): DiaryRecord {
        val date = dates.getCurrentDateInfo()
        return DiaryRecord(UUID.randomUUID().toString(),date.logTime,date.logWeek,date.logLunar,"",emptyList(),
            date.createTime,"未选择地址")
    }

    init {
        viewModelScope.launch {
            try {
                owner = store.owner()
                original = withContext(Dispatchers.IO) {
                    val draft = store.dao.draft(owner,slot)
                    when {
                        draft != null -> store.parse(draft.body)
                        slot.isNotEmpty() -> store.parse(checkNotNull(store.dao.find(owner,slot)).body)
                        else -> blank()
                    }
                }
                state.value = DiaryUiState(editorContent = original.editorContent.orEmpty(),
                    address = original.address.orEmpty(), editing = slot.isNotEmpty(),
                    photos = original.imageUrls.orEmpty().map { Uri.fromFile(store.file(owner,it)) },
                    draftSaved = original.editorContent.orEmpty().isNotEmpty() || !original.imageUrls.isNullOrEmpty())
                sync.refreshIfIdle()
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
        if (!changed && slot.isEmpty() && state.value.editorContent.isEmpty() && state.value.photos.isEmpty()) {
            original = blank().copy(diaryId = original.diaryId)
        }
        changed = true
        generation++
        state.update { transform(it).copy(draftSaved = false) }
        debounce?.cancel()
        debounce = viewModelScope.launch { delay(1000); flush() }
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
        if (!changed || state.value.isSaving) return
        val record = snapshot()
        val ticket = generation
        // 退到后台或 Activity 结束时，最后一次写入不依赖页面协程。
        store.scope.launch {
            try {
                writes.withLock {
                    if (ticket != generation) return@withLock
                    store.verify(owner)
                    if (slot.isEmpty() && record.editorContent.isNullOrEmpty() && record.imageUrls.isNullOrEmpty()
                        && record.address == "未选择地址") store.dao.discard(owner,slot)
                    else store.dao.put(JournalDraft(owner,slot,store.gson.toJson(record)))
                }
                if (ticket == generation) state.update { it.copy(draftSaved = true) }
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
        debounce?.cancel()
        store.scope.launch {
            try {
                writes.withLock { store.save(owner,slot,record) }
                withContext(Dispatchers.Main.immediate) {
                    changed = false
                    original = blank()
                    state.value = DiaryUiState(isSaveSuccess = true,editing = slot.isNotEmpty())
                }
                sync.request()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                state.update { it.copy(isSaving = false,error = "本机保存失败，请检查账号、照片或存储空间") }
            }
        }
    }

    fun clearSaveSuccessFlag() { state.update { it.copy(isSaveSuccess = false) } }
    fun clearError() { state.update { it.copy(error = null) } }
}
