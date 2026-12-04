package kr.agv.cfgmanager.core.update

/** 자동 확인 간격 판단. 앱이 앞으로 올 때마다 부르되 마지막 확인 후 [INTERVAL_MS] 가 지난 경우만 확인한다. */
object AutoCheckSchedule {
    const val INTERVAL_MS = 10 * 60 * 1000L

    /** [lastMs] 가 0 이면 아직 확인한 적 없다. 시계가 뒤로 가도(now < last) 확인한다. */
    fun due(lastMs: Long, nowMs: Long): Boolean = lastMs == 0L || nowMs < lastMs || nowMs - lastMs >= INTERVAL_MS
}
