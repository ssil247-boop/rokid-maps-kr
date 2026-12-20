package com.rokid.hud.phone

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 유종 — 폰 설정에서 고른 연료 종류 (v2.22).
 * 오피넷 제품코드는 공식 문서 기준(휘발유 B027 · 경유 D047 · 자동차부탄 K015).
 */
enum class FuelKind(
    val key: String,
    val labelKo: String,
    /** TMAP POI 통합검색에 넣을 검색어 */
    val tmapQuery: String,
    /** 오피넷 제품구분 코드 (가격 조회가 없는 유종은 빈 문자열) */
    val opinetProdCd: String
) {
    GASOLINE("gasoline", "휘발유", "주유소", "B027"),
    DIESEL("diesel", "경유", "주유소", "D047"),
    LPG("lpg", "LPG", "LPG충전소", "K015"),
    EV("ev", "전기", "전기차 충전소", "");

    val hasPrice: Boolean get() = opinetProdCd.isNotEmpty()

    companion object {
        fun fromKey(key: String?): FuelKind = values().firstOrNull { it.key == key } ?: GASOLINE
    }
}

/** 주변 주유소·충전소 한 곳. [priceWon] 0 = 가격 없음(오피넷 키 없음·전기차 등). */
data class FuelStation(
    val lat: Double,
    val lng: Double,
    val name: String,
    val kind: FuelKind = FuelKind.GASOLINE,
    val priceWon: Int = 0,
    val distanceM: Int = 0,
    /** 이름이 같은 TMAP POI 를 찾아 지도에 찍을 수 있는지(좌표 유효) */
    val hasCoordinates: Boolean = lat != 0.0 || lng != 0.0
)

data class FuelSearchResult(
    val stations: List<FuelStation>,
    /** gasoline|diesel|lpg|ev — 안경 지도 라벨에 함께 보낸다 */
    val kind: FuelKind,
    /** "오피넷" | "TMAP" — 결과 출처(화면 표시용) */
    val source: String,
    /** 사용자에게 함께 보여 줄 안내 문구 */
    val note: String = ""
)

/**
 * 주변 주유소·LPG·전기차 충전소 검색 (v2.22).
 *
 * 1) **오피넷 공식 오픈API**(`aroundAll.do`, 한국석유공사) — 폰에 오피넷 인증키를 넣었고 유종이
 *    휘발유·경유·LPG 이면 반경 5km 최저가 목록을 받아 온다. 공식 API 만 쓴다(웹 크롤링 없음).
 *    오피넷은 기준 위치를 KATEC 좌표로 받으므로 [KatecConverter] 로 변환해 넘기고,
 *    응답의 주유소 좌표도 KATEC 이라 지도에 직접 쓰지 않는다 — 이름이 같은 TMAP POI 의 WGS84 좌표를
 *    찾아 붙인다([FuelStationNameMatcher]).
 * 2) 오피넷 키가 없거나 전기차 충전소면 **TMAP POI 통합검색**(공식 API)으로 주변 5km 의
 *    주유소·LPG충전소·전기차충전소를 찾는다(가격 없음).
 */
object FuelStationClient {

    private const val TAG = "FuelStationClient"
    private const val RADIUS_M = 5000.0
    private const val USER_AGENT = "RokidHudMaps-KR/2.2"

    /** 폰 설정(유종·오피넷 키)을 읽는다. v6.0 S4-08: 오피넷 키는 EncryptedSharedPreferences 에서 읽는다. */
    fun loadSettings(context: Context): Pair<FuelKind, String> {
        val prefs = context.getSharedPreferences("rokid_hud_prefs", Context.MODE_PRIVATE)
        val kind = FuelKind.fromKey(prefs.getString(PREF_FUEL_KIND, FuelKind.GASOLINE.key))
        val key = try {
            val secure = RouteApiSettings.load(context).opinetKey.trim()
            if (secure.isNotEmpty()) {
                secure
            } else {
                // 평문 prefs 에 남은 예전 값은 한 번만 암호화 저장소로 옮기고 지운다
                val legacy = prefs.getString(PREF_OPINET_KEY, "").orEmpty().trim()
                if (legacy.isNotEmpty()) {
                    val cur = RouteApiSettings.load(context).copy(opinetKey = legacy)
                    RouteApiSettings.save(context, cur)
                    prefs.edit().remove(PREF_OPINET_KEY).apply()
                }
                legacy
            }
        } catch (_: Exception) {
            prefs.getString(PREF_OPINET_KEY, "").orEmpty().trim()
        }
        return kind to key
    }

