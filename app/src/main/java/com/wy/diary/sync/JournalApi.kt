package com.wy.diary.sync

import com.wy.diary.data.model.*
import okhttp3.MultipartBody
import okhttp3.ResponseBody
import retrofit2.http.*

data class JournalChange(val seq: Long, val deleted: Boolean, val body: DiaryRecord)
data class JournalPage(val epoch: String, val changes: List<JournalChange>, val more: Boolean)
data class JournalWrite(val base: Long, val operation: String, val body: DiaryRecord)

interface JournalApi {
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

    @POST("/api/db/diary/delete")
    suspend fun delete(@Body body: Map<String,String>): ApiResponse<Boolean>
}
