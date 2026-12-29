package com.wy.diary.data.local

import androidx.room.*
import kotlinx.coroutines.flow.Flow

/**
 * 待办事项数据访问对象
 */
@Dao
interface TodoDao {

    // =============================================================================
    // 查询操作
    // =============================================================================

    /**
     * 获取所有待办事项 - 按创建时间倒序，实时更新
     */
    @Query("SELECT * FROM todo_items WHERE isDeleted = 0 ORDER BY createTime DESC")
    fun getAllTodosFlow(): Flow<List<TodoEntity>>

    /**
     * 分页获取待办事项
     */
    @Query("SELECT * FROM todo_items WHERE isDeleted = 0 ORDER BY createTime DESC LIMIT :limit OFFSET :offset")
    suspend fun getTodosPaged(limit: Int, offset: Int): List<TodoEntity>

    /**
     * 根据完成状态获取待办事项
     */
    @Query("SELECT * FROM todo_items WHERE isDeleted = 0 AND isCompleted = :isCompleted ORDER BY createTime DESC")
    fun getTodosByStatusFlow(isCompleted: Boolean): Flow<List<TodoEntity>>

    /**
     * 根据优先级获取待办事项
     */
    @Query("SELECT * FROM todo_items WHERE isDeleted = 0 AND priority = :priority ORDER BY createTime DESC")
    fun getTodosByPriorityFlow(priority: String): Flow<List<TodoEntity>>

