package com.rokid.hud.phone

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * v1.00 (#2 `v1.00-USER-KEY-PUBLIC-APIS-01`) — **무료 공공 API 3종 본인 키 입력 방식** (순수 정책 + 안전한 런타임 클라이언트).
 *
 *  - **교통링크 OpenAPI (`15056674`)** — 국토교통부 표준교통망 링크. 공식 OpenAPI 는 브이월드 데이터 API
 *    (`https://api.vworld.kr/req/data`, `data=LT_L_MOCTLINK`)로 제공된다(외부 메타데이터 실측 확인).
 *  - **브이월드 (`vworld`)** — 역지오코딩(`https://api.vworld.kr/req/address`, 일 4만 건).
 *    **약관 제19조: 결과 저장·로컬 캐시 금지** → `vworldTileCachingAllowed() == false` 를 강제하고 응답을 디스크에 남기지 않는다.
 *    공간정보 국외 반출 금지(공간정보법 §16) — 요청/응답 모두 이 기기 안에서만 쓴다.
 *  - **건축물대장 (`15134735`)** — 건축HUB 표제부 조회(`apis.data.go.kr/1613000/BldRgstHubService/getBrTitleInfo`, 개발계정 일 1만 건).
 *
 * 공통 규칙:
 *  - 키가 비어 있으면 **아무 요청도 하지 않고 null 을 돌려준다** — 기존 무료 흐름(OSRM·OSM·Overpass)은 100% 그대로다.
 *  - 개인 키 하드코딩 0건: 키는 [RouteApiSettings] 의 암호화 저장소(EncryptedSharedPreferences)에만 있다.
 *  - 보류 중인 ITS CCTV 는 포함하지 않는다(키·엔드포인트 0건).
 *  - 응답 파싱은 순수 함수([PublicApiUserKeyPolicy])로 분리해 JVM 단위 테스트로 검증한다.
 */
object PublicApiUserKeyPolicy {
    const val SOURCE_LABEL_TRAFFIC_LINK = "출처: 국토교통부 교통링크 OpenAPI(15056674, 공공누리 1유형)"
    const val SOURCE_LABEL_VWORLD = "출처: 국토교통부 브이월드 오픈API(공공누리 1유형) — 결과 저장·캐시 없음"
    const val SOURCE_LABEL_BUILDING_LEDGER = "출처: 국토교통부 건축HUB 건축물대장(15134735, 공공누리 1유형)"

    const val VWORLD_ADDRESS_URL = "https://api.vworld.kr/req/address"
    const val VWORLD_DATA_URL = "https://api.vworld.kr/req/data"
    const val TRAFFIC_LINK_DATA_ID = "LT_L_MOCTLINK"
    const val BUILDING_LEDGER_URL = "https://apis.data.go.kr/1613000/BldRgstHubService/getBrTitleInfo"
    const val USER_AGENT = "BalniNavi/1.00 (Android; com.rokid.hud.phone)"

    /** 무료 한도(공개 안내 기준) — 설정 화면 안내 문구용. */
    const val VWORLD_GEOCODER_DAILY_LIMIT = 40_000
    const val BUILDING_LEDGER_DAILY_LIMIT = 10_000

    fun sanitize(key: String?): String = key?.trim().orEmpty()
    fun hasKey(key: String?): Boolean = sanitize(key).isNotEmpty()

    /**
     * 브이월드 지도 타일·결과의 로컬 저장 허용 여부 — **약관상 항상 false**.
     * [HybridMapPolicy.vworldTileCachingAllowed] 와 같은 SSOT 를 읽는다.
     */
    fun vworldTileCachingAllowed(): Boolean = HybridMapPolicy.vworldTileCachingAllowed()

    /** 브이월드 API 응답을 디스크에 저장하는가 — 항상 false(메모리 반환만). */
    fun vworldResponsePersistAllowed(): Boolean = false

    /** 브이월드 역지오코딩 URL — 키가 비면 null(무요청). */
    fun vworldReverseGeocodeUrl(key: String?, lat: Double, lng: Double): String? {
        if (!hasKey(key)) return null
        if (!lat.isFinite() || !lng.isFinite()) return null
        return VWORLD_ADDRESS_URL +
            "?service=address&request=getaddress&version=2.0&crs=EPSG:4326&type=ROAD" +
            "&point=" + enc(String.format(java.util.Locale.US, "%.6f,%.6f", lng, lat)) +
            "&format=json&key=" + enc(sanitize(key))
    }

    /** 교통링크(15056674 · LT_L_MOCTLINK) 링크 속성 조회 URL — 키가 비면 null(무요청). */
    fun trafficLinkUrl(key: String?, lat: Double, lng: Double, size: Int = 10): String? {
        if (!hasKey(key)) return null
        if (!lat.isFinite() || !lng.isFinite()) return null
        return VWORLD_DATA_URL +
            "?key=" + enc(sanitize(key)) +
            "&service=data&request=GetFeature&data=" + TRAFFIC_LINK_DATA_ID +
            "&format=json&size=" + size.coerceIn(1, 100) + "&page=1&crs=EPSG:4326"
    }

    /** 건축물대장 표제부 조회 URL — 키가 비면 null(무요청). 코드가 비면 조회 불가로 null. */
    fun buildingLedgerUrl(
        key: String?, sigunguCd: String, bjdongCd: String, bun: String = "0000", ji: String = "0000"
    ): String? {
        if (!hasKey(key)) return null
        val s = sigunguCd.trim(); val b = bjdongCd.trim()
        if (s.isEmpty() || b.isEmpty()) return null
        return BUILDING_LEDGER_URL +
            "?serviceKey=" + enc(sanitize(key)) +
            "&sigunguCd=" + enc(s) + "&bjdongCd=" + enc(b) +
            "&platGbCd=0&bun=" + enc(bun.ifBlank { "0000" }) + "&ji=" + enc(ji.ifBlank { "0000" }) +
            "&_type=json&numOfRows=10&pageNo=1"
    }

    /** 브이월드 역지오코딩 응답 → 주소 텍스트(없으면 null). `response.status == OK`. */
    fun parseVWorldAddress(json: String?): String? {
        if (json.isNullOrBlank()) return null
        return try {
            val resp = JSONObject(json).optJSONObject("response") ?: return null
            if (!"OK".equals(resp.optString("status"), ignoreCase = true)) return null
            val result = resp.opt("result") ?: return null
            val text = when (result) {
                is JSONArray -> result.optJSONObject(0)?.optString("text").orEmpty()
                is JSONObject -> result.optString("text")
                else -> ""
            }
            text.trim().ifBlank { null }
        } catch (_: Exception) { null }
    }

    /** 교통링크 응답의 링크 feature 수(0 이면 없음/실패). */
    fun parseFeatureCount(json: String?): Int {
        if (json.isNullOrBlank()) return 0
        return try {
            val root = JSONObject(json)
            root.optJSONObject("response")?.let { resp ->
                if (!"OK".equals(resp.optString("status"), ignoreCase = true)) return 0
                val r = resp.opt("result") ?: return 0
                val fc = when (r) {
                    is JSONObject -> r.optJSONObject("featureCollection")
                    else -> null
                } ?: return 0
                return fc.optJSONArray("features")?.length() ?: 0
            }
            root.optJSONArray("features")?.length() ?: 0
        } catch (_: Exception) { 0 }
    }

    /** 건축물대장 표제부 응답 → 첫 건물 높이(m, `heit` 필드). 없으면 null(추정 금지). */
    fun parseBuildingHeightM(json: String?): Double? {
        if (json.isNullOrBlank()) return null
        return try {
            val body = JSONObject(json).optJSONObject("response")?.optJSONObject("body") ?: return null
            val items = body.optJSONObject("items") ?: return null
            val item = when (val it = items.opt("item")) {
                is JSONArray -> it.optJSONObject(0)
                is JSONObject -> it
                else -> null
            } ?: return null
            val raw = item.optString("heit").trim()
            val v = raw.toDoubleOrNull() ?: return null
            if (v.isFinite() && v > 0.0) v else null
        } catch (_: Exception) { null }
    }

    private fun enc(s: String): String = try { URLEncoder.encode(s, "UTF-8") } catch (_: Exception) { s }
}

/** 안전한 런타임 클라이언트 — 키가 비면 즉시 null(네트워크 0회). 실패해도 예외를 밖으로 던지지 않는다. */
object PublicUserKeyClients {
    private const val TAG = "PublicUserKeyApis"
    private const val TIMEOUT_MS = 6000

    /** 브이월드 역지오코딩(선택) — 키가 있을 때만. 응답을 저장하지 않는다(약관). 실패 시 null. */
    fun reverseGeocodeVWorld(context: Context, lat: Double, lng: Double): String? {
        val key = try { RouteApiSettings.load(context).vworldKey } catch (_: Exception) { "" }
        val url = PublicApiUserKeyPolicy.vworldReverseGeocodeUrl(key, lat, lng) ?: return null
        val body = httpGet(url) ?: return null
        return PublicApiUserKeyPolicy.parseVWorldAddress(body)
    }

    /** 교통링크 링크 수(선택) — 키가 있을 때만. 실패 시 0. */
    fun trafficLinkCount(context: Context, lat: Double, lng: Double): Int {
        val key = try { RouteApiSettings.load(context).trafficLinkKey } catch (_: Exception) { "" }
        val url = PublicApiUserKeyPolicy.trafficLinkUrl(key, lat, lng) ?: return 0
        val body = httpGet(url) ?: return 0
        return PublicApiUserKeyPolicy.parseFeatureCount(body)
    }

    /** 건축물대장 표제부 높이(m, 선택) — 키가 있을 때만. 실패 시 null. */
    fun buildingHeightM(context: Context, sigunguCd: String, bjdongCd: String, bun: String = "0000", ji: String = "0000"): Double? {
        val key = try { RouteApiSettings.load(context).buildingLedgerKey } catch (_: Exception) { "" }
        val url = PublicApiUserKeyPolicy.buildingLedgerUrl(key, sigunguCd, bjdongCd, bun, ji) ?: return null
        val body = httpGet(url) ?: return null
        return PublicApiUserKeyPolicy.parseBuildingHeightM(body)
    }

    private fun httpGet(url: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("User-Agent", PublicApiUserKeyPolicy.USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: Exception) {
            Log.w(TAG, "공공 API 조회 실패(${e.javaClass.simpleName}) — 무료 흐름 유지")
            null
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }
}
