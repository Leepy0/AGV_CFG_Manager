package kr.agv.cfgmanager.core.agv

/**
 * 메인보드 프레임 공통 규칙 (계획서 4.3절). 본문 = STX 다음부터 BCC 까지 (STX · ETX 제외, 모두 ASCII 인쇄 문자).
 * 검사값은 정본 벡터(`aft_frames.txt`) 와 같은 값이 나와야 한다.
 */
object AgvFrame {
    const val STX: Char = '\u0002'
    const val ETX: Char = '\u0003'

    private const val HEX = "0123456789ABCDEF"
    private const val MSG_IDS = "123456789ABCDEF"

    /** STX 다음 ~ BCC 앞 합의 하위 4비트를 16진 대문자 한 글자로. */
    fun bcc(text: String): Char = HEX[text.sumOf { it.code and 0xFF } and 0x0F]

    /** 다항식 0x07 · 초기 0x00 · 반사 없음 · XOR 0. */
    fun crc8(text: String): Int {
        var crc = 0
        for (c in text) {
            crc = crc xor (c.code and 0xFF)
            repeat(8) { crc = if (crc and 0x80 != 0) (crc shl 1) xor 0x07 else crc shl 1 }
            crc = crc and 0xFF
        }
        return crc
    }

    /** CCITT-FALSE: 다항식 0x1021 · 초기 0xFFFF · 반사 없음 · XOR 0. */
    fun crc16(text: String): Int {
        var crc = 0xFFFF
        for (c in text) {
            crc = crc xor ((c.code and 0xFF) shl 8)
            repeat(8) { crc = if (crc and 0x8000 != 0) (crc shl 1) xor 0x1021 else crc shl 1 }
            crc = crc and 0xFFFF
        }
        return crc
    }

    /** MsgID 순환: `1`~`9`, `A`~`F` 다음에 다시 `1`. 0 은 쓰지 않는다. */
    fun nextMsgId(prev: Char): Char {
        val i = MSG_IDS.indexOf(prev)
        return MSG_IDS[(i + 1) % MSG_IDS.length]
    }

    fun isMsgId(c: Char): Boolean = c in MSG_IDS

    fun hex(value: Int, digits: Int): String {
        require(value >= 0 && value < 1 shl (4 * digits)) { "범위 밖: $value" }
        return value.toString(16).uppercase().padStart(digits, '0')
    }

    /** 본문 끝 한 글자가 앞 글자들의 BCC 와 같은가. */
    fun bccOk(body: String): Boolean = body.length > 1 && body.last() == bcc(body.dropLast(1))

    /** `M ID` 탐색용 호기 와일드카드 (FT-37). 호기 자리 2글자를 이 문자로 채운다. 코어 C2 와 맞출 상수는 여기 하나. */
    const val WILDCARD_AGV: Int = -1
    const val WILDCARD_TEXT: String = "**"

    /** 호기 2자리(10진 `00`~`99`, 또는 [WILDCARD_AGV] → `**`). */
    fun agv2(agvId: Int): String {
        if (agvId == WILDCARD_AGV) return WILDCARD_TEXT
        require(agvId in 0..99) { "호기 범위 밖: $agvId" }
        return agvId.toString().padStart(2, '0')
    }

    fun isPrintableAscii(text: String): Boolean = text.all { it.code in 0x20..0x7E }
}
