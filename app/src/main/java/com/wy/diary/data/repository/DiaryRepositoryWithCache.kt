package com.wy.diary.data.repository

import android.content.Context
import android.net.Uri
import android.util.Log
import com.wy.diary.data.cache.HybridImageCacheManager
import com.wy.diary.data.cache.PreloadPriority
import com.wy.diary.data.model.DiaryListPagedData
import com.wy.diary.data.model.DiaryRequest
import kotlinx.coroutines.CancellationException
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 带缓存功能的日记Repository实现
 * 优先请求服务端，网络不可用时按页读取有效缓存
 */
@Singleton
class DiaryRepositoryWithCache @Inject constructor(
    private val networkRepository: DiaryRepositoryHttpImpl,
    private val localRepository: DiaryLocalRepository,
    private val imageCacheManager: HybridImageCacheManager
) : DiaryRepository {

    companion object {
        private const val TAG = "DiaryRepositoryWithCache"
    }

    /**
     * 获取日记ID - 直接调用网络接口
     */
    override suspend fun getDiaryId(): Result<String> {
        return networkRepository.getDiaryId()
    }

    /**
     * 上传图片 - 直接调用网络接口
     */
    override suspend fun uploadImage(context: Context, photoUri: Uri, diaryId: String): Result<String> {
        return networkRepository.uploadImage(context, photoUri, diaryId)
    }

    /**
     * 保存日记 - 先保存到网络，成功后更新缓存
     */
    override suspend fun saveDiary(request: DiaryRequest): Result<String> {
        Log.d(TAG, "保存日记到网络")
        
        return try {
            val result = networkRepository.saveDiary(request)
            
            if (result.isSuccess) {
                Log.d(TAG, "日记保存成功，刷新缓存")
                // 保存成功后，异步刷新缓存
                refreshCacheInBackground()
            }
            
            result
        } catch (e: Exception) {
            Log.e(TAG, "保存日记失败", e)
            Result.failure(e)
        }
    }

    override suspend fun getDiaryList(pageIndex: Int, pageSize: Int): Result<DiaryListPagedData> {
        val network = networkRepository.getDiaryList(pageIndex, pageSize)
        val page = network.getOrNull()
        if (page != null) {
            try {
                localRepository.cacheDiaries(page.records, replace = pageIndex == 1)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Log.w(TAG, "缓存写入失败，继续展示网络数据", e)
            }
            return network
        }
        // 仅网络不可达时读请求的页，避免认证失败后展示旧账号内容。
        if (network.exceptionOrNull() !is IOException || !localRepository.isCacheValid()) return network
        val cached = localRepository.getDiariesPaged(pageIndex, pageSize)
        return if (cached.records.isEmpty()) network
            else Result.success(networkRepository.resolveImages(cached))
    }

    /**
     * 删除日记 - 先删除网络数据，成功后删除缓存
     */
    override suspend fun deleteDiary(diaryId: String, createTime: String): Result<Boolean> {
        Log.d(TAG, "删除日记: $diaryId")
        
        return try {
            val result = networkRepository.deleteDiary(diaryId, createTime)
            
            if (result.getOrNull() == true) {
                try {
                    localRepository.deleteCachedDiary(diaryId)
                } catch (e: Exception) {
                    Log.w(TAG, "本地缓存删除失败", e)
                }
            }
            
            result
        } catch (e: Exception) {
            Log.e(TAG, "删除日记失败", e)
            Result.failure(e)
        }
    }

    suspend fun refreshCache(pageSize: Int = 20): Result<Unit> =
        networkRepository.getDiaryList(1, pageSize).map { data ->
            localRepository.cacheDiaries(data.records, replace = true)
        }

    /**
     * 后台异步刷新缓存
     */
    private suspend fun refreshCacheInBackground() {
        try {
            refreshCache()
        } catch (e: Exception) {
            Log.e(TAG, "后台刷新缓存失败", e)
        }
    }

    /**
     * 清理过期缓存
     */
    suspend fun cleanExpiredCache() {
        localRepository.cleanExpiredCache()
        imageCacheManager.cleanupExpiredCache()
    }

    /**
     * 检查缓存状态
     */
    suspend fun getCacheInfo(): CacheInfo {
        return CacheInfo(
            hasData = localRepository.hasCachedData(),
            isValid = localRepository.isCacheValid(),
            lastUpdateTime = localRepository.getLastUpdateTime()
        )
    }

    /**
     * 预加载指定日记的图片
     */
    suspend fun preloadDiaryImages(context: Context, imageUrls: List<String>) {
        if (imageUrls.isNotEmpty()) {
            imageCacheManager.preloadImages(context, imageUrls, PreloadPriority.NORMAL)
        }
    }

    /**
     * 获取图片缓存统计
     */
    suspend fun getImageCacheStats() = imageCacheManager.getCacheStats()
}

/**
 * 缓存信息数据类
 */
data class CacheInfo(
    val hasData: Boolean,
    val isValid: Boolean,
    val lastUpdateTime: Long
)