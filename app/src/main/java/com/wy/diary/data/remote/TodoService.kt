package com.wy.diary.data.remote

import com.google.gson.Gson
import com.wy.diary.data.model.ApiResponse
import com.wy.diary.data.model.DiaryRecord
import com.wy.diary.data.model.TodoRecord
import com.wy.diary.data.model.TodoRequest
import retrofit2.http.*

data class TodayProgress(val total: Int = 0, val done: Int = 0)
data class AgendaPage(
    val records: List<ServerTodo>, val totalCount: Int, val hasNext: Boolean,
    val today: String, val progress: TodayProgress, @Transient val offline: Boolean = false
)
data class Suggestion(val title: String, val description: String?, val dueDate: String?, val priority: String)

interface TodoService {
    @GET("/api/todo/page")
    suspend fun page(@Query("view") view: String, @Query("pageIndex") page: Int,
        @Query("query") query: String, @Query("important") important: Boolean,
        @Query("pageSize") size: Int = 30): ApiResponse<AgendaPage>

    @PUT("/api/todo/schedule")
    suspend fun schedule(@Query("id") id: String, @Query("plannedDate") date: String): ApiResponse<Boolean>

    @POST("/api/todo/suggestions")
    suspend fun analyze(@Query("diaryId") diaryId: String): ApiResponse<List<Suggestion>>

    @GET("/api/db/diary/detail")
    suspend fun diary(@Query("diaryId") diaryId: String): ApiResponse<DiaryRecord>

    @GET("/api/todo/list")
    suspend fun list(): ApiResponse<List<ServerTodo>>

    @GET("/api/todo/{id}")
    suspend fun detail(@Path("id") id: String): ApiResponse<ServerTodo>

    @POST("/api/todo/create")
    suspend fun create(@Body form: TodoForm): ApiResponse<String>

    @PUT("/api/todo/update")
    suspend fun update(@Body form: TodoForm): ApiResponse<String>

    @PUT("/api/todo/updateStatus")
    suspend fun status(@Query("id") id: String, @Query("status") status: String): ApiResponse<Boolean>

    @DELETE("/api/todo/{id}")
    suspend fun delete(@Path("id") id: String): ApiResponse<Boolean>
}

private val gson = Gson()

data class TodoForm(
    val id: Long?,
    val title: String,
    val description: String?,
    val priority: String,
    val dueDate: String?,
    val categoryLabel: String?,
    val tagsJson: String,
    val plannedDate: String?,
    val sourceDiaryId: String?,
    val sourceType: String,
    val updatePlan: Boolean = true
)

fun TodoRequest.form() = TodoForm(
    todoId?.toLong(), title, description, priority.uppercase(), dueDate, category, gson.toJson(tags), plannedDate, sourceDiaryId, sourceType
)

data class ServerTodo(
    val id: Long,
    val title: String,
    val description: String?,
    val status: String,
    val priority: String?,
    val dueDate: String?,
    val dbCreateTime: String?,
    val dbUpdateTime: String?,
    val categoryLabel: String?,
    val tagsJson: String?,
    val plannedDate: String? = null,
    val completedAt: String? = null,
    val sourceDiaryIds: String? = null,
    val sourceType: String? = null
) {
    fun record() = TodoRecord(
        id.toString(), title, description, status == "COMPLETED",
        priority?.lowercase() ?: "medium", dueDate, dbCreateTime.orEmpty(),
        dbUpdateTime.orEmpty(), categoryLabel,
        tagsJson?.let { runCatching { gson.fromJson(it, Array<String>::class.java)?.toList() }.getOrNull() }.orEmpty(),
        plannedDate, completedAt,
        sourceDiaryIds?.let { runCatching { gson.fromJson(it, Array<String>::class.java).singleOrNull() }.getOrNull() },
        sourceType ?: "MANUAL", status
    )
}
