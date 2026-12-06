package kr.agv.cfgmanager.ui.io

import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.currentCoroutineContext
import kr.agv.cfgmanager.core.agv.AgvErrors
import kr.agv.cfgmanager.core.agv.IoLayout
import kr.agv.cfgmanager.core.agv.IoPoint
import kr.agv.cfgmanager.core.agv.LinkResult
import kr.agv.cfgmanager.core.agv.MgmtReply
import kr.agv.cfgmanager.core.agv.MgmtRequest

/** 관리 요청 하나를 보내고 응답을 받는 함수. 실제는 `AgvLink.mgmt`. */
typealias MgmtCall = suspend (MgmtRequest) -> LinkResult<MgmtReply>

enum class IoTab { Input, Output }

/** 칸 하나. [label] 이 null 이면 번호만 (확장). [target] = 출력 칸의 `OF` 번호 (입력은 null). */
data class IoCell(val number: Int, val label: String?, val on: Boolean, val target: Int? = null)

/** `IO` 응답을 칸으로 푼 것 (입력 · 출력, 기본 · 확장). */
data class IoView(
    val inputsBasic: List<IoCell>,
    val inputsExt: List<IoCell>,
    val outputsBasic: List<IoCell>,
    val outputsExt: List<IoCell>,
    val extBoard: Boolean,
) {
    companion object {
        /** 목업 08: 기본 입력 표시 순서 (번호). */
        val INPUT_ORDER = listOf(1, 2, 10, 11, 3, 4, 5, 8, 9, 6, 7, 13, 14, 15, 16, 12)

        val EMPTY = from(MgmtReply.Io(0, 0, 0, 0, 0, 0))

        fun from(io: MgmtReply.Io): IoView {
            val byNumber = IoLayout.inputs.associateBy { it.number }
            val basic = INPUT_ORDER.map { n -> byNumber.getValue(n).let { IoCell(it.number, it.name, IoLayout.inputOn(io.inputs, it)) } } +
                IoLayout.ampOverload.mapIndexed { i, name -> IoCell(0, name, (io.ampOverload shr i) and 1 != 0) }
            val ext = (1..IoLayout.EXT_COUNT).map { n -> IoLayout.extInput(n).let { IoCell(n, null, IoLayout.inputOn(io.inputs, it)) } }
            fun out(p: IoPoint) = IoCell(p.number, p.name, IoLayout.inputOn(io.outputs, p), p.logicalId)
            val outBasic = IoLayout.outputs.map(::out) + IoCell(IoLayout.MELODY.number, IoLayout.MELODY.name, io.melody != 0, IoLayout.MELODY.logicalId)
            val outExt = (1..IoLayout.EXT_COUNT).map { n ->
                IoLayout.extOutput(n).let { IoCell(n, null, IoLayout.inputOn(io.outputs, it), it.logicalId) }
            }
            return IoView(basic, ext, outBasic, outExt, io.extBoard != 0)
        }
    }
}

data class IoUi(
    val tab: IoTab = IoTab.Input,
    val view: IoView = IoView.EMPTY,
    val testOn: Boolean = false,
    /** 시험 스위치를 켤 수 있는가 (정지 · 대기, FT-39). 켜진 뒤에는 항상 끌 수 있다. */
    val testAllowed: Boolean = false,
    /** 시험 불가 사유 단어 (`주행 중` · `모드`). */
    val block: String? = null,
    /** 시험 중 거부 · 끊김 사유 단어. */
    val failure: String? = null,
    /** 응답 없음 상태. */
    val lost: Boolean = false,
) {
    val warning: String? get() = if (lost) IoSession.LOST else block ?: failure
    val switchEnabled get() = testOn || (testAllowed && !lost)
}

object IoRules {
    /** 시험 불가 사유 단어 (FT-39 정지 · 대기만). 가능하면 null. */
    fun testBlock(st: MgmtReply.Status): String? = when {
        st.flags and 0x05 != 0 || st.speed10 > 0 -> "주행 중"
        st.mode !in listOf(0, 1, 5) -> "모드"
        else -> null
    }
}

/**
 * IO 화면의 통신 · 시험 상태기계. 읽기 [POLL_MS], 시험 중 유지 갱신 [HOLD_MS], 이탈 시 [leave].
 * 호출은 모두 [mutex] 로 하나씩 보낸다 (링크가 한 번에 하나만 받는다).
 */
class IoSession(private val call: MgmtCall) {
    private val mutex = Mutex()
    private val state = MutableStateFlow(IoUi())
    val ui: StateFlow<IoUi> = state.asStateFlow()

