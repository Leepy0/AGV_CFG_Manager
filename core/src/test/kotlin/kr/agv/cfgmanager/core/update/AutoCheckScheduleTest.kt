package kr.agv.cfgmanager.core.update

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AutoCheckScheduleTest {
    @Test
    fun dueOnlyAfterInterval() {
        val t = 1_000_000L
        assertTrue(AutoCheckSchedule.due(0L, t))
        assertFalse(AutoCheckSchedule.due(t, t + AutoCheckSchedule.INTERVAL_MS - 1))
        assertTrue(AutoCheckSchedule.due(t, t + AutoCheckSchedule.INTERVAL_MS))
        assertTrue(AutoCheckSchedule.due(t, t - 1))
    }
}
