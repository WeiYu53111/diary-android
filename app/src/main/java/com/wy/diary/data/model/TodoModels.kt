package com.wy.diary.data.model

import android.os.Parcelable
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Work
import com.google.gson.annotations.SerializedName
import kotlinx.android.parcel.Parcelize

/**
 * 待办事项优先级枚举
 */
enum class TodoPriority(val value: String, val displayName: String, val colorValue: Long) {
    LOW("low", "低", 0xFF4CAF50),      // 绿色
    MEDIUM("medium", "中", 0xFF2196F3), // 蓝色
    HIGH("high", "高", 0xFFFF9800),     // 橙色
    URGENT("urgent", "紧急", 0xFFF44336) // 红色
}

/**
 * 待办事项状态枚举
 */
enum class TodoStatus(val value: String, val displayName: String) {
    PENDING("pending", "待完成"),
    COMPLETED("completed", "已完成"),
    CANCELLED("cancelled", "已取消")
}

/**
 * 筛选类型枚举
 */
enum class TodoFilterType(val displayName: String) {
    ALL("全部"),
    ACTIVE("未完成"),
    COMPLETED("已完成"),
    HIGH_PRIORITY("高优先级"),
    DUE_TODAY("今日到期"),
    OVERDUE("已逾期")
}

/**
 * 待办事项数据模型
 */
@Parcelize
data class TodoItem(
    val todoId: String,
    val title: String,
    val description: String? = null,
    val isCompleted: Boolean = false,
    val priority: TodoPriority = TodoPriority.MEDIUM,
    val dueDate: String? = null, // ISO格式日期字符串
    val createTime: String,
    val updateTime: String,
    val category: String? = null,
    val tags: List<String> = emptyList(),
    val plannedDate: String? = null,
    val completedAt: String? = null,
    val sourceDiaryId: String? = null,
    val sourceType: String = "MANUAL",
    val status: String = if (isCompleted) "COMPLETED" else "PENDING"
) : Parcelable

/**
 * 待办事项请求模型 - 用于API调用
 */
data class TodoRequest(
    val title: String,
    val description: String? = null,
    val priority: String = TodoPriority.MEDIUM.value,
    val dueDate: String? = null,
    val category: String? = null,
    val tags: List<String> = emptyList(),
    val todoId: String? = null,
    val plannedDate: String? = null,
    val sourceDiaryId: String? = null,
    val sourceType: String = "MANUAL"
)

/**
 * 待办事项响应模型 - API返回的数据结构
 */
data class TodoRecord(
    @SerializedName("todoId") val todoId: String,
    @SerializedName("title") val title: String,
    @SerializedName("description") val description: String?,
    @SerializedName("isCompleted") val isCompleted: Boolean,
    @SerializedName("priority") val priority: String,
    @SerializedName("dueDate") val dueDate: String?,
    @SerializedName("createTime") val createTime: String,
    @SerializedName("updateTime") val updateTime: String,
    @SerializedName("category") val category: String?,
    @SerializedName("tags") val tags: List<String>?,
    val plannedDate: String? = null,
    val completedAt: String? = null,
    val sourceDiaryId: String? = null,
    val sourceType: String = "MANUAL",
    val status: String = if (isCompleted) "COMPLETED" else "PENDING"
)

/**
 * 待办事项分页数据模型
 */
data class TodoListPagedData(
    @SerializedName("records") val records: List<TodoRecord>,
    @SerializedName("totalCount") val totalCount: Int,
    @SerializedName("totalPages") val totalPages: Int,
    @SerializedName("hasNext") val hasNext: Boolean,
    @SerializedName("activeTodoCount") val activeTodoCount: Int = 0 // 未完成数量
)

/**
 * 批量操作请求
 */
data class BatchTodoRequest(
    val todoIds: List<String>,
    val operation: BatchOperation
)

/**
 * 批量操作类型
 */
enum class BatchOperation(val value: String) {
    COMPLETE("complete"),
    DELETE("delete"),
    SET_PRIORITY("set_priority")
}

// =============================================================================
// UI 状态数据类
// =============================================================================

/**
 * 待办列表页面UI状态
 */
data class TodoListUiState(
    val isLoading: Boolean = false,
    val todoItems: List<TodoItem> = emptyList(),
    val filterType: TodoFilterType = TodoFilterType.ALL,
    val searchQuery: String = "",
    val isRefreshing: Boolean = false,
    val hasMoreData: Boolean = false,
    val totalCount: Int = 0,
    val activeTodoCount: Int = 0,

    // 多选模式
    val isMultiSelectMode: Boolean = false,
    val selectedItems: Set<String> = emptySet(),

    // 错误和状态
    val errorMessage: String? = null,
    val networkError: Boolean = false,
    val showCompletedTodos: Boolean = true
)

/**
 * 待办详情页面UI状态
 */
data class TodoDetailUiState(
    val isLoading: Boolean = true,
    val todo: TodoItem? = null,
    val isEditing: Boolean = false,
    val isSaving: Boolean = false,
    val errorMessage: String? = null
)

