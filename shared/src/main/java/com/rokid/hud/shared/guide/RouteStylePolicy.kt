package com.rokid.hud.shared.guide

import com.rokid.hud.shared.protocol.Waypoint
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * v3.8 **경로선 스타일 분류 정책** — 도보 구간(파란 점선 •••) vs 차량·대중교통 구간(굵은 실선 ▲▲▲).
 *
 * 사용자 요청(2026-12-18): *"도보안내시 지도와 비율 참고해"* — 네이버 지도 도보 안내 화면처럼
 * 걷는 구간은 원형 도트 점선, 버스·지하철·차량 구간은 굵은 실선(방향 화살표)으로 구분한다.
 *
 * - 경로 데이터는 웨이포인트([Waypoint]) 평면 목록과 스텝 목록으로 온다. 스텝마다 시작 좌표와
 *   도보 여부([StepAnchor.walking])를 주면, 웨이포인트 순서를 따라가며 **세그먼트(웨이포인트 i→i+1)별**
 *   도보 여부를 정한다.
 * - 대중교통 경로는 `도보 → 승차 → 도보 → 승차 …` 스텝이 순서대로 있고 각 스텝의 시작 좌표는
 *   경로선 위에 있으므로, 각 스텝 시작점에 가장 가까운 웨이포인트를 앞으로만 가며 찾아 구간을 나눈다.
 * - 안드로이드에 의존하지 않는 순수 계산이라 `shared` JVM 단위 테스트로 검증한다.
 */
object RouteStylePolicy {

    /**
     * 스텝 하나의 시작 좌표와 도보 여부. 좌표가 (0,0)이면 위치를 모르는 스텝으로 보고 건너뛴다.
     */
    data class StepAnchor(
        val lat: Double,
        val lng: Double,
        val walking: Boolean
    ) {
        val hasLocation: Boolean get() = !(lat == 0.0 && lng == 0.0)
    }

    /** 같은 스타일이 이어지는 세그먼트(웨이포인트 i→i+1) 범위 — 양 끝 포함. */
    data class Span(val startSeg: Int, val endSeg: Int, val walking: Boolean)

    /** 도보 타입인가 — `WALK`·`WALKING`·`FOOT`·`PEDESTRIAN`(대소문자 무시). */
    fun isWalkType(transitType: String?): Boolean {
        val t = transitType?.trim()?.lowercase().orEmpty()
        return t == "walk" || t == "walking" || t == "foot" || t == "pedestrian"
    }

    /** 전체 경로가 도보인 이동 수단인가. */
    fun isWalkMode(mode: String?): Boolean = mode?.trim()?.equals("walking", true) == true

    /** 대중교통 경로인가(도보/승차 구간 혼합). */
    fun isTransitMode(mode: String?): Boolean = mode?.trim()?.equals("transit", true) == true

    /**
     * 웨이포인트 목록에 대한 **세그먼트별 도보 여부**(길이 = waypoints.size - 1).
     *
     * - 도보 이동 수단(`walking`) → 모든 세그먼트가 도보(true).
     * - 차량(`driving`)·기타 → 모든 세그먼트가 실선(false).
     * - 대중교통(`transit`) → [anchors] 의 스텝 시작점을 웨이포인트에 순서대로 매칭해
     *   각 스텝 구간(그 스텝 시작 ~ 다음 스텝 시작)의 도보 여부를 채운다.
     */
    fun walkingSegments(
        mode: String?,
        waypoints: List<Waypoint>,
        anchors: List<StepAnchor>
    ): BooleanArray {
        val n = waypoints.size
        if (n < 2) return BooleanArray(0)
        val out = BooleanArray(n - 1)
        if (isWalkMode(mode)) {
            out.fill(true)
            return out
        }
        if (!isTransitMode(mode)) return out
        val valid = anchors.filter { it.hasLocation }
        if (valid.isEmpty()) return out

        // 각 스텝 시작점에 가장 가까운 웨이포인트 인덱스를 앞으로만 가며 찾는다(단조).
        val idx = IntArray(valid.size)
        var cursor = 0
        for (k in valid.indices) {
            val a = valid[k]
            var best = cursor
            var bestD = Double.MAX_VALUE
            for (i in cursor until n) {
                val d = haversineM(waypoints[i].latitude, waypoints[i].longitude, a.lat, a.lng)
                if (d < bestD) {
                    bestD = d
                    best = i
                }
            }
            idx[k] = best
            cursor = best
        }

        var anchor = 0
        var style = valid[0].walking
        for (i in 0 until n - 1) {
            while (anchor + 1 < valid.size && idx[anchor + 1] <= i) {
                anchor++
                style = valid[anchor].walking
            }
            out[i] = style
        }
        return out
    }

