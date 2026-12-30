package com.wy.diary.sync

import android.content.Context
import android.database.sqlite.SQLiteDatabaseCorruptException
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.util.UUID

// 不让默认的 SQLite 错误处理器删除损坏的文件。只有用户确认后才切换到独立新库。
class ProtectedDatabase(private val context: Context) {
    val damaged = MutableStateFlow(false)
    private val marker = File(context.noBackupFilesDir,"active-journal")
    @Volatile private var current: AppDatabase? = null

    val database get() = current ?: synchronized(this) {
        current ?: run {
            val name = if (marker.exists()) marker.readText() else "journal-v1.db"
            build(name,existing = true).also { current = it }
        }
    }

    private fun build(name: String,existing: Boolean = false): AppDatabase {
        require(name == "journal-v1.db" || name.matches(Regex("rescued-[a-f0-9-]{36}")))
        val factory = SupportSQLiteOpenHelper.Factory { config ->
            val callback = config.callback
            val guarded = object : SupportSQLiteOpenHelper.Callback(callback.version) {
                override fun onConfigure(db: SupportSQLiteDatabase) {
                    callback.onConfigure(db)
                    try {
                        db.query("PRAGMA quick_check(1)").use {
                            if (!it.moveToFirst() || it.getString(0) != "ok")
                                throw SQLiteDatabaseCorruptException("本机数据库完整性检查失败")
                        }
                    } catch (e: SQLiteDatabaseCorruptException) {
                        damaged.value = true
                        throw e
                    }
                }

                override fun onCorruption(db: SupportSQLiteDatabase) {
                    damaged.value = true
                    throw SQLiteDatabaseCorruptException("本机数据库损坏，原文件已保留")
                }
                override fun onCreate(db: SupportSQLiteDatabase) = callback.onCreate(db)
                override fun onOpen(db: SupportSQLiteDatabase) = callback.onOpen(db)
                override fun onDowngrade(db: SupportSQLiteDatabase,oldVersion: Int,newVersion: Int) =
                    callback.onDowngrade(db,oldVersion,newVersion)
                override fun onUpgrade(db: SupportSQLiteDatabase,oldVersion: Int,newVersion: Int) {
                    // 在原迁移事务内读取所有账号，包含尚未检查点写入主文件的 WAL 数据。
                    val folder = File(context.noBackupFilesDir,"before-migration")
                    check(folder.isDirectory || folder.mkdirs())
                    val target = File(folder,"v$oldVersion-${UUID.randomUUID()}.jsonl")
                    val hash = SnapshotRows.write(db,null,target)
                    check(target.sha256() == hash)
                    check(File(folder,"${target.name}.sha256").apply { durableText(hash) }.isFile)
                    callback.onUpgrade(db,oldVersion,newVersion)
                }
            }
            val delegate = FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(context).name(name)
                    .noBackupDirectory(name != "journal-v1.db").callback(guarded).build())
            object : SupportSQLiteOpenHelper by delegate {
                private var checked = false

                @Synchronized private fun preflight() {
                    if (checked) return
                    val primary = name == "journal-v1.db"
                    val file = if (primary) context.getDatabasePath(name) else File(context.noBackupFilesDir,name)
                    // SQLite 会将零字节主文件当作空库创建，不能让残留 WAL 或恢复标记被忽略。
                    val absent = !file.exists() && (File(file.path + "-wal").exists() || (!primary && existing))
                    if (absent || (file.exists() && file.length() == 0L)) {
                        damaged.value = true
                        throw SQLiteDatabaseCorruptException("数据库文件不完整，已保留原文件")
                    }
                    checked = true
                }

                override val writableDatabase: SupportSQLiteDatabase
                    get() { preflight(); return delegate.writableDatabase }
                override val readableDatabase: SupportSQLiteDatabase
                    get() { preflight(); return delegate.readableDatabase }
            }
        }
        return Room.databaseBuilder(context,AppDatabase::class.java,name).openHelperFactory(factory)
            .addMigrations(MIGRATION_1_2).build()
    }

    suspend fun rebuild(populate: suspend (AppDatabase) -> Unit) {
        check(damaged.value)
        val name = "rescued-${UUID.randomUUID()}"
        val candidate = build(name)
        try {
            populate(candidate)
            candidate.openHelper.writableDatabase.query("PRAGMA integrity_check").use {
                check(it.moveToFirst() && it.getString(0) == "ok")
            }
            val temp = File(context.noBackupFilesDir,"active-journal.tmp")
            temp.durableText(name)
            check(temp.renameTo(marker))
        } catch (e: Exception) {
            candidate.close()
            throw e
        }
        val old = current
        current = candidate
        damaged.value = false
        runCatching { old?.close() }
    }
}
