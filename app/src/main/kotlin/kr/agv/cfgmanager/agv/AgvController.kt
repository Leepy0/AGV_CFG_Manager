package kr.agv.cfgmanager.agv

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kr.agv.cfgmanager.core.agv.AgvErrors
import kr.agv.cfgmanager.core.agv.CoreGate
import kr.agv.cfgmanager.core.agv.FeatureGate
import kr.agv.cfgmanager.core.agv.LinkFailure
import kr.agv.cfgmanager.core.agv.LinkResult
import kr.agv.cfgmanager.core.agv.MgmtReply
import kr.agv.cfgmanager.core.agv.MgmtRequest
import kr.agv.cfgmanager.ui.vehicle.TagStamp
import kr.agv.cfgmanager.ui.vehicle.VehicleModel

data class VehicleState(
    val status: MgmtReply.Status? = null,
    val tags: List<TagStamp> = emptyList(),
    /** `ST` 응답 없음 2회 연속 (계획서 4.9절). */
    val lost: Boolean = false,
    /** `ST` 왕복 시간 이동 평균 (ms). */
    val rttMs: Int? = null,
    val busy: Boolean = false,
    /** 직전 명령 실패 사유 (단어). */
    val notice: String? = null,
    /** 메인보드 코어 확인 (`M ID`). [CoreGate.Ok] 일 때만 폴링 · 차량 기능을 쓴다. */
    val gate: CoreGate = CoreGate.Checking,
)

/**
 * 차량 상태 · 스위치 (계획서 F3). 보이기 시작하면 `ID` 로 코어 버전을 확인하고(F8), 통과하면 `ST` 를
 * 화면이 보이는 동안만 [pollMs] 주기로 읽는다 (FT-44).
 * [exchange] 는 세션 잠금을 거쳐 한 번에 하나씩 보내는 함수 (컨테이너가 연결).
 */
class AgvController(
    private val scope: CoroutineScope,
    private val exchange: suspend (MgmtRequest) -> LinkResult<MgmtReply>,
    private val clock: () -> Long = System::currentTimeMillis,
    private val pollMs: Long = 1000,
    /** `M ID` 와일드카드로 실제 호기를 찾아 채택 (FT-37). 못 찾으면 null. */
    private val probeAgv: suspend () -> Int? = { null },
    /** 연결 보드 열쇠 (주소). 바뀌면 이전 차량 상태 · 태그를 지운다. */
    private val boardKey: () -> Any? = { null },
) {
    private val flow = MutableStateFlow(VehicleState())
    val state: StateFlow<VehicleState> = flow.asStateFlow()

    private var job: Job? = null
    private var misses = 0
    private var shownKey: Any? = null

    fun setVisible(visible: Boolean) {
        if (!visible) {
            job?.cancel()
            job = null
            return
        }
        if (job?.isActive == true) return
        val key = boardKey()
        if (key != shownKey) {
            shownKey = key
            flow.update { VehicleState() }
        }
        flow.update { it.copy(notice = null, gate = CoreGate.Checking) }
        misses = 0
        job = scope.launch {
            val gate = identify()
            flow.update { it.copy(gate = gate) }
            if (gate !is CoreGate.Ok) return@launch // 구버전 · 응답 없음: 폴링 없이 [retry] 를 기다린다
            while (isActive) {
                poll()
                delay(pollMs)
            }
        }
    }

    /** `다시 읽기`: 코어 확인부터 다시. */
    fun retry() {
        job?.cancel()
        job = null
        setVisible(true)
    }

    /**
     * 코어 확인. 작업 중(원본 받기 · 굽기)이면 [CoreGate.Busy] 로 두고 [pollMs] 마다 다시,
     * 짝 안 맞는 응답(앞 명령의 늦은 응답)은 한 번 더, 응답 없음은 호기 탐색 한 번 뒤 다시.
     */
    private suspend fun identify(): CoreGate {
        var badLeft = 1
        var probed = false
        while (true) {
            when (val r = exchange(MgmtRequest.Id)) {
                is LinkResult.Ok -> {
                    val id = r.value as? MgmtReply.Id
                    if (id != null) return FeatureGate.core(id)
                    if (badLeft-- <= 0) return CoreGate.NoReply
                }
                is LinkResult.Fail -> when (r.failure) {
                    LinkFailure.Busy -> {
                        flow.update { it.copy(gate = CoreGate.Busy) }
                        delay(pollMs)
                    }
                    is LinkFailure.BadReply -> if (badLeft-- <= 0) return CoreGate.NoReply
                    else -> {
                        if (probed || probeAgv() == null) return CoreGate.NoReply
                        probed = true
                    }
                }
            }
        }
    }

    fun start() = send(MgmtRequest.Switch(MgmtRequest.START))
    fun stop() = send(MgmtRequest.Switch(MgmtRequest.STOP))
    fun clearError() = send(MgmtRequest.Switch(MgmtRequest.CLEAR_ERROR))

    /** 메인보드 재부팅 (`RB`, 기능 메뉴 · 확인 팝업 뒤). */
    fun reboot() = send(MgmtRequest.Reboot)

    private fun send(req: MgmtRequest) {
        scope.launch {
            flow.update { it.copy(busy = true, notice = null) }
            val notice = when (val r = exchange(req)) {
                is LinkResult.Fail -> AgvErrors.linkFailure(r.failure)
                is LinkResult.Ok -> when (val v = r.value) {
                    is MgmtReply.Result -> if (v.code == 0) null else AgvErrors.ngReason(v.code)
                    is MgmtReply.Ng -> AgvErrors.ngReason(v.reason)
                    else -> "응답 오류"
                }
            }
            flow.update { it.copy(busy = false, notice = notice) }
            poll()
        }
    }

    private suspend fun poll() {
        val t0 = clock()
        val reply = (exchange(MgmtRequest.Status) as? LinkResult.Ok)?.value as? MgmtReply.Status
        val ms = (clock() - t0).toInt()
        if (reply == null) {
            if (++misses >= MISS_LIMIT) flow.update { it.copy(lost = true) }
            return
        }
        misses = 0
        flow.update {
            it.copy(
                status = reply,
                tags = VehicleModel.stampTags(it.tags, reply.recentTags, clock()),
                lost = false,
                rttMs = it.rttMs?.let { old -> (old * 3 + ms) / 4 } ?: ms,
            )
        }
    }

    private companion object {
        const val MISS_LIMIT = 2
    }
}
