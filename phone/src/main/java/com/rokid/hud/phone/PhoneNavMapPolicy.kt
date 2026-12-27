package com.rokid.hud.phone

import com.rokid.hud.shared.guide.RouteStylePolicy
import com.rokid.hud.shared.protocol.Waypoint
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * v3.8 **폰 내비 지도 정책** — 도보 근접 줌·주행 줌 복귀·내 위치 오프셋·방향 화살표 계산.
 *
 * 사용자 요청(2026-12-18): *"도보안내시 지도와 비율 참고해"* (네이버 지도 도보 안내 화면).
 *
 * - 도보 안내 중(대중교통 내 도보 구간 포함)은 차량 줌(16.5)보다 훨씬 가까운 **18.8** 로 확대한다.
 * - 버스·지하철·차량 탑승 구간으로 바뀌면 주행 줌 **16.5**(16.0~17.0 범위)로 부드럽게 복귀한다
 *   (`stepZoom` 이 200ms 틱마다 최대 [ZOOM_STEP_PER_TICK] 씩 옮긴다).
 * - 내 위치(방향 화살표/콘)는 지도 화면 가운데보다 **32% 아래**(30~35% 범위)에 두어 앞쪽 진행 경로가
 *   넓게 보이게 한다(osmdroid `MapView.setMapCenterOffset(0, userOffsetPx(h))`).
 * - 안드로이드 API에 의존하지 않는 순수 계산이라 JVM 단위 테스트로 검증한다(`PhoneNavMapV38Test`).
 */
object PhoneNavMapPolicy {

    /** 도보 근접 줌 — 브리프 기준 18.5~19.0 */
    const val WALK_ZOOM = 18.8
    const val WALK_ZOOM_MIN = 18.5
    const val WALK_ZOOM_MAX = 19.0
    /** 주행(차량·버스·지하철) 줌 — 브리프 기준 16.0~17.0 */
    const val DRIVE_ZOOM = 16.5
    const val DRIVE_ZOOM_MIN = 16.0
    const val DRIVE_ZOOM_MAX = 17.0
    /** 200ms 틱마다 줌을 옮기는 최대 폭 — 도보↔주행 전환이 부드럽게 보인다 */
    const val ZOOM_STEP_PER_TICK = 0.30
    /** 내 위치를 지도 가운데보다 아래로 내리는 비율(화면 높이 기준) — 30~35% */
    const val USER_OFFSET_FRACTION = 0.32f
    const val USER_OFFSET_FRACTION_MIN = 0.30f
    const val USER_OFFSET_FRACTION_MAX = 0.35f
    /** 경로선 위 방향 화살표(▲) 간격·최대 개수 */
    const val ARROW_INTERVAL_M = 55.0
    const val ARROW_MAX_COUNT = 90

    /**
     * v0.71 (WALK-01): **도보 모드 지도 2배 확대** — 타일 최대 줌(19)에 걸려 줌 레벨을 더 올릴 수 없어
     * 지도 뷰 자체를 2배 확대한다. 차량·자전거(주행) 모드는 1.0 유지.
     */
    const val WALK_SCALE_FACTOR = 2.0f

    /** 이동 구간에 맞는 목표 줌 레벨. */
    fun targetZoom(walking: Boolean): Double = if (walking) WALK_ZOOM else DRIVE_ZOOM

    /** v0.71 (WALK-01): 지도 뷰 화면 배율 — 도보 2.0, 그 밖 1.0. */
    fun mapScale(walking: Boolean): Float = if (walking) WALK_SCALE_FACTOR else 1f

    /** 현재 줌을 목표 쪽으로 최대 [maxStep] 만큼만 옮긴다(부드러운 전환). */
    fun stepZoom(current: Double, target: Double, maxStep: Double = ZOOM_STEP_PER_TICK): Double {
        if (!current.isFinite()) return target
        if (!target.isFinite()) return current
        val delta = target - current
        if (abs(delta) <= maxStep) return target
        return current + if (delta > 0) maxStep else -maxStep
    }

    /** 내 위치 마커를 지도 가운데보다 아래로 내리는 오프셋(px). */
    fun userOffsetPx(mapHeightPx: Int): Int =
        if (mapHeightPx <= 0) 0 else (mapHeightPx * USER_OFFSET_FRACTION).toInt()

    /** 내 위치 마커를 지도 가운데보다 아래로 내리는 오프셋(px, 실수). */
    fun userOffsetPx(mapHeightPx: Float): Float =
        if (mapHeightPx <= 0f) 0f else mapHeightPx * USER_OFFSET_FRACTION

    /** 위도 [latDeg]·줌 [zoom] 에서 1px 이 나타내는 거리(m) — 웹 메르카토르 기준. */
    fun metersPerPixel(zoom: Double, latDeg: Double): Double =
        156_543.03392 * cos(Math.toRadians(latDeg)) / 2.0.pow(zoom)

    // ── 경로선 스타일(도보 점선 vs 실선) ────────────────────────────────

    /** 스텝 목록을 [RouteStylePolicy.StepAnchor] 목록으로 바꾼다(도보 타입 = WALK). */
    fun anchorsOf(steps: List<NavigationStep>): List<RouteStylePolicy.StepAnchor> =
        steps.map {
            RouteStylePolicy.StepAnchor(
                it.locationLat, it.locationLng, RouteStylePolicy.isWalkType(it.transitType)
            )
        }

    /** 경로의 세그먼트별 도보 여부(길이 = waypoints.size - 1). */
    fun walkingSegments(result: RouteResult): BooleanArray =
        RouteStylePolicy.walkingSegments(result.mode, result.waypoints, anchorsOf(result.steps))

