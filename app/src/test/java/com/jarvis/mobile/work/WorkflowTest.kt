package com.jarvis.mobile.work

import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.local.dao.WorkflowDao
import com.jarvis.mobile.data.local.entity.WorkflowEntity
import com.jarvis.mobile.tools.ToolExecutor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class WorkflowTest {

    private class FakeWorkflowDao : WorkflowDao {
        val workflows = mutableMapOf<String, WorkflowEntity>()

        override suspend fun insertWorkflow(workflow: WorkflowEntity) {
            workflows[workflow.id] = workflow
        }

        override suspend fun updateWorkflow(workflow: WorkflowEntity) {
            workflows[workflow.id] = workflow
        }

        override suspend fun updateEnabledStatus(id: String, isEnabled: Boolean) {
            val existing = workflows[id]
            if (existing != null) {
                workflows[id] = existing.copy(isEnabled = isEnabled)
            }
        }

        override suspend fun updateLastRunAt(id: String, lastRunAt: Long) {
            val existing = workflows[id]
            if (existing != null) {
                workflows[id] = existing.copy(lastRunAt = lastRunAt)
            }
        }

        override suspend fun deleteWorkflow(id: String) {
            workflows.remove(id)
        }

        override suspend fun getWorkflowById(id: String): WorkflowEntity? = workflows[id]

        override suspend fun getWorkflowByName(name: String): WorkflowEntity? {
            return workflows.values.firstOrNull { it.name.equals(name, ignoreCase = true) }
        }

        override suspend fun getEnabledWorkflows(): List<WorkflowEntity> {
            return workflows.values.filter { it.isEnabled }
        }

        override fun observeAllWorkflows(): Flow<List<WorkflowEntity>> {
            return flowOf(workflows.values.toList())
        }

        override suspend fun getAllWorkflows(): List<WorkflowEntity> = workflows.values.toList()
    }

    @Test
    fun `create_workflow tool inserts workflow into DB when approved`() = runBlocking {
        val fakeDao = FakeWorkflowDao()
        val mockDb = mock<JarvisDatabase>()
        whenever(mockDb.workflowDao()).thenReturn(fakeDao)

        val toolExecutor = ToolExecutor(db = mockDb)

        val args = JSONObject()
            .put("name", "Báo cáo sáng")
            .put("time", "08:30")
            .put("prompt", "Tóm tắt lịch làm việc hôm nay")

        val res = toolExecutor.execute("create_workflow", args, isOwner = true, isSessionApproved = true)
        assertTrue(res.data.optBoolean("success"))

        val stored = fakeDao.getWorkflowByName("Báo cáo sáng")
        assertNotNull(stored)
        assertEquals("08:30", stored?.cronExpression)
        assertEquals("Tóm tắt lịch làm việc hôm nay", stored?.promptTemplate)
    }

    @Test
    fun `create_automation tool creates workflow with time-based trigger`() = runBlocking {
        val fakeDao = FakeWorkflowDao()
        val mockDb = mock<JarvisDatabase>()
        whenever(mockDb.workflowDao()).thenReturn(fakeDao)

        val toolExecutor = ToolExecutor(db = mockDb)

        val args = JSONObject()
            .put("name", "Tin tức công nghệ")
            .put("time", "08:00")
            .put("prompt", "Tìm tin tức công nghệ hôm nay và tóm tắt")

        val res = toolExecutor.execute("create_automation", args, isOwner = true, isSessionApproved = true)
        assertTrue(res.data.optBoolean("success"))

        val stored = fakeDao.getWorkflowByName("Tin tức công nghệ")
        assertNotNull(stored)
        assertEquals("08:00", stored?.triggerTime)
    }

    @Test
    fun `create_automation rejects missing or invalid time format`() = runBlocking {
        val fakeDao = FakeWorkflowDao()
        val mockDb = mock<JarvisDatabase>()
        whenever(mockDb.workflowDao()).thenReturn(fakeDao)

        val toolExecutor = ToolExecutor(db = mockDb)

        val missingTimeArgs = JSONObject()
            .put("name", "Nhắc uống nước")
            .put("prompt", "Nhắc uống nước")
        val missingRes = toolExecutor.execute("create_automation", missingTimeArgs, isOwner = true, isSessionApproved = true)
        assertEquals(false, missingRes.data.optBoolean("success"))
        assertTrue(missingRes.data.optString("message").contains("HH:mm"))

        val badTimeArgs = JSONObject()
            .put("name", "Nhắc uống nước")
            .put("time", "25:99")
            .put("prompt", "Nhắc uống nước")
        val badRes = toolExecutor.execute("create_automation", badTimeArgs, isOwner = true, isSessionApproved = false)
        assertEquals(false, badRes.data.optBoolean("success"))
        assertEquals(false, badRes.data.optBoolean("requires_confirmation"))
        assertTrue(badRes.data.optString("message").contains("HH:mm"))
    }

    @Test
    fun `create_automation normalizes set_reminder toolArgs with time and title`() = runBlocking {
        val fakeDao = FakeWorkflowDao()
        val mockDb = mock<JarvisDatabase>()
        whenever(mockDb.workflowDao()).thenReturn(fakeDao)

        val toolExecutor = ToolExecutor(db = mockDb)

        val args = JSONObject()
            .put("name", "Nhắc uống nước")
            .put("time", "09:30")
            .put("prompt", "Nhắc uống nước")
            .put("toolName", "set_reminder")
            .put("toolArgs", "{}")

        val res = toolExecutor.execute("create_automation", args, isOwner = true, isSessionApproved = true)
        assertTrue(res.data.optBoolean("success"))

        val stored = fakeDao.getWorkflowByName("Nhắc uống nước")
        assertNotNull(stored)
        val parsedArgs = JSONObject(stored!!.toolArgs)
        assertEquals("Nhắc uống nước", parsedArgs.optString("title"))
        assertEquals("09:30", parsedArgs.optString("time"))
        assertEquals("09:30", parsedArgs.optString("reminderTime"))
    }

    @Test
    fun `list_workflows tool returns all workflows`() = runBlocking {
        val fakeDao = FakeWorkflowDao()
        fakeDao.insertWorkflow(WorkflowEntity(name = "Workflow 1", cronExpression = "07:00", promptTemplate = "P1"))
        fakeDao.insertWorkflow(WorkflowEntity(name = "Workflow 2", cronExpression = "18:00", promptTemplate = "P2"))

        val mockDb = mock<JarvisDatabase>()
        whenever(mockDb.workflowDao()).thenReturn(fakeDao)

        val toolExecutor = ToolExecutor(db = mockDb)
        val res = toolExecutor.execute("list_workflows", JSONObject(), isOwner = true)

        assertTrue(res.data.optBoolean("success"))
        val listArr = res.data.optJSONArray("workflows")
        assertNotNull(listArr)
        assertEquals(2, listArr?.length())
    }

    @Test
    fun `delete_workflow tool removes workflow from DB when approved`() = runBlocking {
        val fakeDao = FakeWorkflowDao()
        val wf = WorkflowEntity(name = "Workflow Delete", cronExpression = "09:00", promptTemplate = "P")
        fakeDao.insertWorkflow(wf)

        val mockDb = mock<JarvisDatabase>()
        whenever(mockDb.workflowDao()).thenReturn(fakeDao)

        val toolExecutor = ToolExecutor(db = mockDb)
        val args = JSONObject().put("name", "Workflow Delete")
        val res = toolExecutor.execute("delete_workflow", args, isOwner = true, isSessionApproved = true)

        assertTrue(res.data.optBoolean("success"))
        assertNull(fakeDao.getWorkflowById(wf.id))
    }
}
