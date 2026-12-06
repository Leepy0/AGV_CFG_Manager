package kr.agv.cfgmanager.core.agv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** 정본 벡터(`docs/vectors/aft_frames.txt` 사본)로 코덱을 검증한다. 다른 저장소 시험도 같은 문자열을 쓴다. */
class AgvVectorTest {
    private data class Vec(val bytes: List<Int>, val note: String) {
        /** STX · ETX 를 뺀 본문. */
        val body get() = bytes.drop(1).dropLast(1).map { it.toChar() }.joinToString("")
        val text get() = bytes.map { it.toChar() }.joinToString("")
    }

    private val vectors: Map<String, Vec> = run {
        val stream = checkNotNull(javaClass.getResourceAsStream("/aft_frames.txt")) { "벡터 파일 없음" }
        stream.bufferedReader(Charsets.UTF_8).readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .associate { line ->
                val cols = line.split('\t')
                val note = cols.getOrNull(2)?.removePrefix("#")?.trim().orEmpty()
                cols[0] to Vec(cols[1].trim().split(' ').map { it.toInt(16) }, note)
            }
    }

    private fun v(name: String) = checkNotNull(vectors[name]) { "벡터 없음: $name" }

    @Test
    fun `검사값 4건`() {
        assertEquals(4, vectors.keys.count { it.startsWith("CRC") || it.startsWith("BCC") })
        assertEquals(0xF4, AgvFrame.crc8(v("CRC8_123456789").text))
        assertEquals(0x29B1, AgvFrame.crc16(v("CRC16_123456789").text))
        assertEquals('8', AgvFrame.bcc(v("BCC_H").text))
        assertEquals('4', AgvFrame.bcc(v("BCC_12345678").text))
    }

    private fun joy(name: String, cmd: JoyCommand) {
        val vec = v(name)
        assertEquals(AgvFrame.STX.code, vec.bytes.first())
        assertEquals(AgvFrame.ETX.code, vec.bytes.last())
        assertEquals(vec.body, cmd.encode(7, vec.body[2]), name)
    }

    @Test
    fun `J 요청 인코드가 벡터와 같다`() {
        joy("J_REQ_ENTER", JoyCommand.Enter)
        joy("J_REQ_DRIVE_50_50", JoyCommand(JoySub.Drive, 50, 50))
        joy("J_REQ_DRIVE_M30_P30", JoyCommand(JoySub.Drive, -30, 30))
        joy("J_REQ_DRIVE_25_CLR", JoyCommand(JoySub.Drive, 25, 25, JoyCommand.FLAG_CLEAR_OBSTACLE))
        joy("J_REQ_STOP", JoyCommand.Stop)
        joy("J_REQ_EXIT", JoyCommand.Exit)
    }

    @Test
    fun `I E X S 는 값과 플래그를 넣어도 0 으로 고정`() {
        val e = JoyCommand(JoySub.Enter, 40, -40, 3).encode(7, '1')
        assertEquals(JoyCommand.Enter.encode(7, '1'), e)
        val s = JoyCommand(JoySub.Stop, 40, -40, 3).encode(7, '5')
        assertEquals(JoyCommand.Stop.encode(7, '5'), s)
    }

    @Test
    fun `J 요청 범위 밖은 거부`() {
        assertFailsWith<IllegalArgumentException> { JoyCommand(JoySub.Drive, 101, 0) }
        assertFailsWith<IllegalArgumentException> { JoyCommand(JoySub.Drive, 0, -101) }
        assertFailsWith<IllegalArgumentException> { JoyCommand(JoySub.Drive, 0, 0, 4) }
        assertFailsWith<IllegalArgumentException> { JoyCommand.Enter.encode(7, '0') }
        assertFailsWith<IllegalArgumentException> { JoyCommand.Enter.encode(100, '1') }
    }

    @Test
    fun `J 응답 디코드가 벡터와 같다`() {
        assertEquals(
            JoyReply('2', 7, JoyState.Run, 0, 75, 10, 12, 5),
            JoyReply.parse(v("J_RSP_RUN_75").body),
        )
        assertEquals(
            JoyReply('1', 7, JoyState.Run, 0, 0, 8, 9, 0),
            JoyReply.parse(v("J_RSP_ENTER_OK").body),
        )
        assertEquals(
            JoyReply('4', 7, JoyState.Blocked, 0, 0, 8, 9, 0),
            JoyReply.parse(v("J_RSP_BLOCKED").body),
        )
        assertEquals(
            JoyReply('1', 7, JoyState.NotRemote, 1, 0, 0, 0, 0),
            JoyReply.parse(v("J_RSP_REFUSE_RUNNING").body),
        )
    }

    @Test
    fun `깨진 J 응답은 null`() {
        val ok = v("J_RSP_RUN_75").body
        assertNotNull(JoyReply.parse(ok))
        assertNull(JoyReply.parse(ok.dropLast(1) + '6'), "BCC 변조")
        assertNull(JoyReply.parse(ok.drop(1)), "길이")
        assertNull(JoyReply.parse(ok.replaceRange(5, 6, "Z").let { it.dropLast(1) + AgvFrame.bcc(it.dropLast(1)) }), "상태 문자")
        assertNull(JoyReply.parse(ok.replaceRange(14, 15, "*").let { it.dropLast(1) + AgvFrame.bcc(it.dropLast(1)) }), "부호")
        assertNull(JoyReply.parse(ok.replaceRange(8, 9, "x").let { it.dropLast(1) + AgvFrame.bcc(it.dropLast(1)) }), "숫자")
    }

    @Test
    fun `M 요청 인코드가 벡터와 같다`() {
        assertEquals(v("M_PR_11_1").body, MgmtRequest.ParamRead(11, 1).encode(7, '1'))
        assertEquals(v("M_PW_1_50").body, MgmtRequest.ParamWrite(1, 50).encode(7, '2'))
    }

