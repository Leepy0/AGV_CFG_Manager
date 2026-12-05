package kr.agv.cfgmanager.core.agv

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** 버튼 모드 4종 (FT-08). 회전 = 두 바퀴 반대 구동. */
enum class JoyButton { Forward, Back, TurnLeft, TurnRight }

/**
 * 전방향 가상 조이스틱 믹서 (계획서 4.8절). 결과 = (왼, 오른) 바퀴 JSP 대비 % 정수.
 * 부호 반전 순서(0 거침) · 상한 · 가감속은 DSP 몫이라 여기서 다루지 않는다.
 */
object JoyMixer {
    /** 스틱 중앙 불감대 반지름. */
    const val DEADZONE = 0.08

    /** [x] 좌우 · [y] 전후 (-1~1, 오른쪽 · 앞이 +), [speedPercent] 속도 선택(25 · 50 · 100). */
    fun stick(x: Double, y: Double, speedPercent: Int): Pair<Int, Int> {
        require(speedPercent in 0..100) { "속도 선택 범위 밖: $speedPercent" }
        val w = x.coerceIn(-1.0, 1.0)
        val v = y.coerceIn(-1.0, 1.0)
        if (hypot(w, v) < DEADZONE) return 0 to 0
        var l = v + w
        var r = v - w
        val m = maxOf(abs(l), abs(r))
        if (m > 1.0) { l /= m; r /= m }
        val k = speedPercent / 100.0
        return pct(l * k) to pct(r * k)
    }

    fun button(kind: JoyButton, speedPercent: Int): Pair<Int, Int> {
        require(speedPercent in 0..100) { "속도 선택 범위 밖: $speedPercent" }
        val p = speedPercent
        return when (kind) {
            JoyButton.Forward -> p to p
            JoyButton.Back -> -p to -p
            JoyButton.TurnLeft -> -p to p
            JoyButton.TurnRight -> p to -p
        }
    }

    /** 0 에서 먼 쪽으로 반올림 (대칭). */
    private fun pct(v: Double): Int = (abs(v) * 100).roundToInt() * (if (v < 0) -1 else 1)
}
