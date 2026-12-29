package com.wy.diary.data.repository

import android.util.Log
import com.wy.diary.data.local.*
import com.wy.diary.data.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 待办事项本地Repository实现
 * 专门处理本地缓存数据的操作
 */
@Singleton
class TodoLocalRepository @Inject constructor(
    private val todoDao: TodoDao,
    private val cacheMetadataDao: TodoCacheMetadataDao,
    private val statisticsCacheDao: TodoStatisticsCacheDao
) {

    companion object {
        private const val TAG = "TodoLocalRepository"
        private const val CACHE_KEY_TODO_LIST = "todo_list"
        private const val CACHE_EXPIRY_HOURS = 24L
        private const val STATISTICS_CACHE_EXPIRY_MINUTES = 30L
    }

    // =============================================================================
    // 查询操作
    // =============================================================================

    /**
     * 获取所有待办事项Flow
     */
    fun getAllTodosFlow(): Flow<List<TodoItem>> {
        return todoDao.getAllTodosFlow().map { entities ->
            entities.map { it.toTodoItem() }
        }
    }

    /**
     * 根据状态获取待办事项Flow
     */
    fun getTodosByStatusFlow(isCompleted: Boolean): Flow<List<TodoItem>> {
        return todoDao.getTodosByStatusFlow(isCompleted).map { entities ->
            entities.map { it.toTodoItem() }
        }
    }

    /**
     * 分页获取待办事项
     */
    suspend fun getTodosPaged(pageIndex: Int, pageSize: Int): List<TodoItem> {
        return try {
            val offset = pageIndex * pageSize
            val entities = todoDao.getTodosPaged(pageSize, offset)
            entities.map { it.toTodoItem() }
        } catch (e: Exception) {
            Log.e(TAG, "分页获取待办事项失败", e)
            emptyList()
        }
    }

    /**
     * 搜索待办事项
     */
    suspend fun searchTodos(query: String, pageIndex: Int, pageSize: Int): List<TodoItem> {
        return try {
            val offset = pageIndex * pageSize
            val entities = todoDao.searchTodos(query, pageSize, offset)
            entities.map { it.toTodoItem() }
        } catch (e: Exception) {
            Log.e(TAG, "搜索待办事项失败", e)
            emptyList()
        }
    }

    /**
     * 根据ID获取待办事项
     */
    suspend fun getTodoById(todoId: String): TodoItem? {
        return try {
            todoDao.getTodoById(todoId)?.toTodoItem()
        } catch (e: Exception) {
            Log.e(TAG, "根据ID获取待办事项失败", e)
            null
        }
    }

    /**
     * 获取今日到期的待办事项
     */
    suspend fun getTodosForToday(): List<TodoItem> {
        return try {
            val today = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
            val entities = todoDao.getTodosDueToday(today)
            entities.map { it.toTodoItem() }
        } catch (e: Exception) {
            Log.e(TAG, "获取今日待办事项失败", e)
            emptyList()
        }
    }

    /**
     * 获取已逾期的待办事项
     */
    suspend fun getOverdueTodos(): List<TodoItem> {
        return try {
            val today = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
            val entities = todoDao.getOverdueTodos(today)
            entities.map { it.toTodoItem() }
        } catch (e: Exception) {
            Log.e(TAG, "获取已逾期待办事项失败", e)
            emptyList()
        }
    }

    /**
     * 获取高优先级待办事项
     */
    suspend fun getHighPriorityTodos(): List<TodoItem> {
        return try {
            val entities = todoDao.getHighPriorityTodos()
            entities.map { it.toTodoItem() }
        } catch (e: Exception) {
            Log.e(TAG, "获取高优先级待办事项失败", e)
            emptyList()
        }
    }

    // =============================================================================
    // 插入和更新操作
    // =============================================================================

    /**
     * 插入或更新待办事项
     */
    suspend fun insertTodo(todo: TodoItem): Boolean {
        return try {
            todoDao.insertTodo(todo.toTodoEntity())
            true
        } catch (e: Exception) {
            Log.e(TAG, "插入待办事项失败", e)
            false
        }
    }

    /**
     * 批量插入或更新待办事项
     */
    suspend fun insertTodos(todos: List<TodoItem>): Boolean {
        return try {
            val entities = todos.map { it.toTodoEntity() }
            todoDao.insertTodos(entities)
            true
        } catch (e: Exception) {
            Log.e(TAG, "批量插入待办事项失败", e)
            false
        }
    }

    /**
     * 更新待办事项状态
     */
    suspend fun updateTodoStatus(todoId: String, isCompleted: Boolean): Boolean {
        return try {
            val updateTime = java.time.Instant.now().toString()
            todoDao.updateTodoStatus(todoId, isCompleted, updateTime)
            true
        } catch (e: Exception) {
            Log.e(TAG, "更新待办事项状态失败", e)
            false
        }
    }

    /**
     * 批量更新待办事项状态
     */
    suspend fun batchUpdateTodoStatus(todoIds: List<String>, isCompleted: Boolean): Boolean {
        return try {
            val updateTime = java.time.Instant.now().toString()
            todoDao.batchUpdateTodoStatus(todoIds, isCompleted, updateTime)
            true
        } catch (e: Exception) {
            Log.e(TAG, "批量更新待办事项状态失败", e)
            false
        }
    }

    // =============================================================================
    // 删除操作
    // =============================================================================

    /**
     * 软删除待办事项
     */
    suspend fun softDeleteTodo(todoId: String): Boolean {
        return try {
            val updateTime = java.time.Instant.now().toString()
            todoDao.softDeleteTodo(todoId, updateTime)
            true
        } catch (e: Exception) {
            Log.e(TAG, "软删除待办事项失败", e)
            false
        }
    }

    /**
     * 批量软删除待办事项
     */
    suspend fun batchSoftDeleteTodos(todoIds: List<String>): Boolean {
        return try {
            val updateTime = java.time.Instant.now().toString()
            todoDao.batchSoftDeleteTodos(todoIds, updateTime)
            true
        } catch (e: Exception) {
            Log.e(TAG, "批量软删除待办事项失败", e)
            false
        }
    }

    /**
     * 清空所有待办事项
     */
    suspend fun clearAllTodos(): Boolean {
        return try {
            todoDao.clearAllTodos()
            true
        } catch (e: Exception) {
            Log.e(TAG, "清空所有待办事项失败", e)
            false
        }
    }

    // =============================================================================
    // 统计操作
    // =============================================================================

    /**
     * 获取待办事项统计信息
     */
    suspend fun getTodoStatistics(): TodoStatistics {
        return try {
            // 首先检查缓存
            val cachedStats = statisticsCacheDao.getStatistics()
            if (cachedStats != null && cachedStats.expiryTime > System.currentTimeMillis()) {
                return TodoStatistics(
                    totalCount = cachedStats.totalCount,
                    activeCount = cachedStats.activeCount,
                    completedCount = cachedStats.completedCount,
                    overdueCount = cachedStats.overdueCount,
                    dueTodayCount = cachedStats.dueTodayCount,
                    highPriorityCount = cachedStats.highPriorityCount
                )
            }

            // 缓存失效，重新计算
            val totalCount = todoDao.getTodoCount()
            val activeCount = todoDao.getActiveTodoCount()
            val completedCount = todoDao.getCompletedTodoCount()
            val today = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
            val overdueCount = todoDao.getOverdueTodoCount(today)
            val dueTodayCount = todoDao.getTodosDueTodayCount(today)
            val highPriorityCount = todoDao.getHighPriorityTodoCount()

            val statistics = TodoStatistics(
                totalCount = totalCount,
                activeCount = activeCount,
                completedCount = completedCount,
                overdueCount = overdueCount,
                dueTodayCount = dueTodayCount,
                highPriorityCount = highPriorityCount
            )

            // 更新缓存
            val cacheEntity = TodoStatisticsCacheEntity(
                totalCount = totalCount,
                activeCount = activeCount,
                completedCount = completedCount,
                overdueCount = overdueCount,
                dueTodayCount = dueTodayCount,
                highPriorityCount = highPriorityCount,
                expiryTime = System.currentTimeMillis() + (STATISTICS_CACHE_EXPIRY_MINUTES * 60 * 1000)
            )
            statisticsCacheDao.insertStatistics(cacheEntity)

            statistics
        } catch (e: Exception) {
            Log.e(TAG, "获取待办事项统计失败", e)
            TodoStatistics()
        }
    }

    /**
     * 获取未完成待办事项数量
     */
    suspend fun getActiveTodoCount(): Int {
        return try {
            todoDao.getActiveTodoCount()
        } catch (e: Exception) {
            Log.e(TAG, "获取未完成待办事项数量失败", e)
            0
        }
    }

    // =============================================================================
    // 缓存管理
    // =============================================================================

    /**
     * 缓存分页数据
     */
    suspend fun cacheTodoList(
        pageIndex: Int,
        data: TodoListPagedData
    ): Boolean {
        return try {
            // 1. 插入待办事项数据
            val todoItems = data.records.map { it.toTodoItem() }
            insertTodos(todoItems)

            // 2. 更新缓存元数据
            val cacheKey = "${CACHE_KEY_TODO_LIST}_page_$pageIndex"
            val metadata = TodoCacheMetadataEntity(
                key = cacheKey,
                lastUpdateTime = System.currentTimeMillis(),
                totalCount = data.totalCount,
                totalPages = data.totalPages,
                activeTodoCount = data.activeTodoCount,
                expiryTime = System.currentTimeMillis() + (CACHE_EXPIRY_HOURS * 60 * 60 * 1000)
            )
            cacheMetadataDao.insertCacheMetadata(metadata)

            true
        } catch (e: Exception) {
            Log.e(TAG, "缓存待办事项列表失败", e)
            false
        }
    }

    /**
     * 检查缓存是否有效
     */
    suspend fun isCacheValid(pageIndex: Int): Boolean {
        return try {
            val cacheKey = "${CACHE_KEY_TODO_LIST}_page_$pageIndex"
            val metadata = cacheMetadataDao.getCacheMetadata(cacheKey)
            metadata != null && metadata.expiryTime > System.currentTimeMillis()
        } catch (e: Exception) {
            Log.e(TAG, "检查缓存有效性失败", e)
            false
        }
    }

    /**
     * 获取缓存的分页数据
     */
    suspend fun getCachedTodoList(pageIndex: Int, pageSize: Int): TodoListPagedData? {
        return try {
            if (!isCacheValid(pageIndex)) {
                return null
            }

            val todos = getTodosPaged(pageIndex, pageSize)
            val cacheKey = "${CACHE_KEY_TODO_LIST}_page_$pageIndex"
            val metadata = cacheMetadataDao.getCacheMetadata(cacheKey)

            if (metadata != null) {
                TodoListPagedData(
                    records = todos.map { todoItem ->
                        TodoRecord(
                            todoId = todoItem.todoId,
                            title = todoItem.title,
                            description = todoItem.description,
                            isCompleted = todoItem.isCompleted,
                            priority = todoItem.priority.value,
                            dueDate = todoItem.dueDate,
                            createTime = todoItem.createTime,
                            updateTime = todoItem.updateTime,
                            category = todoItem.category,
                            tags = todoItem.tags
                        )
                    },
                    totalCount = metadata.totalCount,
                    totalPages = metadata.totalPages,
                    hasNext = pageIndex < metadata.totalPages - 1,
                    activeTodoCount = metadata.activeTodoCount
                )
            } else {
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "获取缓存待办事项列表失败", e)
            null
        }
    }

    /**
     * 清除过期缓存
     */
    suspend fun cleanupExpiredCache() {
        try {
            val currentTime = System.currentTimeMillis()
            cacheMetadataDao.deleteExpiredCache(currentTime)
            statisticsCacheDao.deleteExpiredStatistics(currentTime)

            // 清理超过7天的已删除待办事项
            val cutoffTime = currentTime - (7 * 24 * 60 * 60 * 1000)
            todoDao.cleanupDeletedTodos(cutoffTime)

            Log.d(TAG, "清理过期缓存完成")
        } catch (e: Exception) {
            Log.e(TAG, "清理过期缓存失败", e)
        }
    }

    /**
     * 强制刷新缓存
     */
    suspend fun refreshCache() {
        try {
            // 删除所有缓存元数据
            val currentTime = System.currentTimeMillis()
            cacheMetadataDao.deleteExpiredCache(currentTime + 1000) // +1秒确保删除所有缓存
            statisticsCacheDao.deleteExpiredStatistics(currentTime + 1000)

            Log.d(TAG, "强制刷新缓存完成")
        } catch (e: Exception) {
            Log.e(TAG, "强制刷新缓存失败", e)
        }
    }

    /**
     * 更新活跃待办事项数量缓存
     */
    suspend fun updateActiveTodoCount(count: Int) {
        try {
            val cacheKey = "${CACHE_KEY_TODO_LIST}_page_0"
            cacheMetadataDao.updateActiveTodoCount(cacheKey, count)
        } catch (e: Exception) {
            Log.e(TAG, "更新活跃待办事项数量缓存失败", e)
        }
    }
}