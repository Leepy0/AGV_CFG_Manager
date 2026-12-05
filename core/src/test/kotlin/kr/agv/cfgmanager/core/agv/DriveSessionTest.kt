package kr.agv.cfgmanager.core.agv

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kr.agv.cfgmanager.core.bridge.BridgeChannelException
import kr.agv.cfgmanager.core.bridge.ChannelKind
import kr.agv.cfgmanager.core.bridge.ChannelState
import kr.agv.cfgmanager.core.bridge.IBridgeChannel
import kr.agv.cfgmanager.core.fake.FakeAgv
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration

/** 조종 루프 (계획서 F6): 가상 시간 + 가짜 메인보드. */
@OptIn(ExperimentalCoroutinesApi::class)
class DriveSessionTest {

    /** 브리지 `agv` 통과를 흉내 낸 채널. 메인보드 무응답이면 100 ms 뒤 `E timeout`. */
    private class AgvChannel(val agv: FakeAgv, val now: () -> Long) : IBridgeChannel {
        val sent = mutableListOf<Pair<Long, String>>()
        var linked = true
        override val kind = ChannelKind.Fake
        override val state: StateFlow<ChannelState> = MutableStateFlow(ChannelState.Disconnected)
        override val raw: SharedFlow<String> = MutableSharedFlow()
        override suspend fun exec(line: String, timeout: Duration): String {
            yield() // 실제 채널처럼 중단점 (취소 확인)
            if (!linked) throw BridgeChannelException.Disconnected()
            val body = line.removePrefix("agv ")
            sent += now() to body
            val answer = agv.handle(body) ?: run { delay(100); return "E timeout\n>\n" }
            return "R $answer\n>\n"
        }
        override suspend fun execThenDisconnect(line: String): String = exec(line, Duration.ZERO)
        override suspend fun waitReady(timeout: Duration) = true
        override suspend fun disconnect() = Unit
    }

    private class Rig(val scope: TestScope) {
        val now = { scope.testScheduler.currentTime }
        val agv = FakeAgv(now, agvId = 7)
        val channel = AgvChannel(agv, now)
        val session = DriveSession(now)
        lateinit var job: Job

        fun start() { job = scope.launch { session.run(AgvLink(channel, 7)) } }

        /** `J` 프레임만 (시각, 본문). */
        val joys: List<Pair<Long, String>> get() = channel.sent.filter { it.second[0] == 'J' }
        val subs: String get() = joys.joinToString("") { it.second[5].toString() }
        fun wheels(body: String) = body.substring(6, 14)
        fun flags(body: String) = body[14]
        val phase: DrivePhase get() = session.state.value.phase

        /** 시작 → 진입 팝업 → 진입. */
        fun entered() = apply {
            start()
            scope.runCurrent()
            session.enter()
            scope.runCurrent()
        }
    }

    @Test
    fun `팝업 확인 전에는 식별만 보내고 기다린다`() = runTest {
        val rig = Rig(this)
        rig.start()
        advanceTimeBy(1_000)
        assertEquals("I", rig.subs)
        assertEquals(DrivePhase.Confirm, rig.phase)
        assertTrue(rig.agv.identifying())
        rig.job.cancel()
    }

    @Test
    fun `진입 뒤 100 ms 주기로 같은 값 재송신`() = runTest {
        val rig = Rig(this).entered()
        assertEquals(DrivePhase.Driving, rig.phase)
        rig.session.setTarget(50, 50)
        advanceTimeBy(1_001)
        val drives = rig.joys.filter { it.second[5] == 'D' }
        assertTrue(drives.size >= 10)
        drives.zipWithNext().forEach { (a, b) -> assertEquals(100, b.first - a.first) }
        assertTrue(drives.drop(1).all { rig.wheels(it.second) == "+050+050" })
        rig.job.cancel()
    }

