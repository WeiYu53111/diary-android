package com.wy.diary.data.repository

import android.util.Log
import com.wy.diary.data.model.*
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/**
 * 带缓存功能的待办事项Repository实现
 * 采用 Cache-First 策略，优先从缓存读取，缓存为空时从网络获取
 */
@Singleton
class TodoRepositoryWithCache @Inject constructor(
    @Named("network") private val networkRepository: TodoRepository,
    private val localRepository: TodoLocalRepository
) : TodoRepository {

    companion object {
        private const val TAG = "TodoRepositoryWithCache"
    }

    // =============================================================================
    // 基础CRUD操作 - 写入操作优先网络，成功后更新缓存
    // =============================================================================

    override suspend fun createTodo(request: TodoRequest): Result<String> {
        Log.d(TAG, "创建待办事项")

        return try {
            // 1. 先尝试网络创建
            val networkResult = networkRepository.createTodo(request)

            if (networkResult.isSuccess) {
                // 2. 网络成功，将新创建的待办事项加入本地缓存
                val todoId = networkResult.getOrThrow()
                val todoItem = TodoItem(
                    todoId = todoId,
                    title = request.title,
                    description = request.description,
                    priority = TodoPriority.values().find { it.value == request.priority } ?: TodoPriority.MEDIUM,
                    dueDate = request.dueDate,
                    createTime = java.time.Instant.now().toString(),
                    updateTime = java.time.Instant.now().toString(),
                    category = request.category,
                    tags = request.tags
                )

                // 异步更新缓存
                localRepository.insertTodo(todoItem)

                // 更新统计缓存
                updateActiveTodoCountCache()

                Result.success(todoId)
            } else {
                networkResult
            }
        } catch (e: Exception) {
            Log.e(TAG, "创建待办事项失败", e)
            Result.failure(e)
        }
    }

    override suspend fun updateTodo(request: TodoRequest): Result<String> {
        Log.d(TAG, "更新待办事项: ${request.todoId}")

        return try {
            // 1. 先尝试网络更新
            val networkResult = networkRepository.updateTodo(request)

            if (networkResult.isSuccess && request.todoId != null) {
                // 2. 网络成功，更新本地缓存
                val updatedTodo = TodoItem(
                    todoId = request.todoId,
                    title = request.title,
                    description = request.description,
                    priority = TodoPriority.values().find { it.value == request.priority } ?: TodoPriority.MEDIUM,
                    dueDate = request.dueDate,
                    createTime = "", // 保留原创建时间，这里网络会返回
                    updateTime = java.time.Instant.now().toString(),
                    category = request.category,
                    tags = request.tags
                )

                // 异步更新缓存
                localRepository.insertTodo(updatedTodo)

                networkResult
            } else {
                networkResult
            }
        } catch (e: Exception) {
            Log.e(TAG, "更新待办事项失败", e)
            Result.failure(e)
        }
    }

    override suspend fun deleteTodo(todoId: String): Result<Boolean> {
        Log.d(TAG, "删除待办事项: $todoId")

        return try {
            // 1. 先尝试网络删除
            val networkResult = networkRepository.deleteTodo(todoId)

            if (networkResult.isSuccess) {
                // 2. 网络成功，从本地缓存软删除
                localRepository.softDeleteTodo(todoId)

                // 更新统计缓存
                updateActiveTodoCountCache()

                networkResult
            } else {
                networkResult
            }
        } catch (e: Exception) {
            Log.e(TAG, "删除待办事项失败", e)
            Result.failure(e)
        }
    }

    // =============================================================================
    // 查询操作 - Cache-First策略
    // =============================================================================

    override suspend fun getTodoDetail(todoId: String): Result<TodoItem> {
        Log.d(TAG, "获取待办事项详情: $todoId")

        return try {
            // 1. 先从本地缓存获取
            val cachedTodo = localRepository.getTodoById(todoId)
            if (cachedTodo != null) {
                Log.d(TAG, "从缓存获取待办事项详情")
                return Result.success(cachedTodo)
            }

            // 2. 缓存没有，从网络获取
            Log.d(TAG, "从网络获取待办事项详情")
            val networkResult = networkRepository.getTodoDetail(todoId)

            if (networkResult.isSuccess) {
                val todoItem = networkResult.getOrThrow()
                // 异步更新缓存
                localRepository.insertTodo(todoItem)
                Result.success(todoItem)
            } else {
                networkResult
            }
        } catch (e: Exception) {
            Log.e(TAG, "获取待办事项详情失败", e)
            Result.failure(e)
        }
    }

    override suspend fun getTodoList(
        pageIndex: Int,
        pageSize: Int,
        filterType: TodoFilterType
    ): Result<TodoListPagedData> {
        Log.d(TAG, "获取待办事项列表: page=$pageIndex, size=$pageSize, filter=$filterType")

        return try {
            // 1. 检查本地缓存（仅对第一页和全部筛选有效）
            if (pageIndex == 0 && filterType == TodoFilterType.ALL) {
                val cachedData = localRepository.getCachedTodoList(pageIndex, pageSize)
                if (cachedData != null) {
                    Log.d(TAG, "从缓存获取待办事项列表")
                    return Result.success(cachedData)
                }
            }

            // 2. 缓存无效或不适用，从网络获取
            Log.d(TAG, "从网络获取待办事项列表")
            val networkResult = networkRepository.getTodoList(pageIndex, pageSize, filterType)

            if (networkResult.isSuccess) {
                val data = networkResult.getOrThrow()

                // 3. 只缓存第一页的全部数据
                if (pageIndex == 0 && filterType == TodoFilterType.ALL) {
                    localRepository.cacheTodoList(pageIndex, data)
                }

                Result.success(data)
            } else {
                // 4. 网络失败，尝试返回本地数据（即使过期）
                val localData = localRepository.getCachedTodoList(pageIndex, pageSize)
                if (localData != null) {
                    Log.w(TAG, "网络失败，返回本地缓存数据")
                    Result.success(localData)
                } else {
                    networkResult
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "获取待办事项列表失败", e)
            Result.failure(e)
        }
    }

    override suspend fun searchTodos(
        query: String,
        pageIndex: Int,
        pageSize: Int
    ): Result<TodoListPagedData> {
        Log.d(TAG, "搜索待办事项: query=$query")

        return try {
            // 搜索优先网络，fallback到本地
            val networkResult = networkRepository.searchTodos(query, pageIndex, pageSize)

            if (networkResult.isSuccess) {
                networkResult
            } else {
                // 网络失败，尝试本地搜索
                val localTodos = localRepository.searchTodos(query, pageIndex, pageSize)
                val localData = TodoListPagedData(
                    records = localTodos.map { todo ->
                        TodoRecord(
                            todoId = todo.todoId,
                            title = todo.title,
                            description = todo.description,
                            isCompleted = todo.isCompleted,
                            priority = todo.priority.value,
                            dueDate = todo.dueDate,
                            createTime = todo.createTime,
                            updateTime = todo.updateTime,
                            category = todo.category,
                            tags = todo.tags
                        )
                    },
                    totalCount = localTodos.size,
                    totalPages = 1,
                    hasNext = false
                )
                Result.success(localData)
            }
        } catch (e: Exception) {
            Log.e(TAG, "搜索待办事项失败", e)
            Result.failure(e)
        }
    }

    override fun getTodosFlow(): Flow<List<TodoItem>> {
        Log.d(TAG, "获取待办事项Flow")
        return localRepository.getAllTodosFlow()
    }

    override fun getTodosByStatusFlow(isCompleted: Boolean): Flow<List<TodoItem>> {
        Log.d(TAG, "根据状态获取待办事项Flow: isCompleted=$isCompleted")
        return localRepository.getTodosByStatusFlow(isCompleted)
    }

    override suspend fun getTodosForToday(): Result<List<TodoItem>> {
        Log.d(TAG, "获取今日待办事项")

        return try {
            // 优先本地缓存
            val localTodos = localRepository.getTodosForToday()
            if (localTodos.isNotEmpty()) {
                return Result.success(localTodos)
            }

            // 本地无数据，从网络获取
            val networkResult = networkRepository.getTodosForToday()
            if (networkResult.isSuccess) {
                val todos = networkResult.getOrThrow()
                // 异步更新缓存
                localRepository.insertTodos(todos)
                Result.success(todos)
            } else {
                Result.success(localTodos) // 返回空列表
            }
        } catch (e: Exception) {
            Log.e(TAG, "获取今日待办事项失败", e)
            Result.failure(e)
        }
    }

    override suspend fun getOverdueTodos(): Result<List<TodoItem>> {
        Log.d(TAG, "获取已逾期待办事项")

        return try {
            // 优先本地缓存
            val localTodos = localRepository.getOverdueTodos()
            if (localTodos.isNotEmpty()) {
                return Result.success(localTodos)
            }

            // 本地无数据，从网络获取
            val networkResult = networkRepository.getOverdueTodos()
            if (networkResult.isSuccess) {
                val todos = networkResult.getOrThrow()
                // 异步更新缓存
                localRepository.insertTodos(todos)
                Result.success(todos)
            } else {
                Result.success(localTodos) // 返回空列表
            }
        } catch (e: Exception) {
            Log.e(TAG, "获取已逾期待办事项失败", e)
            Result.failure(e)
        }
    }

    override suspend fun getHighPriorityTodos(): Result<List<TodoItem>> {
        Log.d(TAG, "获取高优先级待办事项")

        return try {
            // 优先本地缓存
            val localTodos = localRepository.getHighPriorityTodos()
            if (localTodos.isNotEmpty()) {
                return Result.success(localTodos)
            }

            // 本地无数据，从网络获取
            val networkResult = networkRepository.getHighPriorityTodos()
            if (networkResult.isSuccess) {
                val todos = networkResult.getOrThrow()
                // 异步更新缓存
                localRepository.insertTodos(todos)
                Result.success(todos)
            } else {
                Result.success(localTodos) // 返回空列表
            }
        } catch (e: Exception) {
            Log.e(TAG, "获取高优先级待办事项失败", e)
            Result.failure(e)
        }
    }

    // =============================================================================
    // 状态管理操作
    // =============================================================================

    override suspend fun toggleTodoStatus(todoId: String, isCompleted: Boolean): Result<Boolean> {
        Log.d(TAG, "切换待办事项状态: $todoId -> $isCompleted")

        return try {
            // 1. 先更新本地缓存（乐观更新）
            val localResult = localRepository.updateTodoStatus(todoId, isCompleted)

            if (localResult) {
                // 2. 异步同步到网络
                val networkResult = networkRepository.toggleTodoStatus(todoId, isCompleted)

                if (!networkResult.isSuccess) {
                    // 网络失败，回滚本地状态
                    Log.w(TAG, "网络同步失败，回滚本地状态")
                    localRepository.updateTodoStatus(todoId, !isCompleted)
                }

                // 更新统计缓存
                updateActiveTodoCountCache()

                Result.success(true)
            } else {
                Result.failure(Exception("本地更新失败"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "切换待办事项状态失败", e)
            Result.failure(e)
        }
    }

    override suspend fun batchUpdateTodoStatus(
        todoIds: List<String>,
        isCompleted: Boolean
    ): Result<Boolean> {
        Log.d(TAG, "批量更新待办事项状态: ${todoIds.size}个事项 -> $isCompleted")

        return try {
            // 1. 先更新本地缓存（乐观更新）
            val localResult = localRepository.batchUpdateTodoStatus(todoIds, isCompleted)

            if (localResult) {
                // 2. 异步同步到网络
                val networkResult = networkRepository.batchUpdateTodoStatus(todoIds, isCompleted)

                if (!networkResult.isSuccess) {
                    // 网络失败，回滚本地状态
                    Log.w(TAG, "网络批量同步失败，回滚本地状态")
                    localRepository.batchUpdateTodoStatus(todoIds, !isCompleted)
                }

                // 更新统计缓存
                updateActiveTodoCountCache()

                Result.success(true)
            } else {
                Result.failure(Exception("本地批量更新失败"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "批量更新待办事项状态失败", e)
            Result.failure(e)
        }
    }

    override suspend fun batchDeleteTodos(todoIds: List<String>): Result<Boolean> {
        Log.d(TAG, "批量删除待办事项: ${todoIds.size}个事项")

        return try {
            // 1. 先软删除本地缓存
            val localResult = localRepository.batchSoftDeleteTodos(todoIds)

            if (localResult) {
                // 2. 异步同步到网络
                val networkResult = networkRepository.batchDeleteTodos(todoIds)

                if (!networkResult.isSuccess) {
                    Log.w(TAG, "网络批量删除失败，但本地已标记删除")
                    // 这里不回滚，因为软删除可以在下次同步时重试
                }

                // 更新统计缓存
                updateActiveTodoCountCache()

                Result.success(true)
            } else {
                Result.failure(Exception("本地批量删除失败"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "批量删除待办事项失败", e)
            Result.failure(e)
        }
    }

    // =============================================================================
    // 统计和分析
    // =============================================================================

    override suspend fun getTodoStatistics(): Result<TodoStatistics> {
        Log.d(TAG, "获取待办事项统计")

        return try {
            // 优先使用本地缓存的统计
            val localStats = localRepository.getTodoStatistics()
            Result.success(localStats)
        } catch (e: Exception) {
            Log.e(TAG, "获取待办事项统计失败", e)
            // Fallback到网络统计
            networkRepository.getTodoStatistics()
        }
    }

    override suspend fun getActiveTodoCount(): Result<Int> {
        Log.d(TAG, "获取未完成待办事项数量")

        return try {
            val count = localRepository.getActiveTodoCount()
            Result.success(count)
        } catch (e: Exception) {
            Log.e(TAG, "获取未完成待办事项数量失败", e)
            // Fallback到网络
            networkRepository.getActiveTodoCount()
        }
    }

    // =============================================================================
    // 数据同步和缓存管理
    // =============================================================================

    override suspend fun syncTodos(): Result<Boolean> {
        Log.d(TAG, "同步待办事项数据")

        return try {
            // 1. 强制从网络获取最新数据
            val networkResult = networkRepository.getTodoList(0, 50, TodoFilterType.ALL)

            if (networkResult.isSuccess) {
                val data = networkResult.getOrThrow()
                // 2. 更新本地缓存
                localRepository.cacheTodoList(0, data)

                Result.success(true)
            } else {
                Result.failure(Exception("网络同步失败"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "同步待办事项数据失败", e)
            Result.failure(e)
        }
    }

    override suspend fun refreshCache(): Result<Boolean> {
        Log.d(TAG, "刷新本地缓存")

        return try {
            localRepository.refreshCache()
            Result.success(true)
        } catch (e: Exception) {
            Log.e(TAG, "刷新本地缓存失败", e)
            Result.failure(e)
        }
    }

    // =============================================================================
    // 私有辅助方法
    // =============================================================================

    private suspend fun updateActiveTodoCountCache() {
        try {
            val count = localRepository.getActiveTodoCount()
            localRepository.updateActiveTodoCount(count)
        } catch (e: Exception) {
            Log.e(TAG, "更新活跃待办事项数量缓存失败", e)
        }
    }
}