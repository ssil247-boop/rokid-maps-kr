package com.rokid.hud.phone

import android.content.Context
import com.rokid.hud.shared.guide.LaneGuidePolicy
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * v3.9: **차선 표시 보정 오버라이드** — 안경테 1회 터치 음성 제보
 * (`"4차선 마지막 차선 직좌 표시로 변경해"`, `"3차선 직진 우회전으로 바꿔"`)로 저장한다.
 *
 * - 현재 위치(교차로) 반경 [DEFAULT_RADIUS_M](80m) 안에서 그 차선의 허용 방향 코드를 덮어쓴다.
 * - [laneNumber] 1부터(첫 차선), -1 이면 마지막 차선.
 * - [code] 는 [LaneGuidePolicy] 칸 코드(`S` 직진 · `L` 좌회전 · `R` 우회전 · `U` 유턴 · 조합 `SL` = 직좌).
 * - 안경·폰 `laneTurns` 계산([NavigationManager.laneTurnsAt])이 이 보정값을 우선 적용한다.
 */
data class UserLaneOverride(
    val lat: Double,
    val lng: Double,
    val laneNumber: Int,
    val code: String,
    val radiusM: Double = UserLaneOverrideStore.DEFAULT_RADIUS_M,
    val createdAtMs: Long = 0L
)

