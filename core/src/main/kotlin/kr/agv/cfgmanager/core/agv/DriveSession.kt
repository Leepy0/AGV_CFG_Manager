package kr.agv.cfgmanager.core.agv

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

/** 조종 화면 단계 (계획서 4.8 · 4.9절). */
sealed interface DrivePhase {
    /** 진입 확인 팝업 대기 (식별 램프 깜박임). */
    data object Confirm : DrivePhase

    data object Entering : DrivePhase

    /** 원격 중, 100 ms 주기 송신. */
    data object Driving : DrivePhase

    /** 진입 거부 · 원격 해제. [reason] 단어. 다시 [DriveSession.enter] 가능. */
    data class Refused(val reason: String) : DrivePhase

    /** 응답 없음 2회 · 채널 끊김. 송신 멈춤, 다시 연결 = 새 [DriveSession.run]. */
    data object Lost : DrivePhase

    /** [DriveSession.run] 밖 (시작 전 · 닫기 · 화면 이탈). */
    data object Closed : DrivePhase
}

/**
 * 조종 화면 상태. [reply] 마지막 `J` 응답, [latencyMs] 왕복 이동 평균, [obstacleOff] 해제 요청 유지 중,
 * [stopping] 정지 `S` 연속 송신 중, [jsp] · [obstacleSensor] 진입 때 읽은 `JSP` · `OBS`(0 = 센서 미사용),
 * [guideCells] `ID` 가이드 칸 수 (16 · 32).
 */
data class DriveUi(
    val phase: DrivePhase = DrivePhase.Closed,
    val reply: JoyReply? = null,
    val latencyMs: Int? = null,
    val obstacleOff: Boolean = false,
    val stopping: Boolean = false,
    val jsp: Int? = null,
    val obstacleSensor: Boolean = true,
    val guideCells: Int = 16,
)

/**
 * 원격 조종 루프 (계획서 F6). 한 번의 [run] = 화면 한 번 방문: 식별 `I` → 팝업 확인 [enter] → `E` → 100 ms 마다 `D`.
 * - 목표 변화 없어도 같은 값 재송신 (DSP 데드맨 300 ms 유지)
 * - 응답 없음 2회 연속 · 채널 끊김 → [DrivePhase.Lost], `S` · `X` 한 번씩 뒤 송신 중지
 * - [stop]: 다음 송신을 `S` 3회로 교체, 누르는 중이면 [release] 까지 목표 0
 * - [exit] · 코루틴 취소(화면 이탈 · 백그라운드): `S` 뒤 `X`
 * - 장애물 해제: 매 프레임 b0 유지, [CLEAR_MS] 뒤 · DSP 취소(`O` → `O` 아님) 때 앱이 내림 → 재해제는 팝업 다시
 * - 깨움 송신(손 뗌 · 정지 등): 첫 회 즉시, 연달아면 [MIN_GAP_MS] 간격
 * - [run] 동안 채널 연결 우선순위 HIGH, 끝나면 BALANCED
 *
 * [run] 은 채널 독점(`withExclusive`) 안에서 부른다. 입력 함수는 아무 스레드에서 불러도 된다.
 */
class DriveSession(private val clock: () -> Long, private val period: Long = PERIOD_MS) {

    private val ui = MutableStateFlow(DriveUi())
    val state: StateFlow<DriveUi> = ui.asStateFlow()

    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val stopLeft = AtomicInteger(0)

    @Volatile private var targetL = 0
    @Volatile private var targetR = 0
    @Volatile private var buttonMode = false
    /** 패드 누르는 중 ([setTarget] ~ [release]). */
    @Volatile private var touching = false
    /** 누르는 중 [stop] 뒤 [release] 전까지 목표 0. 불감대 (0, 0) 은 풀지 않음. */
    @Volatile private var latched = false
    @Volatile private var clearSince = -1L
    @Volatile private var enterWanted = false
    @Volatile private var exitWanted = false
    @Volatile private var identifyWanted = false
    /** 원격 밖 정지: 다음 깨움에 `M SW 2` (계획 4.9 정지는 어느 상태에서나). */
    @Volatile private var switchStopWanted = false

    /** `E` 보낸 뒤 `X` 전 (응답 없던 `E` 포함, 끝에 `S` · `X` 보낼 대상). */
    private var remote = false
    private val rtt = ArrayDeque<Long>()
    /** 해제 요청 뒤 `O` 응답 받음 (루프 안에서만). */
    private var clearSeen = false

    /** 진입 팝업 [시작]. */
    fun enter() {
        enterWanted = true
        wake.trySend(Unit)
    }

    /** 다시 연결 팝업 열 때: 식별 `I` 다시 (램프 10 s). */
    fun identify() {
        identifyWanted = true
        wake.trySend(Unit)
    }

    /** 누르는 중 바퀴 목표 (JSP 대비 %, -100~100). 불감대 (0, 0) 도 여기로 (손 뗌 아님). */
    fun setTarget(left: Int, right: Int, buttonMode: Boolean = false) {
        touching = true
        targetL = left.coerceIn(-100, 100)
        targetR = right.coerceIn(-100, 100)
        this.buttonMode = buttonMode
    }

