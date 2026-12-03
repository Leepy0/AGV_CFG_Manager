package kr.agv.cfgmanager.session

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BoardNameTest {

    @Test
    fun `광고 이름에서 호기 번호를 읽는다`() {
        assertEquals(7, BoardName.agvNumber("AGVBR-07-A1B2"))
        assertEquals(12, BoardName.agvNumber("AGVBR-12-E5F6"))
        assertNull(BoardName.agvNumber("AGVBR-07"))
        assertNull(BoardName.agvNumber("AGVBR-XX-A1B2"))
    }

    @Test
    fun `AGVBR 접두어만 보드로 본다`() {
        assertTrue(BoardName.isBoardName("AGVBR-01-A1B2"))
        assertFalse(BoardName.isBoardName("Speaker"))
    }
}
