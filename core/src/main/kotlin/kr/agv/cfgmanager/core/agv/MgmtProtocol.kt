package kr.agv.cfgmanager.core.agv

/** `M` 프레임 해석 결과: STX · ETX 를 뺀 본문에서 검사를 통과한 값. [payload] = 바이트 0~255. */
data class MgmtFrame(val msgId: Char, val agvId: Int, val cmd: String, val payload: List<Int>)

/**
 * `M` 프레임 (계획서 4.6절): `M PAN MSG AGV(2) CMD(2) LEN(2) PAYLOAD(LEN×2) CRC16(4) ' ' BCC`.
 * 2바이트 값은 상위 바이트 먼저, 부호 있는 값은 2의 보수.
 */
object MgmtCodec {
    const val PAYLOAD_MAX = 0x20
    const val BODY_MIN = 15
    const val BODY_MAX = BODY_MIN + 2 * PAYLOAD_MAX

    fun encode(agvId: Int, msgId: Char, cmd: String, payload: List<Int>): String {
        require(AgvFrame.isMsgId(msgId)) { "MsgID 아님: $msgId" }
        require(cmd.length == 2 && cmd.all { it.code in 0x21..0x7E }) { "CMD 형식 아님: $cmd" }
        require(payload.size <= PAYLOAD_MAX && payload.all { it in 0..255 }) { "페이로드 범위 밖" }
        require(agvId != AgvFrame.WILDCARD_AGV || cmd == "ID") { "와일드카드는 ID 만: $cmd" }
        val head = "M0$msgId${AgvFrame.agv2(agvId)}$cmd${AgvFrame.hex(payload.size, 2)}" +
            payload.joinToString("") { AgvFrame.hex(it, 2) }
        val withCrc = "$head${AgvFrame.hex(AgvFrame.crc16(head), 4)} "
        return withCrc + AgvFrame.bcc(withCrc)
    }

    /** 길이 · BCC · CRC16 · 16진 자리를 모두 검사한다. 하나라도 어긋나면 null. */
    fun decode(body: String): MgmtFrame? {
        if (body.length !in BODY_MIN..BODY_MAX || body[0] != 'M' || !AgvFrame.isPrintableAscii(body)) return null
        if (!AgvFrame.bccOk(body) || !AgvFrame.isMsgId(body[2])) return null
        val len = hex(body.substring(7, 9)) ?: return null
        if (len > PAYLOAD_MAX || body.length != BODY_MIN + 2 * len || body[body.length - 2] != ' ') return null
        val crcAt = 9 + 2 * len
        val crc = hex(body.substring(crcAt, crcAt + 4)) ?: return null
        if (crc != AgvFrame.crc16(body.substring(0, crcAt))) return null
        val agvText = body.substring(3, 5)
        val agv = if (agvText == AgvFrame.WILDCARD_TEXT) AgvFrame.WILDCARD_AGV else agvText.toIntOrNull() ?: return null
        val payload = (0 until len).map { hex(body.substring(9 + 2 * it, 11 + 2 * it)) ?: return null }
        return MgmtFrame(body[2], agv, body.substring(5, 7), payload)
    }

    /** 대문자 16진만 받는다 (규격). */
    private fun hex(s: String): Int? = if (s.all { it in '0'..'9' || it in 'A'..'F' }) s.toInt(16) else null
}

/** 요청 (앱 → DSP). 명령 표는 계획서 4.6절. */
sealed interface MgmtRequest {
    val cmd: String
    fun payload(): List<Int> = emptyList()
    fun encode(agvId: Int, msgId: Char): String = MgmtCodec.encode(agvId, msgId, cmd, payload())

    data object Id : MgmtRequest { override val cmd = "ID" }
    data object Status : MgmtRequest { override val cmd = "ST" }
    data object Io : MgmtRequest { override val cmd = "IO" }
    data object TuneEnter : MgmtRequest { override val cmd = "TA" }
    data object TuneDisplay : MgmtRequest { override val cmd = "TX" }

    data class Groups(val group: Int, val includeHidden: Boolean) : MgmtRequest {
        init { require(group in 1..5) }
        override val cmd get() = "PG"
        override fun payload() = listOf(group, if (includeHidden) 1 else 0)
    }

    data class ParamInfo(val index: Int) : MgmtRequest {
        init { require(index in 0..255) }
        override val cmd get() = "PI"
        override fun payload() = listOf(index)
    }

    data class ParamRead(val start: Int, val count: Int) : MgmtRequest {
        init { require(start in 0..255 && count in 1..15) }
        override val cmd get() = "PR"
        override fun payload() = listOf(start, count)
    }

    data class ParamWrite(val index: Int, val value: Int) : MgmtRequest {
        init { require(index in 0..255 && value in Short.MIN_VALUE..Short.MAX_VALUE) }
        override val cmd get() = "PW"
        override fun payload() = listOf(index) + word(value)
    }

    /** 출력 시험. [output] 0~24 또는 [MELODY], [value] 0 · 1, [holdTicks] 100 ms 단위 (1~100, 코어는 0 을 거부). */
    data class OutputForce(val output: Int, val value: Int, val holdTicks: Int) : MgmtRequest {
        init { require((output in 0..24 || output == MELODY) && value in 0..1 && holdTicks in 1..100) }
        override val cmd get() = "OF"
        override fun payload() = listOf(output, value, holdTicks)
    }

    /** 시험 해제. [output] [ALL] = 전부. */
    data class OutputClear(val output: Int = ALL) : MgmtRequest {
        init { require(output in 0..255) }
        override val cmd get() = "OC"
        override fun payload() = listOf(output)
    }

