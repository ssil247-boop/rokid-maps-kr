package com.rokid.hud.phone

import android.util.Log
import com.rokid.hud.shared.guide.NearbyBuildingItem
import com.rokid.hud.shared.guide.NearbyBuildingPolicy
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * v0.98 (#5 A3 `v0.98-NEARBY-BUILDING-HEIGHT-OUTLINE-01`) — **주변 대형 건물 높이·외곽선 조회**.
 *
 * OSM Overpass(무료·ODbL, 키 0개)로 현재 위치 160m 안의 `building` 중 `height`/`building:levels` 가 있는
 * 것만 받아(`out tags geom 24`) 5층(15m) 이상 대형 건물을 고른다. 셀(≈300m) 캐시 30분, 실패 백오프 60초.
 *  - 실주행: GPS 좌표, 모의주행(기본·`fromRoute`): 가상 좌표 — 모두 같은 [refresh] 를 쓴다.
 *  - 표시: 폰 지도 상위 8동([NearbyBuildingPolicy.PHONE_MAX]) · 안경 하단 미니맵/도보 상위 3동(level 3 faint).
 */
object NearbyBuildingClient {

    private const val TAG = "NearbyBuilding"
    private const val GRID = 0.003
    private const val FAIL_BACKOFF_MS = 60_000L

    private val cache = ConcurrentHashMap<String, Pair<Long, List<NearbyBuildingItem>>>()
    @Volatile private var lastQueryLat = 0.0
    @Volatile private var lastQueryLng = 0.0
    @Volatile private var lastQueryAtMs = 0L
    @Volatile private var failUntilMs = 0L
    @Volatile private var inFlight = false
    // v0.99 (#2 `v0.99-MUSE-REVIEW-CHECKS-01`): 안경 하단 미니맵 주변 건물(nbOl) 표시 ON/OFF·동 수 설정(기본 ON·3동, 1~5동)
    @Volatile private var hudEnabled: Boolean = NearbyBuildingPolicy.DEFAULT_HUD_ENABLED
    @Volatile private var hudMax: Int = NearbyBuildingPolicy.HUD_MAX_DEFAULT
    private const val PREFS_GLASSES = "rokid_glasses"

    /** v0.99 (#2): 설정값을 읽는다(SharedPreferences `rokid_glasses`). 없으면 기본 ON·3동. */
    fun loadHudSettings(context: android.content.Context) {
        try {
            val p = context.getSharedPreferences(PREFS_GLASSES, android.content.Context.MODE_PRIVATE)
            hudEnabled = p.getBoolean(NearbyBuildingPolicy.PREF_HUD_ENABLED, NearbyBuildingPolicy.DEFAULT_HUD_ENABLED)
            hudMax = NearbyBuildingPolicy.clampHudMax(p.getInt(NearbyBuildingPolicy.PREF_HUD_MAX, NearbyBuildingPolicy.HUD_MAX_DEFAULT))
        } catch (_: Exception) {
            hudEnabled = NearbyBuildingPolicy.DEFAULT_HUD_ENABLED
            hudMax = NearbyBuildingPolicy.HUD_MAX_DEFAULT
        }
    }

    /** v0.99 (#2): 안경 주변 건물 표시 설정 저장(동 수는 1~5 로 고정). */
    fun setHudSettings(context: android.content.Context, enabled: Boolean, maxCount: Int) {
        hudEnabled = enabled
        hudMax = NearbyBuildingPolicy.clampHudMax(maxCount)
        try {
            context.getSharedPreferences(PREFS_GLASSES, android.content.Context.MODE_PRIVATE).edit()
                .putBoolean(NearbyBuildingPolicy.PREF_HUD_ENABLED, hudEnabled)
                .putInt(NearbyBuildingPolicy.PREF_HUD_MAX, hudMax)
                .apply()
        } catch (_: Exception) {}
    }

    fun isHudEnabled(): Boolean = hudEnabled
    fun hudMaxCount(): Int = NearbyBuildingPolicy.clampHudMax(hudMax)

    private fun cellKey(lat: Double, lng: Double): String =
        "${Math.round(lat / GRID)}:${Math.round(lng / GRID)}"

    fun clearForTests() {
        cache.clear()
        lastQueryLat = 0.0; lastQueryLng = 0.0; lastQueryAtMs = 0L
        failUntilMs = 0L; inFlight = false
    }

    /** 캐시된 주변 대형 건물 — 현재 좌표 160m 안, 가까운 순 최대 [max]동. 없으면 빈 목록. */
    fun cached(lat: Double, lng: Double, max: Int = NearbyBuildingPolicy.PHONE_MAX): List<NearbyBuildingItem> {
        val now = System.currentTimeMillis()
        val all = ArrayList<NearbyBuildingItem>()
        for ((_, entry) in cache) {
            if (now - entry.first > NearbyBuildingPolicy.CELL_TTL_MS) continue
            all.addAll(entry.second)
        }
        if (all.isEmpty()) return emptyList()
        return NearbyBuildingPolicy.select(all, lat, lng, max)
    }

    /** 안경으로 보낼 level 3 외곽선 문자열 — v0.99 (#2) 설정 ON/OFF·동 수(기본 3동) 반영. 없으면 빈 문자열. */
    fun outlineForHud(lat: Double, lng: Double): String {
        if (!hudEnabled) return ""
        val top = cached(lat, lng, NearbyBuildingPolicy.clampHudMax(hudMax))
        if (top.isEmpty()) return ""
        return NearbyBuildingPolicy.encodeOutline(top)
    }

    /** 폰 지도용 상위 8동. */
    fun forPhone(lat: Double, lng: Double): List<NearbyBuildingItem> = cached(lat, lng, NearbyBuildingPolicy.PHONE_MAX)

    /** 현재 좌표 주변을 갱신(이동 120m 이상 또는 30분 지난 셀). 백그라운드 스레드에서 호출한다. */
    fun refresh(lat: Double, lng: Double) {
        if (lat == 0.0 && lng == 0.0) return
        val now = System.currentTimeMillis()
        if (now < failUntilMs) return
        val key = cellKey(lat, lng)
        cache[key]?.let { if (now - it.first <= NearbyBuildingPolicy.CELL_TTL_MS) return }
        val moved = NearbyBuildingPolicy.distanceM(lat, lng, lastQueryLat, lastQueryLng) > NearbyBuildingPolicy.MOVE_M
        if (!moved && now - lastQueryAtMs < 30_000L) return
        if (inFlight) return
        inFlight = true
        lastQueryLat = lat; lastQueryLng = lng; lastQueryAtMs = now
        try {
            val r = NearbyBuildingPolicy.RADIUS_M.toInt()
            val query = "[out:json][timeout:10][maxsize:1048576];(" +
                "way(around:$r,$lat,$lng)[\"building\"][\"height\"];" +
                "way(around:$r,$lat,$lng)[\"building\"][\"building:levels\"];" +
                ");out tags geom ${NearbyBuildingPolicy.QUERY_LIMIT};"
            val body = OverpassEndpoints.post(query)
            if (body == null) {
                failUntilMs = now + FAIL_BACKOFF_MS
                return
            }
            val items = parse(body, lat, lng)
            cache[key] = now to items
            // 오래된 셀 정리
            cache.entries.removeIf { now - it.value.first > NearbyBuildingPolicy.CELL_TTL_MS }
        } catch (e: Exception) {
            Log.w(TAG, "주변 대형 건물 조회 실패: ${e.message}")
            failUntilMs = now + FAIL_BACKOFF_MS
        } finally {
            inFlight = false
        }
    }

    internal fun parse(body: String, lat: Double, lng: Double): List<NearbyBuildingItem> {
        val elements = try { JSONObject(body).optJSONArray("elements") } catch (_: Exception) { null } ?: return emptyList()
        val out = ArrayList<NearbyBuildingItem>()
        for (i in 0 until elements.length()) {
            val e = elements.optJSONObject(i) ?: continue
            if (e.optString("type") != "way") continue
            val tags = e.optJSONObject("tags") ?: continue
            val hTag = tags.optString("height", "")
            val lvTag = tags.optString("building:levels", "")
            if (!NearbyBuildingPolicy.isLarge(hTag, lvTag)) continue
            val geom = e.optJSONArray("geometry") ?: continue
            val pts = ArrayList<DoubleArray>(geom.length())
            for (k in 0 until geom.length()) {
                val g = geom.optJSONObject(k) ?: continue
                val glat = g.optDouble("lat", Double.NaN)
                val glon = g.optDouble("lon", Double.NaN)
                if (!glat.isFinite() || !glon.isFinite()) continue
                pts.add(doubleArrayOf(glat, glon))
            }
            if (pts.size < 3) continue
            // 중심 = 점 평균
            var sLat = 0.0; var sLng = 0.0
            for (p in pts) { sLat += p[0]; sLng += p[1] }
            val cLat = sLat / pts.size; val cLng = sLng / pts.size
            val hM = NearbyBuildingPolicy.heightMeters(hTag, lvTag)
            val lv = NearbyBuildingPolicy.levels(lvTag)
            out.add(
                NearbyBuildingItem(
                    name = tags.optString("name", "").trim(),
                    lat = cLat, lng = cLng,
                    heightM = hM, level = lv,
                    polygon = pts
                )
            )
        }
        return NearbyBuildingPolicy.select(out, lat, lng, NearbyBuildingPolicy.PHONE_MAX)
    }
}
