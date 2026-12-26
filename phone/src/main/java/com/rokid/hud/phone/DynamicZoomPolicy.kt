package com.rokid.hud.phone

/**
 * v5.0: **다이내믹 줌(자동 확대)** 정책 — 교차로 · 지하차도 · IC/JC 진입 300m 이내에서
 * 안경 오른쪽 미니맵과 폰 전면 지도가 부드럽게 더 크게 확대되고, 구간을 통과하면 원래 배율로
 * 스르륵 돌아온다.
 *
 * - [isZoomTarget] 는 현재 안내 스텝이 자동 확대 대상인지(300m 이내 + 교차로/회전/지하차도/IC·JC/터널/진출입로) 판정한다.
 * - [Tracker] 는 목표(1.0 또는 0.0)를 향해 [SMOOTH_SECONDS] 동안 부드럽게 보간한 값을 낸다.
 *   구간을 지나 다음 스텝이 300m 밖으로 멀어지면(또는 대상이 아니게 되면) 다시 0으로 내려온다.
 * - 안드로이드에 의존하지 않는 순수 계산이라 JVM 단위 테스트로 검증한다(`V50DynamicZoomTest`).
 */
object DynamicZoomPolicy {

    /** 자동 확대를 시작하는 거리(m) — 300m 이내. */
    const val TRIGGER_M = 300.0

    /** 0 → 1(또는 1 → 0)까지 보간에 걸리는 시간(초) — "스르륵". */
    const val SMOOTH_SECONDS = 0.6f

    /** 폰 지도(주행 16.5)에 더하는 최대 줌 가산 — 300m 안에서 최대 +0.85(≈17.35). */
    const val PHONE_ZOOM_GAIN = 0.85

    /** 폰 지도 줌 상한 — 도보 근접 줌(18.8)을 침범하지 않는다. */
    const val PHONE_ZOOM_MAX = 17.4

    /** v0.79 (JUNCTION-AUTO-ZOOM-01): 교차로 진입 자동 확대(0..1)가 더하는 최대 줌 가산 */
    const val PHONE_JUNCTION_GAIN = 0.9

    /** v0.79: 교차로 자동 확대를 포함한 폰 지도 줌 상한 — 도보 근접 줌(18.8) 아래 */
    const val PHONE_JUNCTION_ZOOM_MAX = 18.2

    private val JUNCTION_TOKENS = listOf(
        "ic", "jc", "나들목", "분기점", "진출입로", "진출로", "진출", "합류", "램프",
        "교차로", "사거리", "삼거리", "오거리", "지하차도", "지하도로", "터널"
    )

    private val TURN_MANEUVERS = listOf(
        "left", "right", "uturn", "u_turn", "u turn", "sharp", "slight", "keep",
        "ramp", "fork", "merge", "exit"
    )

    /**
     * 자동 확대 대상인가.
     *
     * @param distToNextStepM 다음 안내 지점까지 남은 거리(m) — 0..300 일 때만 대상.
     * @param maneuver 이번 스텝의 회전 방향(`left`·`right`·`uturn`·`straight`·`arrive` …)
     * @param instruction 안내 문구(IC/JC·교차로·지하차도·터널 이름이 들어 있으면 대상)
     * @param structureKind v4.6 구조물 종류(`overpass`·`tunnel`·`exit`·`merge`)
     * @param underpass v2.28 지하차도 안내(`enter` 등)
     * @param highwayEntry v2.28 고속도로 진입 상태
     */
    fun isZoomTarget(
        distToNextStepM: Double,
        maneuver: String? = null,
        instruction: String? = null,
        structureKind: String? = null,
        underpass: String? = null,
        highwayEntry: String? = null
    ): Boolean {
        if (distToNextStepM.isNaN() || distToNextStepM < 0.0 || distToNextStepM > TRIGGER_M) return false
        if (distToNextStepM == 0.0) return true
        val m = maneuver?.trim()?.lowercase().orEmpty()
        if (m.contains("arrive")) return false
        if (TURN_MANEUVERS.any { m.contains(it) }) return true
        if (!structureKind.isNullOrBlank()) return true
        if (!underpass.isNullOrBlank()) return true
        if (!highwayEntry.isNullOrBlank()) return true
        val instr = instruction?.lowercase().orEmpty()
        if (instr.isNotBlank() && JUNCTION_TOKENS.any { instr.contains(it) }) return true
        // 직진 안내라도 루프/램프 같은 '분기' 방향(keep/ramp)은 위 TURN_MANEUVERS 에서 이미 걸린다.
        return false
    }

