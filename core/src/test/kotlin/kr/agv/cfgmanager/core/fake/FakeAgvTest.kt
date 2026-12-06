package kr.agv.cfgmanager.core.fake

import kotlinx.coroutines.test.runTest
import kr.agv.cfgmanager.core.agv.AgvFrame
import kr.agv.cfgmanager.core.agv.AgvLink
import kr.agv.cfgmanager.core.agv.JoyCommand
import kr.agv.cfgmanager.core.agv.JoyReply
import kr.agv.cfgmanager.core.agv.JoyState
import kr.agv.cfgmanager.core.agv.JoySub
import kr.agv.cfgmanager.core.agv.LinkFailure
import kr.agv.cfgmanager.core.agv.LinkResult
import kr.agv.cfgmanager.core.agv.MgmtCodec
import kr.agv.cfgmanager.core.agv.MgmtReply
import kr.agv.cfgmanager.core.agv.MgmtRequest
import kr.agv.cfgmanager.core.bridge.BridgeCommands
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class FakeAgvTest {

    private class Rig(agvBridge: Boolean = true, withMain: Boolean = true) {
        var now = 0L
        val agv = FakeAgv({ now }, agvId = 7)
        val device = FakeDevice(FakeDeviceOptions(fw = "0.9.2", agvBridge = agvBridge, agv = if (withMain) agv else null))
        val channel = FakeBridgeChannel(device)
        val link = AgvLink(channel, 7)

        suspend fun ready() = apply { channel.waitReady(10.seconds) }

        suspend fun joy(cmd: JoyCommand): JoyReply = (link.joy(cmd) as LinkResult.Ok).value

        suspend fun drive(l: Int, r: Int, flags: Int = 0, wait: Long = 100): JoyReply {
            now += wait
            return joy(JoyCommand(JoySub.Drive, l, r, flags))
        }

        suspend fun mgmt(req: MgmtRequest): MgmtReply = (link.mgmt(req) as LinkResult.Ok).value

        suspend inline fun <reified T : MgmtReply> ask(req: MgmtRequest): T = assertIs<T>(mgmt(req))

        suspend fun ng(req: MgmtRequest): Int = assertIs<MgmtReply.Ng>(mgmt(req)).reason

        suspend fun enter(): JoyReply = joy(JoyCommand.Enter)
    }

    // ---- J ----

    @Test
    fun `진입 구동 정지 나가기 왕복`() = runTest {
        val rig = Rig().ready()
        assertEquals(JoyState.Run, rig.enter().state)
        val d = rig.drive(50, 50)
        assertEquals(JoyState.Run, d.state)
        assertEquals(0, d.speed10, "응답 속도는 직전 목표까지의 경사 결과")
        assertEquals(50, rig.drive(50, 50).speed10)
        assertEquals(3, rig.ask<MgmtReply.Status>(MgmtRequest.Status).mode)
        rig.now += 100
        assertEquals(JoyState.Run, rig.joy(JoyCommand.Stop).state)
        assertEquals(JoyState.NotRemote, rig.joy(JoyCommand.Exit).state)
        assertEquals(0, rig.ask<MgmtReply.Status>(MgmtRequest.Status).mode)
        assertEquals(JoyState.NotRemote, rig.drive(10, 10).state)
    }

    @Test
    fun `진입 거부 사유 - 주행 중 링크 안전 입력 오류`() = runTest {
        val rig = Rig().ready()
        rig.agv.running = true
        assertEquals(1, rig.enter().reason)
        rig.agv.running = false
        rig.agv.estop = true
        assertEquals(6, rig.enter().reason)
        rig.agv.estop = false
        rig.agv.errorCode = 257
        assertEquals(8, rig.enter().reason)
        rig.agv.errorCode = 0
        rig.agv.setParam(FakeAgv.P_CML, 0)
        assertEquals(5, rig.enter().reason)
        rig.agv.setParam(FakeAgv.P_CML, 1)
        val ok = rig.enter()
        assertEquals(JoyState.Run, ok.state)
        assertEquals(0, ok.reason)
    }

    @Test
    fun `데드맨 - 300 ms 안은 유지 넘으면 목표 0 으로 감속`() = runTest {
        val rig = Rig().ready()
        rig.enter()
        repeat(6) { rig.drive(50, 50) }
        val peak = rig.joy(JoyCommand.Identify).speed10
        assertEquals(250, peak)
        rig.now += 250
        assertEquals(peak, rig.ask<MgmtReply.Status>(MgmtRequest.Status).speed10)
        rig.now += 500
        assertEquals(0, rig.ask<MgmtReply.Status>(MgmtRequest.Status).speed10)
        assertTrue(rig.agv.isRemote)
    }

    @Test
    fun `무통신 30초면 원격 종료`() = runTest {
        val rig = Rig().ready()
        rig.enter()
        rig.now += FakeAgv.REMOTE_IDLE_MS + 1
        assertEquals(0, rig.ask<MgmtReply.Status>(MgmtRequest.Status).mode)
        assertFalse(rig.agv.isRemote)
    }

    @Test
    fun `장애물 - 상태 B 는 방향 무관, 목표 0 은 진행 방향만 (회전은 어느 쪽이든), 해제는 30초 뒤 만료 에지 재사용`() = runTest {
        val rig = Rig().ready()
        rig.agv.obstacleFront = true
        rig.enter()
        assertEquals(JoyState.Blocked, rig.drive(50, 50).state)
        assertEquals(0, rig.drive(50, 50).speed10, "전진은 목표 0")
        assertEquals(JoyState.Blocked, rig.drive(-50, -50).state, "후진도 상태는 B")
        rig.drive(-50, -50)
        assertTrue(rig.drive(-50, -50).speed10 > 0, "후진은 허용")
        rig.drive(0, 0, wait = 1000)
        assertEquals(JoyState.Blocked, rig.drive(-30, 30).state)
        assertEquals(0, rig.drive(-30, 30).speed10, "제자리 회전은 앞 센서만 보여도 목표 0")
        assertEquals(JoyState.ObstacleClear, rig.drive(50, 50, flags = 1).state)
        repeat(3) { rig.drive(50, 50, flags = 1) }
        assertEquals(125, rig.joy(JoyCommand.Identify).speed10, "해제 중 상한 50 %: 250 의 절반")
        repeat(296) { assertEquals(JoyState.ObstacleClear, rig.drive(50, 50, flags = 1).state) }
        assertEquals(JoyState.Blocked, rig.drive(50, 50, flags = 1).state, "첫 수락 30 s 뒤 만료")
        assertEquals(JoyState.Blocked, rig.drive(50, 50, flags = 1).state, "b0 유지 중 재해제 안 됨")
        rig.drive(50, 50, flags = 0)
        assertEquals(JoyState.ObstacleClear, rig.drive(50, 50, flags = 1).state)
    }

    @Test
    fun `해제 중이면 막힘 없어도 O (코어 rel 기준)`() = runTest {
        val rig = Rig().ready()
        rig.enter()
        assertEquals(JoyState.ObstacleClear, rig.drive(50, 50, flags = 1).state)
        rig.drive(50, 50, flags = 0)
        assertEquals(JoyState.Run, rig.drive(50, 50, flags = 0).state)
    }

    @Test
    fun `비상정지와 STOP 스위치와 오류 - 안전 정지 또는 원격 종료`() = runTest {
        val rig = Rig().ready()
        rig.enter()
        rig.agv.estop = true
        val h = rig.drive(50, 50, flags = 1)
        assertEquals(JoyState.SafeStop, h.state)
        assertEquals(6, h.reason)
        rig.agv.estop = false
        rig.agv.errorCode = 281
        assertEquals(8, rig.drive(50, 50).reason)
        rig.agv.errorCode = 0
        rig.agv.stopSwitch = true
        assertEquals(JoyState.NotRemote, rig.drive(50, 50).state)
        assertFalse(rig.agv.isRemote)
    }

    @Test
    fun `식별은 10초 깜박임`() = runTest {
        val rig = Rig().ready()
        assertEquals(JoyState.NotRemote, rig.joy(JoyCommand.Identify).state)
        assertTrue(rig.agv.identifying())
        rig.now += 10_001
        assertFalse(rig.agv.identifying())
    }

    @Test
    fun `크기 101 CRC 불일치 호기 불일치 J 는 응답 없음`() = runTest {
        val rig = Rig().ready()
        fun frame(head: String, crcFix: Int = 0): String {
            val c = head + AgvFrame.hex((AgvFrame.crc8(head) + crcFix) and 0xFF, 2)
            return c + AgvFrame.bcc(c)
        }
        val over = frame("J01" + "07D+101+0500")
        val badCrc = frame("J0107E000000000", crcFix = 1)
        val otherAgv = frame("J0108E000000000")
        for (body in listOf(over, badCrc, otherAgv)) {
            assertEquals("E timeout", rig.channel.exec(BridgeCommands.agv(body), 2.seconds).trim(), body)
        }
        assertFalse(rig.agv.isRemote)
    }

    // ---- M ----

    @Test
    fun `ID 는 와일드카드 호기로도 답하고 다른 명령은 호기가 맞아야 한다`() = runTest {
        val rig = Rig().ready()
        val any = AgvLink(rig.channel, AgvFrame.WILDCARD_AGV)
        val id = assertIs<MgmtReply.Id>((any.mgmt(MgmtRequest.Id) as LinkResult.Ok).value)
        assertEquals(7, id.agvId)
        assertEquals(1, id.specVersion)
        assertFailsWith<IllegalArgumentException> { any.mgmt(MgmtRequest.Status) }   // 인코더가 ID 외 와일드카드를 막음
        val head = "M02**ST00"   // 손으로 만든 ST 와일드카드: 가짜 보드는 무응답
        val crc = head + AgvFrame.hex(AgvFrame.crc16(head), 4) + " "
        assertNull(rig.agv.handle(crc + AgvFrame.bcc(crc)))
        assertEquals(1, rig.ask<MgmtReply.Id>(MgmtRequest.Id).imageKind)
    }

    @Test
    fun `PG 는 묶음 5개와 숨김 3개 메뉴 제외 8개 미포함`() = runTest {
        val rig = Rig().ready()
        val all = (1..5).map { rig.ask<MgmtReply.Groups>(MgmtRequest.Groups(it, true)).numbers }
        assertEquals(listOf(12, 13, 8, 12, 7), all.map { it.size })
        val excluded = setOf(15, 16, 18, 29, 30, 38, 42, 51)
        assertTrue(all.flatten().none { it in excluded })
        assertEquals(59, all[0][0])
        assertEquals(listOf(48, 49, 47, 46), rig.ask<MgmtReply.Groups>(MgmtRequest.Groups(5, false)).numbers)
        rig.agv.imageKind = 0
        assertEquals(11, rig.ask<MgmtReply.Groups>(MgmtRequest.Groups(1, true)).numbers.size)
        assertEquals(7, rig.ng(MgmtRequest.ParamInfo(59)))
    }

    @Test
    fun `PI 와 PR 은 메뉴 전 항목의 이름 한계 값을 준다`() = runTest {
        val rig = Rig().ready()
        val bps = rig.ask<MgmtReply.ParamInfo>(MgmtRequest.ParamInfo(7))
        assertEquals("BPS", bps.name)
        assertTrue(bps.perDigitLimit)
        assertEquals(10055, bps.max)
        assertEquals(11, bps.default)
        assertTrue(rig.ask<MgmtReply.ParamInfo>(MgmtRequest.ParamInfo(47)).readOnly)
        assertEquals("AS ", rig.ask<MgmtReply.ParamInfo>(MgmtRequest.ParamInfo(14)).name)
        assertEquals(0, rig.ask<MgmtReply.ParamInfo>(MgmtRequest.ParamInfo(6)).digits)
        assertEquals(7, rig.ng(MgmtRequest.ParamInfo(99)))
        assertEquals(listOf(30, 25, 13), rig.ask<MgmtReply.ParamValues>(MgmtRequest.ParamRead(1, 3)).values)
        for (g in 1..5) {
            for (n in rig.ask<MgmtReply.Groups>(MgmtRequest.Groups(g, true)).numbers) {
                assertIs<MgmtReply.ParamInfo>(rig.mgmt(MgmtRequest.ParamInfo(n)))
            }
        }
    }

    @Test
    fun `PW 정상 한계 밖 자리별 한계 주행 중 링크`() = runTest {
        val rig = Rig().ready()
        assertEquals(MgmtReply.ParamWritten(0, 40), rig.mgmt(MgmtRequest.ParamWrite(1, 40)))
        assertEquals(listOf(40), rig.ask<MgmtReply.ParamValues>(MgmtRequest.ParamRead(1, 1)).values)
        assertEquals(4, rig.ng(MgmtRequest.ParamWrite(1, 61)))
        assertEquals(4, rig.ng(MgmtRequest.ParamWrite(7, 56)))
        assertEquals(MgmtReply.ParamWritten(0, 55), rig.mgmt(MgmtRequest.ParamWrite(7, 55)))
        assertEquals(4, rig.ng(MgmtRequest.ParamWrite(8, 30)))
        assertEquals(7, rig.ng(MgmtRequest.ParamWrite(47, 1)))
        rig.agv.running = true
        assertEquals(1, rig.ng(MgmtRequest.ParamWrite(1, 30)))
        assertEquals(1, rig.ng(MgmtRequest.ParamWrite(47, 1)), "정지 · 대기 검사가 대상 검사보다 먼저")
        rig.agv.running = false
        rig.agv.errorCode = 257
        assertEquals(6, rig.ng(MgmtRequest.ParamWrite(1, 30)))
        rig.agv.errorCode = 0
        rig.agv.setParam(FakeAgv.P_CML, 0)
        assertEquals(5, rig.ng(MgmtRequest.ParamWrite(1, 30)))
    }

    @Test
    fun `PW 호기번호는 응답 호기를 바꾸고 링크는 새 호기 응답을 받는다`() = runTest {
        val rig = Rig().ready()
        assertEquals(MgmtReply.ParamWritten(0, 8), rig.mgmt(MgmtRequest.ParamWrite(25, 8)), "요청 호기 7 · 응답 호기 8")
        assertEquals(8, rig.agv.agvId)
        assertEquals(LinkFailure.DspTimeout, assertIs<LinkResult.Fail>(rig.link.mgmt(MgmtRequest.Status)).failure)
        rig.link.agvId = 8
        assertEquals(8, rig.ask<MgmtReply.Id>(MgmtRequest.Id).agvId)
    }

    @Test
    fun `INT 77 은 기본값 + 통신 CML 0 + ID_ 0 - 뒤 요청은 호기 불일치로 응답 없음`() = runTest {
        val rig = Rig().ready()
        rig.mgmt(MgmtRequest.ParamWrite(1, 40))
        assertEquals(MgmtReply.ParamWritten(0, 0), rig.mgmt(MgmtRequest.ParamWrite(46, 77)))
        assertEquals(30, rig.agv.param(1))
        assertEquals(0, rig.agv.param(FakeAgv.P_CML))
        assertEquals(0, rig.agv.agvId)
        assertEquals(LinkFailure.DspTimeout, assertIs<LinkResult.Fail>(rig.link.mgmt(MgmtRequest.Status)).failure)
        rig.link.agvId = 0
        assertEquals(5, rig.ng(MgmtRequest.ParamWrite(1, 30)), "쓰기 전부 링크 사유")
        assertEquals(5, rig.ng(MgmtRequest.Reboot))
    }

    @Test
    fun `ST 는 29바이트 상태와 플래그를 준다`() = runTest {
        val rig = Rig().ready()
        rig.agv.obstacleFront = true
        rig.agv.errorCode = 257
        val st = rig.ask<MgmtReply.Status>(MgmtRequest.Status)
        assertEquals(257, st.systemErr)
        assertEquals(0x10, st.flags)
        assertEquals(30, st.setSpeed)
        assertEquals(482, st.batteryDv)
        assertEquals(listOf(0x0101, 0x0102, 0x0103, 0x0104), st.recentTags)
    }

    @Test
    fun `ST 스텝 스테이션 태그 수 정지 거리는 코어 규칙`() = runTest {
        val rig = Rig().ready()
        rig.agv.activeStep = 9
        rig.agv.stationQueue = listOf(12, 13)
        rig.agv.stopCm = 40
        var st = rig.ask<MgmtReply.Status>(MgmtRequest.Status)
        assertEquals(0, st.step, "시퀀스 밖은 0")
        rig.agv.sequenceActive = true
        st = rig.ask<MgmtReply.Status>(MgmtRequest.Status)
        assertEquals(9, st.step)
        assertEquals(12, st.station)
        assertEquals(0, st.tagCount)
        assertEquals(40, st.stopCm)
        assertEquals(4, st.flags and 4)
        rig.agv.profileEmpty = true
        assertEquals(0x80, rig.ask<MgmtReply.Status>(MgmtRequest.Status).flags and 0x80)
    }

    @Test
    fun `램프 91 93 은 LO 켜졌을 때만 묶음 4 에 나오고 PI 는 이름 G R Y`() = runTest {
        val rig = Rig().ready()
        assertEquals(12, rig.ask<MgmtReply.Groups>(MgmtRequest.Groups(4, true)).numbers.size)
        rig.agv.setParam(FakeAgv.P_LO, 1)
        assertEquals(listOf(91, 92, 93), rig.ask<MgmtReply.Groups>(MgmtRequest.Groups(4, false)).numbers.takeLast(3))
        assertEquals(MgmtReply.ParamInfo("R  ", 2, 0, 36, 0, 0, 0), rig.ask<MgmtReply.ParamInfo>(MgmtRequest.ParamInfo(92)))
        assertEquals("Y  ", rig.ask<MgmtReply.ParamInfo>(MgmtRequest.ParamInfo(93)).name)
    }

    @Test
    fun `IO 마스크 출력 시험은 정지 대기에서만 10초 뒤 자동 해제`() = runTest {
        val rig = Rig().ready()
        rig.agv.estop = true
        val io = rig.ask<MgmtReply.Io>(MgmtRequest.Io)
        assertTrue(io.inputs and (1L shl 18) != 0L)
        rig.agv.estop = false
        assertEquals(MgmtReply.Result("OF", 0), rig.mgmt(MgmtRequest.OutputForce(22, 1, 100)))
        var io2 = rig.ask<MgmtReply.Io>(MgmtRequest.Io)
        assertEquals(1L shl 22, io2.forceMask)
        assertTrue(io2.outputs and (1L shl 22) != 0L)
        assertEquals(5, rig.ask<MgmtReply.Status>(MgmtRequest.Status).mode)
        assertEquals(MgmtReply.Result("OF", 0), rig.mgmt(MgmtRequest.OutputForce(21, 1, 5)))
        rig.now += 10_001
        io2 = rig.ask<MgmtReply.Io>(MgmtRequest.Io)
        assertEquals(0L, io2.forceMask)
        assertEquals(0, rig.ask<MgmtReply.Status>(MgmtRequest.Status).mode)
    }

    @Test
    fun `OF 거부 - 인자 먼저 (앰프 BRAKE 25 이상 확장 보드 없음), 그다음 주행 중, 멜로디는 마스크 b31`() = runTest {
        val rig = Rig().ready()
        fun raw(vararg payload: Int) =
            MgmtCodec.decode(checkNotNull(rig.agv.handle(MgmtCodec.encode(7, '1', "OF", payload.toList()))))?.payload
        val ng7 = listOf('O'.code, 'F'.code, 7)
        assertEquals(ng7, raw(32, 1, 10), "앰프 OUT_AMP_L_RESET: 요청 객체는 0~24 만 만든다")
        assertEquals(ng7, raw(25, 1, 10))
        assertEquals(ng7, raw(22, 2, 10), "값은 0 · 1")
        assertEquals(ng7, raw(22, 1, 0), "유지 0 없음")
        assertEquals(ng7, raw(22, 1, 101))
        assertEquals(7, rig.ng(MgmtRequest.OutputForce(23, 1, 10)), "BRAKE 23 · 24 는 핀 없음")
        assertEquals(7, rig.ng(MgmtRequest.OutputForce(24, 1, 10)))
        assertEquals(7, rig.ng(MgmtRequest.OutputForce(0, 1, 10)), "확장 보드 없음: 확장 0~15 거부")
        assertEquals(7, rig.ng(MgmtRequest.OutputForce(15, 1, 10)))
        assertEquals(0L, rig.ask<MgmtReply.Io>(MgmtRequest.Io).forceMask)
        rig.agv.extBoard = 1
        assertEquals(MgmtReply.Result("OF", 0), rig.mgmt(MgmtRequest.OutputForce(0, 1, 10)))
        rig.mgmt(MgmtRequest.OutputClear())
        assertEquals(MgmtReply.Result("OF", 0), rig.mgmt(MgmtRequest.OutputForce(MgmtRequest.MELODY, 1, 10)))
        val io = rig.ask<MgmtReply.Io>(MgmtRequest.Io)
        assertEquals(1, io.melody)
        assertEquals(1L shl 31, io.forceMask, "멜로디 = 강제 마스크 b31")
        assertEquals(2, rig.ng(MgmtRequest.Switch(MgmtRequest.START)))
        assertEquals(MgmtReply.Result("OC", 0), rig.mgmt(MgmtRequest.OutputClear(MgmtRequest.MELODY)))
        assertEquals(0L, rig.ask<MgmtReply.Io>(MgmtRequest.Io).forceMask)
        assertEquals(7, rig.ng(MgmtRequest.OutputClear(25)), "OC 도 대상 밖은 거부")
        rig.agv.running = true
        assertEquals(1, rig.ng(MgmtRequest.OutputForce(16, 1, 10)))
    }

    @Test
    fun `IO 출력 필드는 강제 반영 실제 값`() = runTest {
        val rig = Rig().ready()
        assertTrue(rig.ask<MgmtReply.Io>(MgmtRequest.Io).outputs and (1L shl 16) != 0L, "녹 램프 논리 켜짐")
        rig.mgmt(MgmtRequest.OutputForce(16, 0, 10))
        val io = rig.ask<MgmtReply.Io>(MgmtRequest.Io)
        assertEquals(0L, io.outputs and (1L shl 16), "강제 끔이 출력 필드에 보인다")
        assertEquals(1L shl 16, io.forceMask)
    }

    @Test
    fun `SW 시작 정지 오류 해제`() = runTest {
        val rig = Rig().ready()
        rig.agv.errorCode = 257
        assertEquals(9, rig.ng(MgmtRequest.Switch(MgmtRequest.START)))
        assertEquals(MgmtReply.Result("SW", 0), rig.mgmt(MgmtRequest.Switch(MgmtRequest.CLEAR_ERROR)))
        assertEquals(0, rig.ask<MgmtReply.Status>(MgmtRequest.Status).systemErr)
        assertEquals(MgmtReply.Result("SW", 0), rig.mgmt(MgmtRequest.Switch(MgmtRequest.START)))
        rig.now += 1_000
        val run = rig.ask<MgmtReply.Status>(MgmtRequest.Status)
        assertEquals(1, run.flags and 1)
        assertEquals(300, run.speed10)
        assertEquals(1, rig.ng(MgmtRequest.Switch(MgmtRequest.CLEAR_ERROR)))
        assertEquals(MgmtReply.Result("SW", 0), rig.mgmt(MgmtRequest.Switch(MgmtRequest.STOP)))
        rig.now += 1_000
        assertEquals(0, rig.ask<MgmtReply.Status>(MgmtRequest.Status).speed10)
    }

    @Test
    fun `튜닝 진입 키 표시 재부팅`() = runTest {
        val rig = Rig().ready()
        assertEquals(2, rig.ng(MgmtRequest.TuneDisplay))
        assertEquals(MgmtReply.Result("TA", 0), rig.mgmt(MgmtRequest.TuneEnter))
        assertEquals("T1   ", rig.ask<MgmtReply.TuneText>(MgmtRequest.TuneDisplay).text, "글자는 대문자")
        assertEquals(1000, rig.ask<MgmtReply.TuneText>(MgmtRequest.TuneDisplay).menu)
        rig.mgmt(MgmtRequest.TuneKey(1))
        assertEquals(2000, rig.ask<MgmtReply.TuneText>(MgmtRequest.TuneDisplay).menu)
        assertEquals(4, rig.ask<MgmtReply.Status>(MgmtRequest.Status).mode)
        assertEquals(MgmtReply.Result("RB", 0), rig.mgmt(MgmtRequest.Reboot))
        assertEquals(0, rig.ask<MgmtReply.Status>(MgmtRequest.Status).mode)
        assertEquals(1, rig.agv.rebootCount)
        rig.agv.running = true
        assertEquals(1, rig.ng(MgmtRequest.Reboot))
    }

    // ---- 브리지 ----

    @Test
    fun `구버전 브리지 메인보드 없음 응답 없음 주입은 각각 실패로 보인다`() = runTest {
        val old = Rig(agvBridge = false).ready()
        assertEquals(LinkFailure.Unsupported, assertIs<LinkResult.Fail>(old.link.joy(JoyCommand.Enter)).failure)
        assertFalse(old.channel.exec("help").contains("agv"))

        val none = Rig(withMain = false).ready()
        assertEquals(LinkFailure.DspTimeout, assertIs<LinkResult.Fail>(none.link.mgmt(MgmtRequest.Id)).failure)
        assertTrue(none.channel.exec("help").contains("agv <frame>"))

        val drop = Rig().ready()
        drop.agv.dropReply = true
        assertEquals(LinkFailure.DspTimeout, assertIs<LinkResult.Fail>(drop.link.joy(JoyCommand.Enter)).failure)
        drop.agv.dropReply = false
        drop.agv.agvSupported = false
        assertEquals(LinkFailure.DspTimeout, assertIs<LinkResult.Fail>(drop.link.mgmt(MgmtRequest.Id)).failure)
        drop.agv.agvSupported = true
        drop.device.busy = true
        assertEquals(LinkFailure.Busy, assertIs<LinkResult.Fail>(drop.link.joy(JoyCommand.Enter)).failure)
    }
}
