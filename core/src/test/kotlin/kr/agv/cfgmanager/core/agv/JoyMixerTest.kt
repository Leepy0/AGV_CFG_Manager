package kr.agv.cfgmanager.core.agv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class JoyMixerTest {
    @Test
    fun `정면 후진 제자리 회전`() {
        assertEquals(100 to 100, JoyMixer.stick(0.0, 1.0, 100))
        assertEquals(-50 to -50, JoyMixer.stick(0.0, -1.0, 50))
        assertEquals(100 to -100, JoyMixer.stick(1.0, 0.0, 100), "오른쪽 제자리")
        assertEquals(-25 to 25, JoyMixer.stick(-1.0, 0.0, 25), "왼쪽 제자리")
    }

    @Test
    fun `대각은 같은 비율로 축소`() {
        // L=1.5 R=0.5 -> 1.0 / 0.333
        assertEquals(100 to 33, JoyMixer.stick(0.5, 1.0, 100))
        assertEquals(50 to 17, JoyMixer.stick(0.5, 1.0, 50))
        // 모서리 L=2 R=0 -> 1 / 0
        assertEquals(100 to 0, JoyMixer.stick(1.0, 1.0, 100))
    }

    @Test
    fun `축소 없는 대각은 합산 그대로`() {
        assertEquals(60 to 20, JoyMixer.stick(0.2, 0.4, 100))
    }

    @Test
    fun `불감대 반지름 8 퍼센트`() {
        assertEquals(0 to 0, JoyMixer.stick(0.0, 0.079, 100))
        assertEquals(0 to 0, JoyMixer.stick(0.05, 0.05, 100))
        assertEquals(8 to 8, JoyMixer.stick(0.0, 0.08, 100))
    }

    @Test
    fun `반올림은 0 에서 먼 쪽 대칭`() {
        assertEquals(13 to 13, JoyMixer.stick(0.0, 0.5, 25), "12.5 -> 13")
        assertEquals(-13 to -13, JoyMixer.stick(0.0, -0.5, 25), "-12.5 -> -13")
    }

    @Test
    fun `범위 밖 입력은 -1~1 로 잘림`() {
        assertEquals(100 to 100, JoyMixer.stick(0.0, 5.0, 100))
    }

    @Test
    fun `버튼 4종`() {
        assertEquals(50 to 50, JoyMixer.button(JoyButton.Forward, 50))
        assertEquals(-50 to -50, JoyMixer.button(JoyButton.Back, 50))
        assertEquals(-25 to 25, JoyMixer.button(JoyButton.TurnLeft, 25))
        assertEquals(25 to -25, JoyMixer.button(JoyButton.TurnRight, 25))
    }

    @Test
    fun `속도 선택 범위 밖은 거부`() {
        assertFailsWith<IllegalArgumentException> { JoyMixer.stick(0.0, 1.0, 101) }
        assertFailsWith<IllegalArgumentException> { JoyMixer.button(JoyButton.Forward, -1) }
    }

    @Test
    fun `믹서 출력은 J 인코드에 그대로 들어간다`() {
        val (l, r) = JoyMixer.button(JoyButton.TurnLeft, 30)
        assertEquals("J0307D-030+0300E83", JoyCommand(JoySub.Drive, l, r).encode(7, '3'))
    }

    @Test
    fun `자리별 값 OBS 0~2 BPS 0~5`() {
        assertEquals(DigitParam(1, 2), DigitParam.of(12, DigitParam.OBS_MAX_DIGIT))
        assertEquals(22, DigitParam.of(22, DigitParam.OBS_MAX_DIGIT)?.value)
        assertNull(DigitParam.of(23, DigitParam.OBS_MAX_DIGIT))
        assertNull(DigitParam.of(30, DigitParam.OBS_MAX_DIGIT))
        assertEquals(55, DigitParam.of(55, DigitParam.BPS_MAX_DIGIT)?.value)
        assertNull(DigitParam.of(56, DigitParam.BPS_MAX_DIGIT))
        assertNull(DigitParam.of(60, DigitParam.BPS_MAX_DIGIT))
        assertNull(DigitParam.of(-1, DigitParam.BPS_MAX_DIGIT))
        assertEquals(DigitParam(3, 5), DigitParam.join(3, 5, DigitParam.BPS_MAX_DIGIT))
        assertNull(DigitParam.join(6, 0, DigitParam.BPS_MAX_DIGIT))
        assertNull(DigitParam.join(0, 6, DigitParam.BPS_MAX_DIGIT))
    }
}
