package com.rokid.hud.phone

import kotlin.math.abs

/**
 * v6.4 (지시 2): **고속도로 vs 평행 국도·측도 맵매칭 고도화 — 경인고속도로 진입 시 국도 오인식 수정**.
 *
 * 실주행 제보(2026-12-23): 경인고속도로 진입(계양구 작전동·부평IC 부근 `37.5256, 126.7224`)했는데
 * 내비가 국도(일반도로)로 인식했다. 원인 후보는 ① 경로 스텝의 도로명·구분이 평행 국도(경인로)를
 * 가리키거나 ② OSM `maxspeed`/표준노드링크 등급이 옆 일반도로 값을 읽은 경우다.
 *
 * 이 정책은 단순 최근접 거리 대신 **여러 근거를 점수로 합성**한다(순수 Kotlin · JVM 테스트 대상):
 *  - 진입 램프(`highway=motorway_link`) 이력(OSM [RoadFeatureClient] `rampDistM`, 또는 `고속도로 진입` 스텝)
 *  - 연속 속도(최근 12초 평균 ≥ 80km/h 가속 추세)
 *  - 국토교통부 표준노드링크 도로등급(`rd_rank_h=101` 고속국도)
 *  - GPS 정확도(≤25m) · 표고(고가·성토 구간 보조) · 진행 방위 정합(경로 접선과 30° 이내)
 *
 * 한 번 고속도로로 판정되면(진입) 옆 일반도로 스냅 점프를 막는 **히스테리시스**로 유지하고,
 * 40km/h 미만이 3틱 연속이면 해제한다. 경로 스텝 자체가 고속도로면 항상 고속도로다.
 */
data class HighwayMatchInput(
    /** 경로 스텝이 말하는 도로 구분(HighwayClassifier) */
    val routeClass: RoadClass,
    val speedKmh: Float,
    val accuracyM: Float,
    val nowMs: Long,
    val headingDeg: Float = Float.NaN,
    val routeTangentDeg: Float = Float.NaN,
    /** 주변 OSM `motorway_link` 까지 거리(m). 모르면 -1 */
    val rampDistM: Double = -1.0,
    /** 주변 OSM 고속도로 이름(예: `경인고속도로`). 모르면 빈 문자열 */
    val motorwayName: String = "",
    /** 표준노드링크 도로등급(rd_rank_h). 0=모름 */
    val nodeLinkRank: Int = 0,
    /** 지금 스텝이 `고속도로 진입`을 명시하는지 */
    val stepSaysHighwayEntry: Boolean = false,
    /** GPS 표고(m). 모르면 NaN */
    val altitudeM: Float = Float.NaN
)

data class HighwayMatchResult(
    val roadClass: RoadClass,
    val overridden: Boolean,
    val confidence: Float,
    val reason: String
)

class HighwayMatchPolicy {

    companion object {
        /** 램프 근접 판정 거리(m) */
        const val RAMP_NEAR_M = 80.0
        /** 램프 진입 이력을 기억하는 시간(ms) */
        const val RAMP_MEMORY_MS = 180_000L
        /** 연속 속도 평균 창(ms) */
        const val SPEED_WINDOW_MS = 12_000L
        /** 가속 추세 판정: 창 안 최소 측정 수 */
        const val SPEED_MIN_SAMPLES = 3
        /** 고속도로 주행으로 보는 평균 속도(km/h) */
        const val HIGHWAY_SUSTAIN_KMH = 80f
        /** 고속도로 진입 후보가 되는 산술 평균 상한(km/h) */
        const val HIGHWAY_PARTIAL_KMH = 70f
        /** 램프 진입을 인정하는 최소 속도(km/h) */
        const val HIGHWAY_ENTER_KMH = 60f
        /** 정확도 상한(m) */
        const val ACCURACY_GOOD_M = 25f
        /** 고속도로로 판정(진입)하는 점수 */
        const val ENTER_SCORE = 0.60f
        /** 고속도로 유지(히스테리시스) 점수 — 진입 문턱보다 낮게 두어 옆 길 스냅 점프로 바로 풀리지 않게 한다 */
        const val HOLD_SCORE = 0.30f
        /** 해제를 검토하는 저속 기준(km/h) */
        const val EXIT_SPEED_KMH = 40f
        /** 저속 3틱 연속이면 해제 */
        const val EXIT_CONFIRM_COUNT = 3
        /** 표준노드링크 고속국도 도로등급 코드 */
        const val NODE_LINK_HIGHWAY_RANK = 101
        /** 성토·고가 구간 보조 표고(m) */
        const val ALTITUDE_HIGHWAY_M = 10f
        /** 진행 방위 정합 판정 각도(도) */
        const val HEADING_ALIGN_DEG = 30f
        /** 표준노드링크 등급 보너스 */
        const val SCORE_RAMP = 0.35f
        const val SCORE_SPEED_FULL = 0.30f
        const val SCORE_SPEED_PARTIAL = 0.15f
        const val SCORE_NODE_LINK = 0.40f
        const val SCORE_ACCURACY = 0.10f
        const val SCORE_HEADING = 0.05f
        const val SCORE_ALTITUDE = 0.05f
    }