/**
 * 创建/编辑待办事项UI状态
 */
enum class AgendaView(val label: String) { TODAY("今天"), FUTURE("未来"), ALL("全部"), DONE("已完成") }

data class CreateTodoUiState(
    val plannedDate: String? = null,
    val sourceDiaryId: String? = null,
    val sourceType: String = "MANUAL",
    val title: String = "",
    val description: String = "",
    val priority: TodoPriority = TodoPriority.MEDIUM,
    val dueDate: String? = null,
    val category: String = "",
    val tags: List<String> = emptyList(),
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val isSaveSuccess: Boolean = false,
    val errorMessage: String? = null,
    val showValidation: Boolean = false,
    val isEditMode: Boolean = false,
    val originalTodoId: String? = null
)

/**
 * 待办统计数据
 */
data class TodoStatistics(
    val totalCount: Int = 0,
    val activeCount: Int = 0,
    val completedCount: Int = 0,
    val overdueCount: Int = 0,
    val dueTodayCount: Int = 0,
    val highPriorityCount: Int = 0
)

// =============================================================================
// 扩展函数
// =============================================================================

/**
 * TodoRecord 转换为 TodoItem
 */
fun TodoRecord.toTodoItem(): TodoItem {
    return TodoItem(
        todoId = this.todoId,
        title = this.title,
        description = this.description,
        isCompleted = this.isCompleted,
        priority = TodoPriority.values().find { it.value == this.priority } ?: TodoPriority.MEDIUM,
        dueDate = this.dueDate,
        createTime = this.createTime,
        updateTime = this.updateTime,
        category = this.category,
        tags = this.tags ?: emptyList(), plannedDate = plannedDate, completedAt = completedAt,
        sourceDiaryId = sourceDiaryId, sourceType = sourceType, status = status
    )
}

/**
 * TodoItem 转换为 TodoRequest
 */
fun TodoItem.toTodoRequest(): TodoRequest {
    return TodoRequest(
        title = this.title,
        description = this.description,
        priority = this.priority.value,
        dueDate = this.dueDate,
        category = this.category,
        tags = this.tags,
        todoId = this.todoId, plannedDate = plannedDate, sourceDiaryId = sourceDiaryId, sourceType = sourceType
    )
}

/**
 * 检查待办事项是否逾期
 */
fun TodoItem.isOverdue(): Boolean {
    if (isCompleted || dueDate == null) return false

    return try {
        val dueDateMillis = java.time.LocalDate.parse(dueDate).toEpochDay() * 24 * 60 * 60 * 1000
        val currentMillis = System.currentTimeMillis()
        dueDateMillis < currentMillis
    } catch (e: Exception) {
        false
    }
}

/**
 * 检查待办事项是否今日到期
 */
fun TodoItem.isDueToday(): Boolean {
    if (dueDate == null) return false

    return try {
        val dueLocalDate = java.time.LocalDate.parse(dueDate)
        val today = java.time.LocalDate.now()
        dueLocalDate == today
    } catch (e: Exception) {
        false
    }
}

/**
 * 待办事项快速模板
 */
enum class TodoTemplate(
    val displayName: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val title: String,
    val description: String?,
    val priority: TodoPriority,
    val category: String,
    val tags: List<String> = emptyList()
) {
    MEETING(
        displayName = "会议",
        icon = androidx.compose.material.icons.Icons.Default.Work,
        title = "参加会议",
        description = "准备会议材料，按时参加",
        priority = TodoPriority.HIGH,
        category = "工作",
        tags = listOf("会议", "工作")
    ),
    SHOPPING(
        displayName = "购物",
        icon = androidx.compose.material.icons.Icons.Default.List,
        title = "购物清单",
        description = "购买日用品和食材",
        priority = TodoPriority.MEDIUM,
        category = "生活",
        tags = listOf("购物", "生活")
    ),
    EXERCISE(
        displayName = "运动",
        icon = androidx.compose.material.icons.Icons.Default.PlayArrow,
        title = "运动锻炼",
        description = "保持身体健康，规律运动",
        priority = TodoPriority.MEDIUM,
        category = "健康",
        tags = listOf("运动", "健康")
    ),
    STUDY(
        displayName = "学习",
        icon = androidx.compose.material.icons.Icons.Default.Edit,
        title = "学习计划",
        description = "完成今日学习任务",
        priority = TodoPriority.HIGH,
        category = "学习",
        tags = listOf("学习", "进步")
    ),
    CALL(
        displayName = "通话",
        icon = androidx.compose.material.icons.Icons.Default.Phone,
        title = "重要通话",
        description = "联系重要人员",
        priority = TodoPriority.HIGH,
        category = "工作",
        tags = listOf("通话", "联系")
    ),
    READING(
        displayName = "阅读",
        icon = androidx.compose.material.icons.Icons.Default.Info,
        title = "阅读时间",
        description = "阅读有益书籍",
        priority = TodoPriority.LOW,
        category = "学习",
        tags = listOf("阅读", "自我提升")
    )
}