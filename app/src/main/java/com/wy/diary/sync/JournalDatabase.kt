package com.wy.diary.sync

import androidx.room.*
import kotlinx.coroutines.flow.Flow

// 本地日记和待上传版本在同一行，网络请求期间的新修改不会被旧响应抹掉。
@Entity(primaryKeys = ["owner", "id"], indices = [Index("owner", "day", "created")])
data class JournalEntry(
    val owner: String, val id: String, val day: String, val created: String, val body: String,
    val version: Long = 0, val operation: String? = null, val sending: String? = null,
    val problem: String? = null
)

@Entity(primaryKeys = ["owner", "slot"])
data class JournalDraft(val owner: String, val slot: String, val body: String)

@Entity
data class JournalCursor(@PrimaryKey val owner: String, val epoch: String, val seq: Long)

@Entity(primaryKeys = ["owner", "name"])
data class JournalPhoto(val owner: String, val name: String, val diary: String, val downloaded: Boolean)

@Dao
interface JournalDao {
    @Query("SELECT * FROM JournalEntry WHERE owner=:owner ORDER BY day DESC, created DESC, id DESC LIMIT :limit")
    fun observe(owner: String, limit: Int): Flow<List<JournalEntry>>

    @Query("SELECT COUNT(*) FROM JournalEntry WHERE owner=:owner")
    fun count(owner: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM JournalEntry WHERE owner=:owner AND operation IS NOT NULL")
    fun waiting(owner: String): Flow<Int>

    @Query("SELECT * FROM JournalEntry WHERE owner=:owner AND id=:id")
    suspend fun find(owner: String, id: String): JournalEntry?

    @Query("SELECT * FROM JournalEntry WHERE owner=:owner AND operation IS NOT NULL ORDER BY created")
    suspend fun outbox(owner: String): List<JournalEntry>

    @Upsert suspend fun put(entry: JournalEntry)
    @Upsert suspend fun put(cursor: JournalCursor)
    @Upsert suspend fun put(draft: JournalDraft)
    @Upsert suspend fun put(photo: JournalPhoto)

    @Query("SELECT * FROM JournalCursor WHERE owner=:owner")
    suspend fun cursor(owner: String): JournalCursor?

    @Query("SELECT slot FROM JournalDraft WHERE owner=:owner AND slot!=''")
    fun edits(owner: String): Flow<List<String>>

    @Query("SELECT * FROM JournalDraft WHERE owner=:owner AND slot=:slot")
    suspend fun draft(owner: String, slot: String): JournalDraft?

    @Query("DELETE FROM JournalDraft WHERE owner=:owner AND slot=:slot")
    suspend fun discard(owner: String, slot: String)

    @Query("DELETE FROM JournalEntry WHERE owner=:owner AND id=:id AND operation IS NULL")
    suspend fun remove(owner: String, id: String)

    @Query("DELETE FROM JournalEntry WHERE owner=:owner AND operation IS NULL")
    suspend fun resetSynced(owner: String)

    @Query("DELETE FROM JournalPhoto WHERE owner=:owner AND diary=:id")
    suspend fun removePhotos(owner: String,id: String)

    @Query("SELECT * FROM JournalPhoto WHERE owner=:owner AND downloaded=0")
    suspend fun missing(owner: String): List<JournalPhoto>

    @Query("SELECT * FROM JournalPhoto WHERE owner=:owner AND name=:name")
    suspend fun photo(owner: String, name: String): JournalPhoto?

    @Query("UPDATE JournalEntry SET problem=:problem WHERE owner=:owner AND id=:id")
    suspend fun problem(owner: String, id: String, problem: String?)

    @Query("UPDATE JournalEntry SET body=body WHERE owner=:owner AND id=:id")
    suspend fun photoReady(owner: String, id: String)
}

@Database(entities = [JournalEntry::class, JournalDraft::class, JournalCursor::class, JournalPhoto::class],
    version = 1, exportSchema = false)
abstract class JournalDatabase : RoomDatabase() {
    abstract fun journal(): JournalDao
}
