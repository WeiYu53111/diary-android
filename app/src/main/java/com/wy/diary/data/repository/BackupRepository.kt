package com.wy.diary.data.repository

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.wy.diary.data.remote.*
import dagger.hilt.android.qualifiers.ApplicationContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okio.BufferedSink
import javax.inject.Inject
import com.wy.diary.sync.JournalSync

class BackupRepository @Inject constructor(
    private val api: BackupApi,
    private val sync: JournalSync,
    private val snapshots: com.wy.diary.sync.LocalSnapshots,
    private val store: com.wy.diary.sync.JournalStore,
    @ApplicationContext private val context: Context
) {
    suspend fun getBackupStatus() = api.getBackupStatus()
    suspend fun startBackup() = api.startBackup()
    suspend fun reportDownloadComplete(taskId: String) = api.reportDownloadComplete(taskId)
    suspend fun discardPreview(id: String) = api.discardPreview(id)
    suspend fun restores() = api.restores().required()
    suspend fun confirm(taskId: String,selected: Set<String>): RestoreResult {
        val owner = store.owner()
        snapshots.save(owner,"历史恢复前保护")
        store.verify(owner)
        return api.confirm(taskId,selected).required().also { sync.request() }
    }

    suspend fun preview(uris: List<Uri>): RestorePreview {
        check(uris.size <= 10) { "一次最多选择 10 个文件" }
        var total = 0L
        for (uri in uris) {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst() && !it.isNull(0)) {
                    val size = it.getLong(0)
                    total += size
                    check(size <= 256L * 1024 * 1024) { "单个文件超过 256 MB，请使用服务器本机恢复工具" }
                }
            }
        }
        check(total < 300L * 1024 * 1024) { "备份合计过大，请分批选择" }
        val response = if (uris.isEmpty()) api.latest() else api.preview(uris.map(::part))
        return response.required()
    }

    private fun part(uri: Uri): MultipartBody.Part {
        val resolver = context.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "backup.zip"
        check(name.endsWith(".json", true) || name.endsWith(".zip", true)) { "请选择 ZIP 或年度 JSON 文件" }
        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun writeTo(sink: BufferedSink) {
                checkNotNull(resolver.openInputStream(uri)) { "无法打开备份文件" }.use { input ->
                    val buffer = ByteArray(65536)
                    var bytes = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n == -1) break
                        bytes += n
                        if (bytes > 256L * 1024 * 1024) throw java.io.IOException("文件超过 256 MB")
                        sink.write(buffer, 0, n)
                    }
                }
            }
        }
        return MultipartBody.Part.createFormData("files", name, body)
    }
}
