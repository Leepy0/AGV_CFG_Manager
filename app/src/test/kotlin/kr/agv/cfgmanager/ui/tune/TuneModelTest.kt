package kr.agv.cfgmanager.ui.tune

import kotlinx.coroutines.test.runTest
import kr.agv.cfgmanager.core.agv.AgvLink
import kr.agv.cfgmanager.core.agv.LinkFailure
import kr.agv.cfgmanager.core.fake.FakeAgv
import kr.agv.cfgmanager.core.fake.FakeBridgeChannel
import kr.agv.cfgmanager.core.fake.FakeDevice
import kr.agv.cfgmanager.core.fake.FakeDeviceOptions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class TuneModelTest {

    private class Rig {
        var now = 0L
        val agv = FakeAgv({ now }, agvId = 7)
        val channel = FakeBridgeChannel(FakeDevice(FakeDeviceOptions(fw = "0.9.2", agvBridge = true, agv = agv)))
        val link = AgvLink(channel, 7)
        val model = TuneModel(TuneLink { link.mgmt(it) })
        suspend fun ready() = apply { channel.waitReady(10.seconds) }
    }

    @Test
    fun `진입 하면 T1 표시 (대문자), 키로 메뉴 왕복`() = runTest {
        val rig = Rig().ready()
        rig.model.enter()
        assertEquals(TunePhase.Active, rig.model.ui.value.phase)
        assertEquals("T1   ", rig.model.ui.value.text)
        rig.model.key(TuneKeys.MODE)
        assertEquals("T2   ", rig.model.ui.value.text)
        rig.model.key(TuneKeys.MODE)
        assertEquals("T1   ", rig.model.ui.value.text)
        assertNull(rig.model.ui.value.notice)
    }

    @Test
    fun `점 · 깜박임 비트는 b0 = 첫 글자 b4 = 끝 글자`() {
        val ui = TuneUi(phase = TunePhase.Active, text = "T21CH", dots = 0x02, blink = 0x10)
        assertEquals(listOf(false, true, false, false, false), (0..4).map(ui::dotAt))
        assertEquals(listOf(false, false, false, false, true), (0..4).map(ui::blinkAt))
    }

    @Test
    fun `주행 중 진입 거부 문구, 상태는 대기`() = runTest {
        val rig = Rig().ready()
        rig.agv.running = true
        rig.model.enter()
        assertEquals(TunePhase.Idle, rig.model.ui.value.phase)
        assertEquals("주행 중", rig.model.ui.value.notice)
    }

    @Test
    fun `START 키와 정지 스위치`() = runTest {
        val rig = Rig().ready()
        rig.model.enter()
        rig.model.key(TuneKeys.START)
        assertNull(rig.model.ui.value.notice)
        rig.model.stop()
        assertNull(rig.model.ui.value.notice)
    }

    @Test
    fun `재부팅 수락이면 종료, 거부면 사유와 계속`() = runTest {
        val rig = Rig().ready()
        rig.model.enter()
        rig.agv.running = true
        rig.model.reboot()
        assertEquals(TunePhase.Active, rig.model.ui.value.phase)
        assertEquals("주행 중", rig.model.ui.value.notice)
        rig.agv.running = false
        rig.model.reboot()
        assertEquals(TunePhase.Ended, rig.model.ui.value.phase)
        assertEquals(1, rig.agv.rebootCount)
    }

    @Test
    fun `응답 없음 3회면 lost, 복귀하면 해제`() = runTest {
        val rig = Rig().ready()
        rig.model.enter()
        rig.agv.dropReply = true
        repeat(2) { rig.model.poll() }
        assertFalse(rig.model.ui.value.lost)
        rig.model.poll()
        assertTrue(rig.model.ui.value.lost)
        rig.agv.dropReply = false
        rig.model.poll()
        assertFalse(rig.model.ui.value.lost)
    }

    @Test
    fun `장치가 튜닝 밖이면 종료`() = runTest {
        val rig = Rig().ready()
        rig.model.enter()
        rig.link.mgmt(kr.agv.cfgmanager.core.agv.MgmtRequest.Reboot)
        rig.model.poll()
        assertEquals(TunePhase.Ended, rig.model.ui.value.phase)
    }

    @Test
    fun `링크 실패 문구 - 공용 표`() {
        assertEquals("미지원", failureText(LinkFailure.Unsupported))
        assertEquals("응답 없음", failureText(LinkFailure.DspTimeout))
        assertEquals("작업 중", failureText(LinkFailure.Busy))
    }

    @Test
    fun `2 s 무통신 뒤 키 - TA 다시 보내고 키 재시도`() = runTest {
        val rig = Rig().ready()
        rig.model.enter()
        rig.model.key(TuneKeys.MODE)
        assertEquals("T2   ", rig.model.ui.value.text)
        rig.now += 3_000 // BLE 재연결 등: 코어가 키 입력을 푼다
        rig.model.key(TuneKeys.MODE)
        assertNull(rig.model.ui.value.notice)
        assertEquals("T1   ", rig.model.ui.value.text, "메뉴는 그대로 이어감")
    }
}
