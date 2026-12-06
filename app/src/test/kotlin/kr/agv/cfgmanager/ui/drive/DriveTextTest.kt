package kr.agv.cfgmanager.ui.drive

import kr.agv.cfgmanager.core.agv.DrivePhase
import kr.agv.cfgmanager.core.agv.DriveUi
import kr.agv.cfgmanager.core.agv.JoyReply
import kr.agv.cfgmanager.core.agv.JoyState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 조종 화면 문구 · 칩 (목업 01~05). */
class DriveTextTest {
    private fun reply(state: JoyState) = JoyReply('1', 7, state, 0, 75, 8, 9, 0)

    @Test
    fun `장애물 칩`() {
        assertEquals(ObstacleChip("장애물 켬", ChipLevel.Ok), obstacleChip(DriveUi(reply = reply(JoyState.Run))))
        assertEquals(ObstacleChip("장애물 해제", ChipLevel.Warn), obstacleChip(DriveUi(obstacleOff = true)))
        assertEquals(ObstacleChip("장애물 해제", ChipLevel.Warn), obstacleChip(DriveUi(reply = reply(JoyState.ObstacleClear))))
        assertEquals(ObstacleChip("장애물 감지", ChipLevel.Alarm), obstacleChip(DriveUi(reply = reply(JoyState.Blocked))))
        assertEquals(ObstacleChip("안전 정지", ChipLevel.Alarm), obstacleChip(DriveUi(reply = reply(JoyState.SafeStop))))
        assertEquals(ObstacleChip("센서 미사용", ChipLevel.Neutral), obstacleChip(DriveUi(obstacleSensor = false)))
    }

    @Test
    fun `지연 · 속도 · 패드 문구`() {
        assertEquals("38 ms", latencyText(DriveUi(phase = DrivePhase.Driving, latencyMs = 38)))
        assertEquals("끊김", latencyText(DriveUi(phase = DrivePhase.Lost, latencyMs = 38)))
        assertEquals("7.5", speedText(75))
        assertEquals("0.0", speedText(null))
        assertNull(padNotice(DrivePhase.Driving))
        assertEquals("연결 끊김", padNotice(DrivePhase.Lost))
        assertEquals("주행 중", padNotice(DrivePhase.Refused("주행 중")))
        assertEquals(3, kr.agv.cfgmanager.ble.SignalGrade.of(latencyRssi(38)).bars)
        assertEquals(1, kr.agv.cfgmanager.ble.SignalGrade.of(latencyRssi(null)).bars)
        assertEquals(false, latencySlow(null))
        assertEquals(false, latencySlow(199))
        assertEquals(true, latencySlow(200))
    }
}