    /** 세그먼트 도보 여부 배열을 같은 스타일이 이어지는 [Span] 목록으로 묶는다. */
    fun spans(walking: BooleanArray): List<Span> {
        val out = ArrayList<Span>()
        if (walking.isEmpty()) return out
        var start = 0
        var cur = walking[0]
        for (i in 1 until walking.size) {
            if (walking[i] != cur) {
                out.add(Span(start, i - 1, cur))
                start = i
                cur = walking[i]
            }
        }
        out.add(Span(start, walking.size - 1, cur))
        return out
    }

    /** 도보 세그먼트 범위를 `"0-14,32-40"` 문자열로 압축한다(안경 전송용). 도보 구간이 없으면 빈 문자열. */
    fun formatRanges(walking: BooleanArray): String =
        spans(walking).filter { it.walking }.joinToString(",") { "${it.startSeg}-${it.endSeg}" }

    /** 압축 문자열 `"0-14,32-40"` 을 [IntRange] 목록으로 읽는다. 잘못된 토큰은 건너뛴다. */
    fun parseRanges(text: String?): List<IntRange> {
        if (text.isNullOrBlank()) return emptyList()
        val out = ArrayList<IntRange>()
        for (token in text.split(',')) {
            val t = token.trim()
            if (t.isEmpty()) continue
            val dash = t.indexOf('-')
            if (dash < 0) {
                val v = t.toIntOrNull() ?: continue
                if (v >= 0) out.add(v..v)
            } else {
                val a = t.substring(0, dash).trim().toIntOrNull() ?: continue
                val b = t.substring(dash + 1).trim().toIntOrNull() ?: continue
                if (a < 0 || b < a) continue
                out.add(a..b)
            }
        }
        return out
    }

    /** 압축 문자열을 세그먼트 도보 여부 배열(길이 = waypointCount - 1)로 되돌린다. */
    fun walkingSegmentsFromRanges(text: String?, waypointCount: Int): BooleanArray {
        if (waypointCount < 2) return BooleanArray(0)
        val out = BooleanArray(waypointCount - 1)
        for (r in parseRanges(text)) {
            if (r.first >= out.size || r.last < 0) continue
            val from = r.first.coerceAtLeast(0)
            val to = r.last.coerceAtMost(out.size - 1)
            for (i in from..to) out[i] = true
        }
        return out
    }

    /**
     * 안경 HUD 용 — 폰이 보내 온 `walkRanges` 로 세그먼트 도보 여부를 만든다.
     * `walkRanges` 가 비어 있고 이동 수단이 도보(`walking`)면 전체를 도보로 본다(구버전 폰 호환).
     */
    fun walkingSegmentsFor(walkRanges: String?, waypointCount: Int, travelMode: String?): BooleanArray {
        if (waypointCount < 2) return BooleanArray(0)
        val parsed = walkingSegmentsFromRanges(walkRanges, waypointCount)
        if (parsed.any { it }) return parsed
        if (walkRanges.isNullOrBlank() && isWalkMode(travelMode)) {
            return BooleanArray(waypointCount - 1) { true }
        }
        return parsed
    }

    private fun haversineM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6_371_000.0
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = Math.toRadians(lat2 - lat1)
        val dl = Math.toRadians(lng2 - lng1)
        val a = Math.sin(dp / 2) * Math.sin(dp / 2) + cos(p1) * cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2)
        return 2 * r * kotlin.math.asin(sqrt(a))
    }
}