    fun saveSettings(context: Context, kind: FuelKind, opinetKey: String) {
        context.getSharedPreferences("rokid_hud_prefs", Context.MODE_PRIVATE).edit()
            .putString(PREF_FUEL_KIND, kind.key)
            .remove(PREF_OPINET_KEY)
            .apply()
        try {
            val cur = RouteApiSettings.load(context)
            RouteApiSettings.save(context, cur.copy(opinetKey = opinetKey.trim()))
        } catch (e: Exception) {
            Log.w(TAG, "오피넷 키 암호화 저장 실패: ${e.message}")
        }
    }

    /**
     * 주변 주유소·충전소를 찾는다. 네트워크 호출이 있으므로 워커 스레드에서 부른다.
     * @param tmapKey TMAP appKey(없으면 오피넷 결과만, 그것도 없으면 빈 결과)
     */
    fun search(
        lat: Double,
        lng: Double,
        kind: FuelKind,
        opinetKey: String,
        tmapKey: String
    ): FuelSearchResult {
        if (lat == 0.0 && lng == 0.0) {
            return FuelSearchResult(emptyList(), kind, "없음", "현재 위치를 아직 받지 못했습니다")
        }
        // 1) TMAP POI — 좌표(WGS84)를 얻는 기본 목록. 키가 없으면 건너뛴다.
        val pois = if (tmapKey.isNotBlank()) {
            try {
                TmapClient.searchPoi(kind.tmapQuery, tmapKey, lat, lng, count = 20)
                    .filter { AheadGeometry.haversineM(lat, lng, it.lat, it.lng) <= RADIUS_M }
            } catch (e: Exception) {
                Log.w(TAG, "TMAP 주변 ${kind.labelKo} 검색 실패: ${e.message}")
                emptyList()
            }
        } else emptyList()

        // 2) 오피넷 가격 — 키가 있고 가격이 있는 유종일 때만.
        val prices = if (kind.hasPrice && opinetKey.isNotBlank()) {
            try {
                fetchOpinetPrices(lat, lng, kind, opinetKey)
            } catch (e: Exception) {
                Log.w(TAG, "오피넷 가격 조회 실패: ${e.message}")
                null
            }
        } else null

        if (prices != null && prices.isNotEmpty()) {
            // 가격 목록이 기준 — 이름이 같은 TMAP POI 좌표를 붙인다.
            val merged = FuelStationNameMatcher.merge(prices, pois, kind)
            val sorted = merged.sortedWith(compareBy({ it.priceWon <= 0 }, { it.priceWon }, { it.distanceM }))
            return FuelSearchResult(
                stations = sorted.take(20),
                kind = kind,
                source = "오피넷",
                note = "오피넷 최저가 순 (반경 5km)"
            )
        }

        if (pois.isNotEmpty()) {
            val stations = pois.map {
                FuelStation(
                    lat = it.lat, lng = it.lng, name = it.displayName,
                    kind = kind,
                    priceWon = 0,
                    distanceM = AheadGeometry.haversineM(lat, lng, it.lat, it.lng).toInt()
                )
            }.sortedBy { it.distanceM }
            val note = when {
                !kind.hasPrice -> "전기차 충전소는 가격 정보를 제공하지 않습니다 (TMAP 검색)"
                opinetKey.isBlank() -> "가격은 오피넷 키를 넣으면 표시됩니다 (지금은 TMAP 검색)"
                else -> "오피넷에서 가격을 받지 못해 TMAP 검색 결과를 보여 줍니다"
            }
            return FuelSearchResult(stations, kind, "TMAP", note)
        }

        return FuelSearchResult(
            emptyList(), kind, "없음",
            if (tmapKey.isBlank()) "TMAP 키가 없어 주변 ${kind.labelKo} 시설을 찾지 못했습니다"
            else "반경 5km 안에 ${kind.labelKo} 시설을 찾지 못했습니다"
        )
    }

