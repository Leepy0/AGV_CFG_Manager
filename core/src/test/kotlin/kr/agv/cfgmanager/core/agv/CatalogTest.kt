package kr.agv.cfgmanager.core.agv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CatalogTest {
    @Test
    fun `위험 항목은 FT-34 목록 그대로`() {
        val danger = listOf("ID_", "WS", "RG", "WW", "AT", "CML", "ITM")
        for (n in danger) assertTrue(ParamCatalog.needsConfirm(n, 1), n)
        assertFalse(ParamCatalog.needsConfirm("DRS", 1))
        assertFalse(ParamCatalog.needsConfirm("ZZZ", 1), "표에 없는 이름")
    }

    @Test
    fun `INT 는 77 일 때만 위험`() {
        assertTrue(ParamCatalog.needsConfirm("INT", 77))
        assertFalse(ParamCatalog.needsConfirm("INT", 0))
    }

    @Test
    fun `이름 공백 무시 및 표에 없으면 이름 그대로`() {
        assertEquals("호기번호", ParamCatalog.label("ID_"))
        assertEquals("최고속도", ParamCatalog.label("DRS"))
        assertEquals("AS", ParamCatalog.of("AS ")?.name)
        assertEquals("XYZ", ParamCatalog.label("XYZ"))
    }

    @Test
    fun `편집기 종류`() {
        assertEquals(ParamEditor.Digits, ParamCatalog.editor("OBS", 2, false))
        assertEquals(DigitParam.OBS_MAX_DIGIT, ParamCatalog.of("OBS")?.maxDigit)
        assertEquals(DigitParam.BPS_MAX_DIGIT, ParamCatalog.of("BPS")?.maxDigit)
        assertEquals(ParamEditor.Toggle, ParamCatalog.editor("SND", 0, false), "자릿수 0")
        assertEquals(ParamEditor.Toggle, ParamCatalog.editor("XYZ", 0, false))
        assertEquals(ParamEditor.ReadOnly, ParamCatalog.editor("VT", 3, true))
        assertEquals(ParamEditor.ReadOnly, ParamCatalog.editor("DRS", 2, true), "PI 플래그 우선")
        assertEquals(ParamEditor.Number, ParamCatalog.editor("DRS", 2, false))
    }

    @Test
    fun `개발자 옵션 항목`() {
        assertEquals(setOf("ATD", "SR", "L", "TST"), ParamCatalog.developerOnly)
        assertNotNull(ParamCatalog.of("TST"))
    }

    @Test
    fun `오류 문구`() {
        assertEquals("정상", AgvErrors.errorName(0))
        assertEquals("비상정지", AgvErrors.errorName(204))
        assertEquals("오류 999", AgvErrors.errorName(999))
        assertEquals("오류 257", AgvErrors.errorLabel(257))
        assertEquals("안전 입력", AgvErrors.ngReason(6))
        assertEquals("사유 8", AgvErrors.ngReason(8))
        assertEquals("", AgvErrors.joyReason(0))
        assertEquals("오류 있음", AgvErrors.joyReason(8))
    }

    @Test
    fun `IO 표 번호는 중복 없고 계획서 표와 같다`() {
        assertEquals((1..16).toList(), IoLayout.inputs.map { it.number }.sorted())
        assertEquals(16, IoLayout.inputs.map { it.logicalId }.toSet().size)
        assertEquals("장애물 전", IoLayout.inputs.first { it.number == 8 }.name)
        assertEquals("램프 녹", IoLayout.outputs.first { it.number == 8 }.name)
        assertEquals(MgmtRequest.MELODY, IoLayout.MELODY.logicalId)
        assertEquals(31, IoLayout.inputs.first { it.name == "IF 5" }.logicalId)
        assertNull(IoLayout.outputs.firstOrNull { it.number == 10 })
    }

    @Test
    fun `IO 마스크 비트와 확장 번호`() {
        val start = IoLayout.inputs.first { it.name == "시작" }
        assertTrue(IoLayout.inputOn(1L shl 16, start))
        assertFalse(IoLayout.inputOn(0L, start))
        assertTrue(IoLayout.inputOn(0x8000_0000L, IoLayout.inputs.first { it.name == "IF 5" }), "비트 31 부호 안전")
        assertEquals(0, IoLayout.extInput(1).logicalId)
        assertEquals(15, IoLayout.extOutput(16).logicalId)
        assertEquals(36, IoLayout.extOutput(16).number)
    }
}
