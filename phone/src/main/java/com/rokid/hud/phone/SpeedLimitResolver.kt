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
    /** v6.3: 국토교통부 표준노드링크 공식 max_spd 보강 */
    NODE_LINK,
    /** v6.8: 한국도로공사 「고속도로 구간별 제한속도」 공식 CSV(15085958) */
    OFFICIAL_HIGHWAY,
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
    val userOverrideKmh: Int = -1,
    /** v6.3 지시 1: 표준노드링크 경량 인덱스의 공식 max_spd(없으면 -1) */
    val nodeLinkLimitKmh: Int = -1,
    /** v6.8: 한국도로공사 공식 구간별 제한속도 CSV 조회값(고속국도 본선, 없으면 -1) */
    val officialHighwayLimitKmh: Int = -1,
    /** v0.70 (속도-03): 도로명/등급으로 고속도로 본선임이 확인됨 — TMAP 등급이 없어도 공식 CSV 우선 */
    val highwayRoadClass: Boolean = false,
    /** v0.70 (RD-01): 편도 차로수(모르면 -1) — 일반도로 편도 2차로 이상이면 법정 기본 80 */
    val lanesPerDirection: Int = -1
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

    /**
     * 도로 등급의 표준 제한속도(km/h). 모르면 -1.
     * v0.70 (RD-01): 도로교통법 시행규칙 제19조(2026-12-03 시행) 기준 —
     *   일반도로(그 외) 60, **편도 2차로 이상 80**. 국도·국지도·지방도 모두 60 이 기본이고
     *   편도 차로수([lanes])를 알면 2차로 이상일 때 80 을 쓴다(도시부 50 구분은 데이터 있을 때만).
     */
    fun standardKmh(category: Int, lanes: Int = -1): Int = when (category) {
        0 -> 100      // 고속국도
        1 -> 80       // 도시고속화도로
        2, 3, 4 -> if (lanes >= 2) 80 else 60  // 국도·국지도·지방도 — 편도 2차로↑ 80, 기본 60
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
    /**
     * v6.7 (8): 도로 법정 제한속도로 쓸 수 있는 값인지 — 한국 법정 제한속도는 10km/h 단위다.
     * TMAP `nearToRoad` 의 `speed` 는 소통 속도(예: 73km/h)인 링크가 있어, 10 단위가 아닌 값은
     * 법정 제한속도가 아니라 교통 흐름 값으로 보고 버린다(제한속도 오표시 원인).
     */
    fun isLegalLimitKmh(speedKmh: Int): Boolean = speedKmh in 10..160 && speedKmh % 10 == 0

    fun isPlausible(speedKmh: Int, category: Int): Boolean {
        if (!isLegalLimitKmh(speedKmh)) return false
        // v0.91 (#7 COLLECTED-ROAD-DATA-AUDIT-AND-CLARITY-01): 10km/h 는 어떤 도로 등급에서도 제한속도가 아니다
        //   (등급 미상(-1) → rangeKmh null → true 덕분에 봉오대로에서 limit=10 이 표시되던 오탐 차단).
        if (speedKmh < 20) return false
        val (min, max) = rangeKmh(category) ?: return true
        return speedKmh in min..max
    }

    /** 등급별 (최소, 최대) 상식 범위. 페리항로·미기재는 null(범위 판단 없음). */
    /**
     * v6.8 (F-04): **전방 단속카메라 제한속도** 채택 가능 범위.
     *  - 등급을 모르면(-1) 30·40 같은 보호구역·이면도로 카메라 값은 기각한다(50 이상만).
     *  - 고속국도(0)는 본선 카메라만 80~120 — 램프·합류부 70 카메라가 본선 110을 덮지 않게 한다.
     */
    fun cameraPlausible(speedKmh: Int, category: Int): Boolean {
        if (!isLegalLimitKmh(speedKmh)) return false
        if (category < 0) return speedKmh >= 50
        if (category == 0) return speedKmh in 80..120
        return isPlausible(speedKmh, category)
    }

    /**
     * v0.84 (HIGHWAY-GRADE-NEG1-GUARD-01): TMAP 등급이 -1(미상)인데 도로명·구간이 고속도로면
     * OSM·TMAP 의 50·60(램프·측도 제한)은 고속 본선 제한으로 신뢰하지 않는다 — 공식 CSV·카메라·표준값에 맡긴다.
     */
    fun ungradedHighwayRampLimit(speedKmh: Int, category: Int, highwayRoadClass: Boolean): Boolean =
        category < 0 && highwayRoadClass && speedKmh in 10..60

    fun rangeKmh(category: Int): Pair<Int, Int>? = when (category) {
        0 -> 70 to 120        // 고속국도: 60 이하·120 초과는 이상치
        1 -> 70 to 110        // 도시고속화도로: 60 이하·110 초과는 이상치
        2 -> 30 to 90         // v0.70 (RD-03): 국도 30 카메라(보호구역 포함)도 허용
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
        /** v6.2: 이 만큼(±m) 안이면 좌우 구분 없이 일치로 본다 */
        const val CAMERA_CENTER_BAND_M = 4.0
        /** v6.2: 반대편 형제 카메라를 찾는 최대 거리(m) */
        const val CAMERA_SIBLING_RANGE_M = 60.0

        /** v6.2: 진행 방향 기준 좌우 부호 있는 측방 거리(m, +오른쪽). */
        fun signedLateralM(lat: Double, lng: Double, headingDeg: Float, camLat: Double, camLng: Double): Double {
            val d = haversineM(lat, lng, camLat, camLng)
            val b = bearingDeg(lat, lng, camLat, camLng).toFloat()
            val angle = ((b - headingDeg) % 360f + 540f) % 360f - 180f
            return d * sin(Math.toRadians(angle.toDouble()))
        }

        /**
         * v6.2 P1-A2 → v0.70 (SC-02): 카메라 directionCode 와 진행 방향 일치 여부(보수적).
         *  - 0(미기재)·3 → 일치(단, v0.84 (CAMERA-FWD-DCODE3-CURVE-01) 원천 ITLPC 대조에서 3의 79.5%가
         *    단방향 화살표 표기로 확인돼 — '양방향' 가정은 정정하고 [CameraForwardDirPolicy.evaluate] 에서
         *    3도 왼쪽 반대차로·인접 쌍 측방 규칙을 적용한다).
         *  - **같은 위치(≤15m)에 다른 directionCode 쌍**이 있으면 측방 양수(우리 차선) 쪽만 우리 방향으로 본다.
         *  - 오른쪽(측방 > 0)에 다른 drc 형제 카메라가 있으면 왼쪽에 있는 이 카메라는 반대방향으로 기각.
         *  - 형제 카메라가 없으면 측방이 −3.5m 이하(반대차선으로 볼 근거)인 카메라는 기각한다 — 농촌 국도
         *    한 방향 단속 배치에서 반대차선 카메라가 600m 예고·300m 경고를 울리던 오경보 수정.
         */
        fun cameraDirectionMatches(
            cam: SpeedCamera,
            lat: Double,
            lng: Double,
            headingDeg: Float?,
            allCameras: List<SpeedCamera>
        ): Boolean {
            if (cam.directionCode == 0 || cam.directionCode == 3) return true
            if (headingDeg == null || !headingDeg.isFinite()) return true
            val latSide = signedLateralM(lat, lng, headingDeg, cam.lat, cam.lng)
            val closePair = allCameras.any { other ->
                other !== cam && other.directionCode != 0 && other.directionCode != 3 &&
                    other.directionCode != cam.directionCode &&
                    haversineM(cam.lat, cam.lng, other.lat, other.lng) <= 15.0
            }
            if (closePair) return latSide >= 0.0
            val hasOppositeOnRight = allCameras.any { other ->
                other !== cam && other.directionCode != 0 && other.directionCode != 3 &&
                    other.directionCode != cam.directionCode &&
                    (cam.roadNameHash == 0 || other.roadNameHash == 0 || cam.roadNameHash == other.roadNameHash) &&
                    haversineM(cam.lat, cam.lng, other.lat, other.lng) <= CAMERA_SIBLING_RANGE_M &&
                    signedLateralM(lat, lng, headingDeg, other.lat, other.lng) > 0.0
            }
            if (hasOppositeOnRight) return false
            return latSide > -3.5
        }
    }

    /** 입력을 우선순위대로 판정한다.
     *  v6.2 (P1-A1·S-06): 보호구역·구간단속이 사용자/공용 승인 정정보다 우선한다.
     *   - 어린이보호구역 안: 법정 30km/h 가 상한이고, 20km/h 보호구역·전방 카메라·OSM 등에
     *     20 같은 더 낮은 제한이 있으면 그 값을 따른다(정정 50이 30을 덮지 못함).
     *   - 구간단속 구간 안: 구간 제한속도(정정이 덮지 못함).
     */
    fun resolve(input: SpeedLimitInputs): SpeedLimitChoice {
        val category = input.tmapRoadCategory
        if (input.inSchoolZone) {
            // v6.7 (8): 보호구역 안은 20·30(법정 상한)만 인정 — 10 같은 비법정 값·표준노드링크도 후보에 넣는다
            val candidates = listOf(
                input.cameraAheadLimitKmh, input.osmLimitKmh, input.tmapLimitKmh,
                input.userOverrideKmh, input.nodeLinkLimitKmh
            ).filter { it in 20..SCHOOL_ZONE_LIMIT_KMH }
            val zoneLimit = (candidates.minOrNull() ?: SCHOOL_ZONE_LIMIT_KMH)
            return SpeedLimitChoice(zoneLimit, SpeedLimitSource.SCHOOL_ZONE)
        }
        if (input.sectionActive && input.sectionLimitKmh > 0) {
            return SpeedLimitChoice(input.sectionLimitKmh, SpeedLimitSource.SECTION)
        }
        // v3.6: 사용자가 직접 제보한 제한속도 — 보호구역·구간단속 밖에서 최우선
        // v0.70 (속도-10): 법정 10단위(10..160, %10==0)만 인정 — "제한속도 55" 같은 값이 그대로 뜨지 않게
        if (RoadCategory.isLegalLimitKmh(input.userOverrideKmh)) {
            return SpeedLimitChoice(input.userOverrideKmh, SpeedLimitSource.USER_OVERRIDE)
        }

        val osmOk = input.osmLimitKmh > 0 && RoadCategory.isPlausible(input.osmLimitKmh, category) &&
            !RoadCategory.ungradedHighwayRampLimit(input.osmLimitKmh, category, input.highwayRoadClass)
        val tmapOk = input.tmapLimitKmh > 0 && RoadCategory.isPlausible(input.tmapLimitKmh, category) &&
            !RoadCategory.ungradedHighwayRampLimit(input.tmapLimitKmh, category, input.highwayRoadClass)
        val officialOk = input.officialHighwayLimitKmh in 60..130 && input.officialHighwayLimitKmh % 10 == 0

        // v6.8 → v0.70 (속도-02·03): 고속도로 본선(등급 0 또는 도로명 고속도로)은 한국도로공사 공식
        //   구간별 제한속도가 **전방 단속카메라(300m)·OSM 보다 먼저**다 — 램프·요금소 80/100 카메라가
        //   본선 110/120 을 덮지 않게 한다. TMAP 등급이 -1 이어도 highwayRoadClass 면 공식 우선.
        if (officialOk && (category == 0 || input.highwayRoadClass)) {
            return SpeedLimitChoice(input.officialHighwayLimitKmh, SpeedLimitSource.OFFICIAL_HIGHWAY)
        }
        // v6.8 (F-04): 전방 카메라 제한속도도 법정 10단위·등급별 카메라 범위를 통과해야 쓴다
        //   (고속국도 옆 30·70 카메라가 본선을 덮던 오표시, 등급 미상 30 카메라 오표시 차단)
        if (input.cameraAheadLimitKmh > 0 && RoadCategory.cameraPlausible(input.cameraAheadLimitKmh, category)) {
            return SpeedLimitChoice(input.cameraAheadLimitKmh, SpeedLimitSource.CAMERA_AHEAD)
        }
        // 4) OSM — 진행 방위와 나란한 도로만 골라 왔으므로 TMAP 보다 정확하다.
        if (osmOk) return SpeedLimitChoice(input.osmLimitKmh, SpeedLimitSource.OSM)
        // 4-b) v6.3: 표준노드링크 공식 max_spd 보강 — v0.70 (속도-10) 등급 상식 범위도 검증
        // v0.91 (#7): 하한 20 — 10km/h 노드링크 값은 버린다.
        if (input.nodeLinkLimitKmh in 20..140 && input.nodeLinkLimitKmh % 10 == 0 &&
            RoadCategory.isPlausible(input.nodeLinkLimitKmh, category)) {
            return SpeedLimitChoice(input.nodeLinkLimitKmh, SpeedLimitSource.NODE_LINK)
        }
        // 4-c) v6.8: 공식 고속도로 CSV 값이 남아 있으면(등급이 0이 아니게 잡힌 경우) 여기서도 인정
        if (officialOk) return SpeedLimitChoice(input.officialHighwayLimitKmh, SpeedLimitSource.OFFICIAL_HIGHWAY)
        // 5) TMAP — 등급 상식 범위 안일 때만.
        if (tmapOk) return SpeedLimitChoice(input.tmapLimitKmh, SpeedLimitSource.TMAP)
        // 둘 다 이상치거나 없으면 도로 등급 표준 제한속도.
        val standard = RoadCategory.standardKmh(category, input.lanesPerDirection)
        if (standard > 0) return SpeedLimitChoice(standard, SpeedLimitSource.ROAD_CATEGORY_STANDARD)
        // 등급도 모르면 값이라도 있는 쪽(이상치는 이미 걸러졌다).
        if (osmOk) return SpeedLimitChoice(input.osmLimitKmh, SpeedLimitSource.OSM)
        if (tmapOk) return SpeedLimitChoice(input.tmapLimitKmh, SpeedLimitSource.TMAP)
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
            // v6.7 (8): 법정 10단위가 아닌 값은 제한속도로 쓰지 않는다
            if (!RoadCategory.isLegalLimitKmh(cam.maxspeedKmh)) continue
            // v6.2 S-14: 과속 단속 비트가 없는 신호전용 카메라의 maxspeed 는 도로 제한속도로 덮지 않는다
            if (!cam.hasSpeedEnforcement) continue
            val d = haversineM(lat, lng, cam.lat, cam.lng)
            if (d > rangeM || d >= bestDist) continue
            if (headingDeg != null) {
                // v0.84 (CAMERA-AHEAD-LIMIT-POLICY-01): 실주행 카메라 전방 판정도 v0.83 의 진행방면 정책
                //   (부호 없는 측방은 왼쪽 카메라를 통과시키던 옛 기준)과 같은 [CameraForwardDirPolicy] 로 통일한다.
                if (!CameraForwardDirPolicy.isForward(cam, lat, lng, headingDeg, cameras)) continue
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
