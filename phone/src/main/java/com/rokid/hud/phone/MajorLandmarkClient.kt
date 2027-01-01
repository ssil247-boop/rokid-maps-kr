package com.rokid.hud.phone

import android.util.Log
import com.rokid.hud.shared.protocol.LandmarkItem
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 현재 위치 주변의 **주요 지점(관공서·역/터미널·주요 교차로·인터넷상 유명한 지점)** 을 모아
 * 안경 지도에 표시할 4~5곳만 골라 준다 (v2.16).
 *
 * 데이터 출처 — 둘 다 공개 API 만 쓴다(비공식 크롤링 없음):
 *  1. **OpenStreetMap Overpass API**: 경찰서·소방서·구청/시청(`amenity`), 정부기관(`office=government`),
 *     역·지하철 출입구(`railway`), 고속도로 분기점(`highway=motorway_junction`),
 *     백화점·대형몰(`shop`), 관광지·박물관(`tourism`) 중 **이름이 있는 곳만**.
 *  2. **위키백과(한국어) geosearch API**: 좌표 주변의 위키백과 문서 = "인터넷상 유명한 지점"
 *     (예: 성심당본점, 인천대공원). 문서 제목을 그대로 지도 이름으로 쓴다.
 *  3. **TMAP POI 검색(보조**: OSM 오버패스가 응답하지 않거나 주변에 아무것도 못 찾았을 때만,
 *     사용자가 입력한 appKey 가 있으면 경찰서·소방서·구청·지하철역 키워드로 보강한다.
 *     (TMAP POI 응답의 `lowerBizName` 이 "경찰서"처럼 종류를 정확히 알려 준다)
 *
 * 일반 소형 상가·주택은 조회 조건에 넣지 않고, 골라내기·이름 줄이기는 [MajorLandmarkRanker] 가 한다.
 */
object MajorLandmarkClient {

    private const val TAG = "MajorLandmark"
    /** v0.98 (A1 `v0.98-OSM-OVERPASS-ENDPOINT-RESILIENCE-01`): 공용 엔드포인트(1순위 private.coffee → 2순위 overpass-api.de) */
    private val OVERPASS_HOSTS = OverpassEndpoints.ENDPOINTS
    private const val TMAP_POI_URL = "https://apis.openapi.sk.com/tmap/pois"
    private const val WIKI_URL = "https://ko.wikipedia.org/w/api.php"
    private const val USER_AGENT = OverpassEndpoints.USER_AGENT

    /** 조회 반경(m) — 안경 지도 한 화면(줌 16)에 보이는 범위와 비슷하게 둔다. */
    const val QUERY_RADIUS_M = 800

    /** 현재 위치 주변 주요 지점. 네트워크·파싱 실패는 조용히 빈 목록으로 넘긴다. */
    fun fetch(
        lat: Double,
        lng: Double,
        radiusM: Int = QUERY_RADIUS_M,
        tmapKey: String = "",
        /** v0.98 (#1): 목적지 주변 아파트 우선 가점용 도착지 좌표(모르면 0,0) */
        destLat: Double = 0.0,
        destLng: Double = 0.0
    ): List<LandmarkItem> {
        if (lat == 0.0 && lng == 0.0) return emptyList()
        val candidates = ArrayList<LandmarkCandidate>()
        var overpassAnswered = false
        for (host in OVERPASS_HOSTS) {
            if (OverpassEndpoints.isBackedOff(host)) continue
            try {
                val list = fetchOverpass(host, lat, lng, radiusM)
                overpassAnswered = true
                candidates.addAll(list)
                break
            } catch (e: Exception) {
                Log.w(TAG, "Overpass(${host.substringAfter("//").substringBefore("/")}) 조회 실패: ${e.message}")
            }
        }
        // v0.98 (#1 + A2 `v0.98-APARTMENT-QUERY-RELATION-AND-DEDICATED-CAP-01`): 아파트는 **전용 경량 쿼리**로 분리 조회한다.
        //   기존 150건 상한에 동 번호 way 가 먼저 차거나 relation 대단지가 빠지던 문제를 없앤다. 3경로(실주행·기본·fromRoute) 공통.
        try {
            val apts = fetchApartments(lat, lng, radiusM)
            if (apts.isNotEmpty()) {
                overpassAnswered = true
                candidates.addAll(apts)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Overpass 아파트 조회 실패: ${e.message}")
        }
        // 오버패스가 아무것도 못 찾았을 때만 TMAP 키워드 검색으로 보강한다(무료 한도를 아끼기 위해).
        if (candidates.isEmpty() && tmapKey.isNotBlank()) {
            try {
                candidates.addAll(fetchTmapKeywords(tmapKey, lat, lng, radiusM))
            } catch (e: Exception) {
                Log.w(TAG, "TMAP 주요 지점 조회 실패: ${e.message}")
            }
        }
        if (!overpassAnswered) Log.i(TAG, "OSM 오버패스 응답 없음 — 위키백과·TMAP 결과만 사용")
        try {
            candidates.addAll(fetchWikipedia(lat, lng, radiusM))
        } catch (e: Exception) {
            Log.w(TAG, "위키백과 주변 지점 조회 실패: ${e.message}")
        }
        val ranked = MajorLandmarkRanker.rank(candidates, destLat = destLat, destLng = destLng)
        Log.i(TAG, "주요 지점 ${candidates.size}곳 조회 → ${ranked.size}곳 표시: ${ranked.joinToString { it.name }}")
        return ranked
    }

    // ── OSM Overpass ──────────────────────────────────────────────────────

    private fun fetchOverpass(host: String, lat: Double, lng: Double, radiusM: Int): List<LandmarkCandidate> {
        val around = "around:$radiusM,$lat,$lng"
        val amenities = "^(police|fire_station|townhall|courthouse|hospital|university|college|bus_station|ferry_terminal)$"
        val query = "[out:json][timeout:8];(" +
            "node($around)[amenity~\"$amenities\"][name];" +
            "way($around)[amenity~\"$amenities\"][name];" +
            "node($around)[office=government][name];" +
            "way($around)[office=government][name];" +
            "node($around)[railway~\"^(station|subway_entrance)$\"][name];" +
            "node($around)[highway=motorway_junction][name];" +
            "node($around)[shop~\"^(department_store|mall)$\"][name];" +
            "way($around)[shop~\"^(department_store|mall)$\"][name];" +
            "node($around)[tourism~\"^(attraction|museum|viewpoint)$\"][name];" +
            "way($around)[tourism~\"^(attraction|museum)$\"][name];" +
            // 위키데이터 항목이 붙은 곳 = 백과사전에 등재된 ‘인터넷상 유명한 지점’(예: 성심당)
            "node($around)[wikidata][name];" +
            "way($around)[wikidata][name];" +
            ");out center tags 150;"
        val body = "data=" + URLEncoder.encode(query, "UTF-8")
        val conn = URL(host).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        conn.setRequestProperty("User-Agent", USER_AGENT)
        conn.connectTimeout = OverpassEndpoints.CONNECT_TIMEOUT_MS
        conn.readTimeout = OverpassEndpoints.READ_TIMEOUT_MS
        val text = try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode != 200) {
                OverpassEndpoints.recordFailure(host, conn.responseCode, conn.getHeaderField("Retry-After"))
                throw java.io.IOException("HTTP ${conn.responseCode}")
            }
            conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
        } finally {
            conn.disconnect()
        }
        if (!OverpassEndpoints.isUsableBody(text)) throw java.io.IOException("Overpass 오류 응답")
        OverpassEndpoints.recordSuccess(host)
        val elements = JSONObject(text).optJSONArray("elements") ?: return emptyList()
        val out = ArrayList<LandmarkCandidate>(elements.length())
        for (i in 0 until elements.length()) {
            val e = elements.optJSONObject(i) ?: continue
            val tags = e.optJSONObject("tags") ?: continue
            val name = tags.optString("name", "").trim()
            if (name.isBlank()) continue
            val elat = when {
                e.has("lat") -> e.optDouble("lat", 0.0)
                else -> e.optJSONObject("center")?.optDouble("lat", 0.0) ?: 0.0
            }
            val elng = when {
                e.has("lon") -> e.optDouble("lon", 0.0)
                else -> e.optJSONObject("center")?.optDouble("lon", 0.0) ?: 0.0
            }
            if (elat == 0.0 && elng == 0.0) continue
            // 분류를 모르더라도 위키데이터 항목이 붙은 곳은 백과사전에 실린 유명 지점으로 본다.
            val kind = kindOf(tags) ?: if (tags.has("wikidata")) "famous" else continue
            out.add(
                LandmarkCandidate(
                    name = name,
                    lat = elat,
                    lng = elng,
                    kind = kind,
                    distanceM = MajorLandmarkRanker.haversineM(lat, lng, elat, elng)
                )
            )
        }
        return out
    }

    /**
     * v0.98 (#1 `v0.98-APARTMENT-QUERY-RELATION-AND-DEDICATED-CAP-01` / A2): **아파트 전용 경량 쿼리**.
     *  - 주요 지점 150건 상한과 분리(`out center tags 80`), `relation` 대단지 포함.
     *  - 숫자·`N동` 동 번호 이름은 제외(`ApartmentPoiPolicy.isNumericDongName`) — 삼산동 실측 172동 중 156동이 동 번호였다.
     *  - 무료·합법 OSM(ODbL) 데이터만. 비공식 크롤링·하드코딩 추정 0건.
     */
    internal fun fetchApartments(lat: Double, lng: Double, radiusM: Int = QUERY_RADIUS_M): List<LandmarkCandidate> {
        if (lat == 0.0 && lng == 0.0) return emptyList()
        val around = "around:$radiusM,$lat,$lng"
        val query = "[out:json][timeout:10][maxsize:1048576];(" +
            "relation($around)[\"landuse\"=\"residential\"][name];" +
            "relation($around)[\"building\"=\"apartments\"][name];" +
            "way($around)[\"landuse\"=\"residential\"][name];" +
            "way($around)[\"building\"=\"apartments\"][name];" +
            ");out center tags 80;"
        val text = OverpassEndpoints.post(query) ?: return emptyList()
        val elements = JSONObject(text).optJSONArray("elements") ?: return emptyList()
        val out = ArrayList<LandmarkCandidate>(elements.length())
        for (i in 0 until elements.length()) {
            val e = elements.optJSONObject(i) ?: continue
            val tags = e.optJSONObject("tags") ?: continue
            val name = tags.optString("name", "").trim()
            if (name.isBlank()) continue
            if (com.rokid.hud.shared.guide.ApartmentPoiPolicy.isNumericDongName(name)) continue
            val elat = when {
                e.has("lat") -> e.optDouble("lat", 0.0)
                else -> e.optJSONObject("center")?.optDouble("lat", 0.0) ?: 0.0
            }
            val elng = when {
                e.has("lon") -> e.optDouble("lon", 0.0)
                else -> e.optJSONObject("center")?.optDouble("lon", 0.0) ?: 0.0
            }
            if (elat == 0.0 && elng == 0.0) continue
            val isRelation = e.optString("type") == "relation"
            // relation 대단지(landuse=residential)도 이름이 있으면 아파트 단지로 채택한다.
            val kind = if (isRelation || tags.optString("building") == "apartments" || tags.optString("landuse") == "residential") "apartment" else "apartment"
            out.add(
                LandmarkCandidate(
                    name = name,
                    lat = elat,
                    lng = elng,
                    kind = kind,
                    distanceM = MajorLandmarkRanker.haversineM(lat, lng, elat, elng)
                )
            )
        }
        return out
    }

    /** OSM 태그 → 중요도 종류. 주요 지점이 아니면 null. */
    private fun kindOf(tags: JSONObject): String? {
        // v0.97 (#3): 아파트 단지 — 건물이 아파트이거나 이름 있는 주거 단지(landuse=residential)
        if (tags.optString("building") == "apartments") return "apartment"
        if (tags.optString("landuse") == "residential" && tags.optString("name", "").isNotBlank()) return "apartment"
        when (tags.optString("amenity")) {
            "police" -> return "police"
            "fire_station" -> return "fire"
            "townhall" -> return "townhall"
            "courthouse" -> return "courthouse"
            "hospital" -> return "hospital"
            "university", "college" -> return "university"
            "bus_station", "ferry_terminal" -> return "terminal"
        }
        if (tags.optString("office") == "government") return "government"
        when (tags.optString("railway")) {
            "station", "subway_entrance" -> return "station"
        }
        if (tags.optString("highway") == "motorway_junction") return "junction"
        when (tags.optString("shop")) {
            "department_store", "mall" -> return "mall"
        }
        when (tags.optString("tourism")) {
            "attraction", "museum", "viewpoint" -> return "famous"
        }
        return null
    }

    // ── TMAP POI 검색 (오버패스가 빈손일 때만) ────────────────────────────

    /**
     * TMAP POI 키워드 검색으로 경찰서·소방서·구청·지하철역을 보강한다.
     * TMAP 응답의 `lowerBizName`(경찰서·소방서·구청·지하철역)으로 종류를 정확히 구분하고,
     * 조회 반경을 벗어난 결과는 버린다.
     */
    private fun fetchTmapKeywords(
        appKey: String,
        lat: Double,
        lng: Double,
        radiusM: Int
    ): List<LandmarkCandidate> {
        val out = ArrayList<LandmarkCandidate>()
        for (keyword in listOf("경찰서", "소방서", "구청", "지하철역")) {
            try {
                val url = "$TMAP_POI_URL?version=1&searchKeyword=" +
                    URLEncoder.encode(keyword, "UTF-8") +
                    "&searchType=all&resCoordType=WGS84GEO&reqCoordType=WGS84GEO" +
                    "&count=10&centerLat=$lat&centerLon=$lng"
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.setRequestProperty("appKey", appKey.trim())
                conn.setRequestProperty("Accept", "application/json")
                conn.setRequestProperty("User-Agent", USER_AGENT)
                conn.connectTimeout = 8000
                conn.readTimeout = 9000
                val text = try {
                    if (conn.responseCode !in 200..299) ""
                    else conn.inputStream.bufferedReader().readText()
                } finally {
                    conn.disconnect()
                }
                if (text.isBlank()) continue
                val pois = JSONObject(text).optJSONObject("searchPoiInfo")
                    ?.optJSONObject("pois") ?: continue
                val arr = pois.opt("poi")
                val items = when (arr) {
                    is org.json.JSONArray -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                    is JSONObject -> listOf(arr)
                    else -> emptyList()
                }
                for (p in items) {
                    val name = p.optString("name", "").trim()
                    if (name.isBlank()) continue
                    val plat = p.optString("frontLat", "").toDoubleOrNull()
                        ?: p.optString("noorLat", "").toDoubleOrNull() ?: continue
                    val plng = p.optString("frontLon", "").toDoubleOrNull()
                        ?: p.optString("noorLon", "").toDoubleOrNull() ?: continue
                    val dist = MajorLandmarkRanker.haversineM(lat, lng, plat, plng)
                    if (dist > radiusM) continue
                    val kind = tmapKind(p.optString("lowerBizName"), p.optString("name")) ?: continue
                    out.add(LandmarkCandidate(name, plat, plng, kind, dist))
                }
            } catch (e: Exception) {
                Log.w(TAG, "TMAP '$keyword' 조회 실패: ${e.message}")
            }
        }
        return out
    }

    /** TMAP POI 분류(`lowerBizName`) → 중요도 종류. 주요 지점이 아니면 null. */
    private fun tmapKind(lowerBizName: String, name: String): String? {
        // 분류명을 먼저 본다 — "서해구청역" 처럼 이름에 '구청'이 들어간 역을 구청으로 오인하지 않게.
        val biz = lowerBizName.trim()
        when {
            biz.contains("지하철역") || biz.contains("기차역") -> return "station"
            biz.contains("버스터미널") || biz.contains("여객터미널") -> return "terminal"
            biz.contains("경찰서") || biz.contains("지구대") -> return "police"
            biz.contains("소방서") -> return "fire"
            biz.contains("도/시/구/군") -> return "townhall"
            biz.contains("백화점") -> return "mall"
            biz.contains("대학교") -> return "university"
        }
        val t = name
        return when {
            t.contains("경찰서") || t.contains("지구대") || t.contains("파출소") -> "police"
            t.contains("소방서") || t.contains("119안전센터") -> "fire"
            t.contains("구청") || t.contains("시청") || t.contains("주민센터") ||
                t.contains("행정복지센터") || t.contains("면사무소") -> "townhall"
            t.contains("터미널") -> "terminal"
            t.contains("백화점") -> "mall"
            else -> null
        }
    }

    // ── 위키백과 geosearch ("인터넷상 유명한 지점") ─────────────────────────

    private fun fetchWikipedia(lat: Double, lng: Double, radiusM: Int): List<LandmarkCandidate> {
        val url = "$WIKI_URL?action=query&list=geosearch" +
            "&gscoord=$lat%7C$lng&gsradius=$radiusM&gslimit=20&gsprop=type&format=json"
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.setRequestProperty("User-Agent", USER_AGENT)
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        val text = try {
            conn.inputStream.bufferedReader().readText()
        } finally {
            conn.disconnect()
        }
        val arr = JSONObject(text).optJSONObject("query")?.optJSONArray("geosearch") ?: return emptyList()
        val out = ArrayList<LandmarkCandidate>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optInt("ns", 0) != 0) continue
            val title = o.optString("title", "").trim()
            if (title.isBlank() || isRegionOrListArticle(title)) continue
            val glat = o.optDouble("lat", 0.0)
            val glng = o.optDouble("lon", 0.0)
            if (glat == 0.0 && glng == 0.0) continue
            out.add(
                LandmarkCandidate(
                    name = title,
                    lat = glat,
                    lng = glng,
                    kind = "famous",
                    distanceM = MajorLandmarkRanker.haversineM(lat, lng, glat, glng)
                )
            )
        }
        return out
    }

    /**
     * 지역 문서·목록 문서는 지도 위 "지점"이 아니므로 뺀다.
     * (예: "인천광역시", "남동구", "인천광역시의 시내버스 노선 목록")
     */
    private fun isRegionOrListArticle(title: String): Boolean {
        if (title.length <= 8) {
            for (suffix in listOf("광역시", "특별시", "특별자치시", "특별자치도", "도", "시", "군", "구", "동", "읍", "면")) {
                if (title.endsWith(suffix) && !title.contains(" ")) return true
            }
        }
        val noise = listOf("목록", "노선", "지하철역 목록", "선거", "축구단", "기업")
        return noise.any { title.contains(it) }
    }
}
