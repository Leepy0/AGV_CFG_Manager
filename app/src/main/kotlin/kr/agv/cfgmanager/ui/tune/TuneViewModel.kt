package kr.agv.cfgmanager.ui.tune

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kr.agv.cfgmanager.AppContainer

/** 표시 폴링 주기 (FT-44, 벤치 실측 뒤 조정). */
const val TUNE_POLL_MS = 200L

/**
 * 튜닝 화면 상태. 표시 폴링은 화면이 보이는 동안만 ([resume] ~ [pause]):
 * 백그라운드면 `TX` 가 끊겨 코어 2 s 끊김 정지(FT-41)가 동작한다.
 */
class TuneViewModel(link: TuneLink) : ViewModel() {
    private val model = TuneModel(link)
    val ui = model.ui
    private var polling: Job? = null

    fun resume() {
        if (polling?.isActive == true) return
        polling = viewModelScope.launch {
            while (isActive) {
                delay(TUNE_POLL_MS)
                model.poll()
            }
        }
    }

    fun pause() {
        polling?.cancel()
        polling = null
    }

    fun enter() { viewModelScope.launch { model.enter() } }
    fun key(key: Int) { viewModelScope.launch { model.key(key) } }
    fun stop() { viewModelScope.launch { model.stop() } }
    fun reboot() { viewModelScope.launch { model.reboot() } }
    fun clearNotice() = model.clearNotice()

    companion object {
        /** 세션 잠금 안에서 명령 한 번씩 (공용 링크, MsgID 이어감). 연결이 없으면 채널 오류. */
        fun sessionLink(container: AppContainer, agvId: Int) = TuneLink { req -> container.mgmt.call(req, agvId) }
    }
}
