package com.rokid.hud.phone

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * v2.24: 제한속도 우선순위 판정 — 순수 계산이라 JVM 단위 테스트로 검증한다(`SpeedLimitResolverTest`).
 *
 * 사용자 피드백(2026-12-17): *"제한속도 틀리잖아. 제한속도 지도정보 다시확인하고"*
 *
 * v2.23까지는 TMAP `nearToRoad`(가까운 도로 찾기) 값을 **반경 300m 동안 무조건 최우선**으로 고정
 * 캐시했다. 그래서
 *  - 옆 골목(30km/h) 링크가 잡히면 간선도로에서 30이 뜨고,
 *  - 고가·램프(80km/h) 링크가 잡히면 시내 도로에서 80이 뜨고,
 *  - `nearToRoad` 의 `speed` 가 소통 속도(교통 흐름)인 링크에서 그 값이 법정 제한속도로 표시됐다.
 *
 * v2.24 우선순위:
 *  1. 어린이보호구역 안 → 30km/h (도로교통법)
 *  2. 구간단속 구간 안 → 그 구간의 제한속도(단속 기준)
 *  3. 진행 방향 전방 300m 이내 경찰청 단속카메라의 제한속도(실제 단속 기준)
 *  4. OSM Overpass `maxspeed` — 진행 방위와 나란한 도로 선분만 채택([OverpassSpeedLimitClient])
 *  5. TMAP `nearToRoad` — 반경 40m·캐시 80m·회전 시 무효화 + [RoadCategory] 상식 범위 검증
 *
 * Overpass 값이 있고 TMAP 값과 20km/h 이상 어긋나면 Overpass 를 채택하고, TMAP 값이 도로 등급의
 * 상식 범위를 벗어나면(예: 고속국도인데 50) 그 값을 버리고 등급 표준 제한속도를 쓴다.
 */
enum class SpeedLimitSource {
    /** v3.6: 사용자가 직접 제보한 제한속도(위치·도로명·카메라 ID) — 최우선 */
    USER_OVERRIDE,
    SCHOOL_ZONE,
    SECTION,
    CAMERA_AHEAD,
    OSM,
    TMAP,
    ROAD_CATEGORY_STANDARD,
    NONE
}

/** 제한속도 판정 입력 — 서비스가 모은 값을 그대로 담는다(모르는 값은 -1). */
data class SpeedLimitInputs(
    /** 어린이보호구역 안인지 */
    val inSchoolZone: Boolean = false,
    /** 구간단속 구간 안인지 */
    val sectionActive: Boolean = false,
    val sectionLimitKmh: Int = -1,
    /** 진행 방향 전방 300m 이내 경찰청 단속카메라의 제한속도(없으면 -1) */
    val cameraAheadLimitKmh: Int = -1,
    /** OSM Overpass 진행 방위 일치 도로의 maxspeed(없으면 -1) */
    val osmLimitKmh: Int = -1,
    /** TMAP nearToRoad 제한속도(없으면 -1) */
    val tmapLimitKmh: Int = -1,
    /** TMAP nearToRoad 원도로등급(0~12, 모르면 -1) */
    val tmapRoadCategory: Int = -1,
    /** v3.6: 사용자 제보 제한속도(없으면 -1) — 가장 먼저 적용한다. */
    val userOverrideKmh: Int = -1
)

/** 판정 결과 — 제한속도와 그 근거. */
data class SpeedLimitChoice(val limitKmh: Int, val source: SpeedLimitSource)

/**
 * TMAP Road API `roadCategory`(원도로등급) 별 상식 범위와 표준 제한속도.
 *
 * 코드 정의(SK open API 문서): 0 고속국도, 1 도시고속화도로, 2 국도, 3 국가지원지방도, 4 지방도,
 * 5~7 주요도로, 8 기타도로, 9 이면도로, 10 페리항로, 11 단지내도로, 12 이면도로2.
 */
object RoadCategory {

