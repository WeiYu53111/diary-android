package com.wy.diary.data.repository

import com.wy.diary.data.model.*
import kotlinx.coroutines.flow.Flow

/**
 * 待办事项Repository接口
 * 定义了所有待办事项相关的数据操作
 */
interface TodoRepository {

    // =============================================================================
    // 基础CRUD操作
    // =============================================================================

    /**
     * 创建待办事项
     */
    suspend fun createTodo(request: TodoRequest): Result<String>

    /**
     * 更新待办事项
     */
    suspend fun updateTodo(request: TodoRequest): Result<String>

    /**
     * 获取待办事项详情
     */
    suspend fun getTodoDetail(todoId: String): Result<TodoItem>

    /**
     * 删除待办事项
     */
    suspend fun deleteTodo(todoId: String): Result<Boolean>

    // =============================================================================
    // 列表查询操作
    // =============================================================================

    /**
     * 获取待办事项列表（分页）
     */
    suspend fun getTodoList(
        pageIndex: Int,
        pageSize: Int,
        filterType: TodoFilterType = TodoFilterType.ALL
    ): Result<TodoListPagedData>

    /**
     * 搜索待办事项
     */
    suspend fun searchTodos(
        query: String,
        pageIndex: Int,
        pageSize: Int
    ): Result<TodoListPagedData>

    /**
     * 获取待办事项Flow - 用于实时更新UI
     */
    fun getTodosFlow(): Flow<List<TodoItem>>

    /**
     * 根据状态获取待办事项Flow
     */
    fun getTodosByStatusFlow(isCompleted: Boolean): Flow<List<TodoItem>>

    /**
     * 获取今日待办事项
     */
    suspend fun getTodosForToday(): Result<List<TodoItem>>

    /**
     * 获取已逾期的待办事项
     */
    suspend fun getOverdueTodos(): Result<List<TodoItem>>

    /**
     * 获取高优先级待办事项
     */
    suspend fun getHighPriorityTodos(): Result<List<TodoItem>>

    // =============================================================================
    // 状态管理操作
    // =============================================================================

    /**
     * 切换待办事项完成状态
     */
    suspend fun toggleTodoStatus(todoId: String, isCompleted: Boolean): Result<Boolean>

    /**
     * 批量更新待办事项状态
     */
    suspend fun batchUpdateTodoStatus(todoIds: List<String>, isCompleted: Boolean): Result<Boolean>

    /**
     * 批量删除待办事项
     */
    suspend fun batchDeleteTodos(todoIds: List<String>): Result<Boolean>

    // =============================================================================
    // 统计和分析
    // =============================================================================

    /**
     * 获取待办事项统计信息
     */
    suspend fun getTodoStatistics(): Result<TodoStatistics>

    /**
     * 获取未完成待办事项数量
     */
    suspend fun getActiveTodoCount(): Result<Int>

    // =============================================================================
    // 数据同步
    // =============================================================================

    /**
     * 同步数据 - 从服务器拉取最新数据
     */
    suspend fun syncTodos(): Result<Boolean>

    /**
     * 强制刷新缓存
     */
    suspend fun refreshCache(): Result<Boolean>
}