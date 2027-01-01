package com.rokid.hud.phone

import android.content.Context
import android.location.Geocoder
import android.os.Build
import com.rokid.hud.shared.guide.ApartmentOutlinePolicy
import com.rokid.hud.shared.guide.LocationLabelPolicy
import com.rokid.hud.shared.guide.PlaceDetailPolicy
import com.rokid.hud.shared.guide.PlaceOutlineCodec
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * v0.69 (6·8): **현재 위치 행정동 · 출발/도착 상세 명칭 · 건물 외곽선(OSM building 폴리곤)**.
 *
 *  - 행정동: NAVER Reverse Geocoding(키 있으면) → Android Geocoder → 실패 시 빈 문자열(기존 도로명 폴백).
 *  - 상세 명칭: 검색 결과 이름(건물명·관공서명·주차장명) + 행정동 (`인천경찰청 · 인천 서구 가정동`).
 *  - 건물 외곽선: OpenStreetMap 공개 Overpass API 의 `building` way geometry 만 사용한다(출처 OSM ODbL).
 *    데이터가 없으면 빈 문자열 — 없는 건물을 지어내지 않는다.
 */
data class PlaceInfo(
    val name: String = "",
    val adminLabel: String = "",
    val roadName: String = ""
)

object PlaceDetailClient {

    private const val TAG = "PlaceDetailClient"
    /** v0.98 (A1): 공용 엔드포인트·UA 단일 출처 */
    private const val OVERPASS_USER_AGENT = OverpassEndpoints.USER_AGENT
    private val OVERPASS_URLS = OverpassEndpoints.ENDPOINTS
    /** 건물 외곽선을 찾는 반경(m) */
    const val OUTLINE_RADIUS_M = 25.0
    /** 역지오코딩 실패 후 재시도 대기(ms) */
    private const val FAIL_BACKOFF_MS = 20_000L