    /** 도로 등급의 표준 제한속도(km/h). 모르면 -1. */
    fun standardKmh(category: Int): Int = when (category) {
        0 -> 100      // 고속국도
        1 -> 80       // 도시고속화도로
        2 -> 60       // 국도
        3 -> 60       // 국가지원지방도
        4 -> 50       // 지방도
        5, 6, 7 -> 50 // 주요도로
        8 -> 40       // 기타도로
        9 -> 30       // 이면도로
        11 -> 20      // 단지내도로
        12 -> 30      // 이면도로2
        else -> -1    // 10 페리항로·미기재
    }

    /**
     * 이 등급에서 상식적으로 나올 수 있는 제한속도인지.
     * 고속국도·도시고속화도로인데 60 이하, 주요도로인데 30 이하 같은 값은 이상치로 본다.
     * 등급을 모르면([category] < 0 또는 10) 값만 보고 5~160 범위로 판단한다.
     */
    fun isPlausible(speedKmh: Int, category: Int): Boolean {
        if (speedKmh !in 5..160) return false
        val (min, max) = rangeKmh(category) ?: return true
        return speedKmh in min..max
    }

    /** 등급별 (최소, 최대) 상식 범위. 페리항로·미기재는 null(범위 판단 없음). */
    fun rangeKmh(category: Int): Pair<Int, Int>? = when (category) {
        0 -> 70 to 120        // 고속국도: 60 이하·120 초과는 이상치
        1 -> 70 to 110        // 도시고속화도로: 60 이하·110 초과는 이상치
        2 -> 40 to 90         // 국도
        3, 4 -> 30 to 80      // 국가지원지방도·지방도
        5, 6, 7 -> 40 to 80   // 주요도로: 30 이하(이면도로 값)는 이상치
        8 -> 10 to 70         // 기타도로
        9, 12 -> 10 to 60     // 이면도로
        11 -> 10 to 40        // 단지내도로
        else -> null
    }
}

/** 제한속도 우선순위 판정기. 상태가 없어 매 위치 갱신마다 그대로 호출한다. */
class SpeedLimitResolver {

    companion object {
        /** 어린이보호구역 안 법정 제한속도(km/h) */
        const val SCHOOL_ZONE_LIMIT_KMH = 30
        /** 전방 단속카메라 제한속도를 제한속도로 채택하는 거리(m) */
        const val CAMERA_AHEAD_RANGE_M = 300.0
        /** 전방 판정 반각(도) — v5.7: 45° → 30° (옆 도로·교차로 카메라를 같은 도로로 오해하지 않게) */
        const val CAMERA_AHEAD_HALF_ANGLE_DEG = 30f
        /** 좌우 허용 폭(m) — v5.7: 거리에 따라 넓어지던 기울기(0.28)를 없애고 18m 고정으로 쓴다 */
        const val CAMERA_LATERAL_BASE_M = 18.0
        /** v4 연기: 예전 거리 비례 측방 허용(300m 앞 102m) — v5.7 부터는 쓰지 않는다 */
        const val CAMERA_LATERAL_SLOPE = 0.28
        /** OSM 과 TMAP 이 이만큼 어긋나면 OSM(진행 방위 일치)을 채택한다. */
        const val OSM_TMAP_DISAGREE_KMH = 20
    }

