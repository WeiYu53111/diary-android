package com.wy.diary.data.local

import androidx.room.*

/** 与日记库分离，不迁移或读取历史上未区分账号的待办缓存。 */
@Entity(tableName = "agenda_pages", primaryKeys = ["account", "scope"])
data class AgendaSnapshot(
    val account: String, val scope: String, val payload: String, val saved: Long
)

@Dao
interface AgendaCache {
    @Query("SELECT * FROM agenda_pages WHERE account=:account AND scope=:scope AND saved>=:after")
    suspend fun find(account: String, scope: String, after: Long): AgendaSnapshot?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(snapshot: AgendaSnapshot)

    @Query("DELETE FROM agenda_pages WHERE account=:account OR saved<:expired")
    suspend fun invalidate(account: String, expired: Long)
}

@Database(entities = [AgendaSnapshot::class], version = 1, exportSchema = false)
abstract class AgendaDatabase : RoomDatabase() {
    abstract fun pages(): AgendaCache
}