    private var rampSeenAtMs: Long = 0L
    private var rampSeen: Boolean = false
    private var active: Boolean = false
    private var lowSpeedCount: Int = 0
    private var lastMotorwayName: String = ""
    private val speedWindow = ArrayDeque<Pair<Long, Float>>()

    val isActive: Boolean get() = active
    val motorwayName: String get() = lastMotorwayName

    /** 새 경로·새 주행 시작 시 호출 */
    fun reset() {
        rampSeenAtMs = 0L
        rampSeen = false
        active = false
        lowSpeedCount = 0
        lastMotorwayName = ""
        speedWindow.clear()
    }

    fun update(input: HighwayMatchInput): HighwayMatchResult {
        // 속도 창 정리
        while (speedWindow.isNotEmpty() && input.nowMs - speedWindow.first().first > SPEED_WINDOW_MS) {
            speedWindow.removeFirst()
        }
        if (input.speedKmh.isFinite() && input.speedKmh >= 0f) {
            speedWindow.addLast(input.nowMs to input.speedKmh)
            while (speedWindow.size > 30) speedWindow.removeFirst()
        }

        // 램프 진입 이력
        if (input.rampDistM in 0.0..RAMP_NEAR_M && input.speedKmh >= HIGHWAY_ENTER_KMH) {
            rampSeenAtMs = input.nowMs
            rampSeen = true
            if (input.motorwayName.isNotBlank()) lastMotorwayName = input.motorwayName
        }
        if (input.stepSaysHighwayEntry) {
            rampSeenAtMs = input.nowMs
            rampSeen = true
            if (input.motorwayName.isNotBlank()) lastMotorwayName = input.motorwayName
        }

        // 경로 스텝이 이미 고속도로 — 그대로 유지
        if (input.routeClass.isHighway) {
            active = false
            lowSpeedCount = 0
            return HighwayMatchResult(RoadClass.HIGHWAY, overridden = false, confidence = 0.95f, reason = "route_step")
        }

        var score = 0f
        val why = ArrayList<String>()
        val sinceRamp = if (rampSeen) input.nowMs - rampSeenAtMs else Long.MAX_VALUE
        if (sinceRamp in 0..RAMP_MEMORY_MS) {
            score += SCORE_RAMP
            why.add("ramp")
        }
        val avg = if (speedWindow.size >= SPEED_MIN_SAMPLES) {
            speedWindow.sumOf { it.second.toDouble() }.toFloat() / speedWindow.size
        } else input.speedKmh
        if (speedWindow.size >= SPEED_MIN_SAMPLES && avg >= HIGHWAY_SUSTAIN_KMH) {
            score += SCORE_SPEED_FULL
            why.add("speed80+")
        } else if (speedWindow.size >= 2 && avg >= HIGHWAY_PARTIAL_KMH) {
            score += SCORE_SPEED_PARTIAL
            why.add("speed70+")
        }
        if (input.nodeLinkRank == NODE_LINK_HIGHWAY_RANK) {
            score += SCORE_NODE_LINK
            why.add("node_link_101")
        }
        if (input.accuracyM.isFinite() && input.accuracyM in 0f..ACCURACY_GOOD_M) {
            score += SCORE_ACCURACY
            why.add("acc")
        }
        if (headingAligned(input.headingDeg, input.routeTangentDeg)) {
            score += SCORE_HEADING
            why.add("heading")
        }
        if (input.altitudeM.isFinite() && input.altitudeM >= ALTITUDE_HIGHWAY_M) {
            score += SCORE_ALTITUDE
            why.add("altitude")
        }

        // 해제 히스테리시스: 저속이 연속으로 유지되면 해제
        if (input.speedKmh.isFinite() && input.speedKmh < EXIT_SPEED_KMH) lowSpeedCount++ else lowSpeedCount = 0

        if (active) {
            if (lowSpeedCount >= EXIT_CONFIRM_COUNT) {
                active = false
                return HighwayMatchResult(RoadClass.GENERAL, overridden = false, confidence = score, reason = "released_low_speed")
            }
            if (score >= HOLD_SCORE) {
                return HighwayMatchResult(RoadClass.HIGHWAY, overridden = true, confidence = score, reason = "hold:" + why.joinToString("+"))
            }
            active = false
        }
        if (score >= ENTER_SCORE) {
            active = true
            return HighwayMatchResult(RoadClass.HIGHWAY, overridden = true, confidence = score, reason = "enter:" + why.joinToString("+"))
        }
        return HighwayMatchResult(RoadClass.GENERAL, overridden = false, confidence = score, reason = "")
    }

    private fun headingAligned(headingDeg: Float, tangentDeg: Float): Boolean {
        if (!headingDeg.isFinite() || !tangentDeg.isFinite()) return false
        val d = ((headingDeg - tangentDeg) % 360f + 540f) % 360f - 180f
        return abs(d) <= HEADING_ALIGN_DEG
    }
}