    /** 손 뗌 · 터치 취소 · 패드 사라짐: 목표 0, 정지 래치 해제, 움직이던 중이면 다음 주기 기다리지 않고 송신. */
    fun release() {
        val moving = targetL != 0 || targetR != 0
        touching = false
        latched = false
        targetL = 0; targetR = 0
        if (moving) wake.trySend(Unit)
    }

    /** 장애물 해제 요청 (팝업 확인 뒤 true). 원격 중에만 받는다. */
    fun requestObstacleOff(on: Boolean) {
        if (on && ui.value.phase != DrivePhase.Driving) return
        clearSince = if (on) clock() else -1L
        ui.update { it.copy(obstacleOff = on) }
        wake.trySend(Unit)
    }

    /**
     * 정지: 진입 중 · 원격 중이면 다음 송신부터 `S` 3회 (진행 중 주기와 무관).
     * 그 밖(팝업 대기 · 거부 · 원격 해제)은 `M SW 2` 한 번. 끊김 · 닫힘은 보낼 링크 없음.
     */
    fun stop() {
        val phase = ui.value.phase
        if (phase != DrivePhase.Entering && phase != DrivePhase.Driving) {
            switchStopWanted = true
            wake.trySend(Unit)
            return
        }
        latched = touching
        stopLeft.set(STOP_REPEAT)
        dropObstacle()
        ui.update { it.copy(stopping = true) }
        wake.trySend(Unit)
    }

    /** 닫기: 진행 중 교환을 마치고 `S` 뒤 `X`. */
    fun exit() {
        exitWanted = true
        wake.trySend(Unit)
    }

    /** 채널 독점을 못 얻음 (연결 없음). */
    fun markLost() = ui.update { it.copy(phase = DrivePhase.Lost) }

    suspend fun run(link: AgvLink) {
        reset()
        if (exitWanted) {
            // 독점 대기 중 · 이전 run 정리 중 누른 닫기: 여기서 한 번만 소비
            exitWanted = false
            ui.update { it.copy(phase = DrivePhase.Closed) }
            return
        }
        try {
            link.fastLink(true)
            if (link.joy(JoyCommand.Identify).channelLost()) return lost()
            readParams(link)
            while (!exitWanted) {
                if (switchStopWanted) {
                    switchStopWanted = false
                    link.mgmt(MgmtRequest.Switch(MgmtRequest.STOP))
                    continue
                }
                if (identifyWanted) {
                    identifyWanted = false
                    if (link.joy(JoyCommand.Identify).channelLost()) return lost()
                    continue
                }
                if (!enterWanted) {
                    wake.receive()
                    continue
                }
                enterWanted = false
                if (!enterOnce(link)) {
                    if (ui.value.phase == DrivePhase.Lost) return
                    continue
                }
                drive(link)
                if (ui.value.phase == DrivePhase.Lost) return
            }
        } finally {
            withContext(NonCancellable) {
                leaveRemote(link)
                link.fastLink(false)
                dropObstacle()
                ui.update { it.copy(phase = if (it.phase == DrivePhase.Lost) DrivePhase.Lost else DrivePhase.Closed, stopping = false) }
            }
        }
    }

    /** 새 방문. [exitWanted] 는 남긴다 (독점 대기 중 누른 닫기). */
    private fun reset() {
        while (wake.tryReceive().isSuccess) Unit
        targetL = 0; targetR = 0; buttonMode = false; latched = false
        stopLeft.set(0); clearSince = -1L
        enterWanted = false; identifyWanted = false; switchStopWanted = false
        remote = false
        rtt.clear()
        ui.value = ui.value.let { DriveUi(DrivePhase.Confirm, jsp = it.jsp, obstacleSensor = it.obstacleSensor, guideCells = it.guideCells) }
    }

    /** 가이드 칸 수 · `OBS` · `JSP` 한 번 읽기. 실패는 무시 (표시만 빠짐). */
    private suspend fun readParams(link: AgvLink) {
        val id = (link.mgmt(MgmtRequest.Id) as? LinkResult.Ok)?.value as? MgmtReply.Id
        if (id != null && id.guideCells > 0) ui.update { it.copy(guideCells = id.guideCells) }
        val r = link.mgmt(MgmtRequest.ParamRead(IDX_OBS, IDX_JSP - IDX_OBS + 1))
        val values = ((r as? LinkResult.Ok)?.value as? MgmtReply.ParamValues)?.values ?: return
        if (values.size != IDX_JSP - IDX_OBS + 1) return
        ui.update { it.copy(obstacleSensor = values.first() != 0, jsp = values.last()) }
    }

