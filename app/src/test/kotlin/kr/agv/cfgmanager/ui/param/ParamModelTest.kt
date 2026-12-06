package kr.agv.cfgmanager.ui.param

import kotlinx.coroutines.test.runTest
import kr.agv.cfgmanager.core.agv.AgvLink
import kr.agv.cfgmanager.core.agv.MgmtReply
import kr.agv.cfgmanager.core.agv.ParamEditor
import kr.agv.cfgmanager.core.fake.FakeAgv
import kr.agv.cfgmanager.core.fake.FakeBridgeChannel
import kr.agv.cfgmanager.core.fake.FakeDevice
import kr.agv.cfgmanager.core.fake.FakeDeviceOptions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class ParamModelTest {

    private class Rig(imageKind: Int = 1) {
        val agv = FakeAgv({ 0L }, agvId = 7).also { it.imageKind = imageKind }
        val channel = FakeBridgeChannel(FakeDevice(FakeDeviceOptions(fw = "0.9.2", agvBridge = true, agv = agv)))
        val link = AgvLink(channel, 7)
        val sent = mutableListOf<String>()
        val caches = HashMap<String, MutableMap<Int, ParamStatic>>()
        val repo = ParamRepository({ req -> sent += req.cmd; link.mgmt(req) }, caches, "AA")

        suspend fun ready() = apply { channel.waitReady(10.seconds) }

        suspend fun load(group: Int, developer: Boolean = false): List<ParamItem> =
            assertIs<ParamLoad.Ok>(repo.load(group, developer)).items
    }

    private fun names(items: List<ParamItem>) = items.map { it.name }

    @Test
    fun `묶음 5개 모두 항목이 읽힌다`() = runTest {
        val rig = Rig().ready()
        assertEquals(5, PARAM_GROUPS.size)
        val counts = (1..5).map { rig.load(it).size }
        assertEquals(listOf(11, 13, 8, 12, 4), counts)
    }

    @Test
    fun `숨김 항목과 TST 는 개발자 옵션이 꺼지면 안 보인다`() = runTest {
        val rig = Rig(imageKind = 1).ready()
        val shown = (1..5).flatMap { names(rig.load(it, developer = false)) }
        assertTrue(shown.none { it in setOf("ATD", "SR", "L", "TST") }, shown.toString())
        val dev = (1..5).flatMap { names(rig.load(it, developer = true)) }
        assertTrue(dev.containsAll(listOf("ATD", "SR", "L", "TST")), dev.toString())
        assertEquals(shown.size + 4, dev.size)
    }

    @Test
    fun `현장 이미지에는 TST 가 없다`() = runTest {
        val rig = Rig(imageKind = 0).ready()
        assertFalse("TST" in names(rig.load(1, developer = true)))
    }

    @Test
    fun `항목 정보 PI 는 처음 한 번만 부르고 다음은 PR 로 값만 읽는다`() = runTest {
        val rig = Rig().ready()
        rig.load(1)
        assertTrue(rig.sent.count { it == "PI" } > 0)
        assertEquals(0, rig.sent.count { it == "PR" })
        rig.sent.clear()
        rig.agv.setParam(FakeAgv.P_DRS, 33)
        val items = rig.load(1)
        assertEquals(0, rig.sent.count { it == "PI" })
        assertTrue(rig.sent.count { it == "PR" } in 1..3)
        assertEquals(33, items.first { it.name == "DRS" }.value)
    }

    @Test
    fun `PR 구간은 15칸 안으로 묶는다`() {
        val repo = ParamRepository({ error("x") })
        assertEquals(listOf(1..13, 28..28, 54..57), repo.windows(listOf(1, 2, 3, 12, 13, 28, 54, 55, 56, 57)))
        assertEquals(listOf(1..15, 16..16), repo.windows((1..16).toList()))
    }

    @Test
    fun `OBS · BPS 는 자리별 편집기이고 자리마다 상한이 있다`() = runTest {
        val rig = Rig().ready()
        val items = rig.load(1) + rig.load(2)
        val obs = items.first { it.name == "OBS" }
        val bps = items.first { it.name == "BPS" }
        assertEquals(ParamEditor.Digits, obs.editor)
        assertEquals(ParamEditor.Digits, bps.editor)
        assertEquals(2, obs.maxDigit)
        assertEquals(5, bps.maxDigit)
        assertTrue(obs.accepts(12) && !obs.accepts(13) && !obs.accepts(30))
        assertTrue(bps.accepts(55) && !bps.accepts(56) && !bps.accepts(60))
        assertEquals(listOf("미사용", "사용", "자동출발"), digitLabels("OBS", 2))
        assertEquals(listOf("미사용", "사용", "2초", "3초", "4초", "5초"), digitLabels("BPS", 5))
    }

    @Test
    fun `켬끔 읽기전용 숫자 편집기 종류`() = runTest {
        val rig = Rig().ready()
        val all = (1..5).flatMap { rig.load(it) }.associateBy { it.name }
        assertEquals(ParamEditor.Toggle, all.getValue("SND").editor)
        assertEquals("켬", all.getValue("SND").show())
        assertEquals(ParamEditor.ReadOnly, all.getValue("V_").editor)
        assertEquals(ParamEditor.Number, all.getValue("DRS").editor)
        assertEquals("m/min", all.getValue("DRS").unit)
    }

    @Test
    fun `기본값과 다르면 changed`() = runTest {
        val rig = Rig().ready()
        rig.agv.setParam(FakeAgv.P_DRS, 45)
        val items = rig.load(1)
        assertTrue(items.first { it.name == "DRS" }.changed)
        assertFalse(items.first { it.name == "LOS" }.changed)
    }

    @Test
    fun `위험값 8개만 확인 팝업`() = runTest {
        val rig = Rig().ready()
        val all = (1..5).flatMap { rig.load(it, developer = true) }.associateBy { it.name }
        val danger = listOf("ID_" to 8, "WS" to 100, "RG" to 30, "WW" to 70, "AT" to 5, "CML" to 0, "ITM" to 1, "INT" to 77)
        danger.forEach { (n, v) -> assertTrue(all.getValue(n).needsConfirm(v), n) }
        assertFalse(all.getValue("INT").needsConfirm(0))
        val others = all.values.filter { it.name !in danger.map { d -> d.first } }
        assertTrue(others.none { it.needsConfirm(1) }, others.filter { it.needsConfirm(1) }.map { it.name }.toString())
        assertEquals(8, all.values.count { it.danger })
    }

    @Test
    fun `쓰기 성공 뒤 저장된 값과 다시 읽은 값이 같다`() = runTest {
        val rig = Rig().ready()
        val drs = rig.load(1).first { it.name == "DRS" }
        val w = assertIs<ParamWrite.Saved>(rig.repo.write(drs, 50))
        assertEquals(50, w.value)
        assertEquals(50, rig.load(1).first { it.name == "DRS" }.value)
    }

    @Test
    fun `한계 밖 값은 보내지 않고 한계 밖`() = runTest {
        val rig = Rig().ready()
        val drs = rig.load(1).first { it.name == "DRS" }
        rig.sent.clear()
        assertEquals(ParamFail.Limit, assertIs<ParamWrite.Failed>(rig.repo.write(drs, 61)).why)
        assertTrue(rig.sent.isEmpty())
    }

    @Test
    fun `주행 중에는 쓰기 거부 주행 중 그리고 쓰기 전 상태 확인도 막는다`() = runTest {
        val rig = Rig().ready()
        val drs = rig.load(1).first { it.name == "DRS" }
        assertNull(rig.repo.block())
        rig.agv.running = true
        assertEquals(ParamFail.Running, assertIs<ParamWrite.Failed>(rig.repo.write(drs, 40)).why)
        assertEquals(ParamFail.Running, rig.repo.block())
    }

    @Test
    fun `ID_ 쓰기 응답은 새 호기로 와도 받는다 - 값은 응답 값`() = runTest {
        val rig = Rig().ready()
        val id = rig.load(3).first { it.name == "ID_" }
        assertEquals(ParamWrite.Saved(8), rig.repo.write(id, 8))
        assertEquals(8, rig.agv.agvId)
        rig.link.agvId = 8
        assertIs<ParamLoad.Ok>(rig.repo.load(3, false))
    }

    @Test
    fun `INT 77 뒤 링크 사유는 링크`() = runTest {
        val rig = Rig().ready()
        val int = rig.load(5).first { it.name == "INT" }
        assertEquals(ParamWrite.Saved(0), rig.repo.write(int, 77))
        rig.link.agvId = 0
        val drs = rig.load(1).first { it.name == "DRS" }
        assertEquals(ParamFail.Link, assertIs<ParamWrite.Failed>(rig.repo.write(drs, 40)).why)
    }

    @Test
    fun `응답 없음 한계 밖 주행 중은 단어로`() = runTest {
        val rig = Rig().ready()
        rig.agv.dropReply = true
        assertEquals(ParamFail.NoReply, assertIs<ParamLoad.Fail>(rig.repo.load(1, false)).why)
        assertEquals(ParamFail.Limit, ngFail(4))
        assertEquals(ParamFail.Link, ngFail(5))
        assertEquals(ParamFail.Running, ngFail(1))
        assertEquals(ParamFail.Mode, ngFail(2), "원격 · 튜닝 · IO 시험은 모드 (IO 화면과 같은 단어)")
        assertEquals("작업 중", ParamFail.Busy.text)
    }

    @Test
    fun `쓰기 가능 상태 판정`() {
        fun st(mode: Int, flags: Int) = MgmtReply.Status(mode, flags, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, listOf(0, 0, 0, 0))
        assertNull(writeBlock(st(0, 0)))
        assertNull(writeBlock(st(1, 0x80)))
        assertEquals(ParamFail.Running, writeBlock(st(0, 1)))
        assertEquals(ParamFail.Running, writeBlock(st(0, 4)))
        assertEquals(ParamFail.Mode, writeBlock(st(3, 0)))
    }

    @Test
    fun `전체 값 파일`() = runTest {
        val rig = Rig().ready()
        val text = paramDump(7, "0.69.0", rig.load(5))
        assertTrue(text.startsWith("agv 07 core 0.69.0\n"))
        assertTrue("V_ 143" in text)
    }
}
