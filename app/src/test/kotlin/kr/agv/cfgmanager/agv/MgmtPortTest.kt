package kr.agv.cfgmanager.agv

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kr.agv.cfgmanager.core.agv.LinkFailure
import kr.agv.cfgmanager.core.agv.LinkResult
import kr.agv.cfgmanager.core.agv.MgmtReply
import kr.agv.cfgmanager.core.agv.MgmtRequest
import kr.agv.cfgmanager.core.fake.FakeAgv
import kr.agv.cfgmanager.core.fake.FakeDevice
import kr.agv.cfgmanager.core.fake.FakeDeviceOptions
import kr.agv.cfgmanager.session.BridgeSession
import kr.agv.cfgmanager.session.FakeBoardEntry
import kr.agv.cfgmanager.session.FakeBoardSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** 컨테이너 교환 경로: 세션 잠금 · 작업 중 판정 · 정지 우선 (F8 검토 high). */
@OptIn(ExperimentalCoroutinesApi::class)
class MgmtPortTest {

    private val address = "00:AB:CD:00:00:04"

    private class Rig(val session: BridgeSession, val port: MgmtPort, val agv: FakeAgv)

    private fun TestScope.rig(agvNow: () -> Int? = { 7 }): Rig {
        val agv = FakeAgv({ testScheduler.currentTime }, agvId = 7)
        val device = FakeDevice(FakeDeviceOptions(fw = "0.10.0", agvBridge = true, agv = agv))
        val session = BridgeSession(FakeBoardSource(listOf(FakeBoardEntry(address, device, rssi = -50)), { 0L }), backgroundScope, clock = { 0L })
        return Rig(session, MgmtPort(session, agvNow), agv)
    }

    @Test
    fun `짧은 교환 중에는 작업 중 아님`() = runTest {
        val rig = rig()
        rig.session.connect(address, null, "agvsetup")
        var busyInside = true
        rig.session.exchange { busyInside = rig.session.busy }
        assertFalse(busyInside)
    }

    @Test
    fun `폴링 교환 중 정지 - 잠금 대기 뒤 SW 2 송신`() = runTest {
        val rig = rig()
        rig.session.connect(address, null, "agvsetup")
        rig.agv.running = true
        val hold = CompletableDeferred<Unit>()
        launch { rig.session.exchange { hold.await() } } // `ST` 왕복 중
        runCurrent()
        val stop = async { rig.port.vehicle(MgmtRequest.Switch(MgmtRequest.STOP)) }
        val start = async { rig.port.vehicle(MgmtRequest.Switch(MgmtRequest.START)) }
        runCurrent()
        hold.complete(Unit)
        assertEquals(MgmtReply.Result("SW", 0), assertIs<LinkResult.Ok<MgmtReply>>(stop.await()).value)
        assertFalse(rig.agv.running)
        assertIs<LinkResult.Ok<MgmtReply>>(start.await(), "폴링 중 시작도 작업 중 아님")
    }

    @Test
    fun `긴 작업 중 - 정지만 기다렸다 송신, 나머지는 작업 중`() = runTest {
        val rig = rig()
        rig.session.connect(address, null, "agvsetup")
        rig.agv.running = true
        val hold = CompletableDeferred<Unit>()
        launch { rig.session.withExclusive { hold.await() } } // 원본 받기 등
        runCurrent()
        assertEquals(LinkResult.Fail(LinkFailure.Busy), rig.port.vehicle(MgmtRequest.Status))
        val stop = async { rig.port.vehicle(MgmtRequest.Switch(MgmtRequest.STOP)) }
        runCurrent()
        assertTrue(rig.agv.running, "작업 끝날 때까지 대기")
        hold.complete(Unit)
        assertIs<LinkResult.Ok<MgmtReply>>(stop.await())
        assertFalse(rig.agv.running)
    }

    @Test
    fun `호기 탐색 - 와일드카드 ID 로 실제 호기`() = runTest {
        val rig = rig(agvNow = { 3 })
        rig.session.connect(address, null, "agvsetup")
        assertIs<LinkResult.Fail>(rig.port.call(MgmtRequest.Id), "3호로는 응답 없음")
        assertEquals(7, rig.port.probeAgv())
    }

    @Test
    fun `연결 없으면 채널 실패`() = runTest {
        val rig = rig()
        assertIs<LinkFailure.Channel>(assertIs<LinkResult.Fail>(rig.port.call(MgmtRequest.Status)).failure)
    }
}
