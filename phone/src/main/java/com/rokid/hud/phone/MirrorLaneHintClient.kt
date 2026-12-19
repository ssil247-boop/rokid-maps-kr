package com.rokid.hud.phone

import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.json.JSONObject

/**
 * v5.4: **보조 차선 힌트 — 카카오 경량 보조 조회 + 캐시·쿨다운**.
 *
 * 순정 내비 알림에서 회전 방향 + 300m 이내일 때만, 카카오모빌리티 공식 길찾기 API
 * (`KakaoDirectionsClient.BASE_URL`, `Authorization: KakaoAK {키}`)를 **가볍게 1회** 조회해
 * 같은 방향·비슷한 거리의 회전 안내가 맞는지 확인한다.
 *
 * - **과도한 호출 방지**: [MirrorLaneHintGate] 가 같은 회전·위치에 대해 60초 캐시, 최소 20초 쿨다운을 건다.
 *   회전 방향이 바뀌거나 위치가 크게 움직였을 때만 다시 조회한다.
 * - **정직한 한계**: 카카오모빌리티 길찾기 응답에는 차선 수 필드가 없다(2026-12-19 실측).
 *   그래서 성공 시에도 4차선 기준 `보조 참고` 문구(`우회전 3·4차선 (보조 참고)`)를 붙이고,
 *   키가 없거나 실패·불일치하면 [MirrorNavPolicy.fallbackLaneHint] (`우회전 → 우측 차선`)로 폴백한다.
 * - 비공식 크롤링·하드코딩 키 없음 — 사용자가 입력한 키만 쓴다.
 */
object MirrorLaneHintClient {

    /** 공백·주석 없이 공식 엔드포인트만 쓴다(테스트에서 검증). */
    const val BASE_URL = "https://apis-navi.kakaomobility.com/v1/directions"

    /** 같은 회전·위치 캐시 유효 시간 */
    const val CACHE_TTL_MS = 60_000L
    /** 최소 조회 간격 */
    const val MIN_INTERVAL_MS = 20_000L

    /** 안내 지점 거리 허용 오차 — 최소 150m 또는 예상 거리의 50% 중 큰 값. */
    fun matchToleranceM(expectedDistM: Int): Double = maxOf(150.0, expectedDistM * 0.5)

    /**
     * 조회 목적지 좌표 — 지금 진행 방위에서 회전 방향쪽으로 살짝 꺾어
     * 회전 지점 **너머** (남은 거리 + 150m, 250~900m) 지점을 찍는다.
     * 그래야 카카오 경로가 그 회전을 지나며 같은 방향 회전 안내를 만든다.
     */
    fun queryPoint(
        lat: Double,
        lng: Double,
        bearingDeg: Float,
        expectedDistM: Int,
        maneuver: String?
    ): DoubleArray {
        val d = (expectedDistM + 150).coerceIn(250, 900).toDouble()
        val offset = when (MirrorNavPolicy.directionFamilyOf(maneuver)) {
            "right" -> 55.0
            "left" -> -55.0
            "uturn" -> 170.0
            else -> 0.0
        }
        val bearing = Math.toRadians(((bearingDeg.toDouble() + offset) % 360.0 + 360.0) % 360.0)
        val r = 6371000.0
        val lat1 = Math.toRadians(lat)
        val lng1 = Math.toRadians(lng)
        val lat2 = Math.asin(
            sin(lat1) * cos(d / r) + cos(lat1) * sin(d / r) * cos(bearing)
        )
        val lng2 = lng1 + Math.atan2(
            sin(bearing) * sin(d / r) * cos(lat1),
            cos(d / r) - sin(lat1) * sin(lat2)
        )
        return doubleArrayOf(Math.toDegrees(lat2), Math.toDegrees(lng2))
    }

    /**
     * 카카오 길찾기 응답에서 **같은 방향·비슷한 거리의 회전 안내**를 찾으면
     * [MirrorNavPolicy.kakaoLaneHint] 를, 없으면 null(불일치 → 호출부가 단순 방향 힌트로 폴백)을 돌려준다.
     */
    fun parseHint(body: String, maneuver: String, expectedDistM: Int): MirrorLaneHintResult? {
        if (expectedDistM < 0) return null
        val family = MirrorNavPolicy.directionFamilyOf(maneuver)
        if (family.isEmpty()) return null
        val json = try { JSONObject(body) } catch (_: Exception) { return null }
        val routes = json.optJSONArray("routes") ?: return null
        val tolerance = matchToleranceM(expectedDistM)
        for (ri in 0 until routes.length()) {
            val route = routes.optJSONObject(ri) ?: continue
            if (route.optInt("result_code", 0) != 0) continue
            val sections = route.optJSONArray("sections") ?: continue
            for (si in 0 until sections.length()) {
                val sec = sections.optJSONObject(si) ?: continue
                val guides = sec.optJSONArray("guides") ?: continue
                for (gi in 0 until guides.length()) {
                    val g = guides.optJSONObject(gi) ?: continue
                    val type = g.optInt("type", 0)
                    if (type == 100 || type == 101) continue
                    val guidance = g.optString("guidance", "")
                    val gFamily = MirrorNavPolicy.directionFamilyOf(KakaoDirectionsClient.maneuverFromGuidance(guidance))
                    if (gFamily != family) continue
                    val dist = g.optDouble("distance", -1.0)
                    if (dist < 0) continue
                    if (abs(dist - expectedDistM) <= tolerance) {
                        val laneCount = laneCountOf(sec, g.optInt("road_index", -1))
                        return MirrorNavPolicy.kakaoLaneHint(maneuver, laneCount)
                    }
                }
            }
        }
        return null
    }

