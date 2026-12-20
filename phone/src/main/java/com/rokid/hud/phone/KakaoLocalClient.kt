package com.rokid.hud.phone

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * v5.3 — **카카오 로컬(장소 검색) 공식 REST API** (`https://dapi.kakao.com/v2/local/search/keyword.json`).
 *
 * - 인증: 카카오디벨로퍼스 REST API 키를 `Authorization: KakaoAK {REST_API_KEY}` 헤더로 보낸다.
 * - 공식 문서 파라미터만 사용: `query`, `x`/`y`(중심 좌표), `radius`, `size`, `sort=distance`.
 * - **주의(2026-12-19 확인)**: 같은 REST 키라도 카카오디벨로퍼스 앱에서 `카카오맵`(지도/로컬, `OPEN_MAP_AND_LOCAL`)
 *   사용 설정이 꺼져 있으면 `403 {"errorType":"NotAuthorizedError","message":"App(…) disabled OPEN_MAP_AND_LOCAL service."}`
 *   가 온다. 그 경우 [KakaoLocalUnavailableException] 으로 알리고, 검색 파이프라인은 TMAP·네이버·OSM 으로
 *   그대로 이어 간다(장소 검색이 멈추지 않는다).
 * - 무료 한도: 카카오 로컬(지도/로컬) 제품의 무료 제공량은 카카오디벨로퍼스 콘솔의 `쿼터` 안내를 따른다.
 *   한도를 넘기면 429 오류 → 이 클라이언트도 예외로 올려 다음 검색원으로 넘긴다.
 */
class KakaoLocalUnavailableException(message: String) : RuntimeException(message)

object KakaoLocalClient {

    const val KEYWORD_URL = "https://dapi.kakao.com/v2/local/search/keyword.json"

    /**
     * 키워드 장소 검색. 결과는 [SearchResult] 로 돌려준다.
     * `displayName` 은 `장소명, 주소` 형식(기존 검색 결과 표기와 같다), `category` 에 카카오 분류 마지막 항목(예: `아파트`).
     */
    fun search(
        query: String,
        apiKey: String,
        lat: Double = 0.0,
        lng: Double = 0.0,
        size: Int = 8
    ): List<SearchResult> {
        val key = apiKey.trim()
        val q = query.trim()
        if (key.isBlank() || q.isEmpty()) return emptyList()
        val url = buildString {
            append(KEYWORD_URL)
            append("?query=").append(URLEncoder.encode(q, "UTF-8"))
            append("&size=").append(size.coerceIn(1, 15))
            if (lat != 0.0 || lng != 0.0) {
                append("&y=").append(String.format(java.util.Locale.US, "%.7f", lat))
                append("&x=").append(String.format(java.util.Locale.US, "%.7f", lng))
                append("&sort=distance")
            }
        }
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.setRequestProperty("Authorization", "KakaoAK $key")
        conn.setRequestProperty("Accept", "application/json")
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        try {
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code == 401 || (code == 403 && body.contains("OPEN_MAP_AND_LOCAL"))) {
                throw KakaoLocalUnavailableException(
                    "카카오 장소 검색 불가 — 카카오디벨로퍼스(내 애플리케이션 > 카카오맵)에서 지도/로컬 사용 설정을 켜 주세요"
                )
            }
            if (code == 429) throw RuntimeException("카카오 장소 검색 무료 한도 초과(HTTP 429)")
            if (code == 403) throw KakaoLocalUnavailableException("카카오 장소 검색 권한 없음(HTTP 403)")
            if (code != 200) throw RuntimeException("카카오 장소 검색 HTTP $code")
            return parse(body)
        } finally {
            conn.disconnect()
        }
    }

    internal fun parse(body: String): List<SearchResult> {
        val json = JSONObject(body)
        val docs = json.optJSONArray("documents") ?: return emptyList()
        val out = ArrayList<SearchResult>(docs.length())
        for (i in 0 until docs.length()) {
            val d = docs.optJSONObject(i) ?: continue
            val rawName = d.optString("place_name", "").trim()
            val name = if (rawName.length > 100) rawName.take(99) + "…" else rawName
            val lat = d.optString("y", "").toDoubleOrNull() ?: continue
            val lng = d.optString("x", "").toDoubleOrNull() ?: continue
            // v6.0 S1-01/S1-02: NaN·(0,0)·한국 밖 좌표는 버린다
            if (!lat.isFinite() || !lng.isFinite()) continue
            if (lat !in 33.0..39.0 || lng !in 124.0..132.0) continue
            if (name.isBlank()) continue
            val road = d.optString("road_address_name", "").trim()
            val addr = if (road.isNotBlank()) road else d.optString("address_name", "").trim()
            val display = if (addr.isNotBlank()) { val full = "$name, $addr"; if (full.length > 120) full.take(119) + "…" else full } else name
            val category = d.optString("category_name", "").trim().split(">").lastOrNull()?.trim().orEmpty()
            out.add(SearchResult(display, lat, lng, category))
        }
        return out
    }
}
