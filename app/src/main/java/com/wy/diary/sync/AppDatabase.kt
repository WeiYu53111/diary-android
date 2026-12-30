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

data class LocalCounts(val diaries: Int, val todos: Int, val drafts: Int)

@Dao
interface JournalDao {
    @Query("""SELECT (SELECT COUNT(*) FROM JournalEntry WHERE owner=:owner) AS diaries,
        (SELECT COUNT(*) FROM LocalTodo WHERE owner=:owner AND deleted=0) AS todos,
        (SELECT COUNT(*) FROM JournalDraft WHERE owner=:owner) AS drafts""")
    fun localCounts(owner: String): Flow<LocalCounts>

    @Query("SELECT * FROM JournalDraft WHERE owner=:owner AND slot LIKE 'zip:%'")
    fun extraDrafts(owner: String): Flow<List<JournalDraft>>

    @Query("""SELECT EXISTS(SELECT 1 FROM JournalEntry WHERE owner=:owner)
        OR EXISTS(SELECT 1 FROM JournalDraft WHERE owner=:owner)
        OR EXISTS(SELECT 1 FROM JournalDeletion WHERE owner=:owner)
        OR EXISTS(SELECT 1 FROM LocalTodo WHERE owner=:owner)""")
    suspend fun hasData(owner: String): Boolean

    @Query("""SELECT id, operation, problem, 0 AS todo, day AS label FROM JournalEntry
        WHERE owner=:owner AND operation IS NOT NULL AND problem IS NOT NULL
        UNION ALL SELECT id, operation, problem, 1, substr(search,1,40) FROM LocalTodo
        WHERE owner=:owner AND operation IS NOT NULL AND problem IS NOT NULL""")
    fun issues(owner: String): Flow<List<SyncIssue>>

    @Query("SELECT COUNT(*) FROM JournalPhoto WHERE owner=:owner AND downloaded=0")
    fun missingCount(owner: String): Flow<Int>

    @Query("DELETE FROM JournalEntry WHERE owner=:owner AND id=:id AND operation=:operation")
    suspend fun replacePending(owner: String,id: String,operation: String): Int

    @Query("""SELECT p.*,d.size,d.modified FROM JournalPhoto p LEFT JOIN MediaDigest d
        ON p.owner=d.owner AND p.name=d.name WHERE p.owner=:owner AND p.downloaded=1
        AND p.name>:after ORDER BY p.name LIMIT 256""")
    suspend fun photoBatch(owner: String,after: String): List<PhotoCheck>

    @Query("SELECT * FROM JournalEntry WHERE owner=:owner ORDER BY day DESC, created DESC, id DESC LIMIT :limit")
    fun observe(owner: String, limit: Int): Flow<List<JournalEntry>>

    @Query("SELECT COUNT(*) FROM JournalEntry WHERE owner=:owner")
    fun count(owner: String): Flow<Int>

    @Query("SELECT (SELECT COUNT(*) FROM JournalEntry WHERE owner=:owner AND operation IS NOT NULL)+(SELECT COUNT(*) FROM JournalDeletion WHERE owner=:owner)")
    fun waiting(owner: String): Flow<Int>

    @Query("SELECT * FROM JournalEntry WHERE owner=:owner AND id=:id")
    suspend fun find(owner: String, id: String): JournalEntry?

    @Query("SELECT * FROM JournalEntry WHERE owner=:owner AND operation IS NOT NULL ORDER BY created")
    suspend fun outbox(owner: String): List<JournalEntry>

    @Upsert suspend fun put(row: JournalDeletion)
    @Upsert suspend fun put(row: MediaDigest)
    @Delete suspend fun clear(row: JournalDeletion)
    @Delete suspend fun clear(row: MediaDigest)
    @Query("""SELECT EXISTS(SELECT 1 FROM JournalPhoto WHERE owner=:owner AND name=:name)
        OR EXISTS(SELECT 1 FROM JournalEntry WHERE owner=:owner AND (instr(body,:name)>0 OR instr(sending,:name)>0))
        OR EXISTS(SELECT 1 FROM JournalDraft WHERE owner=:owner AND instr(body,:name)>0)
        OR EXISTS(SELECT 1 FROM JournalDeletion WHERE owner=:owner AND instr(body,:name)>0)""")
    suspend fun referenced(owner: String,name: String): Boolean
    @Query("DELETE FROM JournalPhoto WHERE owner=:owner AND diary NOT IN (SELECT id FROM JournalEntry WHERE owner=:owner)")
    suspend fun prunePhotos(owner: String)
    @Query("SELECT * FROM JournalDeletion WHERE owner=:owner")
    suspend fun deletions(owner: String): List<JournalDeletion>
    @Query("SELECT * FROM MediaDigest WHERE owner=:owner AND name=:name")
    suspend fun digest(owner: String,name: String): MediaDigest?
    @Query("SELECT * FROM JournalEntry WHERE owner=:owner AND id=:id")
    fun watch(owner: String,id: String): Flow<JournalEntry?>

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

@Database(entities = [JournalEntry::class, JournalDraft::class, JournalCursor::class, JournalPhoto::class, LocalTodo::class, JournalDeletion::class, MediaDigest::class],
    version = 2, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun todos(): TodoDao
    abstract fun journal(): JournalDao
}
