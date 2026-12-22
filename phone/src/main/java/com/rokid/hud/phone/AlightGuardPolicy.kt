package com.rokid.hud.phone

/**
 * v6.3 (사용자 지시 3④): **중간 역 오하차 방지** — 순수 Kotlin(JVM 테스트 대상).
 *
 * 지하철·버스 승차 구간에서 내릴 역(다음 도보 스텝)으로 넘어가는 전환은
 * **내릴 역 30m 안에서 45초 이상 머무는(보행·정차) 확인**을 거친 뒤에만 허용한다.
 * 차량이 지나가는 동안 GPS 가 잠깐 내릴 역 근처를 스칠 때 조기에 하차 처리되던 문제를 막는다.
 *
 * - 반경 밖으로 벗어나면 누적 시간을 리셋한다.
 * - 속도가 빠르면(기차·버스 이동 중, > 3m/s) 아직 하차하지 않은 것으로 보고 시간을 쌓지 않는다.
 * - 이미 하차 스텝으로 넘어간 뒤에도 속도가 계속 빠르고 역 근처면 승차 스텝으로 되돌린다(재탑승 복구).
 */
object AlightGuardPolicy {

    /** 내릴 역 근처로 보는 반경(m) */
    const val DWELL_RADIUS_M = 30.0
    /** 이만큼 머물러야 하차 전환 */
    const val DWELL_MIN_MS = 45_000L
    /** 이보다 빠르면 아직 이동 중(기차·버스)으로 본다(m/s, 약 10.8km/h) */
    const val RIDING_SPEED_MPS = 3.0
    /** 하차 스텝에서 승차 스텝으로 되돌리는 재탑승 복구 반경(m) */
    const val REBOARD_RADIUS_M = 250.0
    /** 재탑승 복구에 필요한 연속 고속 틱 */
    const val REBOARD_TICKS = 2

    class Tracker {
        private var sinceMs = 0L
        private var reboardTicks = 0
        /** 테스트·진단용: 누적 시작 시각 */
        val dwellSinceMs: Long get() = sinceMs

        fun reset() {
            sinceMs = 0L
            reboardTicks = 0
        }

        /** 반경 밖이면 누적을 리셋한다. */
        fun noteDistance(distToAlightM: Double) {
            if (!distToAlightM.isFinite() || distToAlightM > DWELL_RADIUS_M) sinceMs = 0L
        }

        /**
         * 하차 전환 허용 여부.
         * @param distToAlightM 내릴 역(다음 스텝 좌표)까지 거리(m)
         * @param speedMps 현재 속도(m/s, 모르면 음수)
         * @param nowMs 현재 시각(ms)
         */
        fun allow(distToAlightM: Double, speedMps: Double, nowMs: Long): Boolean {
            if (!distToAlightM.isFinite() || distToAlightM > DWELL_RADIUS_M) {
                sinceMs = 0L
                return false
            }
            if (speedMps.isFinite() && speedMps > RIDING_SPEED_MPS) {
                // 아직 타고 지나가는 중 — 누적하지 않는다
                sinceMs = 0L
                return false
            }
            if (sinceMs == 0L) sinceMs = nowMs
            return nowMs - sinceMs >= DWELL_MIN_MS
        }

        /**
         * 하차 스텝으로 넘어간 뒤 실제로는 아직 타고 있으면(연속 고속 + 역 근처) 승차 스텝으로 되돌린다.
         * @return true 면 재탑승 복구(승차 스텝으로 복귀)
         */
        fun shouldReboard(distToAlightM: Double, speedMps: Double): Boolean {
            val riding = speedMps.isFinite() && speedMps > RIDING_SPEED_MPS &&
                distToAlightM.isFinite() && distToAlightM <= REBOARD_RADIUS_M
            if (!riding) {
                reboardTicks = 0
                return false
            }
            reboardTicks++
            if (reboardTicks >= REBOARD_TICKS) {
                reboardTicks = 0
                sinceMs = 0L
                return true
            }
            return false
        }
    }
}
