package com.rokid.hud.shared.guide

import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * v0.71 (APT-01): **출발지·도착지 아파트 단지 외곽 경계 + 개별 동 윤곽** — 순수 정책(공용).
 *
 * OSM Overpass 응답에서 `landuse=residential/apartments`(단지 경계)와 `building=apartments`·
 * `name` 이 `○○동`/`○○아파트` 인 건물(개별 동)을 골라 4단 밝기 레이어로 만든다.
 *  - level 1 = 100% (대상 동 — 좌표에 가장 가까운 아파트 동)
 *  - level 2 = 40%  (단지 외곽 경계 · 60m 안 주변 동)
 *  - level 3 = 22%  (그 밖의 주변 동·건물)
 * 아파트 데이터가 없으면 기존처럼 가장 가까운 건물 하나만 level 1 로 돌려준다(동작 보존).
 */
data class AptPolygon(
    val points: List<DoubleArray>,
    /** 1=100% · 2=40% · 3=22% */
    val level: Int,
    val label: String = "",
    /** `target`·`boundary`·`dong`·`building` */
    val kind: String = "building"
)

data class AptSite(
    val polygons: List<AptPolygon>,
    val title: String = "",
    val isApartment: Boolean = false
)

object ApartmentOutlinePolicy {

    const val LEVEL_TARGET = 1
    const val LEVEL_MAIN = 2
    const val LEVEL_FAINT = 3
    /** 이 거리 안의 주변 동은 40%(level 2), 그 밖은 22%(level 3) */
    const val NEARBY_DONG_M = 60.0
    /** 윤곽을 찾는 기본 반경(m) */
    const val RADIUS_M = 150.0
    /** 안경으로 보내는 직렬화 문자열 상한 */
    const val FIELD_MAX_CHARS = 1200
    /** 단지에 넣는 도형 최대 개수(대상 동 1 + 경계 1 + 주변 동 8) */
    const val MAX_POLYGONS = 10

    private fun centroid(pts: List<DoubleArray>): DoubleArray {
        var sLat = 0.0; var sLng = 0.0
        for (p in pts) { sLat += p[0]; sLng += p[1] }
        val n = pts.size.coerceAtLeast(1)
        return doubleArrayOf(sLat / n, sLng / n)
    }

