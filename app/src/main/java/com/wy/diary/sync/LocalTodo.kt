package com.wy.diary.sync

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.google.gson.Gson
import com.wy.diary.data.model.TodoItem
import com.wy.diary.data.remote.TodayProgress
import kotlinx.coroutines.flow.Flow

@Entity(primaryKeys = ["owner", "id"], indices = [Index("owner","deleted","done","actionDay")])
data class LocalTodo(
    val owner: String, val id: String, val body: String, val search: String,
    val actionDay: String?, val done: Boolean, val completed: String?, val priority: Int,
    val created: String, val serverId: Long? = null, val version: Long = 0,
    val operation: String? = null, val sending: String? = null,
    val deleted: Boolean = false, val problem: String? = null
) {
    fun item() = codec.fromJson(body, TodoItem::class.java)

    companion object {
        private val codec = Gson()
        fun from(owner: String, item: TodoItem) = with(item) {
            LocalTodo(owner, todoId, codec.toJson(item),
                (listOfNotNull(title,description,category) + tags).joinToString("\n").lowercase(),
                listOfNotNull(plannedDate,dueDate).minOrNull(), isCompleted,
                completedAt, priority.ordinal, createTime)
        }
    }
}

@Entity(primaryKeys = ["owner","id"])
data class JournalDeletion(val owner: String, val id: String, val base: Long, val body: String)

@Entity(primaryKeys = ["owner","name"])
data class MediaDigest(val owner: String, val name: String, val size: Long, val modified: Long, val hash: String)

private const val TODAY = "((done=0 AND actionDay<=:day) OR (done=1 AND substr(completed,1,10)=:day))"
private const val FILTER = """ FROM LocalTodo WHERE owner=:owner AND deleted=0
    AND (:important=0 OR priority>=2) AND (:term='' OR instr(search,:term)>0)
    AND ((:view='TODAY' AND """ + TODAY + """) OR (:view='DONE' AND done=1)
    OR (done=0 AND (:view='ALL' OR (:view='FUTURE' AND actionDay>:day))))"""

@Dao
interface TodoDao {
    @Upsert suspend fun put(row: LocalTodo)
    @Query("SELECT * FROM LocalTodo WHERE owner=:owner AND id=:id")
    suspend fun find(owner: String,id: String): LocalTodo?
    @Query("DELETE FROM LocalTodo WHERE owner=:owner AND id=:id")
    suspend fun remove(owner: String,id: String)
    @Query("DELETE FROM LocalTodo WHERE owner=:owner AND operation IS NULL")
    suspend fun reset(owner: String)
    @Query("SELECT id FROM LocalTodo WHERE owner=:owner AND operation IS NOT NULL")
    suspend fun pending(owner: String): List<String>
    @Query("SELECT COUNT(*) FROM LocalTodo WHERE owner=:owner AND operation IS NOT NULL")
    fun waiting(owner: String): Flow<Int>
    @Query("SELECT problem FROM LocalTodo WHERE owner=:owner AND problem IS NOT NULL LIMIT 1")
    fun issue(owner: String): Flow<String?>
    @Query("SELECT body" + FILTER + """ ORDER BY done, completed DESC, actionDay IS NULL,
        actionDay, priority DESC, created DESC, id LIMIT :limit""")
    fun page(owner: String,view: String,day: String,important: Boolean,term: String,limit: Int): Flow<List<String>>
    @Query("SELECT COUNT(*)" + FILTER)
    fun count(owner: String,view: String,day: String,important: Boolean,term: String): Flow<Int>
    @Query("SELECT COUNT(*) AS total, COALESCE(SUM(done),0) AS done FROM LocalTodo WHERE owner=:owner AND deleted=0 AND " + TODAY)
    fun progress(owner: String,day: String): Flow<TodayProgress>
}

val MIGRATION_1_2 = object : Migration(1,2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE LocalTodo(owner TEXT NOT NULL,id TEXT NOT NULL,body TEXT NOT NULL,
            search TEXT NOT NULL,actionDay TEXT,done INTEGER NOT NULL,completed TEXT,priority INTEGER NOT NULL,
            created TEXT NOT NULL,serverId INTEGER,version INTEGER NOT NULL,operation TEXT,sending TEXT,
            deleted INTEGER NOT NULL,problem TEXT,PRIMARY KEY(owner,id))""")
        db.execSQL("CREATE INDEX index_LocalTodo_owner_deleted_done_actionDay ON LocalTodo(owner,deleted,done,actionDay)")
        db.execSQL("""CREATE TABLE JournalDeletion(owner TEXT NOT NULL,id TEXT NOT NULL,
            base INTEGER NOT NULL,body TEXT NOT NULL,PRIMARY KEY(owner,id))""")
        db.execSQL("""CREATE TABLE MediaDigest(owner TEXT NOT NULL,name TEXT NOT NULL,size INTEGER NOT NULL,
            modified INTEGER NOT NULL,hash TEXT NOT NULL,PRIMARY KEY(owner,name))""")
    }
}
