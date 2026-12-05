package kr.agv.cfgmanager.core.agv

/**
 * IO 화면 이름 표 (계획서 4.10절). [number] = 화면 표시 · 시험 번호, [logicalId] = `io.h` 논리 ID
 * (`IO` 응답 마스크 비트 · `OF` 출력 번호). 확장 보드는 번호만 (FT-18, FT-48).
 */
data class IoPoint(val number: Int, val name: String, val logicalId: Int)

object IoLayout {
    /** `IO` 응답 입력 마스크 비트 번호: 확장 1~16 = 0~15, 기본 = 16~31. */
    val inputs: List<IoPoint> = listOf(
        IoPoint(1, "시작", 16), IoPoint(2, "정지", 17), IoPoint(3, "비상정지", 18),
        IoPoint(4, "범퍼 1", 19), IoPoint(5, "범퍼 2", 20),
        IoPoint(6, "태그 L", 23), IoPoint(7, "태그 R", 24),
        IoPoint(8, "장애물 전", 21), IoPoint(9, "장애물 후", 22),
        IoPoint(10, "원격 시작", 25), IoPoint(11, "원격 정지", 26),
        IoPoint(12, "IF 5", 31),
        IoPoint(13, "IF 1", 27), IoPoint(14, "IF 2", 28), IoPoint(15, "IF 3", 29), IoPoint(16, "IF 4", 30),
    )

    /** 앰프 과부하 입력은 마스크 밖 별도 바이트 (비트 0 = L, 1 = R). */
    val ampOverload: List<String> = listOf("과부하 L", "과부하 R")

    /** 기본 출력. [IoPoint.logicalId] 는 `OF` 출력 번호. 멜로디는 [MELODY] 로 따로. */
    val outputs: List<IoPoint> = listOf(
        IoPoint(8, "램프 녹", 16), IoPoint(7, "램프 황", 18), IoPoint(6, "램프 적", 17),
        IoPoint(9, "부저", 22), IoPoint(1, "전후진", 19),
        IoPoint(2, "IF 1", 20), IoPoint(3, "IF 2", 21),
    )

    val MELODY = IoPoint(10, "멜로디", MgmtRequest.MELODY)

    const val EXT_COUNT = 16

    /** 확장 입력 [n] (1~16): 번호만 표시, 마스크 비트 n-1. */
    fun extInput(n: Int): IoPoint { require(n in 1..EXT_COUNT); return IoPoint(n, "$n", n - 1) }

    /** 확장 출력 [n] (1~16): 시험 번호 20+n, 출력 번호 n-1. */
    fun extOutput(n: Int): IoPoint { require(n in 1..EXT_COUNT); return IoPoint(20 + n, "$n", n - 1) }

    fun inputOn(mask: Long, p: IoPoint): Boolean = (mask shr p.logicalId) and 1L != 0L
}
