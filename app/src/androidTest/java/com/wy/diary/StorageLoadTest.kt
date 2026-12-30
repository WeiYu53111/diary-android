package com.wy.diary

import android.os.SystemClock
import android.util.Log
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wy.diary.sync.*
import com.wy.diary.data.model.TodoItem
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
            val today = "2026-12-30"
            val startDay = java.time.LocalDate.of(2017,1,1)
            val body = "测试内容".repeat(100)
            db.withTransaction {
                repeat(10_000) { index ->
                    val id = index.toString().padStart(5,'0')
                    val day = startDay.plusDays(index * 365L / 1000).toString()
                    dao.put(JournalEntry(owner,id,day,id,body))
                    repeat(3) { dao.put(JournalPhoto(owner,"2026_${id}_$it.jpg",id,true)) }
                }
                repeat(5_000) { index ->
                    val item = TodoItem("todo-$index","任务 $index",createTime = "",updateTime = "",
                        plannedDate = if (index % 2 == 0) today else "2026-12-31")
                    db.todos().put(LocalTodo.from(owner,item))
                }
                db.todos().put(LocalTodo.from(owner,TodoItem("removed","已删除",createTime = "",updateTime = "")).copy(deleted = true))
                dao.put(JournalDraft("second","","private"))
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
            assertEquals(LocalCounts(10000,5000,1),db.journal().localCounts(owner).first())
            assertEquals(LocalCounts(1,0,1),db.journal().localCounts("second").first())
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
            val photoMs = SystemClock.elapsedRealtime() - scan
            val todoStart = SystemClock.elapsedRealtime()
            val todos = db.todos()
            assertEquals(20,todos.page(owner,"TODAY",today,false,"",20).first().size)
            assertEquals(2500,todos.count(owner,"TODAY",today,false,"").first())
            assertEquals(5000,todos.count(owner,"ALL",today,false,"").first())
            assertEquals(1,todos.count(owner,"ALL",today,false,"任务 4999").first())
            val todoMs = SystemClock.elapsedRealtime() - todoStart
            Log.i("StorageLoad","first20Ms=$elapsed photoIndexMs=$photoMs todoQueriesMs=$todoMs")
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
