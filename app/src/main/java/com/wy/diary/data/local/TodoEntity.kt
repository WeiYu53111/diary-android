package com.wy.diary.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.wy.diary.data.model.TodoItem
import com.wy.diary.data.model.TodoPriority

/**
 * 待办事项本地数据库实体
 */
@Entity(tableName = "todo_items")
@TypeConverters(TodoConverters::class)
data class TodoEntity(
    @PrimaryKey
    val todoId: String,
    val title: String,
    val description: String?,
    val isCompleted: Boolean = false,
    val priority: String, // 存储枚举值的字符串
    val dueDate: String?, // ISO格式日期字符串
    val createTime: String,
    val updateTime: String,
    val category: String?,
    val tags: List<String>?, // JSON存储
    val lastUpdateTime: Long = System.currentTimeMillis(), // 用于缓存管理
    val isDeleted: Boolean = false, // 软删除标记
    val localId: Long = 0 // 本地自增ID，用于排序
)

/**
 * 待办事项缓存元数据实体 - 用于管理缓存状态
 */
@Entity(tableName = "todo_cache_metadata")
data class TodoCacheMetadataEntity(
    @PrimaryKey
    val key: String, // 缓存键，如 "todo_list_page_1"
    val lastUpdateTime: Long,
    val totalCount: Int = 0,
    val totalPages: Int = 0,
    val activeTodoCount: Int = 0, // 未完成待办数量
    val expiryTime: Long = System.currentTimeMillis() + (24 * 60 * 60 * 1000) // 24小时过期
)

/**
 * 离线操作队列实体 - 用于存储离线时的操作
 */
@Entity(tableName = "pending_todo_operations")
data class PendingTodoOperation(
    @PrimaryKey
    val id: String,
    val type: String, // CREATE, UPDATE, DELETE, TOGGLE_STATUS, BATCH_DELETE
    val data: String, // JSON格式的操作数据
    val timestamp: Long = System.currentTimeMillis(),
    val retryCount: Int = 0,
    val maxRetries: Int = 3
)

/**
 * 待办统计缓存实体
 */
@Entity(tableName = "todo_statistics_cache")
data class TodoStatisticsCacheEntity(
    @PrimaryKey
    val id: String = "statistics",
    val totalCount: Int,
    val activeCount: Int,
    val completedCount: Int,
    val overdueCount: Int,
    val dueTodayCount: Int,
    val highPriorityCount: Int,
    val lastUpdateTime: Long = System.currentTimeMillis(),
    val expiryTime: Long = System.currentTimeMillis() + (30 * 60 * 1000) // 30分钟过期
)

/**
 * 待办事项类型转换器 - Room数据库需要
 */
class TodoConverters {

    @TypeConverter
    fun fromStringList(value: List<String>?): String? {
        return if (value == null) null else Gson().toJson(value)
    }

    @TypeConverter
    fun toStringList(value: String?): List<String>? {
        if (value == null) return null
        val listType = object : TypeToken<List<String>>() {}.type
        return try {
            Gson().fromJson(value, listType)
        } catch (e: Exception) {
            emptyList()
        }
    }
}

// =============================================================================
// 扩展函数 - 实体转换
// =============================================================================

/**
 * TodoEntity 转换为 TodoItem
 */
fun TodoEntity.toTodoItem(): TodoItem {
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
        tags = this.tags ?: emptyList()
    )
}

/**
 * TodoItem 转换为 TodoEntity
 */
fun TodoItem.toTodoEntity(): TodoEntity {
    return TodoEntity(
        todoId = this.todoId,
        title = this.title,
        description = this.description,
        isCompleted = this.isCompleted,
        priority = this.priority.value,
        dueDate = this.dueDate,
        createTime = this.createTime,
        updateTime = this.updateTime,
        category = this.category,
        tags = this.tags
    )
}