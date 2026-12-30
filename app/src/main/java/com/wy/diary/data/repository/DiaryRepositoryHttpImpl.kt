package com.wy.diary.data.repository
import com.wy.diary.data.model.DiaryListPagedData
import com.wy.diary.data.remote.DiaryService
import com.wy.diary.data.remote.RetrofitClient

class DiaryRepositoryHttpImpl constructor(
    private val diaryService: DiaryService,
    private val appRepository: AppRepository
) {
    internal suspend fun resolveImages(data: DiaryListPagedData): DiaryListPagedData {
        var prefix: String? = null
        val rows = data.records.orEmpty().map { row ->
            val urls = row.imageUrls
            if (urls.isNullOrEmpty() || urls.all { it.isAbsoluteImage() }) row
            else {
                if (prefix == null) {
                    prefix = "${RetrofitClient.BASE_URL}${RetrofitClient.IMAGE_API_PREFX}?id=${appRepository.localIdentity()}&file="
                }
                row.copy(imageUrls = urls.map { if (it.isAbsoluteImage()) it else "$prefix$it" })
            }
        }
        return data.copy(records = rows)
    }

    private fun String.isAbsoluteImage() = startsWith("http://") || startsWith("https://")
}