    /** 오피넷 「반경 내 주유소」 — 가격 목록. 실패하면 예외. */
    fun fetchOpinetPrices(lat: Double, lng: Double, kind: FuelKind, opinetKey: String): List<FuelStation> {
        val katec = KatecConverter.toKatec(lat, lng)
            ?: throw IllegalStateException("좌표 변환 실패")
        val url = buildString {
            append("https://www.opinet.co.kr/api/aroundAll.do")
            append("?out=json")
            append("&x=").append(String.format(java.util.Locale.US, "%.1f", katec.x))
            append("&y=").append(String.format(java.util.Locale.US, "%.1f", katec.y))
            append("&radius=").append(RADIUS_M.toInt())
            append("&prodcd=").append(kind.opinetProdCd)
            append("&sort=1")
            append("&certkey=").append(URLEncoder.encode(opinetKey, "UTF-8"))
        }
        val body = getJson(url)
        return parseOpinetPrices(body, kind)
    }

    /** 오피넷 응답(`RESULT.OIL[]`)을 파싱한다. 형식이 조금 달라도(단일 객체) 견디게 한다. */
    fun parseOpinetPrices(body: String, kind: FuelKind): List<FuelStation> {
        val root = JSONObject(body)
        val result = root.optJSONObject("RESULT") ?: return emptyList()
        val oil = result.opt("OIL") ?: return emptyList()
        val arr: JSONArray = when (oil) {
            is JSONArray -> oil
            is JSONObject -> JSONArray().put(oil)
            else -> return emptyList()
        }
        val out = ArrayList<FuelStation>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("OS_NM", "").trim()
            if (name.isBlank()) continue
            // v6.0 S1-04: "1,650" 같은 콤마 가격을 0원으로 떨어뜨리지 않는다
            val price = o.optString("PRICE", "").replace(",", "").trim().toIntOrNull() ?: o.optInt("PRICE", 0)
            val dist = o.optString("DISTANCE", "").replace(",", "").trim().toDoubleOrNull() ?: o.optDouble("DISTANCE", 0.0)
            if (price <= 0) continue
            out.add(
                FuelStation(
                    lat = 0.0,
                    lng = 0.0,
                    name = name,
                    kind = kind,
                    priceWon = price,
                    distanceM = dist.toInt(),
                    hasCoordinates = false
                )
            )
        }
        return out
    }

    private fun getJson(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
            connectTimeout = 8000
            readTimeout = 12000
        }
        return try {
            val code = conn.responseCode
            val resp = if (code in 200..299) conn.inputStream.bufferedReader().readText()
            else conn.errorStream?.bufferedReader()?.readText() ?: ""
            if (code != 200) throw RuntimeException("오피넷 HTTP $code")
            resp
        } finally {
            conn.disconnect()
        }
    }

    /** 안경 지도에 보낼 상위 몇 곳 — 최저가 우선(가격 없으면 가까운 순). */
    fun topForHud(stations: List<FuelStation>, max: Int = 6): List<FuelStation> {
        val priced = stations.filter { it.priceWon > 0 }
        if (priced.isNotEmpty()) return priced.take(max)
        return stations.take(max)
    }

    const val PREF_FUEL_KIND = "fuel_kind"
    const val PREF_OPINET_KEY = "opinet_key"
}

/**
 * 오피넷 상호(예: "지에스칼텍스㈜에너지플러스허브GS타워")와 TMAP POI 이름(예: "GS칼텍스 에너지플러스허브 GS타워")을
 * 같은 주유소로 묶기 위한 이름 매칭 (v2.22).
 *
 * 오피넷 응답 좌표는 KATEC 이라 지도에 바로 쓸 수 없어, 이름이 같은 TMAP POI 의 WGS84 좌표를 빌려 쓴다.
 * 상표 표기 차이(S-OIL/에쓰오일/SOIL, GS칼텍스/GS, SK에너지/SK, 현대오일뱅크/오일뱅크, 농협/NH, 알뜰)를
 * 같은 말로 바꾸고 괄호·법인 표기·공백을 지운 뒤 비교한다.
 */
