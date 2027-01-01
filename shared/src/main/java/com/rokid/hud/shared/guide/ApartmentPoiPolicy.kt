package com.rokid.hud.shared.guide

import com.rokid.hud.shared.protocol.LandmarkItem
import kotlin.math.hypot
import kotlin.math.pow

/**
 * v0.97 (#3 `v0.97-MAP-LANDMARK-APARTMENT-ICON-01`): **아파트 랜드마크 선정·숨김 정책** — 순수 Kotlin.
 *
 * - 데이터는 OSM(Overpass) `building=apartments` / `landuse=residential` + 이름이 있는 실제 아파트만 쓴다
 *   (`MajorLandmarkClient` 가 조회, 추정·크롤링 0건). 종류는 [KIND] = `"apartment"`.
 * - **폰 지도**: 일정 줌 이상([MAP_MIN_ZOOM])에서만 보이고, 화면 픽셀 거리가 [MAP_MIN_GAP_PX] 보다 가까운
 *   (겹치는) 아파트는 하나만 남긴다. 최대 [MAP_MAX]곳.
 * - **안경 HUD 하단 교차로 영역**: 가장 가까운 아파트 최대 [HUD_MAX]곳만, 짧은 축약 이름([ApartmentLabelShortener])으로.
 */
object ApartmentPoiPolicy {

    const val KIND = "apartment"
    /** HUD 하단 교차로 영역에 그릴 수 있는 최대 개수 */
    const val HUD_MAX = 2
    /** 폰 지도에 한 번에 그릴 수 있는 최대 개수 */
    const val MAP_MAX = 3
    /** 폰 지도에서 아파트 아이콘을 표시하기 시작하는 최소 줌 */
    const val MAP_MIN_ZOOM = 15.5
    /** 폰 지도에서 두 아파트 아이콘·이름이 겹치지 않아야 하는 최소 픽셀 간격 */
    const val MAP_MIN_GAP_PX = 96.0
    /** 안경 HUD 에 띄울 최대 거리(m) — 너무 먼 아파트는 표시하지 않는다 */
    const val HUD_MAX_RADIUS_M = 700.0

    /**
     * v0.98 (#1 + A2): **동 번호만 있는 이름** — 아파트 단지 이름이 아니라 개별 동(101동·712 등)이다.
     * 삼산동 실측: `building=apartments` 172동 중 156동(91%)이 `712`·`101`·`가` 같은 동 번호 이름이라
     * 지도 라벨로 쓰면 단지명이 가려진다. 숫자만·`숫자+동`·한 글자(가/나…)·`…동`만 있는 이름을 제외한다.
     */
    fun isNumericDongName(name: String?): Boolean {
        val n = name?.trim().orEmpty()
        if (n.isEmpty()) return true
        if (n.length <= 1) return true
        if (Regex("^\\d+$").matches(n)) return true
        if (Regex("^\\d+\\s*(동|호|차)$").matches(n)) return true
        if (Regex("^[가-힣]\\s*동?$").matches(n) && n.length <= 2) return true
        if (Regex("^[A-Za-z]?\\d+\\s*(동|호)$").matches(n)) return true
        return false
    }

    /** 종류·이름으로 아파트 후보인지 판정한다. v0.98: 동 번호 이름은 아파트 이름으로 인정하지 않는다. */
    fun isApartment(kind: String?, name: String?): Boolean {
        val k = kind?.trim()?.lowercase().orEmpty()
        val n = name?.trim().orEmpty()
        if (isNumericDongName(n)) return false
        if (k == KIND || k == "apartments" || k == "residential") return true
        return n.endsWith("아파트") || n.endsWith("아파트단지")
    }

    /** v0.98 (#1): 목적지 주변 가점 — 목적지까지 거리(m)를 우선 정렬 키로 쓴다. 도착지 좌표가 없으면 현재 위치 거리. */
    fun rankDistanceM(currentDistM: Double, itemLat: Double, itemLng: Double, destLat: Double, destLng: Double): Double {
        val hasDest = destLat != 0.0 || destLng != 0.0
        if (!hasDest) return currentDistM
        val dd = haversineM(destLat, destLng, itemLat, itemLng)
        // 목적지에서 500m 안이면 목적지 거리 중심으로 먼저 고른다(현재 위치 거리보다 우선).
        return if (dd <= 500.0) dd else currentDistM + dd * 0.25
    }

