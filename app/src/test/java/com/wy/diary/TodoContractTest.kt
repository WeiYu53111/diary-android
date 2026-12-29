package com.wy.diary

import com.google.gson.Gson
import com.wy.diary.data.model.TodoRequest
import com.wy.diary.data.remote.ServerTodo
import com.wy.diary.data.remote.form
import org.junit.Assert.*
import org.junit.Test

class TodoContractTest {
    @Test fun createUsesServerKeyAndNoIdentityFields() {
        val form = TodoRequest(title = "会议", priority = "high", category = "工作", tags = listOf("计划")).form()
        val body = Gson().toJsonTree(form).asJsonObject
        assertFalse(body.has("openId"))
        assertFalse(body.has("id"))
        assertEquals("HIGH", body["priority"].asString)
        assertEquals("工作", body["categoryLabel"].asString)
        assertEquals("""["计划"]""", body["tagsJson"].asString)
    }

    @Test fun listRecordMapsServerStatusAndMetadata() {
        val row = Gson().fromJson(
            """{"id":42,"title":"会议","status":"COMPLETED","priority":"HIGH","categoryLabel":"工作","tagsJson":"[\"计划\"]"}""",
            ServerTodo::class.java
        ).record()
        assertEquals("42", row.todoId)
        assertTrue(row.isCompleted)
        assertEquals("high", row.priority)
        assertEquals(listOf("计划"), row.tags)
    }
}
