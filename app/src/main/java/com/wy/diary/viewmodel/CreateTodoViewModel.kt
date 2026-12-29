package com.wy.diary.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wy.diary.data.model.*
import com.wy.diary.data.repository.AppRepository
import com.wy.diary.data.repository.TodoRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject

/**
 * 创建/编辑待办事项ViewModel
 */
@HiltViewModel
class CreateTodoViewModel @Inject constructor(
    private val todoRepository: TodoRepository,
    private val appRepository: AppRepository
) : ViewModel() {

    // UI状态
    private val _uiState = MutableStateFlow(CreateTodoUiState())
    val uiState: StateFlow<CreateTodoUiState> = _uiState.asStateFlow()

    // 标签输入状态
    private val _tagInput = MutableStateFlow("")
    val tagInput = _tagInput.asStateFlow()

    /**
     * 初始化编辑模式
     */
    private var initialized = false

    fun prepare(id: String?, title: String, plan: String?, diary: String?) {
        if (initialized) return
        initialized = true
        if (!id.isNullOrBlank()) loadTodoForEdit(id)
        else _uiState.value = CreateTodoUiState(title = title, plannedDate = plan,
            sourceDiaryId = diary, sourceType = if (diary == null) "MANUAL" else "DIARY")
    }

    fun plan(date: String?) { _uiState.value = _uiState.value.copy(plannedDate = date) }

    fun initEditMode(todoItem: TodoItem) {
        _uiState.value = CreateTodoUiState(
            title = todoItem.title,
            description = todoItem.description ?: "",
            priority = todoItem.priority,
            dueDate = todoItem.dueDate, plannedDate = todoItem.plannedDate,
            sourceDiaryId = todoItem.sourceDiaryId, sourceType = todoItem.sourceType,
            category = todoItem.category ?: "",
            tags = todoItem.tags,
            isEditMode = true,
            originalTodoId = todoItem.todoId
        )
    }

    /**
     * 更新标题
     */
    fun updateTitle(title: String) {
        _uiState.value = _uiState.value.copy(title = title, errorMessage = null)
    }

    /**
     * 更新描述
     */
    fun updateDescription(description: String) {
        _uiState.value = _uiState.value.copy(description = description)
    }

    /**
     * 更新优先级
     */
    fun updatePriority(priority: TodoPriority) {
        _uiState.value = _uiState.value.copy(priority = priority)
    }

    /**
     * 更新到期日期
     */
    fun updateDueDate(date: LocalDate?) {
        val dateString = date?.format(DateTimeFormatter.ISO_LOCAL_DATE)
        _uiState.value = _uiState.value.copy(dueDate = dateString)
    }

    /**
     * 清除到期日期
     */
    fun clearDueDate() {
        _uiState.value = _uiState.value.copy(dueDate = null)
    }

    /**
     * 更新分类
     */
    fun updateCategory(category: String) {
        _uiState.value = _uiState.value.copy(category = category)
    }

    /**
     * 更新标签输入
     */
    fun updateTagInput(input: String) {
        _tagInput.value = input
    }

    /**
     * 添加标签
     */
    fun addTag(tag: String) {
        val trimmedTag = tag.trim()
        if (trimmedTag.isNotEmpty() && trimmedTag !in _uiState.value.tags) {
            val newTags = _uiState.value.tags + trimmedTag
            _uiState.value = _uiState.value.copy(tags = newTags)
            _tagInput.value = ""
        }
    }

    /**
     * 添加当前输入的标签
     */
    fun addCurrentTag() {
        addTag(_tagInput.value)
    }

    /**
     * 移除标签
     */
    fun removeTag(tag: String) {
        val newTags = _uiState.value.tags.filter { it != tag }
        _uiState.value = _uiState.value.copy(tags = newTags)
    }

    /**
     * 保存待办事项
     */
    fun saveTodo() {
        if (_uiState.value.isSaving || _uiState.value.isLoading) return
        val currentState = _uiState.value

        if (currentState.isEditMode && currentState.originalTodoId.isNullOrBlank()) {
            _uiState.value = currentState.copy(errorMessage = "待办未加载，请退出重试")
            return
        }
        // 验证输入
        if (currentState.title.isBlank()) {
            _uiState.value = currentState.copy(errorMessage = "请输入标题")
            return
        }

        viewModelScope.launch {
            try {
                _uiState.value = currentState.copy(isSaving = true, errorMessage = null)

                if (appRepository.getToken().isBlank()) {
                    _uiState.value = currentState.copy(
                        isSaving = false,
                        errorMessage = "用户未登录"
                    )
                    return@launch
                }

                val result = if (currentState.isEditMode && currentState.originalTodoId != null) {
                    // 编辑模式
                    val updateRequest = TodoRequest(
                        title = currentState.title.trim(),
                        description = currentState.description.takeIf { it.isNotBlank() },
                        priority = currentState.priority.value,
                        dueDate = currentState.dueDate, plannedDate = currentState.plannedDate,
                        sourceDiaryId = currentState.sourceDiaryId, sourceType = currentState.sourceType,
                        category = currentState.category.takeIf { it.isNotBlank() },
                        tags = currentState.tags,
                        todoId = currentState.originalTodoId
                    )
                    todoRepository.updateTodo(updateRequest)
                } else {
                    // 创建模式
                    val createRequest = TodoRequest(
                        title = currentState.title.trim(),
                        description = currentState.description.takeIf { it.isNotBlank() },
                        priority = currentState.priority.value,
                        dueDate = currentState.dueDate, plannedDate = currentState.plannedDate,
                        sourceDiaryId = currentState.sourceDiaryId, sourceType = currentState.sourceType,
                        category = currentState.category.takeIf { it.isNotBlank() },
                        tags = currentState.tags
                    )
                    todoRepository.createTodo(createRequest)
                }

                result.fold(
                    onSuccess = {
                        _uiState.value = currentState.copy(
                            isSaving = false,
                            isSaveSuccess = true,
                            errorMessage = null
                        )
                    },
                    onFailure = { error ->
                        _uiState.value = currentState.copy(
                            isSaving = false,
                            errorMessage = error.message ?: "保存失败"
                        )
                    }
                )
            } catch (e: Exception) {
                _uiState.value = currentState.copy(
                    isSaving = false,
                    errorMessage = e.message ?: "保存出错"
                )
            }
        }
    }

    /**
     * 重置表单
     */
    fun resetForm() {
        _uiState.value = CreateTodoUiState()
        _tagInput.value = ""
    }

    /**
     * 清除错误消息
     */
    fun clearError() {
        _uiState.value = _uiState.value.copy(errorMessage = null)
    }

    /**
     * 验证表单
     */
    fun validateForm(): Boolean {
        val currentState = _uiState.value

        when {
            currentState.title.isBlank() -> {
                _uiState.value = currentState.copy(errorMessage = "请输入标题")
                return false
            }
            currentState.title.length > 100 -> {
                _uiState.value = currentState.copy(errorMessage = "标题不能超过100个字符")
                return false
            }
            currentState.description.length > 500 -> {
                _uiState.value = currentState.copy(errorMessage = "描述不能超过500个字符")
                return false
            }
            currentState.category.length > 50 -> {
                _uiState.value = currentState.copy(errorMessage = "分类不能超过50个字符")
                return false
            }
            currentState.tags.size > 10 -> {
                _uiState.value = currentState.copy(errorMessage = "标签不能超过10个")
                return false
            }
            currentState.tags.any { it.length > 20 } -> {
                _uiState.value = currentState.copy(errorMessage = "单个标签不能超过20个字符")
                return false
            }
            else -> return true
        }
    }

    /**
     * 快速设置今天到期
     */
    fun setDueDateToday() {
        updateDueDate(LocalDate.now())
    }

    /**
     * 快速设置明天到期
     */
    fun setDueDateTomorrow() {
        updateDueDate(LocalDate.now().plusDays(1))
    }

    /**
     * 快速设置下周到期
     */
    fun setDueDateNextWeek() {
        updateDueDate(LocalDate.now().plusWeeks(1))
    }

    /**
     * 检查是否有未保存的更改
     */
    fun hasUnsavedChanges(): Boolean {
        val currentState = _uiState.value
        return currentState.title.isNotBlank() ||
                currentState.description.isNotBlank() ||
                currentState.category.isNotBlank() ||
                currentState.tags.isNotEmpty() ||
                currentState.dueDate != null ||
                currentState.priority != TodoPriority.MEDIUM
    }

    /**
     * 预设模板 - 工作任务
     */
    fun applyWorkTemplate() {
        _uiState.value = _uiState.value.copy(
            priority = TodoPriority.HIGH,
            category = "工作",
            tags = listOf("工作", "任务")
        )
    }

    /**
     * 预设模板 - 个人事务
     */
    fun applyPersonalTemplate() {
        _uiState.value = _uiState.value.copy(
            priority = TodoPriority.MEDIUM,
            category = "个人",
            tags = listOf("个人", "生活")
        )
    }

    /**
     * 预设模板 - 紧急事项
     */
    fun applyUrgentTemplate() {
        _uiState.value = _uiState.value.copy(
            priority = TodoPriority.URGENT,
            dueDate = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE),
            tags = listOf("紧急", "重要")
        )
    }

    /**
     * 加载快速模板
     */
    fun loadTemplate(template: TodoTemplate) {
        _uiState.value = _uiState.value.copy(
            title = template.title,
            description = template.description ?: "",
            priority = template.priority,
            category = template.category,
            tags = template.tags
        )
    }

    /**
     * 加载待办事项用于编辑
     */
    fun loadTodoForEdit(todoId: String) {
        _uiState.value = CreateTodoUiState(isEditMode = true, isLoading = true)
        viewModelScope.launch {
            try {
                _uiState.value = _uiState.value.copy(isLoading = true)

                val result = todoRepository.getTodoDetail(todoId)
                result.fold(
                    onSuccess = { todo ->
                        _uiState.value = CreateTodoUiState(
                            title = todo.title,
                            description = todo.description ?: "",
                            priority = todo.priority,
                            dueDate = todo.dueDate, plannedDate = todo.plannedDate,
                        sourceDiaryId = todo.sourceDiaryId, sourceType = todo.sourceType,
                            category = todo.category ?: "",
                            tags = todo.tags,
                            isEditMode = true,
                            originalTodoId = todo.todoId,
                            isLoading = false
                        )
                    },
                    onFailure = { error ->
                        _uiState.value = _uiState.value.copy(
                            isLoading = false,
                            errorMessage = error.message ?: "加载失败"
                        )
                    }
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    errorMessage = e.message ?: "加载出错"
                )
            }
        }
    }
}