    /** 스위치: [START] · [STOP] · [CLEAR_ERROR]. */
    data class Switch(val which: Int) : MgmtRequest {
        init { require(which in 1..3) }
        override val cmd get() = "SW"
        override fun payload() = listOf(which)
    }

    data class TuneKey(val key: Int) : MgmtRequest {
        init { require(key in 0..255) }
        override val cmd get() = "TK"
        override fun payload() = listOf(key)
    }

    data object Reboot : MgmtRequest {
        override val cmd = "RB"
        override fun payload() = listOf(0xA5)
    }

    companion object {
        const val MELODY = 0x40
        const val ALL = 0xFF
        const val START = 1
        const val STOP = 2
        const val CLEAR_ERROR = 3
        const val TUNE_KEY_START = 0x40

        internal fun word(v: Int): List<Int> = listOf((v shr 8) and 0xFF, v and 0xFF)
    }
}

/** 응답 (DSP → 앱). 결과 바이트는 0 = 성공, 그 밖의 값은 DSP 사유. */
sealed interface MgmtReply {
    data class Id(
        val coreVersion: String, val specVersion: Int, val imageKind: Int, val vNum: Int,
        val profile: Int, val guideCells: Int, val agvId: Int,
    ) : MgmtReply

    /** 계획서 4.7절 29바이트. */
    data class Status(
        val mode: Int, val flags: Int, val step: Int, val speed10: Int, val setSpeed: Int,
        val systemErr: Int, val stopErr: Int, val actionErr: Int, val station: Int, val tagCount: Int,
        val batteryDv: Int, val batteryPercent: Int, val stopCm: Int, val recentTags: List<Int>,
    ) : MgmtReply

    data class Groups(val numbers: List<Int>) : MgmtReply

    data class ParamInfo(
        val name: String, val digits: Int, val min: Int, val max: Int, val default: Int, val value: Int, val flags: Int,
    ) : MgmtReply {
        val readOnly get() = flags and 1 != 0
        val perDigitLimit get() = flags and 2 != 0
    }

    data class ParamValues(val values: List<Int>) : MgmtReply
    data class ParamWritten(val result: Int, val value: Int) : MgmtReply

    data class Io(
        val inputs: Long, val ampOverload: Int, val outputs: Long, val melody: Int, val forceMask: Long, val extBoard: Int,
    ) : MgmtReply

    /** `OF` `OC` `SW` `TA` `TK` `RB` 응답. */
    data class Result(val cmd: String, val code: Int) : MgmtReply

    data class TuneText(val text: String, val dots: Int, val blink: Int, val state: Int, val menu: Int) : MgmtReply

    /** 거부: [requestCmd] 요청에 사유 [reason] (`mgmt.h MGMT_NG_*`). */
    data class Ng(val requestCmd: String, val reason: Int) : MgmtReply

    companion object {
        /** 응답 CMD 는 요청 CMD 의 둘째 글자만 소문자 (거부는 `NG`). 알 수 없거나 길이가 안 맞으면 null. */
        fun from(frame: MgmtFrame): MgmtReply? {
            val p = Reader(frame.payload)
            val r = try { decode(frame.cmd, p) } catch (_: NoSuchElementException) { null }
            return r?.takeIf { p.left == 0 }
        }

        /** 응답 CMD 가 [requestCmd] 의 짝인가. 거부(`NG`)는 모든 요청의 짝. */
        fun answers(requestCmd: String, replyCmd: String): Boolean =
            replyCmd == "NG" || replyCmd == requestCmd.take(1) + requestCmd.drop(1).lowercase()

        private fun decode(cmd: String, p: Reader): MgmtReply? = when (cmd) {
            "NG" -> Ng(p.u8().toChar().toString() + p.u8().toChar(), p.u8())
            "Id" -> Id("${p.u8()}.${p.u8()}.${p.u8()}", p.u8(), p.u8(), p.u16(), p.u8(), p.u8(), p.u8())
            "St" -> Status(
                p.u8(), p.u8(), p.u8(), p.u16(), p.u8(), p.u16(), p.u16(), p.u16(), p.u16(), p.u16(),
                p.u16(), p.u8(), p.u16(), List(4) { p.u16() },
            )
            "Pg" -> Groups(List(p.u8()) { p.u8() })
            "Pi" -> ParamInfo(p.ascii(3), p.u8(), p.s16(), p.s16(), p.s16(), p.s16(), p.u8())
            "Pr" -> ParamValues(List(p.left / 2) { p.s16() })
            "Pw" -> ParamWritten(p.u8(), p.s16())
            "Io" -> Io(p.u32(), p.u8(), p.u32(), p.u8(), p.u32(), p.u8())
            "Of", "Oc", "Sw", "Ta", "Tk", "Rb" -> Result(cmd.uppercase(), p.u8())
            "Tx" -> TuneText(p.ascii(5), p.u8(), p.u8(), p.u8(), p.u16())
            else -> null
        }
    }

    private class Reader(private val bytes: List<Int>) {
        private var i = 0
        val left get() = bytes.size - i
        fun u8(): Int = bytes.getOrNull(i++) ?: throw NoSuchElementException()
        fun u16(): Int = (u8() shl 8) or u8()
        fun s16(): Int = u16().toShort().toInt()
        fun u32(): Long = (u16().toLong() shl 16) or u16().toLong()
        fun ascii(n: Int): String = buildString { repeat(n) { append(u8().toChar()) } }
    }
}
