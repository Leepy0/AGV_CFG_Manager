package kr.agv.cfgmanager.core.agv

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import kr.agv.cfgmanager.core.bridge.BridgeChannelException
import kr.agv.cfgmanager.core.bridge.BridgeCommands
import kr.agv.cfgmanager.core.bridge.ChannelKind
import kr.agv.cfgmanager.core.bridge.ChannelState
import kr.agv.cfgmanager.core.bridge.IBridgeChannel
import kr.agv.cfgmanager.core.bridge.ReplyRule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.time.Duration

class AgvLinkTest {
    /** 보낸 줄을 기록하고 [answer] 가 만든 텍스트를 돌려준다. */
    private class StubChannel(val answer: (String) -> String) : IBridgeChannel {
        val sent = mutableListOf<String>()
        override val kind = ChannelKind.Fake
        override val state: StateFlow<ChannelState> = MutableStateFlow(ChannelState.Disconnected)
        override val raw: SharedFlow<String> = MutableSharedFlow()
        override suspend fun exec(line: String, timeout: Duration): String { sent += line; return answer(line) }
        override suspend fun execThenDisconnect(line: String): String = exec(line, timeout = Duration.ZERO)
        override suspend fun waitReady(timeout: Duration) = true
        override suspend fun disconnect() = Unit
    }

    private fun bodyOf(line: String) = line.removePrefix("agv ")

    /** 요청 본문의 MsgID 로 상태 R 응답을 만든다. */
    private fun runReply(line: String): String {
        val id = bodyOf(line)[2]
        val head = "J0${id}07R00751012+05"
        return "R ${head + AgvFrame.bcc(head)}\n>\n"
    }

    @Test
    fun `J 왕복 - agv 줄로 보내고 R 줄을 해석`() = runTest {
        val ch = StubChannel(::runReply)
        val link = AgvLink(ch, 7)
        val r = link.joy(JoyCommand(JoySub.Drive, 50, 50))
        assertEquals(1, ch.sent.size)
        assertEquals("agv J0107D+050+0500", ch.sent[0].take(19))
        val ok = assertIs<LinkResult.Ok<JoyReply>>(r)
        assertEquals(JoyState.Run, ok.value.state)
        assertEquals(75, ok.value.speed10)
    }

    @Test
    fun `MsgID 는 1 부터 F 까지 돌고 다시 1`() = runTest {
        val ch = StubChannel(::runReply)
        val link = AgvLink(ch, 7)
        repeat(16) { link.joy(JoyCommand.Stop) }
        assertEquals("123456789ABCDEF1", ch.sent.map { bodyOf(it)[2] }.joinToString(""))
    }

    @Test
    fun `M 왕복`() = runTest {
        val ch = StubChannel { line ->
            val id = bodyOf(line)[2]
            "R " + MgmtCodec.encode(7, id, "Pr", MgmtRequest.word(30)) + "\n>\n"
        }
        val r = AgvLink(ch, 7).mgmt(MgmtRequest.ParamRead(11, 1))
        assertEquals(MgmtReply.ParamValues(listOf(30)), assertIs<LinkResult.Ok<MgmtReply>>(r).value)
    }

    @Test
    fun `M 거부 응답은 성공 결과 안의 Ng`() = runTest {
        val ch = StubChannel { line ->
            "R " + MgmtCodec.encode(7, bodyOf(line)[2], "NG", listOf('P'.code, 'W'.code, 1)) + "\n"
        }
        val r = AgvLink(ch, 7).mgmt(MgmtRequest.ParamWrite(1, 50))
        assertEquals(MgmtReply.Ng("PW", 1), assertIs<LinkResult.Ok<MgmtReply>>(r).value)
    }

    private fun failure(r: LinkResult<*>) = assertIs<LinkResult.Fail>(r).failure

    @Test
    fun `미지원 브리지`() = runTest {
        val ch = StubChannel { "unknown command 'agv' - type help\r\n" }
        assertEquals(LinkFailure.Unsupported, failure(AgvLink(ch, 7).joy(JoyCommand.Stop)))
    }

    @Test
    fun `브리지 오류 줄 구분`() = runTest {
        suspend fun f(text: String) = failure(AgvLink(StubChannel { text }, 7).joy(JoyCommand.Stop))
        assertEquals(LinkFailure.DspTimeout, f("E timeout\n>\n"))
        assertEquals(LinkFailure.Busy, f("E busy\n"))
        assertEquals(LinkFailure.Rejected("local_only"), f("E local_only\n"))
        assertEquals(LinkFailure.Rejected("txfull"), f("E txfull\n"))
        assertIs<LinkFailure.BadReply>(f("뭔가 이상\n"))
        assertIs<LinkFailure.BadReply>(f(""))
    }

    @Test
    fun `짝이 안 맞거나 깨진 응답은 BadReply`() = runTest {
        // 이전 요청 MsgID(9) 의 늦은 응답
        val late = StubChannel { "R " + "J0907R00000000+00".let { it + AgvFrame.bcc(it) } + "\n" }
        assertIs<LinkFailure.BadReply>(failure(AgvLink(late, 7).joy(JoyCommand.Stop)))
        // J 요청에 M 응답
        val wrongKind = StubChannel { line -> "R " + MgmtCodec.encode(7, bodyOf(line)[2], "Pr", MgmtRequest.word(1)) + "\n" }
        assertIs<LinkFailure.BadReply>(failure(AgvLink(wrongKind, 7).joy(JoyCommand.Stop)))
        // PR 요청에 Pw 응답
        val wrongCmd = StubChannel { line -> "R " + MgmtCodec.encode(7, bodyOf(line)[2], "Pw", listOf(0, 0, 1)) + "\n" }
        assertIs<LinkFailure.BadReply>(failure(AgvLink(wrongCmd, 7).mgmt(MgmtRequest.ParamRead(1, 1))))
    }

    @Test
    fun `채널 오류`() = runTest {
        val ch = StubChannel { throw BridgeChannelException.Disconnected() }
        assertIs<LinkFailure.Channel>(failure(AgvLink(ch, 7).joy(JoyCommand.Stop)))
    }

    @Test
    fun `agv 줄 검사와 응답 규칙`() {
        assertEquals("agv J0107E000000000270", BridgeCommands.agv("J0107E000000000270"))
        assertFailsWith<IllegalArgumentException> { BridgeCommands.agv("E0107E000000000270") }
        assertFailsWith<IllegalArgumentException> { BridgeCommands.agv("J0107") }
        assertFailsWith<IllegalArgumentException> { BridgeCommands.agv("J" + "0".repeat(79)) }
        assertFailsWith<IllegalArgumentException> { BridgeCommands.agv("J0107E00000000\n270") }
        assertEquals(ReplyRule.SingleLine, ReplyRule.forCommand("agv J0107E000000000270", ChannelKind.Ble))
        assertEquals(ReplyRule.Prompt, ReplyRule.forCommand("agv J0107E000000000270", ChannelKind.UsbSerial))
    }
}
