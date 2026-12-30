package com.wy.diary.sync

import android.net.Uri
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.*
import java.util.UUID

// 原图在私有持久目录，Coil 只负责展示。仅清理服务器已确认删除且没有引用的文件。
data class PhotoCheck(@androidx.room.Embedded val photo: JournalPhoto,val size: Long?,val modified: Long?)

class MediaRepository(private val store: JournalStore) {
    private val context get() = store.context
    private val dao get() = store.dao

    private val photoName = Regex("[0-9]{4}[A-Za-z0-9_-]{1,190}\\.[a-zA-Z0-9]{1,8}")

    fun file(owner: String, name: String): File {
        require(name.matches(photoName))
        return File(context.noBackupFilesDir, "journal/$owner/$name")
    }

    fun persist(input: InputStream, dest: File) {
        input.use { source ->
            val parent = checkNotNull(dest.parentFile)
            parent.mkdirs()
            val part = File.createTempFile("part-", ".tmp", parent)
            try {
                FileOutputStream(part).use { stream ->
                    val buffer = ByteArray(65536)
                    var total = 0L
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        check(total <= 50L * 1024 * 1024) { "照片超过 50 MB" }
                        stream.write(buffer,0,count)
                    }
                    check(total > 0)
                    stream.fd.sync()
                }
                check(part.renameTo(dest))
            } finally { part.delete() }
        }
    }

    suspend fun importPhoto(owner: String, id: String, year: String, uri: Uri): Uri = withContext(Dispatchers.IO) {
        store.verify(owner)
        val resolver = context.contentResolver
        val ext = when (resolver.getType(uri)) {
            "image/jpeg", null -> "jpg"
            "image/png" -> "png"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            "image/heic", "image/heif" -> "heic"
            "image/avif" -> "avif"
            "image/bmp" -> "bmp"
            else -> error("不支持该照片格式")
        }
        val dest = file(owner,"${year}_${id}_${UUID.randomUUID()}.$ext")
        persist(checkNotNull(resolver.openInputStream(uri)),dest)
        remember(owner,dest.name)
        Uri.fromFile(dest)
    }

    private fun digest(owner: String,name: String): MediaDigest {
        val file = file(owner,name)
        val sha = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                sha.update(buffer,0,n)
            }
        }
        return MediaDigest(owner,name,file.length(),file.lastModified(),
            sha.digest().joinToString("") { "%02x".format(it) })
    }

    suspend fun remember(owner: String,name: String) = dao.put(digest(owner,name))

    suspend fun intact(owner: String,name: String): Boolean {
        val file = file(owner,name)
        if (!file.isFile || file.length() == 0L) return false
        val saved = dao.digest(owner,name)
        if (saved?.size == file.length() && saved.modified == file.lastModified()) return true
        val actual = digest(owner,name)
        if (saved != null && saved.hash != actual.hash) return false
        dao.put(actual)
        return true
    }

    suspend fun checkMedia(owner: String) {
        var after = ""
        do {
            val batch = dao.photoBatch(owner,after)
            for ((photo,size,modified) in batch) {
                after = photo.name
                val local = file(owner,photo.name)
                if (size != null && size > 0 && local.length() == size && local.lastModified() == modified) continue
                if (!intact(owner,photo.name)) dao.put(photo.copy(downloaded = false))
            }
        } while (batch.size == 256)
    }

    suspend fun release(owner: String,names: Collection<String>) {
        for (name in names.distinct()) {
            store.database.withTransaction {
                val digest = dao.digest(owner,name) ?: return@withTransaction
                if (!dao.referenced(owner,name)) {
                    val dest = file(owner,name)
                    if (!dest.exists() || dest.delete()) dao.clear(digest)
                }
            }
        }
    }
}