    /** 안경 전송용 도보 구간 범위 문자열 `"0-14,32-40"`. 도보 구간이 없으면 빈 문자열. */
    fun walkRangesOf(result: RouteResult): String =
        RouteStylePolicy.formatRanges(walkingSegments(result))

    // ── 실선 구간 방향 화살표 ──────────────────────────────────────────

    /** 경로선 위 방향 화살표 한 개 — 위치와 진행 방위(도, 0=북). */
    data class RouteArrow(val lat: Double, val lng: Double, val bearingDeg: Double)

    /**
     * 실선 구간 경로선을 따라 [intervalM] 간격으로 방향 화살표를 찍는다.
     * 경로가 길면 화살표가 [maxArrows] 개를 넘지 않도록 간격을 넓힌다.
     */
    fun arrowsAlong(
        points: List<Waypoint>,
        intervalM: Double = ARROW_INTERVAL_M,
        maxArrows: Int = ARROW_MAX_COUNT
    ): List<RouteArrow> {
        if (points.size < 2 || intervalM <= 0.0 || maxArrows <= 0) return emptyList()
        var total = 0.0
        for (i in 0 until points.size - 1) {
            total += haversineM(points[i].latitude, points[i].longitude, points[i + 1].latitude, points[i + 1].longitude)
        }
        if (total <= 0.0) return emptyList()
        val step = maxOf(intervalM, total / maxArrows)
        val out = ArrayList<RouteArrow>()
        var nextAt = step * 0.6
        var acc = 0.0
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            val segLen = haversineM(a.latitude, a.longitude, b.latitude, b.longitude)
            if (segLen <= 0.0) continue
            val bearing = bearingDeg(a.latitude, a.longitude, b.latitude, b.longitude)
            while (nextAt <= acc + segLen && out.size < maxArrows) {
                val t = ((nextAt - acc) / segLen).coerceIn(0.0, 1.0)
                out.add(
                    RouteArrow(
                        a.latitude + (b.latitude - a.latitude) * t,
                        a.longitude + (b.longitude - a.longitude) * t,
                        bearing
                    )
                )
                nextAt += step
            }
            acc += segLen
            if (out.size >= maxArrows) break
        }
        return out
    }

    private fun haversineM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6_371_000.0
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = Math.toRadians(lat2 - lat1)
        val dl = Math.toRadians(lng2 - lng1)
        val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * r * kotlin.math.asin(sqrt(a))
    }

    private fun bearingDeg(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lng2 - lng1)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        var d = Math.toDegrees(atan2(y, x))
        if (d < 0) d += 360.0
        return d
    }

    /** v4.6: 폰 지도 위 경로선 시인성 — 바깥 케이싱(짙은 남색·넓은 선)과 안쪽 밝은 코어(파란 실선) 색·굵기. */
    const val ROUTE_CASING_COLOR = 0xCC08254A.toInt()
    const val ROUTE_CORE_COLOR = 0xFF1E88E5.toInt()
    const val ROUTE_CASING_WIDTH = 30f
    const val ROUTE_CORE_WIDTH = 17f

    /**
     * v4.6: 폰 상단 배너용 구조물 진입 안내 한 줄 — `원이시루 터널 진입 280m`, `고가도로 진입 200m`, `진출로 150m`.
     * 구조물이 없으면 null. 거리는 10m 단위로 반올림(450m 안일 때만 붙인다).
     */
    fun structureBanner(kind: StructureKind, name: String = "", distM: Double = -1.0): String? {
        if (kind == StructureKind.NONE || kind == StructureKind.UNDERPASS) return null
        val label = name.trim().ifBlank { StructureAdvancePolicy.defaultLabel(kind) }
        val action = when (kind) {
            StructureKind.OVERPASS, StructureKind.TUNNEL, StructureKind.BRIDGE -> "$label 진입"
            StructureKind.EXIT -> label
            StructureKind.MERGE -> if (name.isBlank()) "합류 구간" else "$label 합류"
            else -> return null
        }
        val d = ((distM + 5.0) / 10.0).toInt() * 10
        return if (d in 1..450) "$action ${d}m" else action
    }

    /**
     * 방향 화살표(▲) 삼각형의 세 꼭짓점 — 앞쪽 끝(tip), 왼쪽 뒤, 오른쪽 뒤 순서.
     * [lengthM] 길이, [halfWidthM] 반폭(중심→뒤 모서리).
     */
    fun arrowTriangle(
        arrow: RouteArrow,
        lengthM: Double = 9.0,
        halfWidthM: Double = 4.5
    ): List<Waypoint> {
        val b = Math.toRadians(arrow.bearingDeg)
        val fwdEast = sin(b)
        val fwdNorth = cos(b)
        val rightEast = cos(b)
        val rightNorth = -sin(b)
        val latM = 111_320.0
        val lngM = 111_320.0 * cos(Math.toRadians(arrow.lat)).coerceAtLeast(1e-6)
        fun pt(fEast: Double, fNorth: Double): Waypoint =
            Waypoint(arrow.lat + fNorth / latM, arrow.lng + fEast / lngM)
        val tip = pt(fwdEast * lengthM * 0.5, fwdNorth * lengthM * 0.5)
        val baseEast = -fwdEast * lengthM * 0.5
        val baseNorth = -fwdNorth * lengthM * 0.5
        val left = pt(baseEast - rightEast * halfWidthM, baseNorth - rightNorth * halfWidthM)
        val right = pt(baseEast + rightEast * halfWidthM, baseNorth + rightNorth * halfWidthM)
        return listOf(tip, left, right)
    }
}
