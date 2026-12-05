package kr.agv.cfgmanager.session

import kotlin.test.Test
import kotlin.test.assertEquals

class FakeRosterTest {

    @Test
    fun `가짜 보드는 구버전 브리지 세 대와 메인보드 있는 07호 · 없는 08호이고 이름 규칙을 따른다`() {
        val names = FakeRoster.create().map { it.device.name }
        assertEquals(
            listOf("AGVBR-01-A1B2", "AGVBR-01-C3D4", "AGVBR-12-E5F6", "AGVBR-07-B7C8", "AGVBR-08-D9E0"),
            names,
        )
    }
}
