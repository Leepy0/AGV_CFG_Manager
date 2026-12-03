package kr.agv.cfgmanager.ui.boards

import kr.agv.cfgmanager.ble.isStale
import kr.agv.cfgmanager.session.BoardRow
import kr.agv.cfgmanager.session.ConnectFailure
import kr.agv.cfgmanager.session.ConnectStage
import kr.agv.cfgmanager.ui.components.HelpSpec

/** 스캔 진행 상태. */
enum class ScanState { Idle, Scanning, Done }

/** 스캔을 시작하지 못한 이유 (docs/DEVELOPMENT_PLAN.md 9.1). */
sealed interface ScanError {
    data class Permission(val permissions: List<String>) : ScanError
    data object BluetoothOff : ScanError
    data object LocationOff : ScanError
    data object Failed : ScanError
}

/** 보드 탭의 화면 상태 4가지 (Loading / Empty / Error / Content). */
enum class BoardsView { Loading, Empty, Error, Content }

/** 가장 가까운 새 보드를 자동으로 고르는 기준 (docs/DECISIONS.md). */
object AutoPick {
    const val MIN_RSSI = -50
    const val MARGIN_DB = 15

    /** 같은 후보가 이 횟수만큼 연속으로 목록 갱신(약 2초 간격)에 나와야 연다. 신호 흔들림으로 잘못 여는 것을 막는다. */
    const val STABLE_TICKS = 2
}

/** 프로필 고르기 한 항목. */
data class ProfileOption(val id: String, val name: String)

/** 연결 시트. [stage] 는 진행 중 단계, [failure] 는 마지막 실패. [password] 는 활성 프로필의 BLE 비밀번호로 시작한다. */
data class ConnectSheet(
    val row: BoardRow,
    val password: String = "",
    val busy: Boolean = false,
    val stage: ConnectStage? = null,
    val failure: ConnectFailure? = null,
)

data class BoardsUi(
    val scanState: ScanState = ScanState.Idle,
    val rows: List<BoardRow> = emptyList(),
    val nowMs: Long = 0L,
    val scanStartedMs: Long = 0L,
    val error: ScanError? = null,
    val notice: String? = null,
    val sheet: ConnectSheet? = null,
    /** 연속 세팅에서 이미 끝낸 보드의 BLE 주소(대문자). "완료" 표식. */
    val doneAddresses: Set<String> = emptySet(),
    /** BLE 주소(대문자) → 이력에 마지막으로 저장된 호기. "이력 07호기" 표식. */
    val historyAgv: Map<String, Int> = emptyMap(),
    /** 연속 세팅이 켜져 있을 때 상단 배너 ("다음 08호기 · 본사 1공장"). */
    val batchBanner: String? = null,
    /** 현장 프로필 선택 (보드를 찾기 전에 고른다: 연결 로그인 비밀번호와 채울 값이 여기서 정해진다). */
    val profiles: List<ProfileOption> = emptyList(),
    val selectedProfileId: String? = null,
    /** 고른 프로필의 이력 기준 다음 호기 번호 제안. */
    val nextAgv: Int? = null,
) {
    /** 목록이 있으면 오류는 위 배너로 보인다 (USB 행은 블루투스가 꺼져도 나온다). 목록이 없고 오류면 Error. */
    val view: BoardsView
        get() = when {
            rows.isNotEmpty() -> BoardsView.Content
            error != null -> BoardsView.Error
            scanState == ScanState.Scanning -> BoardsView.Loading
            else -> BoardsView.Empty
        }

    /** 보이는 순서: 끝낸 보드는 맨 아래, 설정 없는 보드(01 이고 이력 없음)는 위, 그다음 신호 강한 순. */
    fun arrangedRows(): List<BoardRow> = rows.sortedWith(
        compareBy<BoardRow>(
            { it.address.uppercase() in doneAddresses },
            { !isUnset(it) },
            { -it.rssi },
        ),
    )

    fun isUnset(row: BoardRow): Boolean =
        historyAgv[row.address.uppercase()] == null && (row.agvNumber == null || row.agvNumber == 1)

    /**
     * 자동으로 연결 시트를 열 보드. 방금 보이는 BLE 보드 중 설정 없는 보드가 가장 세고(-50dBm 이상),
     * 다른 보이는 보드와 15dB 이상 차이가 날 때만 있다. 애매하면 null 이라 사용자가 직접 고른다.
     */
    fun autoPickCandidate(): BoardRow? {
        val fresh = rows.filter { !it.isUsb && !it.isStale(nowMs) }
        val best = fresh
            .filter { isUnset(it) && it.address.uppercase() !in doneAddresses }
            .maxByOrNull { it.rssi }
            ?: return null
        if (best.rssi < AutoPick.MIN_RSSI) return null
        val runnerUp = fresh.filter { it.address != best.address }.maxOfOrNull { it.rssi }
        return if (runnerUp == null || best.rssi - runnerUp >= AutoPick.MARGIN_DB) best else null
    }
}

/** 스캔 오류 제목 (단어). 행동은 버튼이 알린다. 예외 원문은 넣지 않는다. */
object ScanErrorText {
    fun title(error: ScanError): String = when (error) {
        is ScanError.Permission -> "권한 없음"
        ScanError.BluetoothOff -> "블루투스 꺼짐"
        ScanError.LocationOff -> "위치 꺼짐"
        ScanError.Failed -> "스캔 실패"
    }
}

/** 연결 실패 한 줄 (단어). 비밀번호는 넣지 않는다. */
object ConnectFailureLabel {
    fun of(failure: ConnectFailure): String = when (failure) {
        ConnectFailure.NotBridge -> "브리지 아님"
        is ConnectFailure.WrongPassword ->
            failure.attemptsLeft?.let { "비밀번호 틀림 · 남은 ${it}회" } ?: "비밀번호 틀림"
        ConnectFailure.TooManyFailures -> "5회 연속 실패 · 연결 끊김"
        ConnectFailure.GattUnavailable -> "연결 불가"
        ConnectFailure.Timeout -> "응답 없음"
        is ConnectFailure.Other -> "연결 실패 · ${failure.detail}"
    }
}

/** 설정 모드 도움말 (BOOT 버튼). */
val BootHelp = HelpSpec(
    title = "보드가 안 보일 때",
    lines = listOf(
        "BOOT 버튼 3초 = 설정 모드",
        "첫 설치 보드 = 전원만 넣으면 열림",
        "Wi-Fi 연결 상태로 5분 지나면 닫힘",
    ),
)
