package com.wy.diary.sync

import org.junit.Assert.*
import org.junit.Test

class ConflictTest {
    private val issue = SyncIssue("id","op","版本冲突，本机内容已保留",false,"day")
    private val view = Comparison("owner",issue,"local","remote",3,false,"body")

    @Test fun changedVersionOrIdentityRequiresReview() {
        assertTrue(issue.conflict)
        for (changed in listOf(view.copy(version = 4),view.copy(owner = "other"),
            view.copy(snapshot = "new"),view.copy(issue = issue.copy(operation = "op2")))) {
            for (choice in Decision.values()) assertTrue(runCatching { view.validate(changed,choice) }.isFailure)
        }
    }

    @Test fun deletionCannotResurrectOriginalId() {
        val deleted = view.copy(deleted = true)
        deleted.validate(deleted,Decision.COPY)
        deleted.validate(deleted,Decision.REMOTE)
        assertTrue(runCatching { deleted.validate(deleted,Decision.LOCAL) }.isFailure)
    }
}
