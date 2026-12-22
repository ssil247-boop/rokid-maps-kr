package com.rokid.hud.phone

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class SearchResult(
    val displayName: String,
    val lat: Double,
    val lng: Double,
    /** v5.3: 장소 분류(예: `아파트`, `지하철역`) — 카카오 로컬 등 분류를 주는 검색원에서만 채운다. 모르면 빈 문자열 */
    val category: String = "",
    /** v6.3 지시 5: 현재 위치에서 잰 거리(m, 모르면 -1) — 주변 단계 반경 검색의 거리 표기용 */
    val distanceM: Double = -1.0
)

object NominatimClient {

    private const val BASE_URL = "https://nominatim.openstreetmap.org/search"
    private const val REVERSE_URL = "https://nominatim.openstreetmap.org/reverse"
    private const val USER_AGENT = "RokidHudMaps/1.0"

    fun search(query: String, limit: Int = 6): List<SearchResult> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = URL("$BASE_URL?q=$encoded&format=json&limit=$limit&addressdetails=0")
        val conn = url.openConnection() as HttpURLConnection
        conn.setRequestProperty("User-Agent", USER_AGENT)
        conn.connectTimeout = 8000
        conn.readTimeout = 8000

        return try {
            val body = conn.inputStream.bufferedReader().readText()
            val arr = JSONArray(body)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                SearchResult(
                    displayName = obj.getString("display_name"),
                    lat = obj.getString("lat").toDouble(),
                    lng = obj.getString("lon").toDouble()
                )
            }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * 좌표 → 주소(display_name). 실패하면 null.
     * v2.16: 폰의 '현재 위치로 우리집/회사 저장'에서 주소 문구를 채우는 데 쓴다.
     * OpenStreetMap Nominatim 공개 API만 사용한다(비공식 크롤링 없음).
     */
    fun reverse(lat: Double, lng: Double): String? {
        val url = URL("$REVERSE_URL?lat=$lat&lon=$lng&format=json&addressdetails=0&accept-language=ko")
        val conn = url.openConnection() as HttpURLConnection
        conn.setRequestProperty("User-Agent", USER_AGENT)
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        return try {
            val body = conn.inputStream.bufferedReader().readText()
            JSONObject(body).optString("display_name").takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }
}