    /** 응답 roads[] 에 혹시 차선 수(`lanes` 배열 길이·`laneCount`)가 있으면 쓰고, 없으면 기본 4차선 참고값. */
    internal fun laneCountOf(section: JSONObject?, roadIndex: Int): Int {
        val roads = section?.optJSONArray("roads") ?: return MirrorNavPolicy.DEFAULT_LANE_COUNT
        val road = if (roadIndex in 0 until roads.length()) roads.optJSONObject(roadIndex) else null
            ?: roads.optJSONObject(0) ?: return MirrorNavPolicy.DEFAULT_LANE_COUNT
        road.optJSONArray("lanes")?.let { if (it.length() >= 2) return it.length() }
        val direct = road.optInt("laneCount", road.optInt("lanes_count", 0))
        if (direct in 2..5) return direct
        return MirrorNavPolicy.DEFAULT_LANE_COUNT
    }

    /**
     * 카카오 보조 조회 1회(동기 — 호출부가 백그라운드 스레드에서 부른다).
     * 키 없음·네트워크 오류·비정상 응답·불일치는 모두 null.
     */
    fun fetchHint(
        apiKey: String,
        lat: Double,
        lng: Double,
        bearingDeg: Float,
        maneuver: String?,
        expectedDistM: Int
    ): MirrorLaneHintResult? {
        val key = apiKey.trim()
        if (key.isEmpty()) return null
        if (expectedDistM < 0) return null
        if (MirrorNavPolicy.directionFamilyOf(maneuver).isEmpty()) return null
        if (lat == 0.0 && lng == 0.0) return null
        val dest = queryPoint(lat, lng, bearingDeg, expectedDistM, maneuver)
        val url = buildString {
            append(BASE_URL)
            append("?origin=").append(String.format(Locale.US, "%.6f,%.6f", lng, lat))
            append("&destination=").append(String.format(Locale.US, "%.6f,%.6f", dest[1], dest[0]))
            append("&priority=RECOMMEND&alternatives=false")
        }
        return try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.setRequestProperty("Authorization", "KakaoAK $key")
            conn.setRequestProperty("Accept", "application/json")
            conn.connectTimeout = 4000
            conn.readTimeout = 5000
            try {
                val code = conn.responseCode
                if (code != 200) return null
                val body = conn.inputStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                parseHint(body, maneuver ?: "", expectedDistM)
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            null
        }
    }

    /** 공개 좌표로 조회 목적지가 현재 위치에서 얼마나 떨어졌는지(테스트·검증용). */
    internal fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLng / 2) * sin(dLng / 2)
        return r * 2 * Math.asin(sqrt(a))
    }
}

/**
 * v5.4: 보조 차선 조회 캐시·쿨다운 게이트(순수 로직 — 단위 테스트 대상).
 *
 * - 같은 키(위치 3자리 반올림 + 회전 방향)의 결과는 [cacheTtlMs] 동안 재사용한다(실패·불일치도 캐시).
 * - 어떤 조회든 [minIntervalMs] 안에는 다시 조회하지 않는다 — 회전이 연달아 바뀌어도 호출 폭주 없음.
 */
class MirrorLaneHintGate(
    private val minIntervalMs: Long = MirrorLaneHintClient.MIN_INTERVAL_MS,
    private val cacheTtlMs: Long = MirrorLaneHintClient.CACHE_TTL_MS
) {
    data class Entry(
        val key: String,
        val atMs: Long,
        val lat: Double,
        val lng: Double,
        val result: MirrorLaneHintResult?
    )

    private var entry: Entry? = null
    private var lastQueryAtMs: Long = -1L

    fun keyFor(lat: Double, lng: Double, maneuver: String): String {
        val latKey = String.format(Locale.US, "%.3f", lat)
        val lngKey = String.format(Locale.US, "%.3f", lng)
        return "$latKey,$lngKey,${MirrorNavPolicy.directionFamilyOf(maneuver)}"
    }

    /** 캐시된 결과(없으면 null). 실패·불일치 캐시는 [isHit] 로 구분한다. */
    fun cachedResult(key: String, nowMs: Long): MirrorLaneHintResult? {
        val e = entry ?: return null
        if (e.key != key) return null
        if (nowMs - e.atMs > cacheTtlMs) return null
        return e.result
    }

    /** 이 키에 대해 캐시가 살아 있는가(성공이든 실패·불일치든 — 재조회 금지). */
    fun isHit(key: String, nowMs: Long): Boolean {
        val e = entry ?: return false
        return e.key == key && nowMs - e.atMs <= cacheTtlMs
    }

    /** 지금 카카오 보조 조회를 해도 되는가. */
    fun shouldQuery(key: String, lat: Double, lng: Double, nowMs: Long): Boolean {
        if (isHit(key, nowMs)) return false
        if (lastQueryAtMs >= 0 && nowMs - lastQueryAtMs < minIntervalMs) return false
        return true
    }

    fun markQuery(nowMs: Long) {
        lastQueryAtMs = nowMs
    }

    fun put(key: String, lat: Double, lng: Double, nowMs: Long, result: MirrorLaneHintResult?) {
        entry = Entry(key, nowMs, lat, lng, result)
    }

    fun clear() {
        entry = null
        lastQueryAtMs = -1L
    }

    fun lastQueryAtMs(): Long = lastQueryAtMs
}
