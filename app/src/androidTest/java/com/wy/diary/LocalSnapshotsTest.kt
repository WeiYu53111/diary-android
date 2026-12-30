package com.wy.diary

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wy.diary.data.model.DiaryRecord
import com.wy.diary.data.model.TodoItem
import com.wy.diary.data.repository.AppRepository
import com.wy.diary.sync.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import android.net.Uri
import androidx.room.withTransaction
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class LocalSnapshotsTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(app.cacheDir,"snapshot-test-${UUID.randomUUID()}").apply { mkdirs() }
    private val context = object : ContextWrapper(app) {
        override fun getApplicationContext(): Context = this
        override fun getDatabasePath(name: String): File {
            // 与 Android 一致，Room 的 noBackupDirectory 模式会传入绝对路径。
            val path = if (File(name).isAbsolute) File(name) else File(dir,name)
            require(path.canonicalFile.parentFile == dir.canonicalFile)
            return path
        }
        override fun getNoBackupFilesDir() = dir
    }
    private val user = object : AppRepository {
        private val token = UUID.randomUUID().toString()
        override suspend fun getLoginStatus() = true
        override suspend fun getToken() = token
        override suspend fun saveToken(value: String) {}
        override suspend fun saveLoginStatus(value: Boolean) {}
    }
    private fun service(store: JournalStore) =
        LocalSnapshots(store,JournalSync(store,TodoSyncHandler(store)))

    @Test fun roundTripAndTampering(): Unit = runBlocking(Dispatchers.IO) {
        val store = JournalStore(context,user)
        val owner = store.owner()
        val local = service(store)
        try {
            val name = "2026_photo.jpg"
            val file = store.media.file(owner,name)
            store.media.persist("test image".byteInputStream(),file)
            store.media.remember(owner,name)
            val original = DiaryRecord("id","2026-12-30","","","edit",listOf(name),"","")
            val frozen = store.gson.toJson(JournalWrite(0,"old",original.copy(editorContent = "before")))
            val row = JournalEntry(owner,"id","2026-12-30","",store.gson.toJson(original),0,"new",frozen)
            store.dao.put(row)
            store.dao.put(JournalDraft(owner,"",row.body))
            store.dao.put(JournalDeletion(owner,"remove",5,row.body))
            store.dao.put(JournalCursor(owner,"epoch",12))
            val todo = LocalTodo.from(owner,TodoItem("task","test",createTime = "",updateTime = ""))
                .copy(operation = "task-op",sending = "frozen",deleted = true)
            store.database.todos().put(todo)
            val snapshot = checkNotNull(local.save(owner,"自动备份",true))
            assertNull(local.save(owner,"自动备份",true))
            val second = checkNotNull(local.save(owner))
            val root = File(dir,"snapshots/$owner")
            assertEquals(1,File(root,"photos").listFiles()!!.size)
            store.dao.put(JournalDraft("other","","other"))
            store.dao.discard(owner,"")
            store.dao.put(row.copy(body = store.gson.toJson(original.copy(editorContent = "after"))))
            store.database.todos().remove(owner,"task")
            file.delete()
            File(root,"${second.id}/rows.jsonl").appendText("corrupt")
            assertTrue(runCatching { local.restore(owner,second) }.isFailure)
            assertNull(store.dao.draft(owner,""))
            local.restore(owner,snapshot)
            assertEquals(row,store.dao.find(owner,"id"))
            assertEquals(row.body,store.dao.draft(owner,"")?.body)
            assertEquals("other",store.dao.draft("other","")?.body)
            assertEquals(todo,store.database.todos().find(owner,"task"))
            assertEquals(5L,store.dao.deletions(owner).single().base)
            assertEquals(0L,store.dao.cursor(owner)?.seq)
            assertEquals("test image",file.readText())
            assertTrue(local.list(owner).any { it.reason == "恢复前保护" })
            File(root,"photos").listFiles()!!.single().writeText("broken")
            assertTrue(runCatching { local.restore(owner,snapshot) }.isFailure)
            assertEquals(row,store.dao.find(owner,"id"))
        } finally {
            store.scope.cancel()
            store.database.close()
            dir.deleteRecursively()
        }
    }

    @Test fun damagedOriginalSurvivesRecovery(): Unit = runBlocking(Dispatchers.IO) {
        val store = JournalStore(context,user)
        val owner = store.owner()
        val draft = JournalDraft(owner,"",store.gson.toJson(DiaryRecord("id","2026-12-30","","","draft",emptyList(),"","")))
        store.dao.put(draft)
        val backup = checkNotNull(service(store).save(owner))
        store.database.close()
        val original = context.getDatabasePath("journal-v1.db")
        java.io.RandomAccessFile(original,"rw").use { it.writeBytes("broken database!") }
        val corrupt = original.readBytes()
        val next = JournalStore(context,user)
        try {
            assertTrue(runCatching { next.dao.draft(owner,"") }.isFailure)
            assertTrue(next.protection.damaged.value)
            assertArrayEquals(corrupt,original.readBytes())
            service(next).restore(owner,backup)
            assertEquals(draft,next.dao.draft(owner,""))
            assertArrayEquals(corrupt,original.readBytes())
            next.database.close()
            val reopened = JournalStore(context,user)
            assertEquals(draft,reopened.dao.draft(owner,""))
            reopened.database.close()
        } finally {
            next.scope.cancel()
            next.database.close()
            dir.deleteRecursively()
        }
    }

    @Test fun migrationKeepsRollbackCopy(): Unit = runBlocking(Dispatchers.IO) {
        val store = JournalStore(context,user)
        val draft = JournalDraft(store.owner(),"","migration-fixture")
        store.dao.put(draft)
        val raw = store.database.openHelper.writableDatabase
        for (name in listOf("LocalTodo","JournalDeletion","MediaDigest")) raw.execSQL("DROP TABLE $name")
        raw.version = 1
        store.database.close()
        val upgraded = JournalStore(context,user)
        try {
            assertEquals(draft,upgraded.dao.draft(draft.owner,""))
            val file = File(dir,"before-migration").listFiles()!!.single { it.extension == "jsonl" }
            assertTrue(file.readText().contains("migration-fixture"))
            assertEquals(file.sha256(),File(file.path + ".sha256").readText())
        } finally {
            upgraded.database.close()
            dir.deleteRecursively()
        }
    }

    @Test fun invalidDownloadNeverOverwritesOriginal(): Unit = runBlocking(Dispatchers.IO) {
        val store = JournalStore(context,user)
        val owner = store.owner()
        val name = "2026_one.jpg"
        try {
            val photo = JournalPhoto(owner,name,"id",false)
            store.dao.put(photo)
            val original = store.media.file(owner,name)
            store.media.persist("original".byteInputStream(),original)
            store.media.remember(owner,name)
            assertTrue(runCatching { store.media.receive(photo,"tampered".byteInputStream()) }.isFailure)
            assertEquals("original",original.readText())
            assertFalse(store.dao.photo(owner,name)!!.downloaded)
            store.media.receive(photo,"original".byteInputStream())
            assertTrue(store.dao.photo(owner,name)!!.downloaded)
            store.dao.removePhotos(owner,"id")
            store.dao.put(JournalDraft(owner,"",name))
            store.media.release(owner,listOf(name))
            assertTrue(original.isFile)
            store.dao.discard(owner,"")
            store.media.release(owner,listOf(name))
            assertFalse(original.exists())
        } finally {
            store.database.close()
            dir.deleteRecursively()
        }
    }

    @Test fun retentionAndPortableArchive(): Unit = runBlocking(Dispatchers.IO) {
        val store = JournalStore(context,user)
        val owner = store.owner()
        val local = service(store)
        val gson = store.gson
        try {
            val recent = "2026_shared.jpg"
            val old = "2026_old.jpg"
            for (name in listOf(recent,old)) {
                store.media.persist(name.byteInputStream(),store.media.file(owner,name))
                store.media.remember(owner,name)
            }
            val record = DiaryRecord("id","2026-12-30","","","draft",listOf(recent,old),"","")
            store.dao.put(JournalDraft(owner,"",gson.toJson(record)))
            val snapshot = checkNotNull(local.save(owner))
            val root = File(dir,"snapshots/$owner")
            val expired = File(root,snapshot.id)
            val index = File(expired,"index.json")
            val doc = gson.fromJson(index.readText(),com.google.gson.JsonObject::class.java)
            doc.getAsJsonObject("info").addProperty("time",System.currentTimeMillis()-9*86400000L)
            index.writeText(gson.toJson(doc))
            File(expired,"checksum").writeText(index.sha256())
            store.dao.put(JournalDraft(owner,"",gson.toJson(record.copy(imageUrls = listOf(recent)))))
            val latest = checkNotNull(local.save(owner))
            assertFalse(expired.exists())
            assertEquals(1,File(root,"photos").listFiles()!!.size)
            val output = File(dir,"backup.zip")
            local.export(latest,android.net.Uri.fromFile(output))
            java.util.zip.ZipFile(output).use { zip ->
                fun text(name: String) = zip.getInputStream(zip.getEntry(name)).bufferedReader().use { it.readText() }
                assertEquals(File(root,"${latest.id}/index.json").sha256(),text("checksum"))
                assertTrue(text("rows.jsonl").contains("draft"))
                val digest = store.media.file(owner,recent).sha256()
                assertEquals(recent,text("photos/$digest"))
                assertEquals(4,zip.size())
            }
        } finally {
            store.scope.cancel()
            store.database.close()
            dir.deleteRecursively()
        }
    }

    @Test fun emptyDatabaseIsNotSilentlyRecreated(): Unit = runBlocking(Dispatchers.IO) {
        val file = context.getDatabasePath("journal-v1.db")
        check(file.createNewFile())
        val store = JournalStore(context,user)
        try {
            assertTrue(runCatching { store.dao.draft(store.owner(),"") }.isFailure)
            assertTrue(store.protection.damaged.value)
            assertTrue(file.exists())
            assertEquals(0L,file.length())
            service(store).restore(store.owner(),null)
            assertFalse(store.protection.damaged.value)
            assertNull(store.dao.draft(store.owner(),""))
            assertEquals(0L,file.length())
        } finally {
            store.scope.cancel()
            store.database.close()
            dir.deleteRecursively()
        }
    }

    @Test fun portableMergeReplaceAndCrossAccount(): Unit = runBlocking(Dispatchers.IO) {
        val source = JournalStore(context,user)
        val owner = source.owner()
        val service = service(source)
        val importer = ArchiveImport(source,service)
        val id = UUID.randomUUID().toString()
        val name = "2026_${id}_photo.jpg"
        val original = DiaryRecord(id,"2026-12-30","","","old",listOf(name),"2026-12-30 12:00:00","")
        val row = JournalEntry(owner,id,"2026-12-30","",source.gson.toJson(original),10,"op",
            source.gson.toJson(JournalWrite(10,"op",original)))
        val task = TodoItem(UUID.randomUUID().toString(),"test",createTime = "",updateTime = "",
            sourceDiaryId = id,sourceType = "DIARY")
        val second = JournalStore(context,object : AppRepository by user {
            override suspend fun getToken() = "other-account"
        })
        val zip = File(dir,"portable.zip")
        try {
            source.media.persist("photo".byteInputStream(),source.media.file(owner,name))
            source.media.remember(owner,name)
            source.dao.put(row)
            source.dao.put(JournalDraft(owner,"",row.body))
            source.dao.put(JournalDeletion(owner,"obsolete",55,row.body))
            source.dao.put(JournalCursor(owner,"old",100))
            source.database.todos().put(LocalTodo.from(owner,task).copy(operation = "old"))
            source.database.todos().put(LocalTodo.from(owner,task.copy(todoId = "deleted")).copy(deleted = true))
            service.export(checkNotNull(service.save(owner)),Uri.fromFile(zip))
            source.dao.put(row.copy(body = source.gson.toJson(original.copy(editorContent = "new"))))
            source.dao.put(JournalDraft(owner,"",source.gson.toJson(original.copy(editorContent = "draft2"))))
            val preview = importer.preview(Uri.fromFile(zip))
            assertFalse(preview.differentAccount)
            repeat(2) { importer.apply(preview,false) }
            assertEquals(2,source.dao.count(owner).first())
            assertEquals(1,source.dao.extraDrafts(owner).first().size)
            assertEquals("new",source.parse(source.dao.find(owner,id)!!.body).editorContent)
            assertEquals("draft2",source.parse(source.dao.draft(owner,"")!!.body).editorContent)
            assertEquals(1,source.dao.deletions(owner).size)
            importer.apply(preview,true)
            assertTrue(service.list(owner).any { it.reason == "导入前保护" })
            assertEquals(1,source.dao.count(owner).first())
            assertTrue(source.dao.deletions(owner).isEmpty())
            assertNull(source.dao.cursor(owner))
            assertNull(source.database.todos().find(owner,"deleted"))
            assertNull(source.dao.find(owner,id)!!.sending)
            assertEquals(0L,source.dao.find(owner,id)!!.version)
            preview.discard()

            val dest = second.owner()
            val other = ArchiveImport(second,service(second))
            val incoming = other.preview(Uri.fromFile(zip))
            assertTrue(incoming.differentAccount)
            repeat(2) { other.apply(incoming,false) }
            val imported = second.dao.observe(dest,10).first().single()
            assertNotEquals(id,imported.id)
            val photo = second.parse(imported.body).imageUrls!!.single()
            assertEquals("photo",second.media.file(dest,photo).readText())
            val todoId = second.database.todos().pending(dest).single()
            assertEquals(imported.id,second.database.todos().find(dest,todoId)!!.item().sourceDiaryId)
            assertEquals(1,source.dao.count(owner).first())
            incoming.discard()
        } finally {
            source.scope.cancel()
            second.scope.cancel()
            second.database.close()
            source.database.close()
            dir.deleteRecursively()
        }
    }

    @Test fun rejectedArchiveKeepsData(): Unit = runBlocking(Dispatchers.IO) {
        val store = JournalStore(context,user)
        try {
            val owner = store.owner()
            val importer = ArchiveImport(store,service(store))
            val draft = JournalDraft(owner,"","keep")
            store.dao.put(draft)
            for (unsafe in listOf("../escaped","/absolute","photos/invalid","rows.jsonl")) {
                val zip = File(dir,"invalid.zip")
                java.util.zip.ZipOutputStream(zip.outputStream()).use {
                    it.putNextEntry(java.util.zip.ZipEntry(unsafe))
                    it.write("invalid".toByteArray())
                }
                assertTrue(runCatching { importer.preview(Uri.fromFile(zip)) }.isFailure)
                assertEquals(draft,store.dao.draft(owner,""))
            }
        } finally {
            store.database.close()
            dir.deleteRecursively()
        }
    }

    @Test fun legacyDiaryRelinksImportedDraftAndTodo(): Unit = runBlocking(Dispatchers.IO) {
        val store = JournalStore(context,user)
        val owner = store.owner()
        try {
            val name = "2026_legacy.jpg"
            store.media.persist("legacy photo".byteInputStream(),store.media.file(owner,name))
            val record = DiaryRecord("short","2026-12-30","","","text",listOf(name),"2026-12-30 01:02:03","")
            val row = JournalEntry(owner,"short","2026-12-30","",store.gson.toJson(record),operation = "import:op")
            store.dao.put(row)
            store.dao.put(JournalDraft(owner,"short",row.body))
            val item = TodoItem("id","linked",createTime = "",updateTime = "",sourceDiaryId = "short")
            store.database.todos().put(LocalTodo.from(owner,item).copy(operation = "import:todo"))
            store.database.withTransaction { store.prepareImportedDiary(row) }
            val next = store.dao.observe(owner,10).first().single()
            assertEquals(next.id,UUID.fromString(next.id).toString())
            assertEquals(next.id,store.parse(store.dao.draft(owner,next.id)!!.body).diaryId)
            assertEquals(next.id,store.database.todos().find(owner,"id")!!.item().sourceDiaryId)
            val photo = store.parse(next.body).imageUrls!!.single()
            assertTrue(photo.startsWith("2026_${next.id}_"))
            assertEquals("legacy photo",store.media.file(owner,photo).readText())
        } finally {
            store.database.close()
            dir.deleteRecursively()
        }
    }
}
