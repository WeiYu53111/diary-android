package com.wy.diary.data.di

import com.wy.diary.data.remote.TodoService
import com.wy.diary.data.repository.TodoRepository
import com.wy.diary.data.repository.TodoRepositoryImpl
import dagger.Binds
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

    @Binds
    abstract fun bindTodoRepository(repository: TodoRepositoryImpl): TodoRepository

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
