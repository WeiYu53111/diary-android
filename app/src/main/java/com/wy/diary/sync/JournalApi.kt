package com.wy.diary.sync

import com.wy.diary.data.model.*
import okhttp3.MultipartBody
import okhttp3.ResponseBody
import retrofit2.http.*

data class JournalChange(val seq: Long, val deleted: Boolean, val body: DiaryRecord)
data class JournalPage(val epoch: String, val changes: List<JournalChange>, val more: Boolean)
data class JournalWrite(val base: Long, val operation: String, val body: DiaryRecord)

interface JournalApi {
    @GET("/api/db/diary/sync/{id}")
    suspend fun currentDiary(@Path("id") id: String): ApiResponse<JournalChange>

    @GET("/api/todo/sync/{id}")
    suspend fun currentTodo(@Path("id") id: String): ApiResponse<TodoChange>

    @GET("/api/db/diary/changes")
    suspend fun changes(@Query("after") after: Long, @Query("epoch") epoch: String): ApiResponse<JournalPage>

    @Multipart
    @POST("/api/db/diary/photo")
    suspend fun upload(@Query("diaryId") id: String, @Query("name") name: String,
                       @Part file: MultipartBody.Part): ApiResponse<String>

    @Streaming @GET("/api/db/diary/photo")
    suspend fun download(@Query("name") name: String): ResponseBody

    @PUT("/api/db/diary/sync/{id}")
    suspend fun save(@Path("id") id: String, @Body body: JournalWrite): ApiResponse<Long>

    @DELETE("/api/db/diary/sync/{id}")
    suspend fun delete(@Path("id") id: String,@Query("base") base: Long): ApiResponse<Boolean>

    @GET("/api/todo/changes")
    suspend fun todos(@Query("after") after: Long,@Query("epoch") epoch: String): ApiResponse<TodoPage>

    @PUT("/api/todo/sync/{id}")
    suspend fun todo(@Path("id") id: String,@Body body: TodoWrite): ApiResponse<TodoChange>
}