    data class Chip(val label: String, val item: LandmarkItem)

    /** 안경 HUD 하단 교차로 영역용 — 가장 가까운 아파트 최대 2곳(이름 중복 제거), 축약 라벨 포함. */
    fun selectForHud(
        landmarks: List<LandmarkItem>,
        lat: Double,
        lng: Double,
        max: Int = HUD_MAX,
        maxRadiusM: Double = HUD_MAX_RADIUS_M,
        destLat: Double = 0.0,
        destLng: Double = 0.0
    ): List<Chip> {
        if (landmarks.isEmpty()) return emptyList()
        val hasFix = lat != 0.0 || lng != 0.0
        val hasDest = destLat != 0.0 || destLng != 0.0
        val sorted = landmarks
            .filter { isApartment(it.kind, it.name) && it.name.isNotBlank() }
            .map { it to (if (hasFix) haversineM(lat, lng, it.lat, it.lng) else 0.0) }
            .filter { !hasFix || it.second <= maxRadiusM || (hasDest && haversineM(destLat, destLng, it.first.lat, it.first.lng) <= 500.0) }
            .sortedBy { rankDistanceM(it.second, it.first.lat, it.first.lng, destLat, destLng) }
        val out = ArrayList<Chip>(max)
        val seen = HashSet<String>()
        for ((item, _) in sorted) {
            val label = ApartmentLabelShortener.shorten(item.name)
            if (label.isBlank()) continue
            if (!seen.add(label)) continue
            out.add(Chip(label, item))
            if (out.size >= max) break
        }
        return out
    }

    /** 웹 메르카토르 월드 픽셀 좌표(줌 [zoom], 256px 타일 기준). */
    fun worldPx(lat: Double, lng: Double, zoom: Double): DoubleArray {
        val scale = 256.0 * 2.0.pow(zoom)
        val x = (lng + 180.0) / 360.0 * scale
        val sinLat = kotlin.math.sin(Math.toRadians(lat))
        val y = (0.5 - kotlin.math.ln((1 + sinLat) / (1 - sinLat)) / (4 * Math.PI)) * scale
        return doubleArrayOf(x, y)
    }

    /**
     * 폰 지도용 — 저줌([MAP_MIN_ZOOM] 미만)이면 빈 목록. 현재 위치에서 가까운 순으로 보되,
     * 먼저 고른 아파트와 화면 픽셀 거리가 [MAP_MIN_GAP_PX] 안이면 숨긴다(라벨 겹침 방지).
     */
    fun selectForMap(
        landmarks: List<LandmarkItem>,
        zoom: Double,
        lat: Double,
        lng: Double,
        max: Int = MAP_MAX,
        minGapPx: Double = MAP_MIN_GAP_PX,
        destLat: Double = 0.0,
        destLng: Double = 0.0
    ): List<LandmarkItem> {
        if (zoom < MAP_MIN_ZOOM) return emptyList()
        val hasFix = lat != 0.0 || lng != 0.0
        val candidates = landmarks
            .filter { isApartment(it.kind, it.name) && it.name.isNotBlank() }
            .map { it to (if (hasFix) haversineM(lat, lng, it.lat, it.lng) else 0.0) }
            .sortedBy { rankDistanceM(it.second, it.first.lat, it.first.lng, destLat, destLng) }
        val chosen = ArrayList<LandmarkItem>(max)
        val chosenPx = ArrayList<DoubleArray>(max)
        for ((item, _) in candidates) {
            if (chosen.size >= max) break
            val px = worldPx(item.lat, item.lng, zoom)
            val overlaps = chosenPx.any { hypot(it[0] - px[0], it[1] - px[1]) < minGapPx }
            if (overlaps) continue
            chosen.add(item)
            chosenPx.add(px)
        }
        return chosen
    }

    fun haversineM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371000.0
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = Math.toRadians(lat2 - lat1)
        val dl = Math.toRadians(lng2 - lng1)
        val a = kotlin.math.sin(dp / 2) * kotlin.math.sin(dp / 2) +
            kotlin.math.cos(p1) * kotlin.math.cos(p2) * kotlin.math.sin(dl / 2) * kotlin.math.sin(dl / 2)
        return r * 2 * kotlin.math.asin(kotlin.math.sqrt(a))
    }
}
