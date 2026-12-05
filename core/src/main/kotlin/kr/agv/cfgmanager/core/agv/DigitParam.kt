package kr.agv.cfgmanager.core.agv

/**
 * 자리별 값 (FT-12): 십의 자리 = 전방, 일의 자리 = 후방. 자리마다 0..[maxDigit].
 * OBS 는 0 미사용 · 1 사용 · 2 사용+자동출발, BPS 는 0 미사용 · 1 사용 · 2~5 해제 뒤 n초 후 자동출발 (최대 55).
 */
data class DigitParam(val front: Int, val back: Int) {
    val value: Int get() = front * 10 + back

    companion object {
        const val OBS_MAX_DIGIT = 2
        const val BPS_MAX_DIGIT = 5

        /** [value] 를 (전방, 후방) 으로. 한 자리라도 [maxDigit] 초과면 null. */
        fun of(value: Int, maxDigit: Int): DigitParam? {
            if (value < 0 || value > maxDigit * 10 + maxDigit) return null
            val p = DigitParam(value / 10, value % 10)
            return p.takeIf { it.front <= maxDigit && it.back <= maxDigit }
        }

        /** 자리 값이 범위 안일 때만 만든다. */
        fun join(front: Int, back: Int, maxDigit: Int): DigitParam? =
            if (front in 0..maxDigit && back in 0..maxDigit) DigitParam(front, back) else null
    }
}
