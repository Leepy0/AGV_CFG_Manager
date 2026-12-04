package kr.agv.cfgmanager.update

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kr.agv.cfgmanager.core.update.AutoCheckSchedule
import kr.agv.cfgmanager.core.update.UpdateController
import kr.agv.cfgmanager.core.update.UpdateState

/**
 * 자동 확인과 업데이트 팝업의 열림 상태.
 * 팝업은 자동 확인이 새 버전을 찾았을 때만 열린다 (정보 화면의 수동 흐름은 팝업을 열지 않는다).
 * [나중에] 를 누른 버전은 앱이 살아 있는 동안 다시 띄우지 않는다.
 */
class UpdateAutoPrompt(
    private val controller: UpdateController,
    private val actions: UpdateActions,
    private val scope: CoroutineScope,
    private val enabled: () -> Boolean,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutableOpen = MutableStateFlow(false)
    val open: StateFlow<Boolean> = mutableOpen.asStateFlow()

    private var lastCheckMs = 0L
    private var laterCode = 0

    /** 앱이 앞으로 올 때마다 부른다. 설정이 꺼져 있거나 10분이 안 지났으면 아무것도 하지 않는다. */
    fun onResume() {
        val now = clock()
        if (!enabled() || !AutoCheckSchedule.due(lastCheckMs, now)) return
        lastCheckMs = now
        scope.launch {
            val state = controller.check(silent = true)
            if (state is UpdateState.Available && state.installableHere && state.release.installableInApp &&
                state.release.versionCode != laterCode
            ) {
                mutableOpen.value = true
            }
        }
    }

    /** [나중에]. 이 버전은 앱을 끌 때까지 다시 알리지 않는다. */
    fun later() {
        (controller.state.value as? UpdateState.Available)?.let { laterCode = it.release.versionCode }
        mutableOpen.value = false
    }

    /** 팝업만 닫는다. 받기는 그대로 둔다. */
    fun close() {
        mutableOpen.value = false
    }

    fun cancelDownload() {
        actions.cancelDownload()
        close()
    }
}
