package kr.agv.cfgmanager.ui.tune

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kr.agv.cfgmanager.AppContainer
import kr.agv.cfgmanager.core.agv.AgvLink
import kr.agv.cfgmanager.core.agv.LinkFailure
import kr.agv.cfgmanager.core.agv.LinkResult
import kr.agv.cfgmanager.core.bridge.BridgeChannelException

/** 표시 폴링 주기 (FT-44, 벤치 실측 뒤 조정). */
const val TUNE_POLL_MS = 200L

class TuneViewModel(link: TuneLink) : ViewModel() {
    private val model = TuneModel(link)
    val ui = model.ui

    init {
        viewModelScope.launch {
            while (isActive) {
                delay(TUNE_POLL_MS)
                model.poll()
            }
        }
    }

    fun enter() { viewModelScope.launch { model.enter() } }
    fun key(key: Int) { viewModelScope.launch { model.key(key) } }
    fun stop() { viewModelScope.launch { model.stop() } }
    fun reboot() { viewModelScope.launch { model.reboot() } }
    fun clearNotice() = model.clearNotice()

    companion object {
        /** 세션 잠금 안에서 명령 한 번씩. 연결이 없으면 채널 오류로 돌려준다. */
        fun sessionLink(container: AppContainer, agvId: Int) = TuneLink { req ->
            try {
                container.session.withExclusive { AgvLink(it, agvId).mgmt(req) }
            } catch (e: BridgeChannelException) {
                LinkResult.Fail(LinkFailure.Channel(e))
            }
        }
    }
}
