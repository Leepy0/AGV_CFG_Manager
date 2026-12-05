package kr.agv.cfgmanager.core.agv

/** `J` 부명령 (계획서 4.4절). */
enum class JoySub(val code: Char) {
    Identify('I'), Enter('E'), Drive('D'), Stop('S'), Exit('X');

    companion object {
        fun of(c: Char): JoySub? = entries.firstOrNull { it.code == c }
    }
}

/**
 * `J` 요청 (앱 → DSP). [left] · [right] = JSP 대비 % (-100~100). 구동(D) 만 값과 플래그를 싣고,
 * 나머지 부명령은 규격대로 0 으로 고정한다.
 */
data class JoyCommand(val sub: JoySub, val left: Int = 0, val right: Int = 0, val flags: Int = 0) {
    init {
        require(left in -100..100 && right in -100..100) { "바퀴 값 범위 밖: $left, $right" }
        require(flags in 0..FLAG_MASK) { "플래그 범위 밖: $flags" }
    }

    /** 본문(STX · ETX 제외, BCC 포함). 브리지 `agv` 명령에 그대로 싣는다. */
    fun encode(agvId: Int, msgId: Char): String {
        require(AgvFrame.isMsgId(msgId)) { "MsgID 아님: $msgId" }
        val fields = when (sub) {
            JoySub.Drive -> wheel(left) + wheel(right) + AgvFrame.hex(flags, 1)
            JoySub.Stop -> "+000+0000"
            else -> "000000000"
        }
        val head = "J0$msgId${AgvFrame.agv2(agvId)}${sub.code}$fields"
        val withCrc = head + AgvFrame.hex(AgvFrame.crc8(head), 2)
        return withCrc + AgvFrame.bcc(withCrc)
    }

    private fun wheel(v: Int): String = (if (v < 0) "-" else "+") + kotlin.math.abs(v).toString().padStart(3, '0')

    companion object {
        /** b0 장애물 해제 요청, b1 버튼 모드. */
        const val FLAG_CLEAR_OBSTACLE = 1
        const val FLAG_BUTTON_MODE = 2
        private const val FLAG_MASK = 3

        val Identify = JoyCommand(JoySub.Identify)
        val Enter = JoyCommand(JoySub.Enter)
        val Stop = JoyCommand(JoySub.Stop)
        val Exit = JoyCommand(JoySub.Exit)
    }
}

/** `J` 응답 상태 (계획서 4.5절 자리 6). */
enum class JoyState(val code: Char) {
    Run('R'), ObstacleClear('O'), Blocked('B'), SafeStop('H'), NotRemote('N');

    companion object {
        fun of(c: Char): JoyState? = entries.firstOrNull { it.code == c }
    }
}

/**
 * `J` 응답. [reason] 0 없음 · 1 주행/시퀀스 중 · 2 모드 · 5 링크 · 6 안전 입력 · 7 값 오류 · 8 오류 코드 있음 · 9 기타.
 * [speed10] 0.1 m/min. 가이드 칸 [guideStart]~[guideEnd] (00 = 선 없음), 편차 [guideDev] 부호 포함.
 */
data class JoyReply(
    val msgId: Char,
    val agvId: Int,
    val state: JoyState,
    val reason: Int,
    val speed10: Int,
    val guideStart: Int,
    val guideEnd: Int,
    val guideDev: Int,
) {
    companion object {
        const val BODY_LEN = 18

        /** 본문(STX · ETX 제외)을 해석한다. 길이 · BCC · 자리 검사에 하나라도 걸리면 null. */
        fun parse(body: String): JoyReply? {
            if (body.length != BODY_LEN || body[0] != 'J' || !AgvFrame.isPrintableAscii(body)) return null
            if (!AgvFrame.bccOk(body) || !AgvFrame.isMsgId(body[2])) return null
            val state = JoyState.of(body[5]) ?: return null
            val agv = body.substring(3, 5).toIntOrNull() ?: return null
            val digits = listOf(body.substring(6, 10), body.substring(10, 12), body.substring(12, 14), body.substring(15, 17))
            if (digits.any { d -> d.any { it !in '0'..'9' } }) return null
            val sign = when (body[14]) { '+' -> 1; '-' -> -1; else -> return null }
            return JoyReply(
                msgId = body[2], agvId = agv, state = state,
                reason = digits[0][0] - '0', speed10 = digits[0].substring(1).toInt(),
                guideStart = digits[1].toInt(), guideEnd = digits[2].toInt(), guideDev = sign * digits[3].toInt(),
            )
        }
    }
}
