package com.wy.diary.sync

import com.wy.diary.data.model.DiaryRecord
import org.junit.Assert.*
import org.junit.Test

class JournalSyncTest {
    private val original = DiaryRecord("id","2026-12-30","","","稿件",listOf("2026_file.jpg"),"","")
    private val write = JournalWrite(0,"op1",original)
    private val entry = JournalEntry("account","id","2026-12-30","","稿件",0,"op1","frozen")

    @Test fun matchingAcknowledgementFinishesUpload() {
        val done = entry.acknowledge(write,72)
        assertNull(done.operation)
        assertNull(done.sending)
        assertEquals(72L,done.version)
    }

    @Test fun delayedAcknowledgementPreservesSubsequentEdits() {
        val edited = entry.copy(operation = "op2",body = "离线修改")
        val next = edited.acknowledge(write,72)
        assertEquals("op2",next.operation)
        assertEquals("离线修改",next.body)
        assertEquals(72L,next.version)
        assertNull(next.sending)
    }
}