    @Test
    fun `손 뗌은 다음 주기를 기다리지 않고 0 송신`() = runTest {
        val rig = Rig(this).entered()
        rig.session.setTarget(40, 40)
        advanceTimeBy(150)
        val at = testScheduler.currentTime
        rig.session.setTarget(0, 0)
        runCurrent()
        val last = rig.joys.last()
        assertEquals(at, last.first)
        assertEquals("+000+000", rig.wheels(last.second))
        rig.job.cancel()
    }

    @Test
    fun `응답 없음 2회 - Lost, S X 한 번 뒤 송신 중지`() = runTest {
        val rig = Rig(this).entered()
        advanceTimeBy(300)
        val before = rig.joys.size
        rig.agv.dropReply = true
        advanceTimeBy(1_000)
        assertEquals(DrivePhase.Lost, rig.phase)
        assertTrue(rig.job.isCompleted)
        assertEquals("DDSX", rig.subs.substring(before))
        val count = rig.joys.size
        advanceTimeBy(5_000)
        assertEquals(count, rig.joys.size)
    }

    @Test
    fun `채널 끊김 - 바로 Lost`() = runTest {
        val rig = Rig(this).entered()
        advanceTimeBy(250)
        rig.channel.linked = false
        advanceTimeBy(100)
        assertEquals(DrivePhase.Lost, rig.phase)
        assertTrue(rig.job.isCompleted)
    }

    @Test
    fun `stop 은 다음 송신을 S 3회로 바꾸고 손 뗄 때까지 0`() = runTest {
        val rig = Rig(this).entered()
        rig.session.setTarget(50, 50)
        advanceTimeBy(250)
        val at = testScheduler.currentTime
        val before = rig.joys.size
        rig.session.stop()
        runCurrent()
        assertEquals(at, rig.joys.last().first)
        rig.session.setTarget(60, 60) // 손을 떼지 않고 계속 끌기
        advanceTimeBy(500)
        val after = rig.joys.drop(before)
        assertEquals("SSS", after.take(3).joinToString("") { it.second[5].toString() })
        assertTrue(after.drop(3).all { it.second[5] == 'D' && rig.wheels(it.second) == "+000+000" })
        assertFalse(rig.session.state.value.stopping)
        rig.session.setTarget(0, 0)
        rig.session.setTarget(60, 60)
        advanceTimeBy(200)
        assertEquals("+060+060", rig.wheels(rig.joys.last().second))
        rig.job.cancel()
    }

    @Test
    fun `장애물 해제 플래그 매 프레임 유지, 30 s 만료 뒤 내려감`() = runTest {
        val rig = Rig(this).entered()
        rig.session.requestObstacleOff(true)
        advanceTimeBy(1_000)
        assertTrue(rig.session.state.value.obstacleOff)
        assertTrue(rig.joys.takeLast(9).all { rig.flags(it.second) == '1' })
        advanceTimeBy(DriveSession.CLEAR_MS)
        assertFalse(rig.session.state.value.obstacleOff)
        assertTrue(rig.joys.takeLast(5).all { rig.flags(it.second) == '0' })
        rig.job.cancel()
    }

    @Test
    fun `정지는 장애물 해제도 취소`() = runTest {
        val rig = Rig(this).entered()
        rig.session.requestObstacleOff(true)
        advanceTimeBy(300)
        rig.session.stop()
        assertFalse(rig.session.state.value.obstacleOff)
        rig.job.cancel()
    }

    @Test
    fun `진입 전 해제 요청은 무시`() = runTest {
        val rig = Rig(this)
        rig.start()
        runCurrent()
        rig.session.requestObstacleOff(true)
        assertFalse(rig.session.state.value.obstacleOff)
        rig.job.cancel()
    }

    @Test
    fun `버튼 모드는 플래그 b1`() = runTest {
        val rig = Rig(this).entered()
        rig.session.setTarget(25, 25, buttonMode = true)
        advanceTimeBy(200)
        assertEquals('2', rig.flags(rig.joys.last().second))
        assertEquals("+025+025", rig.wheels(rig.joys.last().second))
        rig.job.cancel()
    }