    private val reverseCache = object : LinkedHashMap<String, PlaceInfo>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PlaceInfo>?): Boolean = size > 24
    }
    private val outlineCache = object : LinkedHashMap<String, String>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 12
    }
    @Volatile private var overpassFailUntil = 0L
    @Volatile private var naverFailUntil = 0L

    private fun key(lat: Double, lng: Double): String =
        String.format(Locale.US, "%.4f,%.4f", lat, lng)

    // ── 순수 파서 ─────────────────────────────────────────────────────────

    /**
     * NAVER Reverse Geocoding 응답(JSON) → [PlaceInfo].
     * `region.area1/2/3` = 시·도/시군구/동, `land.addition0.value` = 건물명.
     */
    fun parseNaverReverse(body: String): PlaceInfo {
        val json = try { JSONObject(body) } catch (_: Exception) { return PlaceInfo() }
        val results = json.optJSONArray("results") ?: return PlaceInfo()
        var name = ""
        var admin = ""
        var road = ""
        for (i in 0 until results.length()) {
            val r = results.optJSONObject(i) ?: continue
            val region = r.optJSONObject("region")
            if (admin.isBlank() && region != null) {
                admin = LocationLabelPolicy.composeAdminLabel(
                    region.optJSONObject("area1")?.optString("name"),
                    region.optJSONObject("area2")?.optString("name"),
                    region.optJSONObject("area3")?.optString("name")
                )
            }
            val land = r.optJSONObject("land")
            if (name.isBlank()) {
                val cand = listOfNotNull(
                    land?.optJSONObject("addition0")?.optString("value")?.trim(),
                    r.optJSONObject("addition0")?.optString("value")?.trim()
                ).firstOrNull { it.isNotBlank() && it.length in 2..40 && it.any { c -> !c.isDigit() && c != '-' } }
                if (cand != null) name = cand
            }
            if (road.isBlank()) {
                val roadName = land?.optString("name", "")?.trim().orEmpty()
                val num = land?.optString("number1", "")?.trim().orEmpty()
                if (roadName.isNotBlank()) road = listOf(roadName, num).filter { it.isNotBlank() }.joinToString(" ")
            }
        }
        return PlaceInfo(name = name, adminLabel = admin, roadName = road)
    }

    /**
     * OSM Overpass 응답(JSON) → [lat,lng] 폴리곤 점 목록. [lat],[lng] 에 가장 가까운 `building` 도형을 고른다.
     * 도형이 없으면 빈 목록.
     */
    fun parseOverpassOutline(body: String, lat: Double, lng: Double): List<DoubleArray> {
        val json = try { JSONObject(body) } catch (_: Exception) { return emptyList() }
        val elements = json.optJSONArray("elements") ?: return emptyList()
        var best: List<DoubleArray> = emptyList()
        var bestDist = Double.MAX_VALUE
        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            val geom = el.optJSONArray("geometry") ?: continue
            val pts = ArrayList<DoubleArray>(geom.length())
            var sumLat = 0.0; var sumLng = 0.0; var cnt = 0
            for (j in 0 until geom.length()) {
                val g = geom.optJSONObject(j) ?: continue
                val glat = g.optDouble("lat", Double.NaN)
                val glng = g.optDouble("lon", Double.NaN)
                if (!glat.isFinite() || !glng.isFinite()) continue
                pts.add(doubleArrayOf(glat, glng))
                sumLat += glat; sumLng += glng; cnt++
            }
            if (pts.size < PlaceOutlineCodec.MIN_POINTS || cnt == 0) continue
            val clat = sumLat / cnt
            val clng = sumLng / cnt
            val dLat = (clat - lat) * 111_320.0
            val dLng = (clng - lng) * 111_320.0 * kotlin.math.cos(Math.toRadians(lat))
            val d = kotlin.math.sqrt(dLat * dLat + dLng * dLng)
            if (d < bestDist) {
                bestDist = d
                best = pts
            } else if (best.isEmpty()) {
                best = pts
            }
        }
        // 반경 밖(데이터가 엉뚱한 곳)이면 버린다
        if (best.isEmpty()) return emptyList()
        return best
    }

    // ── Android Geocoder 폴백 ─────────────────────────────────────────────

    /** Android 내장 Geocoder(네트워크)로 행정구역 표시를 얻는다. 실패·오프라인이면 빈 문자열. */
    fun geocoderAdminLabel(context: Context, lat: Double, lng: Double): String {
        return try {
            if (!Geocoder.isPresent()) return ""
            val geocoder = Geocoder(context, Locale.KOREA)
            @Suppress("DEPRECATION")
            val list = geocoder.getFromLocation(lat, lng, 1) ?: return ""
            val a = list.firstOrNull() ?: return ""
            LocationLabelPolicy.parseAdminFromAddressLine(a.getAddressLine(0))
                .ifBlank { LocationLabelPolicy.formatAdminLabel(a.locality + " " + a.subLocality) }
        } catch (_: Exception) {
            ""
        }
    }

    // ── 공개 조회 ─────────────────────────────────────────────────────────

    /**
     * 역지오코딩 — NAVER(키 있으면) → Android Geocoder. 캐시(약 10m 격자) 사용.
     * 결과가 없으면 빈 [PlaceInfo].
     */
    fun reverse(context: Context, lat: Double, lng: Double): PlaceInfo {
        if (!lat.isFinite() || !lng.isFinite() || (lat == 0.0 && lng == 0.0)) return PlaceInfo()
        val k = key(lat, lng)
        synchronized(reverseCache) { reverseCache[k] }?.let { return it }
        var info = PlaceInfo()
        val now = System.currentTimeMillis()
        if (now >= naverFailUntil) {
            val keys = try { RouteApiSettings.load(context) } catch (_: Exception) { null }
            if (keys != null && keys.hasNaver) {
                try {
                    val q = "/map-reversegeocode/v2/gc?coords=$lng,$lat&orders=roadaddr,addr&output=json"
                    val body = NaverApi.getJson(q, keys.naverClientId, keys.naverClientSecret)
                    info = parseNaverReverse(body)
                } catch (e: Exception) {
                    naverFailUntil = now + FAIL_BACKOFF_MS
                    android.util.Log.d(TAG, "NAVER reverse 실패: ${e.message}")
                }
            }
        }
        if (info.adminLabel.isBlank()) {
            val admin = geocoderAdminLabel(context, lat, lng)
            if (admin.isNotBlank()) info = info.copy(adminLabel = admin)
        }
        if (info.adminLabel.isNotBlank() || info.name.isNotBlank()) {
            synchronized(reverseCache) { reverseCache[k] = info }
        }
        return info
    }

    /**
     * OSM Overpass 에서 [lat],[lng] 주변 외곽선을 받는다.
     * v0.71 (APT-01): 아파트 단지(`landuse=residential`, `building=apartments`, 동 번호/명칭)면
     * 단지 외곽 경계 + 개별 동 윤곽을 4단 밝기 레이어(`PlaceOutlineCodec.encodeLayered`)로 돌려준다 —
     * 대상 동 100%(level 1), 단지 경계·가까운 주변 동 40%(level 2), 먼 주변 동·일반 건물 22%(level 3).
     * 아파트가 아니면 기존처럼 가장 가까운 건물 하나(level 1)만.
     * 실패·데이터 없음이면 빈 문자열(캐시하지 않음 · 20초 백오프).
     */
    fun buildingOutline(lat: Double, lng: Double): String {
        if (!lat.isFinite() || !lng.isFinite() || (lat == 0.0 && lng == 0.0)) return ""
        val k = key(lat, lng)
        synchronized(outlineCache) { outlineCache[k] }?.let { return it }
        if (System.currentTimeMillis() < overpassFailUntil) return ""
        val r = ApartmentOutlinePolicy.RADIUS_M.toInt()
        val query = "[out:json][timeout:8];(" +
            "way(around:$r,$lat,$lng)[\"building\"];" +
            "way(around:$r,$lat,$lng)[\"landuse\"~\"residential|apartments\"];" +
            "relation(around:$r,$lat,$lng)[\"landuse\"~\"residential|apartments\"];" +
            ");out geom 120;"
        for (endpoint in OVERPASS_URLS) {
            if (OverpassEndpoints.isBackedOff(endpoint)) continue
            try {
                val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = OverpassEndpoints.CONNECT_TIMEOUT_MS
                    readTimeout = OverpassEndpoints.READ_TIMEOUT_MS
                    setRequestProperty("User-Agent", OVERPASS_USER_AGENT)
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                }
                conn.outputStream.use { it.write(("data=" + java.net.URLEncoder.encode(query, "UTF-8")).toByteArray()) }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                conn.disconnect()
                if (code !in 200..299) {
                    OverpassEndpoints.recordFailure(endpoint, code, null)
                    continue
                }
                if (!OverpassEndpoints.isUsableBody(body)) continue
                OverpassEndpoints.recordSuccess(endpoint)
                // v0.71 (APT-01): 아파트 단지·개별 동 레이어 우선, 없으면 기존 단일 건물 외곽선
                val site = try { ApartmentOutlinePolicy.parseOverpass(body, lat, lng) } catch (_: Exception) { null }
                var encoded = if (site != null && site.polygons.isNotEmpty()) ApartmentOutlinePolicy.encode(site.polygons) else ""
                if (encoded.isBlank()) {
                    val pts = parseOverpassOutline(body, lat, lng)
                    encoded = PlaceOutlineCodec.encode(pts)
                }
                if (encoded.isNotBlank()) synchronized(outlineCache) { outlineCache[k] = encoded }
                return encoded
            } catch (e: Exception) {
                android.util.Log.d(TAG, "Overpass 외곽선 실패($endpoint): ${e.message}")
            }
        }
        overpassFailUntil = System.currentTimeMillis() + FAIL_BACKOFF_MS
        return ""
    }

    /**
     * 출발/도착 상세 한 벌 — (상세 명칭, 건물 외곽선).
     * [knownName] 은 검색 결과/목적지 이름(건물명·관공서명·주차장명).
     */
    fun detailAndOutline(context: Context, lat: Double, lng: Double, knownName: String): Pair<String, String> {
        val info = reverse(context, lat, lng)
        val name = knownName.trim().ifBlank { info.name }
        val admin = info.adminLabel
        val detail = PlaceDetailPolicy.compose(name, admin, info.roadName.ifBlank { null })
        val outline = buildingOutline(lat, lng)
        return Pair(detail, outline)
    }
}
