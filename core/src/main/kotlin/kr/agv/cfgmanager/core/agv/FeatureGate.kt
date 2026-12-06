package kr.agv.cfgmanager.core.agv

import kr.agv.cfgmanager.core.bridge.Capabilities

/** 메인보드 코어 확인 결과 (`M ID`). */
sealed interface CoreGate {
    /** 아직 묻지 않음 · 묻는 중. */
    data object Checking : CoreGate

    /** 긴 작업(원본 받기 · 굽기) 중. 끝나면 스스로 다시 묻는다. */
    data object Busy : CoreGate

    /** 응답 없음 (`M ID` 시간 초과). */
    data object NoReply : CoreGate

    /** [FeatureGate.CORE_MIN] 미만 → 차량 탭 기능 비활성, `구버전` 표시. */
    data class Old(val version: String) : CoreGate

    data class Ok(val version: String) : CoreGate
}

/** 차량 탭 기능 감지: 브리지 `agv` 지원 · 코어 버전. */
object FeatureGate {
    const val CORE_MIN = "0.69.0"
    const val BRIDGE_MIN = "0.10.0"

    /** `help` 에 `agv` 가 있고, 펌웨어 버전이 숫자로 읽히면 [BRIDGE_MIN] 이상. 못 읽으면 `help` 만 믿는다. */
    fun bridgeSupportsAgv(fw: String?, caps: Capabilities): Boolean =
        caps.agv && (fw == null || fw.split('.').any { it.toIntOrNull() == null } || atLeast(fw, BRIDGE_MIN))

    fun core(id: MgmtReply.Id): CoreGate =
        if (atLeast(id.coreVersion, CORE_MIN)) CoreGate.Ok(id.coreVersion) else CoreGate.Old(id.coreVersion)

    /** `a.b.c` 숫자 비교. 모자란 자리는 0. 숫자가 아닌 조각이 있으면 false. */
    fun atLeast(have: String, min: String): Boolean {
        val h = have.split('.').map { it.toIntOrNull() ?: return false }
        val m = min.split('.').map { it.toInt() }
        for (i in 0 until maxOf(h.size, m.size)) {
            val a = h.getOrElse(i) { 0 }
            val b = m.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return true
    }
}