    @Test
    fun `와일드카드 ID 요청 응답 벡터와 ID 외 거부`() {
        assertEquals(v("M_ID_WILD").body, MgmtRequest.Id.encode(AgvFrame.WILDCARD_AGV, '1'))
        assertEquals(MgmtFrame('1', AgvFrame.WILDCARD_AGV, "ID", emptyList()), MgmtCodec.decode(v("M_ID_WILD").body))
        val rsp = checkNotNull(MgmtCodec.decode(v("M_Id_07").body))
        assertEquals(MgmtFrame('1', 7, "Id", listOf(0, 68, 1, 1, 0, 0, 0x8F, 0, 16, 7)), rsp)
        assertFailsWith<IllegalArgumentException> { MgmtRequest.Status.encode(AgvFrame.WILDCARD_AGV, '1') }
        assertFailsWith<IllegalArgumentException> { MgmtRequest.ParamRead(1, 1).encode(AgvFrame.WILDCARD_AGV, '1') }
    }

    @Test
    fun `M 응답 디코드가 벡터와 같다`() {
        val pr = checkNotNull(MgmtCodec.decode(v("M_Pr_30").body))
        assertEquals(MgmtFrame('1', 7, "Pr", listOf(0x00, 0x1E)), pr)
        assertEquals(MgmtReply.ParamValues(listOf(30)), MgmtReply.from(pr))
        val pw = checkNotNull(MgmtCodec.decode(v("M_Pw_OK_50").body))
        assertEquals(MgmtReply.ParamWritten(0, 50), MgmtReply.from(pw))
        // 요청 프레임도 같은 틀로 해석된다
        assertEquals(MgmtFrame('1', 7, "PR", listOf(11, 1)), MgmtCodec.decode(v("M_PR_11_1").body))
    }

    @Test
    fun `음수는 2의 보수`() {
        val body = MgmtCodec.encode(7, '3', "Pr", MgmtRequest.word(-5))
        val frame = checkNotNull(MgmtCodec.decode(body))
        assertEquals(MgmtReply.ParamValues(listOf(-5)), MgmtReply.from(frame))
        assertEquals(listOf(0xFF, 0xFB), MgmtRequest.ParamWrite(2, -5).payload().drop(1))
    }

    private fun fixBcc(s: String) = s.dropLast(1) + AgvFrame.bcc(s.dropLast(1))

    @Test
    fun `깨진 M 프레임은 null`() {
        val ok = v("M_PW_1_50").body
        assertNotNull(MgmtCodec.decode(ok))
        assertNull(MgmtCodec.decode(ok.dropLast(1) + '0'), "BCC")
        assertNull(MgmtCodec.decode(fixBcc(ok.replaceRange(9, 10, "1"))), "페이로드 변조는 CRC16 에 걸림")
        assertNull(MgmtCodec.decode(fixBcc(ok.replaceRange(15, 16, "a"))), "CRC 소문자 16진")
        assertNull(MgmtCodec.decode(fixBcc(ok.replaceRange(7, 9, "04"))), "LEN 불일치")
        assertNull(MgmtCodec.decode(ok.dropLast(2)), "공백 없음")
    }

    @Test
    fun `M LEN 상한 0x20 과 초과`() {
        val max = MgmtCodec.encode(7, '1', "Pr", List(32) { it })
        assertEquals(MgmtCodec.BODY_MAX, max.length)
        assertNotNull(MgmtCodec.decode(max))
        assertFailsWith<IllegalArgumentException> { MgmtCodec.encode(7, '1', "Pr", List(33) { 0 }) }
        // 33바이트짜리를 손으로 만들어도 해석 거부
        val head = "M0107Pr21" + "00".repeat(33)
        val crc = head + AgvFrame.hex(AgvFrame.crc16(head), 4) + " "
        assertNull(MgmtCodec.decode(crc + AgvFrame.bcc(crc)))
    }

    @Test
    fun `LEN 0 요청 길이는 15자`() {
        assertEquals(MgmtCodec.BODY_MIN, MgmtRequest.Id.encode(7, '1').length)
    }

    @Test
    fun `상태 29바이트 디코드`() {
        val p = listOf(
            3, 0x41, 7, 0x00, 0x4B, 30,
            0, 1, 0, 2, 0, 3, 0x00, 12, 0x00, 99,
            0x01, 0x2C, 85, 0x00, 40,
            0, 1, 0, 2, 0, 3, 0, 4,
        )
        assertEquals(29, p.size)
        val reply = MgmtReply.from(checkNotNull(MgmtCodec.decode(MgmtCodec.encode(7, '4', "St", p))))
        assertEquals(
            MgmtReply.Status(3, 0x41, 7, 75, 30, 1, 2, 3, 12, 99, 300, 85, 40, listOf(1, 2, 3, 4)),
            reply,
        )
    }

    @Test
    fun `응답 종류 짝과 거부`() {
        assertEquals(true, MgmtReply.answers("PR", "Pr"))
        assertEquals(false, MgmtReply.answers("PR", "Pw"))
        assertEquals(true, MgmtReply.answers("PR", "NG"))
        val ng = MgmtReply.from(checkNotNull(MgmtCodec.decode(MgmtCodec.encode(7, '5', "NG", listOf('P'.code, 'W'.code, 4)))))
        assertEquals(MgmtReply.Ng("PW", 4), ng)
        assertNull(MgmtReply.from(MgmtFrame('1', 7, "Pr", listOf(0, 1, 2))), "홀수 길이")
        assertNull(MgmtReply.from(MgmtFrame('1', 7, "Zz", emptyList())), "미정의")
    }
}