    private fun distM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = (lat2 - lat1) * 111_320.0
        val dLng = (lng2 - lng1) * 111_320.0 * cos(Math.toRadians(lat1))
        return sqrt(dLat * dLat + dLng * dLng)
    }

    /** 이름이 아파트 동 번호/명칭인가 — `102동`, `래미안 102동`, `303동` 등. */
    fun isDongName(name: String): Boolean {
        val n = name.trim()
        if (n.isEmpty()) return false
        if (Regex("""\d{1,4}\s*동""").containsMatchIn(n)) return true
        return n.endsWith("아파트") || n.contains("단지")
    }

    /** 건물 이름 → 짧은 동 표시(`래미안 102동` → `102동`). 동 번호가 없으면 이름 그대로(최대 10자). */
    fun shortDongName(name: String): String {
        val n = name.trim()
        val m = Regex("""(\d{1,4}\s*동)""").find(n)
        if (m != null) return m.groupValues[1].replace(" ", "")
        return n.take(10)
    }

    /**
     * Overpass `out geom` 응답(JSON) → [AptSite].
     * `elements[].tags` 와 `geometry[]` 만 사용한다(출처 OSM ODbL).
     */
    fun parseOverpass(body: String, lat: Double, lng: Double): AptSite {
        val json = try { JSONObject(body) } catch (_: Exception) { return AptSite(emptyList()) }
        val elements = json.optJSONArray("elements") ?: return AptSite(emptyList())

        data class Raw(val pts: List<DoubleArray>, val name: String, val building: String, val landuse: String, val center: DoubleArray)
        val raws = ArrayList<Raw>()
        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            val tags = el.optJSONObject("tags") ?: JSONObject()
            val building = tags.optString("building", "").trim().lowercase()
            val landuse = tags.optString("landuse", "").trim().lowercase()
            val name = tags.optString("name", "").trim()
            if (building.isEmpty() && landuse.isEmpty()) continue
            val pts = parseGeometry(el)
            if (pts.size < PlaceOutlineCodec.MIN_POINTS) continue
            val c = centroid(pts)
            if (distM(lat, lng, c[0], c[1]) > RADIUS_M * 1.6) continue
            raws.add(Raw(pts, name, building, landuse, c))
        }
        if (raws.isEmpty()) return AptSite(emptyList())

        val isAptBuilding = { r: Raw ->
            r.building in setOf("apartments", "residential", "dormitory") ||
                (r.name.isNotEmpty() && isDongName(r.name) && (r.building.isNotEmpty() || r.landuse.isEmpty()))
        }
        val isBoundary = { r: Raw ->
            (r.landuse == "residential" && r.building.isEmpty()) || r.landuse == "apartments"
        }
        val aptBuildings = raws.filter { isAptBuilding(it) && !isBoundary(it) }
        val boundaries = raws.filter(isBoundary)
        val apt = aptBuildings.isNotEmpty() || boundaries.isNotEmpty()

        val out = ArrayList<AptPolygon>()
        var title = ""
        if (apt) {
            // 대상 동 = 좌표에 가장 가까운 아파트 동(없으면 가장 가까운 건물)
            val targetPool = if (aptBuildings.isNotEmpty()) aptBuildings else raws.filter { it.building.isNotEmpty() }
            val target = targetPool.minByOrNull { distM(lat, lng, it.center[0], it.center[1]) }
            if (target != null) {
                out.add(AptPolygon(target.pts, LEVEL_TARGET, shortDongName(target.name), "target"))
                title = target.name.ifBlank { shortDongName(target.name) }
            }
            // 단지 외곽 경계(가장 가까운 것 하나) → 40%
            boundaries.minByOrNull { distM(lat, lng, it.center[0], it.center[1]) }?.let { b ->
                out.add(AptPolygon(b.pts, LEVEL_MAIN, b.name.take(16), "boundary"))
                if (title.isEmpty()) title = b.name.take(16)
            }
            // 주변 동 — 가까운 순 60m 안 40%, 그 밖 22%
            val neighbors = aptBuildings.filter { it !== target && it !== boundaries.firstOrNull { b -> b === it } }
                .sortedBy { distM(lat, lng, it.center[0], it.center[1]) }
            for (n in neighbors) {
                if (out.size >= MAX_POLYGONS) break
                val d = distM(lat, lng, n.center[0], n.center[1])
                val level = if (d <= NEARBY_DONG_M) LEVEL_MAIN else LEVEL_FAINT
                out.add(AptPolygon(n.pts, level, shortDongName(n.name), "dong"))
            }
            // 아파트가 아닌 일반 건물(주차장·상가 등)은 가장 가까운 하나만 22%
            raws.filter { it !in aptBuildings && it !in boundaries }
                .minByOrNull { distM(lat, lng, it.center[0], it.center[1]) }
                ?.let { other ->
                    if (out.size < MAX_POLYGONS) out.add(AptPolygon(other.pts, LEVEL_FAINT, other.name.take(10), "building"))
                }
        } else {
            // 아파트가 아니면 기존 v0.69 동작: 가장 가까운 건물 하나만 100%
            val nearest = raws.filter { it.building.isNotEmpty() }
                .minByOrNull { distM(lat, lng, it.center[0], it.center[1]) }
            if (nearest != null) out.add(AptPolygon(nearest.pts, LEVEL_TARGET, nearest.name.take(12), "building"))
        }
        return AptSite(out, title, apt)
    }

    private fun parseGeometry(el: JSONObject): List<DoubleArray> {
        val out = ArrayList<DoubleArray>()
        val geom = el.optJSONArray("geometry")
        if (geom != null) {
            for (j in 0 until geom.length()) {
                val g = geom.optJSONObject(j) ?: continue
                val glat = g.optDouble("lat", Double.NaN)
                val glng = g.optDouble("lon", Double.NaN)
                if (glat.isFinite() && glng.isFinite()) out.add(doubleArrayOf(glat, glng))
            }
            if (out.size >= PlaceOutlineCodec.MIN_POINTS) return out
        }
        // relation(out geom) → members[].geometry
        out.clear()
        val members = el.optJSONArray("members")
        if (members != null) {
            for (m in 0 until members.length()) {
                val mem = members.optJSONObject(m) ?: continue
                val mg = mem.optJSONArray("geometry") ?: continue
                for (j in 0 until mg.length()) {
                    val g = mg.optJSONObject(j) ?: continue
                    val glat = g.optDouble("lat", Double.NaN)
                    val glng = g.optDouble("lon", Double.NaN)
                    if (glat.isFinite() && glng.isFinite()) out.add(doubleArrayOf(glat, glng))
                }
            }
        }
        return out
    }

    /** 레이어 목록 → 상태 메시지 문자열 (`PlaceOutlineCodec.encodeLayered`). 비면 빈 문자열. */
    fun encode(polygons: List<AptPolygon>): String =
        PlaceOutlineCodec.encodeLayered(polygons.map { it.level to it.points }, FIELD_MAX_CHARS)

    /** 이 도형 목록이 아파트 단지(동 여러 개·단지 경계)인가. */
    fun looksLikeApartment(polygons: List<AptPolygon>): Boolean =
        polygons.any { it.kind == "boundary" || it.kind == "dong" } || polygons.count { it.kind == "target" } > 0 && polygons.size > 1
}