    @Test
    fun `진입 거부 사유는 단어, 고친 뒤 다시 진입`() = runTest {
        val rig = Rig(this)
        rig.start()
        runCurrent()
        fun refused(set: () -> Unit, word: String) {
            set()
            rig.session.enter()
            runCurrent()
            assertEquals(DrivePhase.Refused(word), rig.phase)
        }
        refused({ rig.agv.running = true }, "주행 중")
        rig.agv.running = false
        advanceTimeBy(60_000) // 가짜 차량 감속 끝
        refused({ rig.agv.estop = true }, "비상정지")
        refused({ rig.agv.estop = false; rig.agv.errorCode = 257 }, "오류")
        rig.agv.errorCode = 0
        rig.agv.dropReply = true
        rig.session.enter()
        advanceTimeBy(200)
        assertEquals(DrivePhase.Refused("응답 없음"), rig.phase)
        rig.agv.dropReply = false
        rig.session.enter()
        runCurrent()
        assertEquals(DrivePhase.Driving, rig.phase)
        rig.job.cancel()
    }

    @Test
    fun `운전 중 원격 해제(N) - 원격 해제 표시, 송신 멈춤`() = runTest {
        val rig = Rig(this).entered()
        advanceTimeBy(250)
        rig.agv.stopSwitch = true
        advanceTimeBy(200)
        assertEquals(DrivePhase.Refused("원격 해제"), rig.phase)
        rig.agv.stopSwitch = false
        val count = rig.joys.size
        advanceTimeBy(2_000)
        assertEquals(count, rig.joys.size)
        rig.job.cancel()
    }

    @Test
    fun `exit - S 뒤 X, run 끝`() = runTest {
        val rig = Rig(this).entered()
        advanceTimeBy(250)
        assertTrue(rig.agv.isRemote)
        rig.session.exit()
        advanceUntilIdle()
        assertTrue(rig.job.isCompleted)
        assertTrue(rig.subs.endsWith("SX"))
        assertFalse(rig.agv.isRemote)
        assertEquals(DrivePhase.Closed, rig.phase)
    }

    @Test
    fun `취소(화면 이탈 · 백그라운드) - S 뒤 X`() = runTest {
        val rig = Rig(this).entered()
        rig.session.setTarget(50, 50)
        advanceTimeBy(250)
        rig.job.cancel()
        advanceUntilIdle()
        assertTrue(rig.subs.endsWith("SX"))
        assertFalse(rig.agv.isRemote)
        assertEquals(DrivePhase.Closed, rig.phase)
    }

    @Test
    fun `진입 전 취소는 S X 없음`() = runTest {
        val rig = Rig(this)
        rig.start()
        runCurrent()
        rig.job.cancel()
        advanceUntilIdle()
        assertEquals("I", rig.subs)
    }

    @Test
    fun `응답 상태 · 지연 · JSP 표시`() = runTest {
        val rig = Rig(this).entered()
        rig.session.setTarget(50, 50)
        advanceTimeBy(300)
        val ui = rig.session.state.value
        assertEquals(JoyState.Run, ui.reply?.state)
        assertEquals(0, ui.latencyMs)
        assertEquals(50, ui.jsp)
        assertEquals(32, ui.guideCells)
        assertTrue(ui.obstacleSensor)
        rig.job.cancel()
    }

    @Test
    fun `다시 run 하면 팝업 대기부터`() = runTest {
        val rig = Rig(this).entered()
        rig.agv.dropReply = true
        advanceTimeBy(1_000)
        assertEquals(DrivePhase.Lost, rig.phase)
        rig.agv.dropReply = false
        rig.start()
        runCurrent()
        assertEquals(DrivePhase.Confirm, rig.phase)
        rig.job.cancel()
    }
}