    /** 입력을 우선순위대로 판정한다. */
    fun resolve(input: SpeedLimitInputs): SpeedLimitChoice {
        // v3.6: 사용자가 직접 제보한 제한속도가 있으면 최우선으로 적용한다 — 같은 지점/도로를 다시 지날 때도 유지된다.
        if (input.userOverrideKmh in 5..180) {
            return SpeedLimitChoice(input.userOverrideKmh, SpeedLimitSource.USER_OVERRIDE)
        }
        if (input.inSchoolZone) return SpeedLimitChoice(SCHOOL_ZONE_LIMIT_KMH, SpeedLimitSource.SCHOOL_ZONE)
        if (input.sectionActive && input.sectionLimitKmh > 0) {
            return SpeedLimitChoice(input.sectionLimitKmh, SpeedLimitSource.SECTION)
        }
        if (input.cameraAheadLimitKmh > 0) {
            return SpeedLimitChoice(input.cameraAheadLimitKmh, SpeedLimitSource.CAMERA_AHEAD)
        }

        val category = input.tmapRoadCategory
        val osmOk = input.osmLimitKmh > 0 && RoadCategory.isPlausible(input.osmLimitKmh, category)
        val tmapOk = input.tmapLimitKmh > 0 && RoadCategory.isPlausible(input.tmapLimitKmh, category)

        // 4) OSM — 진행 방위와 나란한 도로만 골라 왔으므로 TMAP 보다 정확하다.
        if (osmOk) return SpeedLimitChoice(input.osmLimitKmh, SpeedLimitSource.OSM)
        // 5) TMAP — 등급 상식 범위 안일 때만.
        if (tmapOk) return SpeedLimitChoice(input.tmapLimitKmh, SpeedLimitSource.TMAP)
        // 둘 다 이상치거나 없으면 도로 등급 표준 제한속도.
        val standard = RoadCategory.standardKmh(category)
        if (standard > 0) return SpeedLimitChoice(standard, SpeedLimitSource.ROAD_CATEGORY_STANDARD)
        // 등급도 모르면 값이라도 있는 쪽(이상치는 이미 걸러졌다).
        if (input.osmLimitKmh > 0) return SpeedLimitChoice(input.osmLimitKmh, SpeedLimitSource.OSM)
        if (input.tmapLimitKmh > 0) return SpeedLimitChoice(input.tmapLimitKmh, SpeedLimitSource.TMAP)
        return SpeedLimitChoice(-1, SpeedLimitSource.NONE)
    }

    /**
     * 진행 방향 전방 [rangeM] 안에서 가장 가까운 **제한속도가 있는** 경찰청 단속카메라의 제한속도.
     * 방위를 모르면 가장 가까운 카메라의 값(거리만 보고)을 쓴다. 없으면 -1.
     */
    fun cameraAheadLimit(
        cameras: List<SpeedCamera>,
        lat: Double,
        lng: Double,
        headingDeg: Float?,
        rangeM: Double = CAMERA_AHEAD_RANGE_M
    ): Int {
        var bestDist = Double.MAX_VALUE
        var bestLimit = -1
        for (cam in cameras) {
            if (cam.maxspeedKmh !in 5..160) continue
            val d = haversineM(lat, lng, cam.lat, cam.lng)
            if (d > rangeM || d >= bestDist) continue
            if (headingDeg != null) {
                val camBearing = bearingDeg(lat, lng, cam.lat, cam.lng).toFloat()
                val angle = angleDelta(camBearing, headingDeg)
                val forward = d * cos(Math.toRadians(angle.toDouble()))
                val lateral = d * sin(Math.toRadians(angle.toDouble()))
                val ahead = angle <= CAMERA_AHEAD_HALF_ANGLE_DEG && forward > 0.0 &&
                    lateral <= CAMERA_LATERAL_BASE_M
                if (!ahead) continue
            }
            bestDist = d
            bestLimit = cam.maxspeedKmh
        }
        return bestLimit
    }
}

/** 두 위경도 사이 거리(m). */
internal fun haversineM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
    val r = 6371000.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLng = Math.toRadians(lng2 - lng1)
    val a = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
    return r * 2 * kotlin.math.asin(sqrt(a))
}

/** (lat1,lng1) → (lat2,lng2) 방위(도, 0=북). */
internal fun bearingDeg(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
    val phi1 = Math.toRadians(lat1)
    val phi2 = Math.toRadians(lat2)
    val dLng = Math.toRadians(lng2 - lng1)
    val y = sin(dLng) * cos(phi2)
    val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLng)
    return (Math.toDegrees(kotlin.math.atan2(y, x)) + 360.0) % 360.0
}

/** 두 방위의 최단 각도 차이(도, 0~180). */
internal fun angleDelta(a: Float, b: Float): Float {
    val d = ((a - b) % 360f + 540f) % 360f - 180f
    return abs(d)
}
