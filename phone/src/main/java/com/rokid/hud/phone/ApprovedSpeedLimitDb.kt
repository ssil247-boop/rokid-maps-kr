package com.rokid.hud.phone

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * v5.8 (9): **승인·검증된 공용 제한속도 정정 DB** — 펌업 시 GitHub 의 `approved` 제보 이슈에서
 * 자동으로 만들어 앱 자산(`assets/approved_speed_limits.json`)으로 포함된다(모든 Balni 내비 사용자 공통).
 *
 * - 개인정보 없음: 도로 위치(소수 4자리)·도로명·방향(8방위)·정정 제한속도만 담는다.
 * - 로컬 내 기기 제보([SpeedLimitOverrideStore]) 가 있으면 그것이 우선, 없으면 이 공용 DB 가 적용된다.
 * - 이 파일은 `tools/sync_approved_road_reports.py` 가 `gh issue list --label road-report --label type:speed_limit --label approved`
 *   결과로 생성한다(토큰은 저장소에 없음 — 빌드 환경의 `gh` 인증 사용).
 * - 순수 파싱·조회는 JVM 단위 테스트로 검증한다.
 */
data class ApprovedSpeedLimit(
    val lat: Double,
    val lng: Double,
    val limitKmh: Int,
    val radiusM: Double = ApprovedSpeedLimitDb.DEFAULT_RADIUS_M,
    val roadName: String = "",
    val direction: String = "",
    val issue: Int = 0,
    val approvedAt: String = ""
)

object ApprovedSpeedLimitDb {

    const val ASSET_NAME = "approved_speed_limits.json"
    const val DEFAULT_RADIUS_M = 150.0
    const val MIN_KMH = 10
    const val MAX_KMH = 160

    /** JSON 텍스트 파싱 — `{"version":1,"entries":[{lat,lng,kmh,radius,road,direction,issue,approvedAt}]}`. */
    fun parse(json: String): List<ApprovedSpeedLimit> {
        if (json.isBlank()) return emptyList()
        return try {
            val root = JSONObject(json)
            val arr = root.optJSONArray("entries") ?: JSONArray()
            val out = ArrayList<ApprovedSpeedLimit>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val lat = o.optDouble("lat", 0.0)
                val lng = o.optDouble("lng", 0.0)
                val kmh = o.optInt("kmh", -1)
                if (lat.isNaN() || lng.isNaN()) continue
                if (lat == 0.0 && lng == 0.0) continue
                if (Math.abs(lat) > 90.0 || Math.abs(lng) > 180.0) continue
                if (kmh !in MIN_KMH..MAX_KMH) continue
                val radius = o.optDouble("radius", DEFAULT_RADIUS_M).let {
                    if (it.isFinite() && it in 20.0..2000.0) it else DEFAULT_RADIUS_M
                }
                out.add(
                    ApprovedSpeedLimit(
                        lat = lat,
                        lng = lng,
                        limitKmh = kmh,
                        radiusM = radius,
                        roadName = o.optString("road", "").trim(),
                        direction = RoadReportPrivacyFilter.normalizeDirection(o.optString("direction", "")),
                        issue = o.optInt("issue", 0),
                        approvedAt = o.optString("approvedAt", "")
                    )
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Volatile private var cached: List<ApprovedSpeedLimit>? = null
    @Volatile private var cachedRaw: String? = null

    /** 앱 자산에서 읽는다(없거나 오류면 빈 목록). */
    fun entries(context: Context): List<ApprovedSpeedLimit> {
        val raw = try {
            context.applicationContext.assets.open(ASSET_NAME).bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) {
            ""
        }
        val cur = cached
        if (cur != null && cachedRaw == raw) return cur
        synchronized(this) {
            cached?.let { if (cachedRaw == raw) return it }
            val list = parse(raw)
            cached = list
            cachedRaw = raw
            return list
        }
    }

    fun resetForTests() {
        cached = null
        cachedRaw = null
    }

    /** 지금 위치·도로명에 적용할 승인 제한속도 — 로컬 제보와 같은 규칙(반경 150m · 도로명 일치 우선). */
    fun find(context: Context, lat: Double, lng: Double, roadName: String = ""): ApprovedSpeedLimit? =
        find(entries(context), lat, lng, roadName)

    fun find(list: List<ApprovedSpeedLimit>, lat: Double, lng: Double, roadName: String = ""): ApprovedSpeedLimit? {
        if (lat == 0.0 && lng == 0.0) return null
        val nowRoad = normalizeRoad(roadName)
        var best: ApprovedSpeedLimit? = null
        var bestDist = Double.MAX_VALUE
        for (o in list) {
            val d = AheadGeometry.haversineM(lat, lng, o.lat, o.lng)
            if (d > o.radiusM) continue
            val oRoad = normalizeRoad(o.roadName)
            // 도로명을 둘 다 아는데 다르면 옆 도로로 보고 건너뛴다.
            if (nowRoad.isNotEmpty() && oRoad.isNotEmpty() && nowRoad != oRoad) continue
            if (d < bestDist) {
                bestDist = d
                best = o
            }
        }
        return best
    }

    private fun normalizeRoad(name: String): String =
        name.trim().lowercase(Locale.KOREA).filterNot { it.isWhitespace() }
}