    /** 시험 중 사용자가 정한 출력값 (OF 번호 → 0/1). */
    private val desired = LinkedHashMap<Int, Int>()
    private var misses = 0
    private var forcedSent = false

    fun selectTab(tab: IoTab) = state.update { it.copy(tab = tab) }

    /** `IO` 한 번 읽어 화면에 반영. 연속 2회 실패하면 응답 없음. */
    suspend fun poll() {
        when (val r = send(MgmtRequest.Io)) {
            is LinkResult.Ok -> (r.value as? MgmtReply.Io)?.let { io ->
                misses = 0
                state.update { it.copy(view = IoView.from(io), lost = false) }
            }
            is LinkResult.Fail -> if (++misses >= 2) state.update { it.copy(lost = true) }
        }
    }

    /** `ST` 로 시험 허용 여부 갱신. 시험 중 주행이 시작되면 스스로 끈다. */
    suspend fun pollStatus() {
        val st = (send(MgmtRequest.Status) as? LinkResult.Ok)?.value as? MgmtReply.Status ?: return
        val block = IoRules.testBlock(st)
        state.update { it.copy(testAllowed = block == null, block = block) }
        if (block != null && state.value.testOn) stopTest(block)
    }

    fun enableTest() {
        if (state.value.testOn) return
        desired.clear() // 이탈과 겹친 칸 탭의 잔류분: 새 시험에서 재강제 안 함
        state.update { if (it.testAllowed && !it.lost) it.copy(testOn = true, failure = null) else it }
    }

    suspend fun disableTest() = stopTest(null)

    /** 칸 탭: 지금 켜진 출력이면 끄고, 꺼져 있으면 켠다 (`OF`). 시험 중에만. */
    suspend fun toggle(cell: IoCell) {
        val target = cell.target ?: return
        if (!state.value.testOn) return
        val value = if (cell.on) 0 else 1
        forcedSent = true
        when (val r = send(MgmtRequest.OutputForce(target, value, HOLD_TICKS))) {
            is LinkResult.Ok -> {
                val result = (r.value as? MgmtReply.Result)?.code
                if (result == 0) { desired[target] = value; poll() } else stopTest(reasonOf(r.value))
            }
            is LinkResult.Fail -> stopTest(LOST)
        }
    }

    /** 시험 중 1 s 마다: 유지 시간 갱신 (앱이 죽으면 DSP 가 10 s 뒤 스스로 푼다). */
    suspend fun refreshHold() {
        if (!state.value.testOn) return
        for ((target, value) in desired.toList()) {
            val r = send(MgmtRequest.OutputForce(target, value, HOLD_TICKS))
            if (r is LinkResult.Fail) return
            val reply = (r as LinkResult.Ok).value
            if (reply !is MgmtReply.Result || reply.code != 0) { stopTest(reasonOf(reply)); return }
        }
    }

    /** 화면 이탈 · 앱 정지: 시험 중이었으면 전부 해제 (`OC`). 실패하면 두 번 더 시도한다. */
    suspend fun leave() {
        val wasOn = state.value.testOn || forcedSent
        desired.clear()
        state.update { it.copy(testOn = false) }
        if (wasOn) clearAll()
    }

    /** 읽기 · 갱신 반복. 취소될 때까지. */
    suspend fun run() {
        var tick = 0
        while (currentCoroutineContext().isActive) {
            poll()
            if (tick % (HOLD_MS / POLL_MS) == 0) { pollStatus(); refreshHold() }
            tick++
            delay(POLL_MS.toLong().milliseconds)
        }
    }

    private suspend fun stopTest(warning: String?) {
        desired.clear()
        state.update { it.copy(testOn = false, failure = warning ?: it.failure) }
        if (forcedSent) clearAll()
        poll()
    }

    private suspend fun clearAll() {
        repeat(3) {
            val r = send(MgmtRequest.OutputClear())
            if (r is LinkResult.Ok) { forcedSent = false; return }
        }
    }

    private fun reasonOf(reply: MgmtReply): String = when (reply) {
        is MgmtReply.Ng -> AgvErrors.ngReason(reply.reason)
        is MgmtReply.Result -> AgvErrors.ngReason(reply.code)
        else -> LOST
    }

    private suspend fun send(req: MgmtRequest): LinkResult<MgmtReply> = mutex.withLock { call(req) }

    companion object {
        const val POLL_MS = 200
        const val HOLD_MS = 1000
        const val HOLD_TICKS = 100
        const val LOST = "응답 없음"
    }
}