    private suspend fun enterOnce(link: AgvLink): Boolean {
        latched = false
        stopLeft.set(0)
        ui.update { it.copy(phase = DrivePhase.Entering, stopping = false) }
        remote = true
        val phase = when (val r = link.joy(JoyCommand.Enter)) {
            is LinkResult.Ok -> if (r.value.state == JoyState.NotRemote) {
                remote = false
                DrivePhase.Refused(enterRefusal(r.value.reason))
            } else {
                ui.update { it.copy(reply = r.value) }
                DrivePhase.Driving
            }
            is LinkResult.Fail -> when (r.failure) {
                is LinkFailure.Channel -> DrivePhase.Lost
                LinkFailure.Unsupported -> DrivePhase.Refused(UNSUPPORTED)
                else -> DrivePhase.Refused(NO_REPLY)
            }
        }
        ui.update { it.copy(phase = phase) }
        return phase == DrivePhase.Driving
    }

    private suspend fun drive(link: AgvLink) {
        targetL = 0; targetR = 0
        while (wake.tryReceive().isSuccess) Unit
        var misses = 0
        var woke = false
        while (!exitWanted) {
            val t0 = clock()
            if (clearSince >= 0 && t0 - clearSince >= CLEAR_MS) dropObstacle()
            val cmd = if (stopLeft.getAndUpdate { if (it > 0) it - 1 else 0 } > 0) JoyCommand.Stop else driveCommand()
            if (stopLeft.get() == 0) ui.update { it.copy(stopping = false) }
            when (val r = link.joy(cmd)) {
                is LinkResult.Ok -> {
                    misses = 0
                    recordRtt(clock() - t0)
                    ui.update { it.copy(reply = r.value, latencyMs = (rtt.sum() / rtt.size).toInt()) }
                    watchClear(r.value.state)
                    if (r.value.state == JoyState.NotRemote) {
                        remote = false
                        dropObstacle()
                        ui.update { it.copy(phase = DrivePhase.Refused(REMOTE_ENDED)) }
                        return
                    }
                }
                is LinkResult.Fail -> {
                    misses++
                    if (r.failure is LinkFailure.Channel || misses >= LOST_MISSES) return lost()
                }
            }
            if (woke) {
                val gap = t0 + MIN_GAP_MS - clock()
                if (gap > 0) delay(gap)
            }
            val wait = t0 + period - clock()
            woke = wait > 0 && withTimeoutOrNull(wait) { wake.receive() } != null
        }
    }

    /** DSP 가 해제를 취소(데드맨 · `S` · 오류)하면 `O` 가 빠진다 → b0 내림 (재해제는 팝업). */
    private fun watchClear(state: JoyState) {
        if (clearSince < 0) {
            clearSeen = false
        } else if (state == JoyState.ObstacleClear) {
            clearSeen = true
        } else if (clearSeen) {
            clearSeen = false
            dropObstacle()
        }
    }

    private fun driveCommand(): JoyCommand {
        val hold = latched
        val flags = (if (clearSince >= 0) JoyCommand.FLAG_CLEAR_OBSTACLE else 0) or
            (if (buttonMode) JoyCommand.FLAG_BUTTON_MODE else 0)
        return JoyCommand(JoySub.Drive, if (hold) 0 else targetL, if (hold) 0 else targetR, flags)
    }

    private fun recordRtt(ms: Long) {
        rtt.addLast(ms.coerceAtLeast(0))
        if (rtt.size > RTT_WINDOW) rtt.removeFirst()
    }

    private fun dropObstacle() {
        clearSince = -1L
        ui.update { it.copy(obstacleOff = false) }
    }

    private fun lost() = ui.update { it.copy(phase = DrivePhase.Lost, obstacleOff = false, stopping = false) }

    /** 원격이었으면 `S` 뒤 `X` 한 번씩 (결과 무시: 무응답이면 DSP 데드맨 · 무통신 종료가 맡는다). */
    private suspend fun leaveRemote(link: AgvLink) {
        if (!remote) return
        remote = false
        link.joy(JoyCommand.Stop)
        link.joy(JoyCommand.Exit)
    }

    private fun LinkResult<*>.channelLost() = this is LinkResult.Fail && failure is LinkFailure.Channel

    companion object {
        /** `J` 송신 주기 (FT-21). */
        const val PERIOD_MS = 100L

        /** 장애물 해제 만료 (FT-28). */
        const val CLEAR_MS = 30_000L
        const val STOP_REPEAT = 3

        /** 연달은 깨움 송신 최소 간격 (FT-21 주기 근거: 브리지 100 ms 틱 여유). */
        const val MIN_GAP_MS = 30L
        const val LOST_MISSES = 2
        private const val RTT_WINDOW = 8

        /** 코어 파라미터 번호 (`s_view[]`): `OBS` 8, `JSP` 11. */
        private const val IDX_OBS = 8
        private const val IDX_JSP = 11

        const val NO_REPLY = "응답 없음"
        const val UNSUPPORTED = "미지원"
        const val REMOTE_ENDED = "원격 해제"

        /** 진입 거부 사유 (`J` 자리 7) → 단어. */
        fun enterRefusal(reason: Int): String = when (reason) {
            6 -> "비상정지"
            8 -> "오류"
            else -> AgvErrors.joyReason(reason).ifEmpty { "거부" }
        }
    }
}
