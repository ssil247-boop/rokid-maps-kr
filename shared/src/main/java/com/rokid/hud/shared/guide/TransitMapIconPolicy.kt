package com.rokid.hud.shared.guide

import kotlin.math.cos
import kotlin.math.sqrt

/**
 * v0.76 (TRANSIT-MAP-ICON-01): **대중교통 지도(미니맵)에 버스정류장·지하철역 아이콘 표시**.
 *
 * 발니님 요청(2026-12-25): `"대중교통시 버스정류장,지하철역 지도에 그림으로 표시"`.
 *
 * 폰이 대중교통 경로의 실제 정류장·역 좌표(공개 경로 응답의 `transitStops`)에서만 만들어
 * `StateMessage.transitPois` 로 보내고, 안경·폰 지도는 그것을 같은 아이콘 규칙으로 그린다.
 * 좌표를 모르는 정류장은 넣지 않는다(지어낸 위치 금지).
 */
data class TransitMapPoi(
    /** `bus`(버스정류장) | `subway`(지하철역·기차역) */
    val kind: String,
    val lat: Double,
    val lng: Double,
    val name: String
)

object TransitMapIconPolicy {

    const val KIND_BUS = "bus"
    const val KIND_SUBWAY = "subway"

    /** 한 번에 보낼 최대 개수(가까운 순) */
    const val MAX_POIS = 6
    /** 이름 최대 글자 수 */
    const val MAX_NAME_CHARS = 12
    /** 미니맵에 표시할 반경(m) — 도보 미니맵(약 37m)보다 넓은 대중교통 미니맵 기준 */
    const val MAP_RADIUS_M = 600.0
    /** 같은 아이콘끼리 이보다 가까우면 하나만 표시(밀집 제어, m) */
    const val MIN_SPACING_M = 18.0

    /** 대중교통 수단 표기 → 아이콘 종류. */
    fun kindOf(transitType: String): String {
        val t = transitType.trim().lowercase()
        return if (t.contains("sub") || t.contains("train") || t.contains("rail") || t.contains("metro") ||
            t.contains("ktx") || t.contains("srt") || t.contains("지하철") || t.contains("기차")
        ) KIND_SUBWAY else KIND_BUS
    }

    /** 좌표가 유효한지(한국 권역 밖·0,0 제외). */
    fun validCoord(lat: Double, lng: Double): Boolean =
        lat.isFinite() && lng.isFinite() && lat != 0.0 && lng != 0.0 && lat in 33.0..39.0 && lng in 124.0..132.0

    fun haversineM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * Math.sin(dLng / 2) * Math.sin(dLng / 2)
        return 2 * r * Math.asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    private fun cleanName(name: String): String = name.trim().replace("|", " ").replace(";", " ").take(MAX_NAME_CHARS)

    /** v0.77 (WALK-TRANSIT-DEMO-ICON-01 ②): 지도에 그림과 함께 표시할 정류장·역 이름 라벨 — 비면 빈 문자열. */
    fun labelOf(name: String?): String = cleanName(name.orEmpty())

    /** `kind|lat|lng|name;…` 로 직렬화한다(빈 목록이면 빈 문자열). */
    fun encode(pois: List<TransitMapPoi>): String {
        if (pois.isEmpty()) return ""
        val seen = HashSet<String>()
        val out = ArrayList<String>()
        for (p in pois) {
            if (!validCoord(p.lat, p.lng)) continue
            val kind = if (p.kind == KIND_SUBWAY) KIND_SUBWAY else KIND_BUS
            val name = cleanName(p.name)
            val key = "$kind|${"%.6f".format(java.util.Locale.US, p.lat)}|${"%.6f".format(java.util.Locale.US, p.lng)}"
            if (!seen.add(key)) continue
            out.add("$kind|${"%.6f".format(java.util.Locale.US, p.lat)}|${"%.6f".format(java.util.Locale.US, p.lng)}|$name")
            if (out.size >= MAX_POIS) break
        }
        return out.joinToString(";")
    }

    /** 직렬화 문자열을 읽는다. 잘못된 항목은 조용히 버린다. */
    fun decode(encoded: String?): List<TransitMapPoi> {
        val s = encoded?.trim().orEmpty()
        if (s.isEmpty()) return emptyList()
        val out = ArrayList<TransitMapPoi>()
        for (part in s.split(";")) {
            val f = part.split("|")
            if (f.size < 3) continue
            val kind = if (f[0].trim() == KIND_SUBWAY) KIND_SUBWAY else KIND_BUS
            val lat = f[1].trim().toDoubleOrNull() ?: continue
            val lng = f[2].trim().toDoubleOrNull() ?: continue
            if (!validCoord(lat, lng)) continue
            val name = if (f.size >= 4) f[3].trim().take(MAX_NAME_CHARS) else ""
            out.add(TransitMapPoi(kind, lat, lng, name))
            if (out.size >= MAX_POIS) break
        }
        return out
    }

    /**
     * 지금 위치 주변에 보일 아이콘만 고른다 — 가까운 순, [maxCount] 개까지.
     * 같은 종류 아이콘이 [minSpacingM] 안에 겹치면 가까운 것만 남긴다(축척 밀집 제어).
     */
    fun visible(
        pois: List<TransitMapPoi>,
        lat: Double,
        lng: Double,
        radiusM: Double = MAP_RADIUS_M,
        maxCount: Int = MAX_POIS,
        minSpacingM: Double = MIN_SPACING_M
    ): List<TransitMapPoi> {
        if (pois.isEmpty() || !validCoord(lat, lng)) return emptyList()
        val sorted = pois
            .filter { validCoord(it.lat, it.lng) }
            .map { it to haversineM(lat, lng, it.lat, it.lng) }
            .filter { it.second <= radiusM }
            .sortedBy { it.second }
        val out = ArrayList<TransitMapPoi>()
        for ((p, _) in sorted) {
            if (out.any { it.kind == p.kind && haversineM(it.lat, it.lng, p.lat, p.lng) < minSpacingM }) continue
            out.add(p)
            if (out.size >= maxCount) break
        }
        return out
    }
}
