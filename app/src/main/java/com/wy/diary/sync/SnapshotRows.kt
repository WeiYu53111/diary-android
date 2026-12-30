package com.wy.diary.sync

import androidx.sqlite.db.SupportSQLiteDatabase
import com.google.gson.Gson
import java.io.*
import java.security.DigestOutputStream
import java.security.MessageDigest

private fun MessageDigest.hex() = digest().joinToString("") { "%02x".format(it) }

internal fun File.sha256(): String {
    val hash = MessageDigest.getInstance("SHA-256")
    inputStream().buffered().use { source ->
        val buffer = ByteArray(65536)
        while (true) {
            val count = source.read(buffer)
            if (count < 0) break
            hash.update(buffer,0,count)
        }
    }
    return hash.hex()
}

internal fun File.durableText(value: String) = outputStream().use {
    it.write(value.toByteArray())
    it.fd.sync()
}

internal data class SnapshotRow(val table: String,val columns: Array<String>,val values: Array<String?>) {
    fun get(name: String) = values.getOrNull(columns.indexOf(name))
}

internal object SnapshotRows {
    private val gson = Gson()
    private val tables = listOf("JournalEntry","JournalDraft","JournalCursor","JournalPhoto",
        "JournalDeletion","LocalTodo","MediaDigest")

    private fun args(table: String,owner: String) =
        if (table == "JournalCursor") arrayOf(owner,"todo:$owner") else arrayOf(owner)

    private fun filter(table: String) =
        if (table == "JournalCursor") "owner IN (?,?)" else "owner=?"

    // 按表逐行读写，避免把整本日记或所有照片读到内存。
    fun write(db: SupportSQLiteDatabase,owner: String?,dest: File?,
              visit: (SnapshotRow) -> Unit = {}): String {
        val hash = MessageDigest.getInstance("SHA-256")
        val file = dest?.outputStream()
        try {
            val sink = file ?: object : OutputStream() {
                override fun write(b: Int) {}
                override fun write(b: ByteArray,off: Int,len: Int) {}
            }
            val out = DigestOutputStream(sink,hash).bufferedWriter()
            val selected = if (owner == null) {
                db.query("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'").use { cursor ->
                    buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
                }
            } else tables
            for (table in selected) {
                require(table.matches(Regex("[A-Za-z0-9_]+")))
                val cursor = if (owner == null) db.query("SELECT * FROM $table")
                    else db.query("SELECT * FROM $table WHERE ${filter(table)} ORDER BY rowid",args(table,owner))
                cursor.use {
                    val columns = it.columnNames
                    while (it.moveToNext()) {
                        val row = SnapshotRow(table,columns,Array(columns.size) { index ->
                            if (it.isNull(index)) null else it.getString(index)
                        })
                        visit(row)
                        out.write(gson.toJson(row))
                        out.write("\n")
                    }
                }
            }
            out.flush()
            file?.fd?.sync()
            return hash.hex()
        } finally { file?.close() }
    }

    fun clear(db: SupportSQLiteDatabase,owner: String) {
        for (table in tables) db.execSQL("DELETE FROM $table WHERE ${filter(table)}",args(table,owner))
    }

    fun restore(db: SupportSQLiteDatabase,owner: String,file: File) {
        clear(db,owner)
        val column = Regex("[A-Za-z0-9_]+")
        file.forEachLine { line ->
            val row = gson.fromJson(line,SnapshotRow::class.java)
            require(row.table in tables && row.get("owner") in args(row.table,owner))
            require(row.columns.size == row.values.size && row.columns.all { it.matches(column) })
            val sql = "INSERT INTO ${row.table} (${row.columns.joinToString()}) VALUES (${row.columns.joinToString { "?" }})"
            db.execSQL(sql,row.values)
        }
        // 恢复后重新对账，保留未确认操作及冻结请求的版本和幂等键。
        db.execSQL("UPDATE JournalCursor SET seq=0 WHERE owner IN (?,?)",args("JournalCursor",owner))
    }
}