    /**
     * 搜索待办事项 - 按标题和描述
     */
    @Query("""
        SELECT * FROM todo_items
        WHERE isDeleted = 0
        AND (title LIKE '%' || :query || '%' OR description LIKE '%' || :query || '%')
        ORDER BY createTime DESC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun searchTodos(query: String, limit: Int, offset: Int): List<TodoEntity>

    /**
     * 根据ID获取待办事项
     */
    @Query("SELECT * FROM todo_items WHERE todoId = :todoId AND isDeleted = 0")
    suspend fun getTodoById(todoId: String): TodoEntity?

    /**
     * 获取今日到期的待办事项
     */
    @Query("SELECT * FROM todo_items WHERE isDeleted = 0 AND isCompleted = 0 AND dueDate = :today ORDER BY priority DESC")
    suspend fun getTodosDueToday(today: String): List<TodoEntity>

    /**
     * 获取已逾期的待办事项
     */
    @Query("SELECT * FROM todo_items WHERE isDeleted = 0 AND isCompleted = 0 AND dueDate < :today ORDER BY dueDate ASC")
    suspend fun getOverdueTodos(today: String): List<TodoEntity>

    /**
     * 获取高优先级待办事项
     */
    @Query("SELECT * FROM todo_items WHERE isDeleted = 0 AND priority IN ('high', 'urgent') ORDER BY priority DESC, createTime DESC")
    suspend fun getHighPriorityTodos(): List<TodoEntity>

    // =============================================================================
    // 插入和更新操作
    // =============================================================================

    /**
     * 插入或更新待办事项
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTodo(todo: TodoEntity)

    /**
     * 批量插入或更新待办事项
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTodos(todos: List<TodoEntity>)

    /**
     * 更新待办事项完成状态
     */
    @Query("UPDATE todo_items SET isCompleted = :isCompleted, updateTime = :updateTime WHERE todoId = :todoId")
    suspend fun updateTodoStatus(todoId: String, isCompleted: Boolean, updateTime: String)

    /**
     * 更新待办事项内容
     */
    @Query("""
        UPDATE todo_items
        SET title = :title, description = :description, priority = :priority,
            dueDate = :dueDate, category = :category, updateTime = :updateTime
        WHERE todoId = :todoId
    """)
    suspend fun updateTodoContent(
        todoId: String,
        title: String,
        description: String?,
        priority: String,
        dueDate: String?,
        category: String?,
        updateTime: String
    )

    /**
     * 批量更新待办事项状态
     */
    @Query("UPDATE todo_items SET isCompleted = :isCompleted, updateTime = :updateTime WHERE todoId IN (:todoIds)")
    suspend fun batchUpdateTodoStatus(todoIds: List<String>, isCompleted: Boolean, updateTime: String)

    // =============================================================================
    // 删除操作
    // =============================================================================

    /**
     * 软删除待办事项
     */
    @Query("UPDATE todo_items SET isDeleted = 1, updateTime = :updateTime WHERE todoId = :todoId")
    suspend fun softDeleteTodo(todoId: String, updateTime: String)

    /**
     * 批量软删除待办事项
     */
    @Query("UPDATE todo_items SET isDeleted = 1, updateTime = :updateTime WHERE todoId IN (:todoIds)")
    suspend fun batchSoftDeleteTodos(todoIds: List<String>, updateTime: String)

    /**
     * 物理删除待办事项
     */
    @Query("DELETE FROM todo_items WHERE todoId = :todoId")
    suspend fun deleteTodo(todoId: String)

    /**
     * 清空所有待办事项
     */
    @Query("DELETE FROM todo_items")
    suspend fun clearAllTodos()

    /**
     * 清理已删除的待办事项（物理删除）
     */
    @Query("DELETE FROM todo_items WHERE isDeleted = 1 AND lastUpdateTime < :cutoffTime")
    suspend fun cleanupDeletedTodos(cutoffTime: Long)

    // =============================================================================
    // 统计查询
    // =============================================================================

    /**
     * 获取待办事项总数
     */
    @Query("SELECT COUNT(*) FROM todo_items WHERE isDeleted = 0")
    suspend fun getTodoCount(): Int

    /**
     * 获取未完成待办事项数量
     */
    @Query("SELECT COUNT(*) FROM todo_items WHERE isDeleted = 0 AND isCompleted = 0")
    suspend fun getActiveTodoCount(): Int

    /**
     * 获取已完成待办事项数量
     */
    @Query("SELECT COUNT(*) FROM todo_items WHERE isDeleted = 0 AND isCompleted = 1")
    suspend fun getCompletedTodoCount(): Int

    /**
     * 获取已逾期待办事项数量
     */
    @Query("SELECT COUNT(*) FROM todo_items WHERE isDeleted = 0 AND isCompleted = 0 AND dueDate < :today")
    suspend fun getOverdueTodoCount(today: String): Int

    /**
     * 获取今日到期待办事项数量
     */
    @Query("SELECT COUNT(*) FROM todo_items WHERE isDeleted = 0 AND isCompleted = 0 AND dueDate = :today")
    suspend fun getTodosDueTodayCount(today: String): Int

    /**
     * 获取高优先级待办事项数量
     */
    @Query("SELECT COUNT(*) FROM todo_items WHERE isDeleted = 0 AND priority IN ('high', 'urgent')")
    suspend fun getHighPriorityTodoCount(): Int

    // =============================================================================
    // 缓存管理
    // =============================================================================

    /**
     * 获取最后更新时间大于指定时间的待办事项
     */
    @Query("SELECT * FROM todo_items WHERE lastUpdateTime > :timestamp ORDER BY createTime DESC")
    suspend fun getTodosUpdatedAfter(timestamp: Long): List<TodoEntity>

    /**
     * 获取需要同步的待办事项（本地修改但未同步）
     */
    @Query("SELECT * FROM todo_items WHERE lastUpdateTime > :lastSyncTime")
    suspend fun getTodosNeedingSync(lastSyncTime: Long): List<TodoEntity>
}

/**
 * 待办缓存元数据数据访问对象
 */
@Dao
interface TodoCacheMetadataDao {

    @Query("SELECT * FROM todo_cache_metadata WHERE key = :key")
    suspend fun getCacheMetadata(key: String): TodoCacheMetadataEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCacheMetadata(metadata: TodoCacheMetadataEntity)

    @Query("DELETE FROM todo_cache_metadata WHERE key = :key")
    suspend fun deleteCacheMetadata(key: String)

    @Query("DELETE FROM todo_cache_metadata WHERE expiryTime < :currentTime")
    suspend fun deleteExpiredCache(currentTime: Long)

    @Query("UPDATE todo_cache_metadata SET activeTodoCount = :count WHERE key = :key")
    suspend fun updateActiveTodoCount(key: String, count: Int)
}

/**
 * 离线操作队列数据访问对象
 */
@Dao
interface PendingTodoOperationDao {

    @Query("SELECT * FROM pending_todo_operations ORDER BY timestamp ASC")
    suspend fun getAllPendingOperations(): List<PendingTodoOperation>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPendingOperation(operation: PendingTodoOperation)

    @Query("DELETE FROM pending_todo_operations WHERE id = :id")
    suspend fun deletePendingOperation(id: String)

    @Query("UPDATE pending_todo_operations SET retryCount = retryCount + 1 WHERE id = :id")
    suspend fun incrementRetryCount(id: String)

    @Query("DELETE FROM pending_todo_operations WHERE retryCount >= maxRetries")
    suspend fun deleteFailedOperations()

    @Query("SELECT COUNT(*) FROM pending_todo_operations")
    suspend fun getPendingOperationCount(): Int
}

/**
 * 待办统计缓存数据访问对象
 */
@Dao
interface TodoStatisticsCacheDao {

    @Query("SELECT * FROM todo_statistics_cache WHERE id = :id")
    suspend fun getStatistics(id: String = "statistics"): TodoStatisticsCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStatistics(statistics: TodoStatisticsCacheEntity)

    @Query("DELETE FROM todo_statistics_cache WHERE expiryTime < :currentTime")
    suspend fun deleteExpiredStatistics(currentTime: Long)
}