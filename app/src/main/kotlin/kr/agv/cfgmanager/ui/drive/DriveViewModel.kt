package kr.agv.cfgmanager.ui.drive

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kr.agv.cfgmanager.AppContainer
import kr.agv.cfgmanager.core.agv.AgvLink
import kr.agv.cfgmanager.core.agv.DrivePhase
import kr.agv.cfgmanager.core.agv.DriveSession
import kr.agv.cfgmanager.core.agv.DriveUi
import kr.agv.cfgmanager.core.agv.JoyState
import kr.agv.cfgmanager.core.bridge.BridgeChannelException

/** 위 카드 장애물 칩 색 구분. */
enum class ChipLevel { Ok, Neutral, Warn, Alarm }

data class ObstacleChip(val text: String, val level: ChipLevel)

/** 위 카드 장애물 칩 (4.10절 문구). */
fun obstacleChip(ui: DriveUi): ObstacleChip = when {
    !ui.obstacleSensor -> ObstacleChip("센서 미사용", ChipLevel.Neutral)
    ui.reply?.state == JoyState.SafeStop -> ObstacleChip("안전 정지", ChipLevel.Alarm)
    ui.obstacleOff || ui.reply?.state == JoyState.ObstacleClear -> ObstacleChip("장애물 해제", ChipLevel.Warn)
    ui.reply?.state == JoyState.Blocked -> ObstacleChip("장애물 감지", ChipLevel.Alarm)
    else -> ObstacleChip("장애물 켬", ChipLevel.Ok)
}

/** 지연 칩: 끊김이면 `끊김`, 아니면 `38 ms`. */
fun latencyText(ui: DriveUi): String = when {
    ui.phase == DrivePhase.Lost -> "끊김"
    ui.latencyMs == null -> "-"
    else -> "${ui.latencyMs} ms"
}

/** 느린 링크: 왕복 이동 평균이 데드맨(300 ms) 근처 → 지연 칩 경고색. */
const val SLOW_LATENCY_MS = 200

fun latencySlow(latencyMs: Int?): Boolean = latencyMs != null && latencyMs >= SLOW_LATENCY_MS

/** [SignalBars] 입력용: 지연을 신호 등급 RSSI 로 바꾼다 (막대 3 · 2 · 1). */
fun latencyRssi(latencyMs: Int?): Int = when {
    latencyMs == null -> -90
    latencyMs < 80 -> -50
    latencyMs < SLOW_LATENCY_MS -> -70
    else -> -90
}

/** 속도 0.1 m/min → `7.5`. */
fun speedText(speed10: Int?): String = if (speed10 == null) "0.0" else "${speed10 / 10}.${speed10 % 10}"

/** 패드 자리 문구: 진입 중 · 거부 사유 · 끊김. 원격 중이면 null. */
fun padNotice(phase: DrivePhase): String? = when (phase) {
    DrivePhase.Driving -> null
    DrivePhase.Confirm, DrivePhase.Entering, DrivePhase.Closed -> ""
    is DrivePhase.Refused -> phase.reason
    DrivePhase.Lost -> "연결 끊김"
}

/**
 * 조종 화면 (계획서 F6). [start] = 화면 보임(ON_RESUME): 채널 독점 안에서 [DriveSession.run].
 * [leave] = 화면 이탈 · 백그라운드(ON_PAUSE): 작업 취소 → 세션이 `S` · `X` 를 보낸다.
 */
class DriveViewModel(
    private val container: AppContainer,
    private val agvId: Int,
    clock: () -> Long = SystemClock::elapsedRealtime,
) : ViewModel() {

    val session = DriveSession(clock)
    val ui: StateFlow<DriveUi> = session.state

    private var job: Job? = null
    private var closing = false

    fun start() {
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            try {
                container.session.withExclusive { channel -> session.run(AgvLink(channel, agvId)) }
            } catch (e: BridgeChannelException) {
                session.markLost()
            }
        }
    }

    fun leave() {
        job?.cancel()
        job = null
    }

    /** 닫기: 세션 작업이 있으면 `S` → `X` 끝난 뒤 [onClosed]. 진행 중 다시 눌러도 한 번만. */
    fun close(onClosed: () -> Unit) {
        if (closing) return
        closing = true
        val running = job?.takeIf { it.isActive }
        viewModelScope.launch {
            if (running != null) {
                session.exit()
                running.join()
            }
            closing = false
            onClosed()
        }
    }
}
