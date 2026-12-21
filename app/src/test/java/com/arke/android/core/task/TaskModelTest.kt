package com.arke.android.core.task

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskModelTest {
    @Test
    fun activeStatusesAreQueuedRunningAndWaiting() {
        assertTrue(TaskStatus.QUEUED.isActive)
        assertTrue(TaskStatus.RUNNING.isActive)
        assertTrue(TaskStatus.WAITING_CONFLICT.isActive)
        assertFalse(TaskStatus.QUEUED.isFinished)
    }

    @Test
    fun terminalStatusesAreFinished() {
        listOf(
            TaskStatus.DONE,
            TaskStatus.FAILED,
            TaskStatus.CANCELLED,
            TaskStatus.INTERRUPTED,
        ).forEach { status ->
            assertTrue(status.isFinished)
            assertFalse(status.isActive)
        }
    }

    @Test
    fun cancelledExceptionKeepsItsNote() {
        val error = TaskCancelledException("已取消解压（已解压的 3 个文件保留在「a」）")
        assertEquals("已取消解压（已解压的 3 个文件保留在「a」）", error.message)
        assertEquals("操作已取消", TaskCancelledException().message ?: "操作已取消")
    }
}
