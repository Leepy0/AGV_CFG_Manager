package kr.agv.cfgmanager.ui.vehicle

import kr.agv.cfgmanager.core.agv.MgmtReply
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VehicleModelTest {

    private fun status(
        mode: Int = 0, flags: Int = 0, step: Int = 0, speed10: Int = 0, err: Int = 0,
        tags: List<Int> = listOf(152, 148, 131, 130),
    ) = MgmtReply.Status(
        mode = mode, flags = flags, step = step, speed10 = speed10, setSpeed = 30,
        systemErr = err, stopErr = 0, actionErr = 0, station = 12, tagCount = 37,
        batteryDv = 256, batteryPercent = 82, stopCm = 35, recentTags = tags,
    )

    @Test
    fun `주행 화면 구성`() {
        val v = VehicleModel.view(status(flags = 1, step = 12, speed10 = 284))
        assertEquals("자동", v.modeLabel)
        assertEquals("주행", v.title)
        assertEquals("스텝 12", v.subtitle)
        assertEquals(Tone.Run, v.tone)
        assertEquals("28.4", v.speed)
        assertEquals(
            listOf("설정속도" to "30", "스테이션" to "12", "태그 수" to "37", "배터리" to "25.6", "배터리" to "82", "정지거리" to "35"),
            v.tiles.map { it.label to it.value },
        )
        assertEquals(listOf("m/min", "", "", "V", "%", "cm"), v.tiles.map { it.unit })
        assertFalse(v.hasError)
        assertFalse(v.canStart, "주행 중 시작 불가")
    }

    @Test
    fun `오류 화면 구성`() {
        val v = VehicleModel.view(status(err = 257))
        assertEquals("오류 257", v.title)
        assertEquals("가이드 범위", v.subtitle)
        assertEquals(Tone.Alarm, v.tone)
        assertTrue(v.hasError)
        assertTrue(v.canClear)
        assertFalse(v.canStart)
    }

    @Test
    fun `이름 없는 오류는 부제 없음`() {
        assertNull(VehicleModel.view(status(err = 999)).subtitle)
    }

    @Test
    fun `대기 정지 상태와 시작 허용`() {
        val idle = VehicleModel.view(status())
        assertEquals("대기", idle.title)
        assertEquals(Tone.Idle, idle.tone)
        assertTrue(idle.canStart)
        assertEquals("정지", VehicleModel.view(status(flags = 3)).title)
        assertFalse(VehicleModel.view(status(flags = 0x40)).canStart, "STOP 스위치")
        assertFalse(VehicleModel.view(status(mode = 3)).canStart, "원격 중")
        assertEquals("원격", VehicleModel.view(status(mode = 3)).modeLabel)
    }

    @Test
    fun `오류 해제는 주행 중 불가`() {
        assertFalse(VehicleModel.view(status(err = 257, flags = 1)).canClear)
    }

    @Test
    fun `태그 시각은 새로 들어온 것만 현재 시각`() {
        val first = VehicleModel.stampTags(emptyList(), listOf(152, 148, 131, 130), 1000)
        assertEquals(listOf(152, 148, 131, 130), first.map { it.tag })
        assertTrue(first.all { it.atMs == null }, "첫 읽기는 시각 모름")
        val next = VehicleModel.stampTags(first, listOf(160, 152, 148, 131), 5000)
        assertEquals(listOf(5000L, null, null, null), next.map { it.atMs })
        val same = VehicleModel.stampTags(next, listOf(160, 152, 148, 131), 9000)
        assertEquals(next, same)
        val two = VehicleModel.stampTags(next, listOf(170, 165, 160, 152), 9000)
        assertEquals(listOf(9000L, 9000L, 5000L, null), two.map { it.atMs })
        val all = VehicleModel.stampTags(two, listOf(1, 2, 3, 4), 12000)
        assertTrue(all.all { it.atMs == 12000L })
    }

    @Test
    fun `태그 0 은 빈 칸으로 뺀다`() {
        assertEquals(listOf(5), VehicleModel.stampTags(emptyList(), listOf(5, 0, 0, 0), 0).map { it.tag })
    }

    @Test
    fun `경과 문구`() {
        assertEquals("방금", VehicleModel.ageText(2_000))
        assertEquals("12초 전", VehicleModel.ageText(12_000))
        assertEquals("3분 전", VehicleModel.ageText(190_000))
        assertEquals("2시간 전", VehicleModel.ageText(7_300_000))
        assertEquals("", VehicleModel.ageText(null))
    }
}
