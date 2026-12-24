package at.daschmidt.backrestwidget

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RepoTaskTest {

    @Test
    fun wireNamesMatchBackrestProto() {
        // proto/v1/service.proto, DoRepoTaskRequest.Task
        assertEquals(
            listOf("TASK_INDEX_SNAPSHOTS", "TASK_STATS", "TASK_CHECK", "TASK_FORGET", "TASK_PRUNE", "TASK_UNLOCK"),
            RepoTask.entries.map { it.wire },
        )
    }

    @Test
    fun requestBodyUsesConnectJsonFieldNames() {
        val body = RepoTask.requestBody("b2", RepoTask.PRUNE)
        assertEquals("b2", body.getString("repoId"))
        assertEquals("TASK_PRUNE", body.getString("task"))
        assertEquals(2, body.length())
    }

    @Test
    fun readsInt64OperationIdAsString() {
        assertEquals(1234567890123L, RepoTask.operationId(JSONObject().put("operationId", "1234567890123")))
        assertEquals(42L, RepoTask.operationId(JSONObject().put("operationId", 42)))
        // Unlock creates no operation; proto3 JSON then omits the field.
        assertEquals(0L, RepoTask.operationId(JSONObject()))
    }

    @Test
    fun onlyDataChangingTasksAreDestructive() {
        assertTrue(RepoTask.FORGET.destructive)
        assertTrue(RepoTask.PRUNE.destructive)
        assertTrue(RepoTask.UNLOCK.destructive)
        assertFalse(RepoTask.CHECK.destructive)
        assertFalse(RepoTask.STATS.destructive)
        assertFalse(RepoTask.INDEX.destructive)
    }

    @Test
    fun resultMessages() {
        assertEquals("Sperre von „b2“ aufgehoben", RepoTask.resultMessage("b2", RepoTask.UNLOCK, 0))
        assertEquals("Prüfen (check) für „b2“ eingereiht", RepoTask.resultMessage("b2", RepoTask.CHECK, 7))
        assertEquals("Prüfen (check) für „b2“ angefordert", RepoTask.resultMessage("b2", RepoTask.CHECK, 0))
    }
}
