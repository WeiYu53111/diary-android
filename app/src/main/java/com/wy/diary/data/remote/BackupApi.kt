package com.wy.diary.data.remote

import com.wy.diary.data.model.ApiResponse
import com.wy.diary.data.model.BackupStartResponse
import com.wy.diary.data.model.BackupStatusResponse
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path

interface BackupApi {
    /**
     * 获取备份状态
     * 返回是否有正在运行的备份任务以及上次备份时间
     */
    @GET("api/backup/status")
    suspend fun getBackupStatus(): Response<ApiResponse<BackupStatusResponse>>

    /**
     * 启动备份任务
     */
    @POST("api/backup/user/start")
    suspend fun startBackup(): Response<ApiResponse<BackupStartResponse>>

    /**
     * 通知服务器备份文件已下载完成
     * @param taskId 任务ID
     * @return 操作结果
     */
    @GET("api/backup/complete/{taskId}")
    suspend fun reportDownloadComplete(@Path("taskId") taskId: String): Response<ApiResponse<Boolean>>

    @retrofit2.http.Multipart
    @POST("api/restore/preview")
    suspend fun preview(@retrofit2.http.Part files: List<okhttp3.MultipartBody.Part>): ApiResponse<RestorePreview>

    @POST("api/restore/preview?server=true")
    suspend fun latest(): ApiResponse<RestorePreview>

    @POST("api/restore/{id}/confirm")
    suspend fun confirm(@Path("id") id: String, @retrofit2.http.Body keys: Set<String>): ApiResponse<RestoreResult>

    @retrofit2.http.DELETE("api/restore/{id}")
    suspend fun discardPreview(@Path("id") id: String): ApiResponse<Boolean>

    @GET("api/restore/history")
    suspend fun restores(): ApiResponse<List<RestoreResult>>
}

data class RestorePreview(val taskId: String, val rows: List<RestoreRow>)
data class RestoreResult(val taskId: String, val restored: Int, val photos: Int, val missing: Int, val finishedAt: String)
data class RestoreRow(val key: String, val day: String, val summary: String, val kind: String,
                      val photos: Int, val missing: Int) {
    val recommended get() = kind == "NEW" || kind == "REPAIR"
    val asCopy get() = kind == "DELETED" || kind == "CONFLICT"
}