class UserLaneOverrideStore(
    private val store: KeyValueStore,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    companion object {
        const val DEFAULT_RADIUS_M = 80.0
        const val DEDUPE_RADIUS_M = 40.0
        const val MAX_OVERRIDES = 300
        const val KEY_OVERRIDES = "user_lane_overrides_v1"

        /**
         * 기본 차선 칸 [baseCells] 에 사용자 보정 [overrides] 를 덮어쓴다.
         * 차선 수는 `baseCells.size` · [totalLanes] · 보정의 최대 차선 번호 중 가장 큰 값(최대 5칸).
         * [UserLaneOverride.laneNumber] 가 -1(마지막 차선)이면 마지막 칸을 바꾼다.
         */
        fun apply(baseCells: List<String>, totalLanes: Int, overrides: List<UserLaneOverride>): List<String> {
            if (overrides.isEmpty()) return baseCells
            val explicitMax = overrides.filter { it.laneNumber > 0 }.maxOfOrNull { it.laneNumber } ?: 0
            val size = maxOf(baseCells.size, totalLanes, explicitMax).coerceIn(1, LaneGuidePolicy.MAX_LANES)
            val cells = ArrayList<String>(size)
            for (i in 0 until size) cells.add(baseCells.getOrElse(i) { LaneGuidePolicy.CODE_NONE })
            for (o in overrides) {
                val norm = LaneGuidePolicy.normalizeCell(o.code)
                if (norm == LaneGuidePolicy.CODE_NONE) continue
                val idx = if (o.laneNumber <= 0) size - 1 else (o.laneNumber - 1).coerceIn(0, size - 1)
                cells[idx] = norm
            }
            return cells
        }
    }

    fun all(): List<UserLaneOverride> {
        val raw = store.getString(KEY_OVERRIDES, null) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<UserLaneOverride>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val lat = o.optDouble("lat", 0.0)
                val lng = o.optDouble("lng", 0.0)
                if (lat == 0.0 && lng == 0.0) continue
                val code = LaneGuidePolicy.normalizeCell(o.optString("code", ""))
                if (code == LaneGuidePolicy.CODE_NONE) continue
                out.add(
                    UserLaneOverride(
                        lat = lat, lng = lng,
                        laneNumber = o.optInt("lane", -1),
                        code = code,
                        radiusM = o.optDouble("radius", DEFAULT_RADIUS_M).takeIf { it > 0.0 } ?: DEFAULT_RADIUS_M,
                        createdAtMs = o.optLong("at", 0L)
                    )
                )
            }
            out.sortedByDescending { it.createdAtMs }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * 현재 교차로/위치의 한 차선 방향을 보정한다.
     * 같은 자리(40m)의 같은 차선 번호는 새 값으로 바꾼다.
     */
    fun add(
        lat: Double,
        lng: Double,
        laneNumber: Int,
        code: String,
        radiusM: Double = DEFAULT_RADIUS_M,
        nowMs: Long = clock()
    ): UserLaneOverride? {
        if (lat == 0.0 && lng == 0.0) return null
        val norm = LaneGuidePolicy.normalizeCell(code)
        if (norm == LaneGuidePolicy.CODE_NONE) return null
        val list = all().toMutableList()
        list.removeAll {
            AheadGeometry.haversineM(lat, lng, it.lat, it.lng) <= DEDUPE_RADIUS_M && it.laneNumber == laneNumber
        }
        val item = UserLaneOverride(
            lat = lat, lng = lng, laneNumber = laneNumber, code = norm,
            radiusM = radiusM.coerceIn(20.0, 300.0), createdAtMs = nowMs
        )
        list.add(item)
        save(list.sortedByDescending { it.createdAtMs }.take(MAX_OVERRIDES))
        return item
    }

    /**
     * v5.2 (#13): **여러 차선 한 번에 교정** — 예: `"현재 직진안내야 1,2,3차선 직진이 맞아"` → 1·2·3차선 `S`.
     * @return 저장된 보정 목록(하나도 저장하지 못하면 null)
     */
    fun addPattern(
        lat: Double,
        lng: Double,
        laneNumbers: List<Int>,
        code: String,
        radiusM: Double = DEFAULT_RADIUS_M,
        nowMs: Long = clock()
    ): List<UserLaneOverride>? {
        val norm = LaneGuidePolicy.normalizeCell(code)
        if (norm == LaneGuidePolicy.CODE_NONE) return null
        val saved = ArrayList<UserLaneOverride>()
        for (n in laneNumbers.distinct().filter { it in 1..LaneGuidePolicy.MAX_LANES }) {
            add(lat, lng, n, norm, radiusM, nowMs)?.let { saved.add(it) }
        }
        return if (saved.isEmpty()) null else saved
    }

    /** 지금 위치에 적용할 보정 목록 — 반경 안에서 가장 가까운 교차로 묶음만 돌려준다. */
    fun find(lat: Double, lng: Double): List<UserLaneOverride> {
        if (lat == 0.0 && lng == 0.0) return emptyList()
        val active = all().filter { AheadGeometry.haversineM(lat, lng, it.lat, it.lng) <= it.radiusM }
        if (active.isEmpty()) return emptyList()
        val nearest = active.minOf { AheadGeometry.haversineM(lat, lng, it.lat, it.lng) }
        return active.filter { AheadGeometry.haversineM(lat, lng, it.lat, it.lng) <= nearest + DEDUPE_RADIUS_M }
    }

    fun removeAt(lat: Double, lng: Double, laneNumber: Int? = null): Boolean {
        val list = all().toMutableList()
        val before = list.size
        list.removeAll {
            AheadGeometry.haversineM(lat, lng, it.lat, it.lng) <= DEDUPE_RADIUS_M &&
                (laneNumber == null || it.laneNumber == laneNumber)
        }
        if (list.size == before) return false
        save(list)
        return true
    }

    fun clear() = store.remove(KEY_OVERRIDES)

    private fun save(list: List<UserLaneOverride>) {
        try {
            val arr = JSONArray()
            for (o in list) arr.put(JSONObject().apply {
                put("lat", o.lat); put("lng", o.lng); put("lane", o.laneNumber)
                put("code", o.code); put("radius", o.radiusM); put("at", o.createdAtMs)
            })
            store.putString(KEY_OVERRIDES, arr.toString())
        } catch (_: Exception) {
        }
    }
}

/** v3.9: 폰 앱에서 쓰는 [UserLaneOverrideStore] — 암호화 저장소(SecurePrefsFactory). */
object UserLaneOverridePrefs {
    @Volatile private var cached: UserLaneOverrideStore? = null
    fun get(context: Context): UserLaneOverrideStore {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val app = context.applicationContext ?: context
            val s = UserLaneOverrideStore(SecurePrefsFactory.getOrCreate(app))
            cached = s
            return s
        }
    }
    fun resetForTests() { cached = null }
}
