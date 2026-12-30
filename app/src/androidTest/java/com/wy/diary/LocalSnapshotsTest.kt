package com.wy.diary

import android.content.Context
import com.wy.diary.data.model.ApiResponse
import com.wy.diary.data.remote.ServerTodo
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.lang.reflect.Proxy
import retrofit2.HttpException
import retrofit2.Response
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wy.diary.data.model.DiaryRecord
import com.wy.diary.data.model.TodoItem
import com.wy.diary.data.repository.AppRepository
import com.wy.diary.data.repository.accountKey
import com.wy.diary.data.repository.ensureProfile
import com.wy.diary.data.repository.localId
import com.wy.diary.data.repository.loggedIn
import androidx.datastore.preferences.core.mutablePreferencesOf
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
        override suspend fun getToken() = error("本机读取不应访问网络凭据")
        private val token = UUID.randomUUID().toString()
        override suspend fun getLoginStatus() = true
        override suspend fun localIdentity() = accountKey("test",token)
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
            override suspend fun localIdentity() = accountKey("test","other-account")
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

    private fun fakeApi(reply: (String,Array<out Any?>) -> Any): JournalApi =
        Proxy.newProxyInstance(JournalApi::class.java.classLoader,arrayOf(JournalApi::class.java)) {
            _,method,args ->
            try { reply(method.name,args) } catch (e: IOException) {
                // 动态代理不能直接抛出受检异常，通过挂起函数的 continuation 传回网络错误。
                (args.last() as kotlin.coroutines.Continuation<*>).resumeWith(Result.failure(e))
                kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
            }
        } as JournalApi

    private fun conflict(): Nothing = throw HttpException(Response.error<Unit>(409,"".toResponseBody()))

    @Test fun deleteConflictAfterCursorPassedRecord(): Unit = runBlocking(Dispatchers.IO) {
        val store = JournalStore(context,user)
        val owner = store.owner()
        try {
            val old = DiaryRecord("entry","2026-12-30","","","old",emptyList(),"","")
            val deletion = JournalDeletion(owner,"entry",2,store.gson.toJson(old))
            store.dao.put(deletion)
            val update = JournalChange(7,false,old.copy(editorContent = "new"))
            store.merge(owner,JournalPage("epoch",listOf(update),false))
            val api = fakeApi { name,_ -> when (name) {
                "delete" -> conflict()
                "currentDiary" -> ApiResponse("success","",update)
                else -> error(name)
            } }
            val sync = JournalSync(store,TodoSyncHandler(store))
            val offline = fakeApi { name,_ -> if (name == "delete") conflict() else throw IOException("offline") }
            assertTrue(runCatching { sync.deleteRemote(deletion,offline) {} }.exceptionOrNull() is IOException)
            assertEquals(listOf(deletion),store.dao.deletions(owner))
            assertTrue(sync.deleteRemote(deletion,api) {})
            assertEquals(7L,store.dao.find(owner,"entry")!!.version)
            assertEquals("new",store.parse(store.dao.find(owner,"entry")!!.body).editorContent)
            assertTrue(store.dao.deletions(owner).isEmpty())
        } finally { store.database.close(); dir.deleteRecursively() }
    }

    @Test fun todoDeleteConflictKeepsOtherPagesOffline(): Unit = runBlocking(Dispatchers.IO) {
        val store = JournalStore(context,user)
        val owner = store.owner()
        val dao = store.database.todos()
        try {
            val item = TodoItem("target","old",createTime = "",updateTime = "")
            dao.put(LocalTodo.from(owner,item).copy(version = 2,deleted = true,operation = "delete"))
            dao.put(LocalTodo.from(owner,item.copy(todoId = "other")).copy(version = 6))
            val cursor = JournalCursor("todo:$owner","epoch",10)
            store.dao.put(cursor)
            val change = TodoChange("target",8,false,ServerTodo(17,"new",null,"PENDING","HIGH",null,null,null,null,null))
            val api = fakeApi { name,args -> when (name) {
                "todo" -> conflict()
                "currentTodo" -> ApiResponse("success","",change)
                "todos" -> if (args[0] == 0L) ApiResponse("success","",TodoPage("epoch",listOf(change),true))
                    else throw IOException("offline")
                else -> error(name)
            } }
            val failure = runCatching { TodoSyncHandler(store).run(owner,api) {} }.exceptionOrNull()
            assertTrue(failure is IOException)
            assertNotNull(dao.find(owner,"other"))
            assertEquals(cursor,store.dao.cursor(cursor.owner))
            assertEquals("new",dao.find(owner,"target")!!.item().title)
            assertTrue(dao.pending(owner).isEmpty())
        } finally { store.database.close(); dir.deleteRecursively() }
    }

    @Test fun upgradeStopsWhenProtectionCannotBeWritten(): Unit = runBlocking(Dispatchers.IO) {
        val store = JournalStore(context,user)
        val draft = JournalDraft(store.owner(),"","keep")
        store.dao.put(draft)
        val raw = store.database.openHelper.writableDatabase
        for (name in listOf("LocalTodo","JournalDeletion","MediaDigest")) raw.execSQL("DROP TABLE $name")
        raw.version = 1
        store.database.close()
        val block = File(dir,"before-migration").apply { writeText("blocked") }
        val failed = JournalStore(context,user)
        try {
            assertTrue(runCatching { failed.dao.draft(draft.owner,"") }.isFailure)
            assertFalse(failed.protection.damaged.value)
            failed.database.close()
            check(block.delete())
            val retry = JournalStore(context,user)
            try {
                assertEquals(draft,retry.dao.draft(draft.owner,""))
                assertTrue(block.listFiles()!!.any { it.extension == "jsonl" })
            } finally { retry.database.close() }
        } finally { dir.deleteRecursively() }
    }

    @Test fun lostAcknowledgementReplaysFrozenWriteAfterReopen(): Unit = runBlocking(Dispatchers.IO) {
        var store = JournalStore(context,user)
        val owner = store.owner()
        try {
            val item = TodoItem("target","first",createTime = "",updateTime = "")
            val original = LocalTodo.from(owner,item).copy(operation = "create")
            store.database.todos().put(original)
            val attempts = mutableListOf<TodoWrite>()
            val api = fakeApi { name,args -> when (name) {
                "todo" -> {
                    val write = args[1] as TodoWrite
                    attempts.add(write)
                    if (attempts.size == 1) throw IOException("lost response")
                    val seq = if (write.operation == "create") 1L else 2L
                    val body = ServerTodo(17,write.body!!.title,null,"PENDING","HIGH",null,null,null,null,null)
                    ApiResponse("success","",TodoChange("target",seq,false,body))
                }
                "todos" -> ApiResponse("success","",TodoPage("epoch",emptyList(),false))
                else -> error(name)
            } }
            assertTrue(runCatching { TodoSyncHandler(store).run(owner,api) {} }.exceptionOrNull() is IOException)
            store.database.close()
            store = JournalStore(context,user)
            val dao = store.database.todos()
            val frozen = dao.find(owner,"target")!!.sending
            assertNotNull(frozen)
            dao.put(LocalTodo.from(owner,item.copy(title = "later")).copy(operation = "edit",sending = frozen))
            TodoSyncHandler(store).run(owner,api) {}
            assertEquals(3,attempts.size)
            assertEquals(attempts[0],attempts[1])
            assertEquals(1L,attempts.last().base)
            assertEquals("later",dao.find(owner,"target")!!.item().title)
            assertTrue(dao.pending(owner).isEmpty())
        } finally { store.database.close(); dir.deleteRecursively() }
    }

    @Test fun discardLocalDiaryDoesNotQueueServerDeletion(): Unit = runBlocking(Dispatchers.IO) {
        val store = JournalStore(context,user)
        val sync = JournalSync(store,TodoSyncHandler(store))
        val owner = store.owner()
        try {
            val record = DiaryRecord("entry","2026-12-30","","","local",emptyList(),"","")
            store.save(owner,"",record)
            val saved = store.dao.find(owner,"entry")!!
            assertTrue(store.item(saved).canDiscardLocal)
            store.dao.put(saved.copy(sending = "request"))
            assertTrue(runCatching { sync.delete(owner,"entry") }.isFailure)
            store.dao.put(saved)
            store.dao.put(JournalDraft(owner,"entry",saved.body))
            assertTrue(runCatching { sync.delete(owner,"entry") }.isFailure)
            store.dao.discard(owner,"entry")
            sync.delete(owner,"entry")
            assertNull(store.dao.find(owner,"entry"))
            assertTrue(store.dao.deletions(owner).isEmpty())
        } finally { store.database.close(); dir.deleteRecursively() }
    }

    @Test fun legacyStorageRemainsReadableAfterAddressChange(): Unit = runBlocking(Dispatchers.IO) {
        val legacy = accountKey("original","old-user")
        val original = JournalStore(context,object : AppRepository by user {
            override suspend fun localIdentity() = legacy
        })
        val record = DiaryRecord("entry","2026-12-30","","","legacy",listOf("2026_sample.jpg"),"","")
        val row = JournalEntry(legacy,"entry","2026-12-30","",original.gson.toJson(record),
            operation = "edit",sending = original.gson.toJson(JournalWrite(0,"old",record)))
        val task = LocalTodo.from(legacy,TodoItem("task","keep",createTime = "",updateTime = ""))
            .copy(operation = "queued")
        val name = "2026_sample.jpg"
        val file = original.media.file(legacy,name)
        original.media.persist("legacy-photo".byteInputStream(),file)
        original.media.remember(legacy,name)
        original.dao.put(JournalPhoto(legacy,name,row.id,true))
        original.dao.put(row)
        original.dao.put(JournalDraft(legacy,"",row.body))
        original.dao.put(JournalCursor(legacy,"original",17))
        original.dao.put(JournalDeletion(legacy,"old-delete",7,row.body))
        original.database.todos().put(task)
        val snapshot = checkNotNull(service(original).save(legacy))
        original.database.close()

        val prefs = mutablePreferencesOf(loggedIn to true,localId to "old-user")
        prefs.ensureProfile("original")
        val reopened = JournalStore(context,object : AppRepository by user {
            override suspend fun localIdentity() = prefs.ensureProfile("changed").storageKey
        })
        try {
            val owner = reopened.owner()
            assertEquals(row,reopened.dao.find(owner,row.id))
            assertEquals(task,reopened.database.todos().find(owner,task.id))
            assertEquals(row.body,reopened.dao.draft(owner,"")!!.body)
            assertEquals(17L,reopened.dao.cursor(owner)!!.seq)
            assertEquals(7L,reopened.dao.deletions(owner).single().base)
            assertEquals("legacy-photo",reopened.media.file(owner,name).readText())
            assertTrue(service(reopened).list(owner).any { it.id == snapshot.id })
        } finally { reopened.database.close(); dir.deleteRecursively() }
    }

    @Test fun switchDropsOnlyOldRemoteMetadata(): Unit = runBlocking(Dispatchers.IO) {
        val store = JournalStore(context,user)
        val owner = store.owner()
        val dao = store.dao
        val todos = store.database.todos()
        val entry = JournalEntry(owner,"one","2026-12-30","","body",11,"queued","old","conflict")
        val todo = LocalTodo.from(owner,TodoItem("task","keep",createTime = "",updateTime = ""))
            .copy(serverId = 23,version = 7,sending = "old")
        try {
            dao.put(entry)
            dao.put(entry.copy(owner = "another"))
            dao.put(JournalDraft(owner,"","draft"))
            dao.put(JournalPhoto(owner,"2026_image.jpg","one",true))
            dao.put(JournalDeletion(owner,"removed",9,"hidden"))
            dao.put(JournalCursor(owner,"diary",9))
            dao.put(JournalCursor("todo:$owner","todo",11))
            todos.put(todo)
            todos.put(todo.copy(id = "deleted",deleted = true))
            store.database.withTransaction { resetRemoteState(store.database.openHelper.writableDatabase,owner) }
            val next = dao.find(owner,"one")!!
            assertEquals(entry.body,next.body)
            assertNull(next.sending)
            assertNull(next.problem)
            assertEquals(0L,next.version)
            assertTrue(next.operation!!.startsWith(IMPORT_PREFIX))
            assertEquals("draft",dao.draft(owner,"")!!.body)
            assertEquals("old",dao.find("another","one")!!.sending)
            assertNull(dao.photo(owner,"2026_image.jpg"))
            assertTrue(dao.deletions(owner).isEmpty())
            assertNull(dao.cursor(owner))
            assertNull(dao.cursor("todo:$owner"))
            assertNull(todos.find(owner,"deleted"))
            val restored = todos.find(owner,"task")!!
            assertEquals(todo.body,restored.body)
            assertNull(restored.sending)
            assertNull(restored.serverId)
            assertEquals(0L,restored.version)
        } finally { store.database.close(); dir.deleteRecursively() }
    }
}
