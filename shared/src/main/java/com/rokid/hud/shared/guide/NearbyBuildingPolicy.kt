package com.rokid.hud.shared.guide

import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * v0.98 (#5 A3 `v0.98-NEARBY-BUILDING-HEIGHT-OUTLINE-01`) — **주변 대형 건물 높이·외곽선 정책** — 순수 Kotlin.
 *
 * 실측(2027-01-02): 서울 bbox 에서 `building`+`height` 18,377동 · `building:levels` 28,687동.
 * OSM Overpass(무료·ODbL)에서 현재 위치 160m 안, **높이/층수가 있고 5층(15m) 이상**인 대형 건물만 골라
 * 얇은 외곽선(level 3 = faint, [PlaceOutlineCodec] 재사용)으로 그린다.
 *  - 폰 지도: 상위 [PHONE_MAX] 8동 (이름 있으면 라벨)
 *  - 안경: 하단 미니맵·도보만 상위 [HUD_MAX] 3동 (상단 50% 순검정 유지)
 * 데이터가 없으면 아무것도 그리지 않는다(추정 금지).
 */
data class NearbyBuildingItem(
    val name: String,
    val lat: Double,
    val lng: Double,
    val heightM: Double,
    val level: Int,
    /** 외곽선 점 목록 [lat, lng] — 닫힌 폴리곤 */
    val polygon: List<DoubleArray>
)

object NearbyBuildingPolicy {

    /** 조회 반경(m) */
    const val RADIUS_M = 160.0
    /** 5층(층당 3m) 이상 = 15m */
    const val MIN_LEVELS = 5
    const val METERS_PER_LEVEL = 3.0
    const val MIN_HEIGHT_M = MIN_LEVELS * METERS_PER_LEVEL
    const val PHONE_MAX = 8
    /** v0.98 기본값 — v0.99 (#2 `v0.99-MUSE-REVIEW-CHECKS-01`): 안경 표시 수는 설정으로 조절(기본 3동, 1~5동) */
    const val HUD_MAX = 3
    const val HUD_MAX_DEFAULT = HUD_MAX
    const val HUD_MAX_MIN = 1
    const val HUD_MAX_MAX = 5
    /** 안경 주변 건물 표시 ON/OFF 설정 키(SharedPreferences `rokid_glasses`) */
    const val PREF_HUD_ENABLED = "nb_ol_hud_enabled"
    const val PREF_HUD_MAX = "nb_ol_hud_max"
    const val DEFAULT_HUD_ENABLED = true

    /** v0.99 (#2): 안경 주변 건물 표시 수를 안전 범위(1~5동)로 고정. */
    fun clampHudMax(v: Int): Int = v.coerceIn(HUD_MAX_MIN, HUD_MAX_MAX)
    /** 조회 응답 상한 — `out tags geom 24` */
    const val QUERY_LIMIT = 24
    const val CELL_TTL_MS = 30L * 60L * 1000L
    const val MOVE_M = 120.0

    /** OSM `height`(예: `45`, `45 m`, `45.5m`) 또는 `building:levels`(예: `15`) → 높이(m). 모르면 0. */
    fun heightMeters(heightTag: String?, levelsTag: String?): Double {
        val h = parseMeters(heightTag)
        if (h > 0.0) return h
        val lv = levelsTag?.trim()?.toDoubleOrNull() ?: 0.0
        if (lv > 0.0 && lv.isFinite()) return lv * METERS_PER_LEVEL
        return 0.0
    }

    /** `height` 태그 문자열 → m. `45 m` · `45m` · `45` 모두 45.0. */
    fun parseMeters(raw: String?): Double {
        val t = raw?.trim()?.lowercase().orEmpty()
        if (t.isEmpty()) return 0.0
        val m = Regex("([0-9]+(?:\\.[0-9]+)?)").find(t) ?: return 0.0
        val v = m.groupValues[1].toDoubleOrNull() ?: return 0.0
        if (!v.isFinite() || v <= 0.0) return 0.0
        // `45'`·`150 ft` 같은 피트 단위는 m 로 환산
        return if (t.contains("ft") || t.contains("feet")) v * 0.3048 else v
    }

    /** 층수 태그 → 정수 층(모르면 0). */
    fun levels(levelsTag: String?): Int {
        val t = levelsTag?.trim().orEmpty()
        return Regex("([0-9]+)").find(t)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }

    /** 높이/층수 태그가 5층(15m) 이상인 대형 건물인가. */
    fun isLarge(heightTag: String?, levelsTag: String?): Boolean =
        heightMeters(heightTag, levelsTag) >= MIN_HEIGHT_M

    /** 거리(m) — 위경도 평면 근사(160m 반경 판정용). */
    fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = (lat2 - lat1) * 111_320.0
        val dLng = (lng2 - lng1) * 111_320.0 * cos(Math.toRadians(lat1))
        return sqrt(dLat * dLat + dLng * dLng)
    }

    /**
     * 대형 건물 목록을 가까운 순으로 최대 [max]동 고른다. 반경 [RADIUS_M] 밖·15m 미만·폴리곤 없는 항목은 뺀다.
     * 높이가 같으면 가까운 순 — 도보·미니맵에서 눈에 띄는 순서.
     */
    fun select(items: List<NearbyBuildingItem>, lat: Double, lng: Double, max: Int): List<NearbyBuildingItem> {
        if (items.isEmpty()) return emptyList()
        return items
            .filter { it.heightM >= MIN_HEIGHT_M && it.polygon.size >= 3 && (it.lat != 0.0 || it.lng != 0.0) }
            .map { it to distanceM(lat, lng, it.lat, it.lng) }
            .filter { it.second <= RADIUS_M }
            .sortedWith(compareBy<Pair<NearbyBuildingItem, Double>> { it.second }.thenByDescending { it.first.heightM })
            .take(max)
            .map { it.first }
    }

    /** 여러 동을 level 3(faint) 레이어 문자열로 인코딩 — `3:poly1|3:poly2|…`. 없으면 빈 문자열. */
    fun encodeOutline(items: List<NearbyBuildingItem>, maxChars: Int = PlaceOutlineCodec.MAX_FIELD_CHARS): String {
        val parts = ArrayList<String>()
        for (it in items) {
            val enc = PlaceOutlineCodec.encode(it.polygon)
            if (enc.isEmpty()) continue
            parts.add("3:$enc")
        }
        while (parts.isNotEmpty() && parts.joinToString("|").length > maxChars) {
            parts.removeAt(parts.size - 1)
        }
        return parts.joinToString("|")
    }

    /** 픽셀 반올림 없이 표시용 높이 한 줄 — `15층 · 45m`. */
    fun heightLabel(levels: Int, heightM: Double): String {
        val h = heightM.roundToInt()
        return listOf(
            if (levels > 0) "${levels}층" else "",
            if (h > 0) "${h}m" else ""
        ).filter { it.isNotEmpty() }.joinToString(" · ")
    }
}