object FuelStationNameMatcher {

    private val BRAND_ALIASES = listOf(
        listOf("s-oil", "s-oil", "에쓰오일", "soil", "s-oil"),
        listOf("gs칼텍스", "gs", "gsc", "지에스칼텍스"),
        listOf("sk에너지", "sk", "ske"),
        listOf("현대오일뱅크", "오일뱅크", "hdo", "현대"),
        listOf("농협", "nh", "nho", "농협알뜰"),
        listOf("알뜰", "rte", "rtx", "자영알뜰")
    )
    private val NOISE = listOf("주유소", "충전소", "셀프", "(주)", "㈜", "유한회사", "주식회사")

    /** 비교용 정규화 — 소문자·공백 제거·괄호 내용 제거·법인 표기 제거. */
    fun normalize(raw: String): String {
        var s = raw.lowercase()
        s = s.replace(Regex("\\([^)]*\\)"), "").replace(Regex("\\[[^]]*]"), "")
        for (n in NOISE) s = s.replace(n, "")
        s = s.replace(Regex("[\\s\\-_,·.]+"), "")
        // 상표 표기를 하나로: 가장 긴 별칭을 대표형으로 바꾼다.
        for (group in BRAND_ALIASES) {
            val canonical = group.first()
            for (alias in group.drop(1)) {
                if (s.contains(alias)) {
                    s = s.replace(alias, canonical)
                }
            }
        }
        return s
    }

    /** 두 이름이 같은 주유소일 가능성(0~1). */
    fun similarity(a: String, b: String): Double {
        val na = normalize(a)
        val nb = normalize(b)
        if (na.isEmpty() || nb.isEmpty()) return 0.0
        if (na == nb) return 1.0
        if (na.contains(nb) || nb.contains(na)) return 0.85
        // 문자 2-gram 자카드 유사도 — "GS타워" vs "GS 타워" 같은 표기 차이를 흡수한다.
        val ga = grams(na)
        val gb = grams(nb)
        if (ga.isEmpty() || gb.isEmpty()) return 0.0
        val inter = ga.intersect(gb).size.toDouble()
        val union = ga.union(gb).size.toDouble()
        return if (union <= 0.0) 0.0 else inter / union
    }

    /**
     * 오피넷 가격 목록에 TMAP POI 좌표를 붙인다. 유사도 0.6 이상인 가장 좋은 짝을 쓴다.
     * 짝을 찾지 못한 주유소는 좌표 없이(가격만) 남긴다 — 목록에는 보이고 지도에는 찍지 않는다.
     */
    fun merge(prices: List<FuelStation>, pois: List<SearchResult>, kind: FuelKind): List<FuelStation> {
        val used = HashSet<Int>()
        return prices.map { p ->
            var bestIdx = -1
            var bestScore = 0.0
            for (i in pois.indices) {
                if (i in used) continue
                val score = similarity(p.name, pois[i].displayName)
                if (score > bestScore) {
                    bestScore = score
                    bestIdx = i
                }
            }
            if (bestIdx >= 0 && bestScore >= MIN_MATCH) {
                used.add(bestIdx)
                val poi = pois[bestIdx]
                p.copy(
                    lat = poi.lat,
                    lng = poi.lng,
                    hasCoordinates = true,
                    name = if (p.name.isBlank()) poi.displayName else p.name,
                    distanceM = if (p.distanceM > 0) p.distanceM else 0
                )
            } else p
        }.let { list ->
            // TMAP 에서만 찾은 주유소(오피넷 가격 없음)도 뒤에 붙여 목록이 비지 않게 한다.
            val remaining = pois.filterIndexed { i, _ -> i !in used }.map { poi ->
                FuelStation(
                    lat = poi.lat, lng = poi.lng, name = poi.displayName, kind = kind,
                    priceWon = 0, distanceM = 0, hasCoordinates = true
                )
            }
            list + remaining
        }
    }

    private fun grams(s: String): Set<String> {
        if (s.length < 2) return setOf(s)
        val out = HashSet<String>()
        for (i in 0 until s.length - 1) out.add(s.substring(i, i + 2))
        return out
    }

    const val MIN_MATCH = 0.6
}
