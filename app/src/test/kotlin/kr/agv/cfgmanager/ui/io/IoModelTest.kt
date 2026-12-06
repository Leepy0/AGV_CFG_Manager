package kr.agv.cfgmanager.ui.io

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kr.agv.cfgmanager.core.agv.AgvLink
import kr.agv.cfgmanager.core.agv.IoLayout
import kr.agv.cfgmanager.core.agv.MgmtRequest
import kr.agv.cfgmanager.core.bridge.ChannelKind
import kr.agv.cfgmanager.core.bridge.ChannelState
import kr.agv.cfgmanager.core.bridge.IBridgeChannel
import kr.agv.cfgmanager.core.fake.FakeAgv
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
class IoModelTest {
    /** `agv <본문>` 줄을 가짜 메인보드에 그대로 넘긴다. [sent] = 보낸 요청 CMD+페이로드. */
    private class FakeChannel(val agv: FakeAgv) : IBridgeChannel {
        override val kind = ChannelKind.Fake
        override val state: StateFlow<ChannelState> = MutableStateFlow(ChannelState.Disconnected)
        override val raw: SharedFlow<String> = MutableSharedFlow()
        val sent = mutableListOf<String>()
        override suspend fun exec(line: String, timeout: Duration): String {
            val body = line.removePrefix("agv ")
            sent += body.substring(5, 7)
            return agv.handle(body)?.let { "R $it\n>\n" } ?: "E timeout\n>\n"
        }
        override suspend fun execThenDisconnect(line: String) = exec(line, Duration.ZERO)
        override suspend fun waitReady(timeout: Duration) = true
        override suspend fun disconnect() = Unit
    }

    private class Rig(scope: TestScope) {
        val agv = FakeAgv({ scope.currentTime })
        val ch = FakeChannel(agv)
        val link = AgvLink(ch, 7)
        val session = IoSession { link.mgmt(it) }
    }

    @Test
    fun `IO 응답을 칸으로 푼다 - 순서 개수 켜짐`() = runTest {
        val r = Rig(this)
        r.agv.obstacleFront = true
        r.agv.estop = true
        r.session.poll()
        val v = r.session.ui.value.view
        assertEquals(listOf(1, 2, 10, 11, 3, 4, 5, 8, 9, 6, 7, 13, 14, 15, 16, 12, 0, 0), v.inputsBasic.map { it.number })
        assertEquals(18, v.inputsBasic.size)
        assertEquals(16, v.inputsExt.size)
        assertEquals(setOf("비상정지", "장애물 전"), v.inputsBasic.filter { it.on }.map { it.label }.toSet())
        assertEquals(8, v.outputsBasic.size)
        assertEquals(listOf(8, 7, 6, 9, 1, 2, 3, 10), v.outputsBasic.map { it.number })
        assertEquals(IoLayout.MELODY.logicalId, v.outputsBasic.last().target)
        assertFalse(v.extBoard)
    }

    @Test
    fun `입력 변화는 200 ms 안에 화면에 반영`() = runTest {
        val r = Rig(this)
        val job = launch { r.session.run() }
        advanceTimeBy(10)
        assertFalse(r.session.ui.value.view.inputsBasic.any { it.on })
        r.agv.stopSwitch = true
        advanceTimeBy(IoSession.POLL_MS.toLong())
        assertTrue(r.session.ui.value.view.inputsBasic.first { it.label == "정지" }.on)
        job.cancel()
    }

    @Test
    fun `시험 허용은 ST 로 판정 - 주행 중이면 켤 수 없음`() = runTest {
        val r = Rig(this)
        r.session.poll(); r.session.pollStatus()
        assertTrue(r.session.ui.value.switchEnabled)
        r.agv.running = true
        r.session.pollStatus()
        val ui = r.session.ui.value
        assertFalse(ui.switchEnabled)
        assertEquals("주행 중", ui.warning)
        r.session.enableTest()
        assertFalse(r.session.ui.value.testOn)
    }

    @Test
    fun `칸 탭은 OF 토글 - 켜고 다시 누르면 끈다`() = runTest {
        val r = Rig(this)
        r.session.poll(); r.session.pollStatus()
        r.session.enableTest()
        val lamp = r.session.ui.value.view.outputsBasic.first { it.number == 1 }
        assertFalse(lamp.on)
        r.session.toggle(lamp)
        val after = r.session.ui.value.view.outputsBasic.first { it.number == 1 }
        assertTrue(after.on)
        r.session.toggle(after)
        assertFalse(r.session.ui.value.view.outputsBasic.first { it.number == 1 }.on)
    }

    @Test
    fun `시험 중 1 s 마다 유지 갱신 OF 재송신`() = runTest {
        val r = Rig(this)
        r.session.poll(); r.session.pollStatus(); r.session.enableTest()
        r.session.toggle(r.session.ui.value.view.outputsBasic.first { it.number == 1 })
        val before = r.ch.sent.count { it == "OF" }
        r.session.refreshHold()
        assertEquals(before + 1, r.ch.sent.count { it == "OF" })
    }

    @Test
    fun `화면 이탈 시 OC 전부 송신 - 시험 중일 때만`() = runTest {
        val r = Rig(this)
        r.session.poll(); r.session.pollStatus()
        r.session.leave()
        assertFalse("OC" in r.ch.sent)
        r.session.enableTest()
        r.session.toggle(r.session.ui.value.view.outputsBasic.first { it.number == 1 })
        r.session.leave()
        assertEquals("OC", r.ch.sent.last())
        assertFalse(r.session.ui.value.testOn)
        r.session.poll()
        assertFalse(r.session.ui.value.view.outputsBasic.first { it.number == 1 }.on)
    }

    @Test
    fun `시험 중 주행이 시작되면 스스로 끄고 OC`() = runTest {
        val r = Rig(this)
        r.session.poll(); r.session.pollStatus(); r.session.enableTest()
        r.session.toggle(r.session.ui.value.view.outputsBasic.first { it.number == 1 })
        r.agv.running = true
        r.session.pollStatus()
        val ui = r.session.ui.value
        assertFalse(ui.testOn)
        assertEquals("주행 중", ui.warning)
        assertEquals("OC", r.ch.sent.filter { it == "OC" }.lastOrNull())
    }

    @Test
    fun `응답 두 번 연속 없으면 응답 없음 - 켜기 불가`() = runTest {
        val r = Rig(this)
        r.session.poll(); r.session.pollStatus()
        r.agv.dropReply = true
        r.session.poll()
        assertFalse(r.session.ui.value.lost)
        r.session.poll()
        assertTrue(r.session.ui.value.lost)
        assertEquals("응답 없음", r.session.ui.value.warning)
        assertFalse(r.session.ui.value.switchEnabled)
        r.agv.dropReply = false
        r.session.poll()
        assertNull(r.session.ui.value.warning)
    }

    @Test
    fun `OF 번호 - 기본 출력은 논리 ID 확장은 0 부터`() = runTest {
        val r = Rig(this)
        r.session.poll()
        val v = r.session.ui.value.view
        assertEquals(listOf(16, 18, 17, 22, 19, 20, 21, MgmtRequest.MELODY), v.outputsBasic.map { it.target })
        assertEquals((0..15).toList(), v.outputsExt.map { it.target })
    }
}
