package kr.agv.cfgmanager.agv

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kr.agv.cfgmanager.core.agv.CoreGate
import kr.agv.cfgmanager.core.agv.LinkFailure
import kr.agv.cfgmanager.core.agv.LinkResult
import kr.agv.cfgmanager.core.agv.MgmtCodec
import kr.agv.cfgmanager.core.agv.MgmtReply
import kr.agv.cfgmanager.core.agv.MgmtRequest
import kr.agv.cfgmanager.core.fake.FakeAgv
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AgvControllerTest {

    private val bad = LinkResult.Fail(LinkFailure.DspTimeout)

    private fun id(version: String = "0.69.0") = MgmtReply.Id(version, 1, 1, 143, 1, 32, 7)

    /** `ID` 는 [coreId] 로 따로 답하고 [sent] 에 넣지 않는다 (폴링 횟수 확인용). */
    private fun TestScope.rig(
        reply: (MgmtRequest) -> LinkResult<MgmtReply>,
        sent: MutableList<MgmtRequest> = mutableListOf(),
        coreId: LinkResult<MgmtReply> = LinkResult.Ok(id()),
    ) = AgvController(
        scope = backgroundScope,
        exchange = { if (it == MgmtRequest.Id) coreId else { sent += it; reply(it) } },
        clock = { testScheduler.currentTime },
    )

    private fun st(err: Int = 0) = MgmtReply.Status(0, 0, 0, 0, 30, err, 0, 0, 1, 0, 256, 80, 0, listOf(1, 0, 0, 0))

    @Test
    fun `화면 표시 중만 1초 주기 폴링`() = runTest {
        val sent = mutableListOf<MgmtRequest>()
        val c = rig({ LinkResult.Ok(st()) }, sent)
        runCurrent()
        assertTrue(sent.isEmpty(), "표시 전에는 폴링 없음")
        c.setVisible(true)
        runCurrent()
        assertEquals(1, sent.size)
        advanceTimeBy(2_500)
        assertEquals(3, sent.size)
        assertNotNull(c.state.value.status)
        c.setVisible(false)
        advanceTimeBy(5_000)
        assertEquals(3, sent.size, "숨기면 멈춤")
    }

    @Test
    fun `코어 0_69_0 미만이면 구버전 - 폴링 없음`() = runTest {
        val sent = mutableListOf<MgmtRequest>()
        val c = rig({ LinkResult.Ok(st()) }, sent, coreId = LinkResult.Ok(id("0.67.0")))
        c.setVisible(true)
        advanceTimeBy(3_000)
        assertEquals(CoreGate.Old("0.67.0"), c.state.value.gate)
        assertTrue(sent.isEmpty())
        assertNull(c.state.value.status)
    }

    @Test
    fun `ID 응답 없음이면 메인보드 응답 없음 - 다시 읽기로 복귀`() = runTest {
        var core: LinkResult<MgmtReply> = bad
        val sent = mutableListOf<MgmtRequest>()
        val c = AgvController(
            backgroundScope,
            { if (it == MgmtRequest.Id) core else { sent += it; LinkResult.Ok(st()) } },
            { testScheduler.currentTime },
        )
        c.setVisible(true)
        advanceTimeBy(3_000)
        assertEquals(CoreGate.NoReply, c.state.value.gate)
        assertTrue(sent.isEmpty())
        core = LinkResult.Ok(id())
        c.retry()
        runCurrent()
        assertEquals(CoreGate.Ok("0.69.0"), c.state.value.gate)
        assertEquals(1, sent.size)
    }

    @Test
    fun `응답 없음 2회 연속이면 끊김 그 뒤 성공하면 복귀`() = runTest {
        var ok = true
        val c = rig({ if (ok) LinkResult.Ok(st()) else bad })
        c.setVisible(true)
        runCurrent()
        assertFalse(c.state.value.lost)
        ok = false
        advanceTimeBy(1_001)
        assertFalse(c.state.value.lost, "1회는 아직")
        advanceTimeBy(1_001)
        assertTrue(c.state.value.lost)
        assertNotNull(c.state.value.status, "마지막 값은 남김")
        ok = true
        advanceTimeBy(1_001)
        assertFalse(c.state.value.lost)
    }

    @Test
    fun `스위치 송신 뒤 바로 상태 갱신`() = runTest {
        val sent = mutableListOf<MgmtRequest>()
        val c = rig({ if (it is MgmtRequest.Switch) LinkResult.Ok(MgmtReply.Result("SW", 0)) else LinkResult.Ok(st()) }, sent)
        c.setVisible(true)
        runCurrent()
        c.start()
        runCurrent()
        assertEquals(listOf<MgmtRequest>(MgmtRequest.Status, MgmtRequest.Switch(1), MgmtRequest.Status), sent)
        assertNull(c.state.value.notice)
        c.stop(); c.clearError()
        runCurrent()
        assertEquals(setOf(2, 3), sent.filterIsInstance<MgmtRequest.Switch>().map { it.which }.drop(1).toSet())
    }

    @Test
    fun `거부는 사유 단어로 알림`() = runTest {
        val c = rig({ if (it is MgmtRequest.Switch) LinkResult.Ok(MgmtReply.Ng("SW", 1)) else LinkResult.Ok(st()) })
        c.setVisible(true)
        runCurrent()
        c.start()
        runCurrent()
        assertEquals("주행 중", c.state.value.notice)
        c.setVisible(false); c.setVisible(true)
        assertNull(c.state.value.notice, "다시 들어오면 지움")
    }

    @Test
    fun `응답 없음은 알림`() = runTest {
        val c = rig({ bad })
        c.stop()
        runCurrent()
        assertEquals("응답 없음", c.state.value.notice)
    }

    @Test
    fun `가짜 장치와 왕복 오류 해제`() = runTest {
        val agv = FakeAgv({ testScheduler.currentTime }, 7)
        agv.errorCode = 257
        val c = AgvController(backgroundScope, { req ->
            val body = agv.handle(req.encode(7, '1'))!!
            LinkResult.Ok(MgmtReply.from(MgmtCodec.decode(body)!!)!!)
        }, { testScheduler.currentTime })
        c.setVisible(true)
        advanceTimeBy(500)
        assertEquals(257, c.state.value.status?.systemErr)
        c.clearError()
        advanceTimeBy(500)
        assertEquals(0, c.state.value.status?.systemErr)
    }

    @Test
    fun `ID 작업 중이면 작업 중 표시 - 끝나면 스스로 통과`() = runTest {
        var core: LinkResult<MgmtReply> = LinkResult.Fail(LinkFailure.Busy)
        val c = AgvController(backgroundScope, { if (it == MgmtRequest.Id) core else LinkResult.Ok(st()) }, { testScheduler.currentTime })
        c.setVisible(true)
        advanceTimeBy(2_500)
        assertEquals(CoreGate.Busy, c.state.value.gate, "응답 없음 아님")
        core = LinkResult.Ok(id())
        advanceTimeBy(1_001)
        assertEquals(CoreGate.Ok("0.69.0"), c.state.value.gate)
    }

    @Test
    fun `ID 짝 안 맞는 응답은 한 번 더 묻기`() = runTest {
        val replies = ArrayDeque<LinkResult<MgmtReply>>(listOf(LinkResult.Fail(LinkFailure.BadReply("R 늦은 응답")), LinkResult.Ok(id())))
        val c = AgvController(backgroundScope, { if (it == MgmtRequest.Id) replies.removeFirst() else LinkResult.Ok(st()) }, { testScheduler.currentTime })
        c.setVisible(true)
        runCurrent()
        assertEquals(CoreGate.Ok("0.69.0"), c.state.value.gate)
    }

    @Test
    fun `ID 응답 없음이면 호기 탐색 뒤 다시 묻기`() = runTest {
        var agv = 3
        var probes = 0
        val c = AgvController(
            backgroundScope,
            { if (it == MgmtRequest.Id && agv == 7) LinkResult.Ok(id()) else if (it == MgmtRequest.Id) bad else LinkResult.Ok(st()) },
            { testScheduler.currentTime },
            probeAgv = { probes++; agv = 7; 7 },
        )
        c.setVisible(true)
        advanceTimeBy(100)
        assertEquals(CoreGate.Ok("0.69.0"), c.state.value.gate)
        assertEquals(1, probes)
    }

    @Test
    fun `호기 탐색도 실패하면 응답 없음`() = runTest {
        val c = AgvController(backgroundScope, { bad }, { testScheduler.currentTime }, probeAgv = { null })
        c.setVisible(true)
        advanceTimeBy(100)
        assertEquals(CoreGate.NoReply, c.state.value.gate)
    }

    @Test
    fun `재부팅 송신`() = runTest {
        val sent = mutableListOf<MgmtRequest>()
        val c = rig({ if (it == MgmtRequest.Reboot) LinkResult.Ok(MgmtReply.Result("RB", 0)) else LinkResult.Ok(st()) }, sent)
        c.reboot()
        runCurrent()
        assertTrue(MgmtRequest.Reboot in sent)
        assertNull(c.state.value.notice)
    }

    @Test
    fun `다른 보드로 바뀌면 이전 상태 · 태그 지움`() = runTest {
        var board = "A"
        var ok = true
        val c = AgvController(
            backgroundScope, { if (it == MgmtRequest.Id) LinkResult.Ok(id()) else if (ok) LinkResult.Ok(st()) else bad },
            { testScheduler.currentTime }, boardKey = { board },
        )
        c.setVisible(true)
        runCurrent()
        assertNotNull(c.state.value.status)
        c.setVisible(false)
        board = "B"; ok = false
        c.setVisible(true)
        runCurrent()
        assertNull(c.state.value.status)
        assertTrue(c.state.value.tags.isEmpty())
    }
}
