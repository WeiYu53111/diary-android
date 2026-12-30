package com.wy.diary.sync

import com.wy.diary.data.model.TodoItem
import com.wy.diary.data.remote.ServerTodo
import org.junit.Assert.*
import org.junit.Test

class TodoSyncTest {
    private val item = TodoItem("client","later",createTime = "",updateTime = "",
        plannedDate = "2026-12-31",dueDate = "2026-12-30")
    private val local = LocalTodo.from("account",item).copy(operation = "new",sending = "frozen")
    private val write = TodoWrite(0,"old",false,null)
    private val server = ServerTodo(17,"old",null,"PENDING","HIGH",null,null,null,null,null)
    private val change = TodoChange("client",10,false,server)

    @Test fun laterEditSurvivesCreateResponse() {
        val row = checkNotNull(local.acknowledge(write,change))
        assertEquals(item,row.item())
        assertEquals("2026-12-30",row.actionDay)
        assertEquals("new",row.operation)
        assertEquals(17L,row.serverId)
        assertEquals(10L,row.version)
        assertNull(row.sending)
    }

    @Test fun deletionDuringCreateWaitsForOwnAcknowledgement() {
        val row = checkNotNull(local.copy(deleted = true).acknowledge(write,change))
        assertTrue(row.deleted)
        assertNull(row.acknowledge(TodoWrite(10,"new",true,null),change.copy(seq = 11,deleted = true)))
    }

    @Test fun serverIdDoesNotReplaceLocalIdentity() {
        val row = checkNotNull(local.copy(operation = "old").acknowledge(write,change))
        assertEquals("client",row.item().todoId)
        assertNull(row.operation)
    }
}
