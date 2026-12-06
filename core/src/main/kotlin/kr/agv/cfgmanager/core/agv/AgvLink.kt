package kr.agv.cfgmanager.core.agv

import kr.agv.cfgmanager.core.bridge.BridgeChannelException
import kr.agv.cfgmanager.core.bridge.BridgeCommands
import kr.agv.cfgmanager.core.bridge.IBridgeChannel
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** `agv` 통과 명령이 실패한 이유 (계획서 4.2절). */
sealed interface LinkFailure {
    /** 브리지가 `agv` 를 모름 (`unknown command 'agv'`, 브리지 0.9.1 이하). */
    data object Unsupported : LinkFailure

    /** DSP 응답 없음 (`E timeout`). */
    data object DspTimeout : LinkFailure

    /** 메인보드 굽기 · 스테이징 · 원시 모드 (`E busy`). */
    data object Busy : LinkFailure

    /** 브리지 거부: `type` · `len` · `txfull` · `local_only`. */
    data class Rejected(val reason: String) : LinkFailure

    /** BLE · USB 채널 오류 (시간 초과 · 끊김 · 미연결). */
    data class Channel(val error: BridgeChannelException) : LinkFailure

    /** 해석 못 한 응답, 검사 실패, 요청과 짝이 안 맞는 응답. */
    data class BadReply(val text: String) : LinkFailure
}

sealed interface LinkResult<out T> {
    data class Ok<T>(val value: T) : LinkResult<T>
    data class Fail(val failure: LinkFailure) : LinkResult<Nothing>
}

/**
 * 브리지 `agv <본문>` 통과 명령으로 메인보드와 주고받는다. 한 번에 하나씩 호출해야 한다
 * (채널이 명령 하나씩 처리하고, MsgID 짝을 요청마다 확인한다). [agvId] 는 `ID_` 변경 뒤 갱신한다.
 */
class AgvLink(
    private val channel: IBridgeChannel,
    var agvId: Int,
    private val joyTimeout: Duration = 500.milliseconds,
    private val mgmtTimeout: Duration = 2.seconds,
) {
    private var msgId = 'F' // 첫 요청이 `1` 이 되게 한다

    suspend fun joy(cmd: JoyCommand): LinkResult<JoyReply> {
        val id = nextId()
        return exchange(cmd.encode(agvId, id), joyTimeout) { body ->
            JoyReply.parse(body)?.takeIf { it.msgId == id }
        }
    }

    suspend fun mgmt(req: MgmtRequest): LinkResult<MgmtReply> {
        val id = nextId()
        return exchange(req.encode(agvId, id), mgmtTimeout) { body ->
            val frame = MgmtCodec.decode(body)
            if (frame == null || frame.msgId != id || !MgmtReply.answers(req.cmd, frame.cmd)) null
            else MgmtReply.from(frame)
        }
    }

    /** 조종 중 연결 우선순위 (BLE 만). */
    fun fastLink(on: Boolean) = channel.setFastLink(on)

    private fun nextId(): Char = AgvFrame.nextMsgId(msgId).also { msgId = it }

    private suspend fun <T> exchange(body: String, timeout: Duration, parse: (String) -> T?): LinkResult<T> {
        val text = try {
            channel.exec(BridgeCommands.agv(body), timeout)
        } catch (e: BridgeChannelException) {
            return LinkResult.Fail(LinkFailure.Channel(e))
        }
        val line = text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        val failure = when {
            line.startsWith("unknown command") -> LinkFailure.Unsupported
            line == "E timeout" -> LinkFailure.DspTimeout
            line == "E busy" -> LinkFailure.Busy
            line.startsWith("E ") -> LinkFailure.Rejected(line.removePrefix("E "))
            line.startsWith("R ") -> return parse(line.removePrefix("R "))
                ?.let { LinkResult.Ok(it) } ?: LinkResult.Fail(LinkFailure.BadReply(line))
            else -> LinkFailure.BadReply(line)
        }
        return LinkResult.Fail(failure)
    }
}
