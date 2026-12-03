package kr.agv.cfgmanager.session

/** 연결 실패 사유 (docs/DEVELOPMENT_PLAN.md 9.1). 메시지에 비밀번호를 넣지 않는다. */
sealed interface ConnectFailure {
    /** 광고는 있으나 NUS 서비스가 없다. */
    data object NotBridge : ConnectFailure

    /** 비밀번호가 틀렸다. [attemptsLeft] 는 앱이 세는 남은 시도 횟수(없으면 null). */
    data class WrongPassword(val attemptsLeft: Int?) : ConnectFailure

    /** 브리지가 5회 연속 실패로 끊었다. */
    data object TooManyFailures : ConnectFailure

    /** GATT 133 이 반복된다. 다른 휴대폰이 연결 중이거나 거리가 멀 수 있다. */
    data object GattUnavailable : ConnectFailure

    /** 시간 안에 광고 · 응답을 보지 못했다 (설정 모드 닫힘 등). */
    data object Timeout : ConnectFailure

    /** 그 밖의 실패. [detail] 은 사람이 읽는 짧은 설명이다 (예외 원문 금지). */
    data class Other(val detail: String) : ConnectFailure
}
