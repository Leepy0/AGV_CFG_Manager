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
        /** 다음 한 교환만 이만큼 늦게 메인보드에 닿는다 (ms). */
        var lagOnce = 0L
        val fastLog = mutableListOf<Boolean>()
        override fun setFastLink(on: Boolean) { fastLog += on }
        override val kind = ChannelKind.Fake
        override val state: StateFlow<ChannelState> = MutableStateFlow(ChannelState.Disconnected)
        override val raw: SharedFlow<String> = MutableSharedFlow()
        override suspend fun exec(line: String, timeout: Duration): String {
            yield() // 실제 채널처럼 중단점 (취소 확인)
            if (!linked) throw BridgeChannelException.Disconnected()
            val body = line.removePrefix("agv ")
            sent += now() to body
            val lag = lagOnce.also { lagOnce = 0 }
            if (lag > 0) delay(lag)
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

        /** `M SW 2` 송신 횟수. */
        val switchStops: Int get() = channel.sent.count { it.second[0] == 'M' && "SW" in it.second }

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
        rig.session.release()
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
        rig.session.release()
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

    @Test
    fun `불감대 0,0 은 정지 래치 유지, 손 뗌 뒤 해제`() = runTest {
        val rig = Rig(this).entered()
        rig.session.setTarget(50, 50)
        advanceTimeBy(250)
        rig.session.stop()
        advanceTimeBy(400)
        rig.session.setTarget(0, 0) // 손 안 떼고 중앙 불감대 통과
        rig.session.setTarget(-40, -40)
        advanceTimeBy(200)
        assertEquals("+000+000", rig.wheels(rig.joys.last().second))
        rig.session.release()
        rig.session.setTarget(-40, -40)
        advanceTimeBy(200)
        assertEquals("-040-040", rig.wheels(rig.joys.last().second))
        rig.job.cancel()
    }

    @Test
    fun `손 없이 정지 뒤 첫 조작 반영`() = runTest {
        val rig = Rig(this).entered()
        advanceTimeBy(250)
        rig.session.stop()
        advanceTimeBy(400)
        rig.session.setTarget(50, 50)
        advanceTimeBy(200)
        assertEquals("+050+050", rig.wheels(rig.joys.last().second))
        rig.job.cancel()
    }

    @Test
    fun `진입 전 정지는 M SW 2, 진입 뒤 S 없이 조작 반영`() = runTest {
        val rig = Rig(this)
        rig.start()
        runCurrent()
        rig.session.stop()
        runCurrent()
        assertFalse(rig.session.state.value.stopping)
        assertTrue(rig.switchStops == 1, "원격 밖 정지 = 정지 스위치")
        rig.session.enter()
        runCurrent()
        rig.session.setTarget(30, 30)
        advanceTimeBy(200)
        assertFalse('S' in rig.subs)
        assertEquals("+030+030", rig.wheels(rig.joys.last().second))
        rig.job.cancel()
    }

    @Test
    fun `DSP 가 해제를 취소하면 앱도 해제 내림`() = runTest {
        val rig = Rig(this).entered()
        rig.session.setTarget(50, 50)
        rig.session.requestObstacleOff(true)
        advanceTimeBy(300)
        assertEquals(JoyState.ObstacleClear, rig.session.state.value.reply?.state)
        rig.channel.lagOnce = 350 // 왕복 한 번 지연 → DSP 데드맨이 해제 취소
        advanceTimeBy(1_000)
        assertFalse(rig.session.state.value.obstacleOff)
        assertTrue(rig.joys.takeLast(3).all { rig.flags(it.second) == '0' })
        rig.job.cancel()
    }

    @Test
    fun `연결 우선순위 - 시작 HIGH, 끝 BALANCED`() = runTest {
        val rig = Rig(this).entered()
        assertEquals(listOf(true), rig.channel.fastLog)
        rig.job.cancel()
        advanceUntilIdle()
        assertEquals(listOf(true, false), rig.channel.fastLog)
    }

    @Test
    fun `run 전 닫기 요청도 유지 - run 바로 끝`() = runTest {
        val rig = Rig(this)
        rig.session.exit()
        rig.start()
        advanceUntilIdle()
        assertTrue(rig.job.isCompleted)
        assertEquals(DrivePhase.Closed, rig.phase)
        assertEquals("", rig.subs)
    }

    @Test
    fun `진입 거부(주행 중) 뒤 정지 - M SW 2 로 차량 정지`() = runTest {
        val rig = Rig(this)
        rig.start()
        runCurrent()
        rig.agv.running = true
        rig.session.enter()
        runCurrent()
        assertEquals(DrivePhase.Refused("주행 중"), rig.phase)
        rig.session.stop()
        runCurrent()
        assertEquals(1, rig.switchStops)
        assertFalse(rig.agv.running)
        assertEquals(DrivePhase.Refused("주행 중"), rig.phase, "팝업 · 재진입 흐름은 그대로")
        rig.job.cancel()
    }

    @Test
    fun `이전 run 정리 중 누른 닫기 - 다음 run 이 바로 끝`() = runTest {
        val rig = Rig(this).entered()
        advanceTimeBy(250)
        val old = rig.job
        old.cancel() // 백그라운드: 정리(`S` · `X`) 진행 중
        rig.session.exit() // 그 사이 닫기
        advanceUntilIdle()
        assertTrue(old.isCompleted)
        rig.start() // 복귀 뒤 새 run (잠금 대기 끝)
        advanceUntilIdle()
        assertTrue(rig.job.isCompleted, "닫기 소실 없음")
    }

    @Test
    fun `식별 I 는 읽기보다 먼저, 다시 연결 팝업마다 다시`() = runTest {
        val rig = Rig(this)
        rig.start()
        runCurrent()
        assertTrue(rig.channel.sent.first().second.let { it[0] == 'J' && it[5] == 'I' })
        rig.agv.running = true
        rig.session.enter()
        runCurrent()
        assertEquals(DrivePhase.Refused("주행 중"), rig.phase)
        rig.session.identify()
        runCurrent()
        assertEquals("IEI", rig.subs)
        rig.job.cancel()
    }

    @Test
    fun `깨움 송신 연타는 최소 간격으로 제한`() = runTest {
        val rig = Rig(this).entered()
        val before = rig.joys.size
        repeat(100) {
            rig.session.setTarget(50, 50)
            rig.session.release()
            advanceTimeBy(10)
        }
        assertTrue(rig.joys.size - before <= 35, "1 s 에 ${rig.joys.size - before} 프레임")
        rig.job.cancel()
    }
}
