package kr.agv.cfgmanager.ui.io

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kr.agv.cfgmanager.AppContainer
import kr.agv.cfgmanager.core.agv.AgvLink
import kr.agv.cfgmanager.core.agv.LinkFailure
import kr.agv.cfgmanager.core.agv.LinkResult
import kr.agv.cfgmanager.core.bridge.BridgeChannelException
import kr.agv.cfgmanager.core.bridge.IBridgeChannel

/**
 * IO 화면 상태. 화면이 보이는 동안만 [start] ~ [stop] 으로 읽고, [stop] 에서 시험 출력을 전부 푼다.
 * [scope] 는 화면보다 오래 사는 범위 (이탈 해제 송신이 취소되지 않게).
 */
class IoViewModel(private val scope: CoroutineScope, call: MgmtCall) : ViewModel() {
    private val session = IoSession(call)
    val ui: StateFlow<IoUi> = session.ui
    private var loop: Job? = null

    fun start() {
        if (loop?.isActive == true) return
        loop = scope.launch { session.run() }
    }

    /** 읽기 중지 + 시험 해제. 화면 가림(ON_PAUSE) · 닫힘 때 부른다. */
    fun stop() {
        val running = loop
        loop = null
        scope.launch {
            running?.cancelAndJoin()
            withContext(NonCancellable) { session.leave() }
        }
    }

    fun selectTab(tab: IoTab) = session.selectTab(tab)
    fun enableTest() = session.enableTest()
    fun disableTest() { scope.launch { session.disableTest() } }
    fun toggle(cell: IoCell) { scope.launch { session.toggle(cell) } }

    override fun onCleared() = stop()
}

/**
 * 세션 독점 구간 안에서 `AgvLink` 로 보낸다. 채널이 바뀌면 링크를 새로 만든다 (MsgID 순번 초기화).
 * 연결이 없으면 채널 실패로 돌려준다.
 */
fun sessionMgmtCall(container: AppContainer, agvId: Int): MgmtCall {
    var link: AgvLink? = null
    var linked: IBridgeChannel? = null
    return { req ->
        try {
            container.session.withExclusive { ch ->
                if (linked !== ch) { link = AgvLink(ch, agvId); linked = ch }
                link!!.mgmt(req)
            }
        } catch (e: BridgeChannelException) {
            LinkResult.Fail(LinkFailure.Channel(e))
        }
    }
}
