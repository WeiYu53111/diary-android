package com.wy.diary.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wy.diary.data.model.TodoRequest
import com.wy.diary.data.remote.Suggestion
import com.wy.diary.data.repository.AgendaRepository
import com.wy.diary.data.repository.TodoRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

data class Candidate(val index: Int, val suggestion: Suggestion, val checked: Boolean = true)
data class Review(
    val diary: String, val rows: List<Candidate>? = null,
    val busy: Boolean = false, val message: String? = null
)

@HiltViewModel
class ReviewViewModel @Inject constructor(
    private val agenda: AgendaRepository, private val todos: TodoRepository
) : ViewModel() {
    private val state = MutableStateFlow<Review?>(null)
    val ui = state.asStateFlow()

    fun ask(id: String) { state.value = Review(id) }
    fun close() { if (state.value?.busy != true) state.value = null }

    fun change(row: Candidate) {
        val s = state.value ?: return
        if (!s.busy) state.value = s.copy(rows = s.rows?.map { if (it.index == row.index) row else it })
    }

    fun confirm() {
        val s = state.value ?: return
        if (s.busy) return
        state.value = s.copy(busy = true, message = null)
        viewModelScope.launch {
            if (s.rows == null) {
                try {
                    val result = agenda.suggestions(s.diary).mapIndexed { i, item -> Candidate(i, item) }
                    state.value = Review(s.diary, result, message = if (result.isEmpty()) "没有新的待办建议" else null)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    state.value = Review(s.diary, message = if (e is IllegalStateException) e.message
                        else "提取失败，请检查网络或手动添加")
                }
                return@launch
            }
            val remaining = s.rows.toMutableList()
            for (candidate in s.rows.filter { it.checked }) {
                val item = candidate.suggestion
                val request = TodoRequest(title = item.title.trim(), description = item.description,
                    dueDate = item.dueDate, plannedDate = item.dueDate ?: LocalDate.now().toString(),
                    priority = item.priority, sourceDiaryId = s.diary, sourceType = "AI")
                if (todos.createTodo(request).isFailure) {
                    state.value = Review(s.diary, remaining.toList(), message = "部分建议未保存，请检查标题或网络后重试")
                    return@launch
                }
                remaining.remove(candidate)
            }
            state.value = Review(s.diary, emptyList(), message = "已添加 ${s.rows.size - remaining.size} 项待办")
        }
    }
}
