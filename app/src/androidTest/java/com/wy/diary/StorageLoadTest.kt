package com.wy.diary

import android.os.SystemClock
import android.util.Log
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wy.diary.sync.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class StorageLoadTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun largeHistoryAndRollback(): Unit = runBlocking {
        val name = "load-test-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(context,AppDatabase::class.java,name).build()
        var db = open()
        try {
            val owner = "fixture"
            val dao = db.journal()
            val body = "测试内容".repeat(100)
            db.withTransaction {
                repeat(10_000) { index ->
                    val id = index.toString().padStart(5,'0')
                    dao.put(JournalEntry(owner,id,"2026-01-01",id,body))
                    repeat(3) { dao.put(JournalPhoto(owner,"2026_${id}_$it.jpg",id,true)) }
                }
                dao.put(JournalDraft(owner,"","keep"))
                dao.put(JournalEntry("second","00000","2026-01-01","00000","private"))
            }
            val failed = runCatching {
                db.withTransaction {
                    dao.discard(owner,"")
                    dao.put(JournalEntry(owner,"pending","","","unfinished",operation = "op"))
                    error("interrupt")
                }
            }
            assertEquals("interrupt",failed.exceptionOrNull()?.message)
            db.close()
            db = open()
            val start = SystemClock.elapsedRealtime()
            val rows = db.journal().observe(owner,20).first()
            val elapsed = SystemClock.elapsedRealtime() - start
            assertEquals(20,rows.size)
            assertEquals("09999",rows.first().id)
            assertEquals(10000,db.journal().count(owner).first())
            assertEquals("keep",db.journal().draft(owner,"")?.body)
            assertNull(db.journal().find(owner,"pending"))
            val scan = SystemClock.elapsedRealtime()
            var last = ""
            var photos = 0
            do {
                val batch = db.journal().photoBatch(owner,last)
                photos += batch.size
                last = batch.lastOrNull()?.photo?.name ?: last
            } while (batch.size == 256)
            assertEquals(30000,photos)
            Log.i("StorageLoad","first20Ms=$elapsed photoIndexMs=${SystemClock.elapsedRealtime()-scan}")
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
