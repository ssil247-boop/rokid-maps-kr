package com.rokid.hud.phone

import org.json.JSONObject

/**
 * NAVER Maps Geocoding — 주소 → 좌표.
 * GET https://maps.apigw.ntruss.com/map-geocode/v2/geocode?query=...
 *
 * 도로명/지번 주소에 강하며, 상호·역명 같은 장소 이름에는 결과가 없을 수 있다.
 * 결과가 없으면 호출한 쪽에서 Nominatim(OpenStreetMap)으로 넘어간다.
 */
object NaverGeocodeClient {

    fun search(query: String, clientId: String, clientSecret: String, limit: Int = 6): List<SearchResult> {
        if (clientId.isBlank() || clientSecret.isBlank()) {
            throw RouteApiKeyRequiredException("네이버 지도 Client ID/Secret이 없습니다.")
        }
        val q = "/map-geocode/v2/geocode?query=${NaverApi.enc(query)}&count=${limit.coerceIn(1, 20)}&language=kor"
        val body = NaverApi.getJson(q, clientId, clientSecret)
        val json = JSONObject(body)
        val status = json.optString("status", "")
        if (status.isNotBlank() && status != "OK") {
            val msg = json.optString("errorMessage", "").ifBlank { status }
            throw RuntimeException("네이버 주소 검색 오류: $msg")
        }
        val arr = json.optJSONArray("addresses") ?: return emptyList()
        val out = ArrayList<SearchResult>()
        for (i in 0 until arr.length()) {
            val a = arr.optJSONObject(i) ?: continue
            val lat = a.optString("y", "").toDoubleOrNull() ?: continue
            val lng = a.optString("x", "").toDoubleOrNull() ?: continue
            val road = a.optString("roadAddress", "").trim()
            val jibun = a.optString("jibunAddress", "").trim()
            val name = when {
                road.isNotBlank() && jibun.isNotBlank() && road != jibun -> "$road ($jibun)"
                road.isNotBlank() -> road
                jibun.isNotBlank() -> jibun
                else -> query
            }
            out.add(SearchResult(name, lat, lng))
        }
        return out
    }
}
