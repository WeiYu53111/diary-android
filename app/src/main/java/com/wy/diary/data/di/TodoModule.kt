package com.wy.diary.data.di

import com.wy.diary.data.local.DiaryDatabase
import com.wy.diary.data.local.AgendaDatabase
import com.wy.diary.data.local.AgendaCache
import androidx.room.Room
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import com.wy.diary.data.remote.TodoService
import com.wy.diary.data.repository.TodoRepository
import com.wy.diary.data.repository.TodoRepositoryHttpImpl
import com.wy.diary.data.repository.TodoLocalRepository
import dagger.Binds
import javax.inject.Named
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import retrofit2.Retrofit
import javax.inject.Singleton

/**
 * 待办列表功能的Hilt依赖注入模块
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class TodoModule {

    /**
     * 分页快照由 AgendaRepository 隔离账号，写操作直接提交服务端。
     */
    @Binds
    abstract fun bindTodoRepository(
        repository: TodoRepositoryHttpImpl
    ): TodoRepository

    /**
     * 绑定网络Repository实现为具名依赖
     */
    @Binds
    @Named("network")
    abstract fun bindNetworkTodoRepository(
        todoRepositoryHttpImpl: TodoRepositoryHttpImpl
    ): TodoRepository

    companion object {

        /**
         * 提供TodoService
         */
        @Provides
        @Singleton
        fun provideTodoService(retrofit: Retrofit): TodoService {
            return retrofit.create(TodoService::class.java)
        }
    }
}

/**
 * 待办列表数据库模块
 */
@Module
@InstallIn(SingletonComponent::class)
object TodoDatabaseModule {
    @Provides
    @Singleton
    fun provideAgendaCache(@ApplicationContext context: Context): AgendaCache =
        Room.databaseBuilder(context, AgendaDatabase::class.java, "agenda-pages.db").build().pages()


    /**
     * 提供TodoDao
     */
    @Provides
    fun provideTodoDao(database: DiaryDatabase) = database.todoDao()

    /**
     * 提供TodoCacheMetadataDao
     */
    @Provides
    fun provideTodoCacheMetadataDao(database: DiaryDatabase) = database.todoCacheMetadataDao()

    /**
     * 提供PendingTodoOperationDao
     */
    @Provides
    fun providePendingTodoOperationDao(database: DiaryDatabase) = database.pendingTodoOperationDao()

    /**
     * 提供TodoStatisticsCacheDao
     */
    @Provides
    fun provideTodoStatisticsCacheDao(database: DiaryDatabase) = database.todoStatisticsCacheDao()
}