    /**
     * 폰 전면 지도 목표 줌 — 도보 근접 줌은 그대로 두고 주행/승차에만 자동 확대를 더한다.
     * v0.79 (JUNCTION-AUTO-ZOOM-01): 좌회전·우회전 교차로 진입 [junctionZoom](0..1) 만큼 추가 확대한다.
     */
    fun phoneTargetZoom(walking: Boolean, boost: Float, junctionZoom: Float = 0f, speedZoomFactor: Float = 1f): Double {
        val base = PhoneNavMapPolicy.targetZoom(walking)
        if (walking) return base
        val b = if (boost.isFinite()) boost.coerceIn(0f, 1f) else 0f
        val j = if (junctionZoom.isFinite()) junctionZoom.coerceIn(0f, 1f) else 0f
        // v0.81 (MAP-SPEED-AUTO-ZOOM-01): 차량 속도 3구간 자동 확대·축소 — 저속 +0.30 · 고속 −0.25.
        //   교차로 자동 확대·다이내믹 줌이 걸려 있으면 그쪽을 우선한다(가산하지 않음).
        val sp = if (speedZoomFactor.isFinite()) speedZoomFactor.coerceIn(0.8f, 1.3f) else 1f
        val speedDelta = when {
            b > 0f || j > 0f -> 0.0
            sp > 1.05f -> com.rokid.hud.shared.guide.SpeedAutoZoomPolicy.LOW_PHONE_ZOOM_DELTA
            sp < 0.95f -> com.rokid.hud.shared.guide.SpeedAutoZoomPolicy.HIGH_PHONE_ZOOM_DELTA
            else -> 0.0
        }
        val cap = if (j > 0f) PHONE_JUNCTION_ZOOM_MAX else PHONE_ZOOM_MAX
        return (base + PHONE_ZOOM_GAIN * b + PHONE_JUNCTION_GAIN * j + speedDelta)
            .coerceAtMost(cap + if (speedDelta > 0.0) speedDelta else 0.0)
    }

    /**
     * 자동 확대 보간 트래커 — [update] 를 호출할 때마다 경과 시간만큼 목표 쪽으로 움직인다.
     * 테스트·실사용 모두 같은 클래스를 쓴다.
     */
    class Tracker(private val smoothSeconds: Float = SMOOTH_SECONDS) {
        var boost: Float = 0f
            private set
        private var lastAtMs: Long = -1L

        /** 목표 상태([target])와 현재 시각을 주고, 보간된 확대 강도(0..1)를 돌려준다. */
        fun update(target: Boolean, nowMs: Long): Float {
            val dtMs = if (lastAtMs < 0L) 0L else (nowMs - lastAtMs).coerceAtLeast(0L)
            lastAtMs = nowMs
            return step(target, dtMs)
        }

        /** 경과 시간(ms)을 직접 주는 버전 — 단위 테스트·틱용. */
        fun step(target: Boolean, dtMs: Long): Float {
            val goal = if (target) 1f else 0f
            val dtSec = dtMs.coerceAtLeast(0L) / 1000f
            val delta = if (smoothSeconds <= 0f) 1f else dtSec / smoothSeconds
            boost = if (boost < goal) minOf(goal, boost + delta) else maxOf(goal, boost - delta)
            return boost
        }

        fun reset() {
            boost = 0f
            lastAtMs = -1L
        }
    }
}
