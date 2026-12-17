package com.rokid.hud.glasses

/**
 * 고속 주행 자동 줌아웃 (v2.22).
 *
 * 속도가 빨라질수록 지도를 넓게 보여 주도록 배율을 단계로 낮춘다.
 *  - 60km/h 미만: 1.00배 (지금 그대로)
 *  - 60~80km/h: 0.82배
 *  - 80km/h 이상: 0.68배
 *
 * 경계에서 속도가 흔들리면 화면이 들썩이므로 5km/h 히스테리시스를 둔다
 * (올라갈 때 60/80, 내려올 때 55/75).
 */
class SpeedZoomPolicy {

    /** 0 = 기본, 1 = 60km/h 이상, 2 = 80km/h 이상 */
    var level: Int = 0
        private set

    /** 속도를 받아 단계를 갱신하고 새 단계를 돌려준다. */
    fun update(speedKmh: Float): Int {
        val s = if (speedKmh.isFinite()) speedKmh else 0f
        level = when (level) {
            0 -> when {
                s >= ENTER_LEVEL2_KMH -> 2
                s >= ENTER_LEVEL1_KMH -> 1
                else -> 0
            }
            1 -> when {
                s >= ENTER_LEVEL2_KMH -> 2
                s < EXIT_LEVEL1_KMH -> 0
                else -> 1
            }
            else -> when {
                s < EXIT_LEVEL2_KMH -> if (s < EXIT_LEVEL1_KMH) 0 else 1
                else -> 2
            }
        }
        return level
    }

    /** 이 단계의 지도 배율. */
    fun factor(): Float = factorFor(level)

    fun reset() {
        level = 0
    }

    companion object {
        const val ENTER_LEVEL1_KMH = 60f
        const val ENTER_LEVEL2_KMH = 80f
        const val EXIT_LEVEL1_KMH = 55f
        const val EXIT_LEVEL2_KMH = 75f
        const val FACTOR_LEVEL0 = 1.0f
        const val FACTOR_LEVEL1 = 0.82f
        const val FACTOR_LEVEL2 = 0.68f

        fun factorFor(level: Int): Float = when (level) {
            1 -> FACTOR_LEVEL1
            2 -> FACTOR_LEVEL2
            else -> FACTOR_LEVEL0
        }
    }
}
