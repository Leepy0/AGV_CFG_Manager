package kr.agv.cfgmanager.agv

import kr.agv.cfgmanager.core.agv.AgvFrame
import kr.agv.cfgmanager.core.agv.AgvLink
import kr.agv.cfgmanager.core.agv.LinkFailure
import kr.agv.cfgmanager.core.agv.LinkResult
import kr.agv.cfgmanager.core.agv.MgmtReply
import kr.agv.cfgmanager.core.agv.MgmtRequest
import kr.agv.cfgmanager.core.bridge.BridgeChannelException
import kr.agv.cfgmanager.core.bridge.IBridgeChannel
import kr.agv.cfgmanager.session.BridgeSession

/**
 * 메인보드 `M` 명령 한 번씩 (차량 탭 · IO · 튜닝 공용).
 * - 세션 [BridgeSession.exchange]: 잠금만, 작업 중 표시 없음
 * - 링크는 채널당 하나 (MsgID 순번 이어감 → 응답 짝 검사 유효)
 * - [agvNow] 기본 호기 (`ID_` 변경 반영), 없으면 1
 */
class MgmtPort(private val session: BridgeSession, private val agvNow: () -> Int?) {
    private var link: Pair<IBridgeChannel, AgvLink>? = null

    suspend fun call(req: MgmtRequest, agv: Int = agvNow() ?: 1): LinkResult<MgmtReply> = try {
        session.exchange { channel ->
            val l = link?.takeIf { it.first === channel }?.second ?: AgvLink(channel, agv).also { link = channel to it }
            l.agvId = agv
            l.mgmt(req)
        }
    } catch (e: BridgeChannelException) {
        LinkResult.Fail(LinkFailure.Channel(e))
    }

    /** 차량 탭: 긴 작업(적용 · 초기화 · 원본 받기 · 조종) 중이면 `작업 중`. 정지만 잠금을 기다려 반드시 보낸다. */
    suspend fun vehicle(req: MgmtRequest): LinkResult<MgmtReply> =
        if (session.busy && req != STOP) LinkResult.Fail(LinkFailure.Busy) else call(req)

    /** `M ID` 호기 와일드카드로 실제 메인보드 호기 (FT-37). 응답 없으면 null. */
    suspend fun probeAgv(): Int? =
        ((call(MgmtRequest.Id, AgvFrame.WILDCARD_AGV) as? LinkResult.Ok)?.value as? MgmtReply.Id)?.agvId

    private companion object {
        val STOP = MgmtRequest.Switch(MgmtRequest.STOP)
    }
}
