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
 *
 * v0.91 (LANE-GYEYANG-POLICE-4TH-SR-FIX-01):
 *  - 보정에 **교차로 신원**(`stepKey` = 보정 당시 안내 중인 회전 좌표 `"%.5f,%.5f"`, `maneuver`)을 묶는다.
 *    [find] 는 지금 안내 중인 회전 좌표가 저장 당시 회전 좌표와 [STEP_MATCH_M] 안일 때만 그 보정을 채택한다
 *    → 좌회전을 마치고 다음 교차로로 넘어가도 **직전 교차로 차선 보정이 따라오지 않는다**.
 *  - [apply] 는 같은 차선에 보정이 여럿이면 **가장 최신 보정이 이기게** 정렬한다(옛 `LR` 이 새 `R` 을 덮던 버그).
 *  - 차선 수는 `baseCells.size`·`totalLanes`·보정 차선 번호에서만 나온다 — 호출부가 `DEFAULT_LANES`(4)를
 *    넘겨 주지 않으면 **근거 없는 4칸 차선을 지어내지 않는다**.
 */
data class UserLaneOverride(
    val lat: Double,
    val lng: Double,
    val laneNumber: Int,
    val code: String,
    val radiusM: Double = UserLaneOverrideStore.DEFAULT_RADIUS_M,
    val createdAtMs: Long = 0L,
    /** v0.91: 보정 당시 안내 회전 좌표 키 `"%.5f,%.5f"` — 빈 문자열이면 v0.90 이전 legacy. */
    val stepKey: String = "",
    /** v0.91: 보정 당시 안내 회전 방향 표기(`left`·`right`·`straight` …) */
    val maneuver: String = ""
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
        /** v0.91: 저장한 회전 좌표와 지금 안내 회전 좌표가 이 거리 안이면 같은 교차로로 본다. */
        const val STEP_MATCH_M = 25.0
        /** v0.91: legacy(stepKey 없음) 보정이 지금 안내 회전에서 이 거리 밖이면 다른 교차로로 본다. */
        const val LEGACY_TURN_MATCH_M = 30.0
        /** v0.88 시절 `"4차선 좌회전 표시 오류 우회전으로 바꿔야 함"` 이 `LR` 로 잘못 저장된 시각 창(2026-12-29 11:03 KST). */
        const val LEGACY_LR_FROM_MS = 1798509780000L
        const val LEGACY_LR_TO_MS = 1798509820000L

        /** 회전 좌표 → 교차로 신원 키. */
        fun stepKeyOf(lat: Double, lng: Double): String =
            if (lat == 0.0 && lng == 0.0) "" else String.format(Locale.US, "%.5f,%.5f", lat, lng)

        private fun parseStepKey(key: String): Pair<Double, Double>? {
            val parts = key.split(",")
            if (parts.size != 2) return null
            val la = parts[0].trim().toDoubleOrNull() ?: return null
            val ln = parts[1].trim().toDoubleOrNull() ?: return null
            if (la == 0.0 && ln == 0.0) return null
            return Pair(la, ln)
        }

        /** v0.91: v0.88 파서가 잘못 만든 `LR`(2026-12-29 11:03 창) — 저장돼 있으면 무시·정리한다. */
        fun isLegacyLr(o: UserLaneOverride): Boolean =
            o.code == "LR" && o.createdAtMs in LEGACY_LR_FROM_MS..LEGACY_LR_TO_MS

        /**
         * 기본 차선 칸 [baseCells] 에 사용자 보정 [overrides] 를 덮어쓴다.
         * 차선 수는 `baseCells.size` · [totalLanes] · 보정의 최대 차선 번호 중 가장 큰 값(최대 5칸).
         * [UserLaneOverride.laneNumber] 가 -1(마지막 차선)이면 마지막 칸을 바꾼다.
         * v0.91: 같은 차선에 여러 보정이 있으면 `createdAtMs` 가 **가장 큰(최신)** 보정이 이긴다.
         */
        fun apply(baseCells: List<String>, totalLanes: Int, overrides: List<UserLaneOverride>): List<String> {
            if (overrides.isEmpty()) return baseCells
            val explicitMax = overrides.filter { it.laneNumber > 0 }.maxOfOrNull { it.laneNumber } ?: 0
            val size = maxOf(baseCells.size, totalLanes, explicitMax).coerceIn(1, LaneGuidePolicy.MAX_LANES)
            val cells = ArrayList<String>(size)
            for (i in 0 until size) cells.add(baseCells.getOrElse(i) { LaneGuidePolicy.CODE_NONE })
            // 오래된 것부터 적용해야 최신 보정이 마지막에 남는다(v0.90: 최신순 그대로 덮어 옛 값이 이겼다).
            for (o in overrides.sortedBy { it.createdAtMs }) {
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
                val item = UserLaneOverride(
                    lat = lat, lng = lng,
                    laneNumber = o.optInt("lane", -1),
                    code = code,
                    radiusM = o.optDouble("radius", DEFAULT_RADIUS_M).takeIf { it > 0.0 } ?: DEFAULT_RADIUS_M,
                    createdAtMs = o.optLong("at", 0L),
                    stepKey = o.optString("step", "").trim(),
                    maneuver = o.optString("man", "").trim()
                )
                if (isLegacyLr(item)) continue
                out.add(item)
            }
            out.sortedByDescending { it.createdAtMs }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** v0.91: 잘못 저장된 legacy `LR` 을 저장소에서도 지운다(1회 정리). 지운 건수를 돌려준다. */
    fun scrubLegacyLr(): Int {
        val raw = store.getString(KEY_OVERRIDES, null) ?: return 0
        if (raw.isBlank()) return 0
        return try {
            val arr = JSONArray(raw)
            val keep = ArrayList<UserLaneOverride>()
            var removed = 0
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val lat = o.optDouble("lat", 0.0)
                val lng = o.optDouble("lng", 0.0)
                if (lat == 0.0 && lng == 0.0) continue
                val code = LaneGuidePolicy.normalizeCell(o.optString("code", ""))
                if (code == LaneGuidePolicy.CODE_NONE) continue
                val item = UserLaneOverride(
                    lat = lat, lng = lng,
                    laneNumber = o.optInt("lane", -1),
                    code = code,
                    radiusM = o.optDouble("radius", DEFAULT_RADIUS_M).takeIf { it > 0.0 } ?: DEFAULT_RADIUS_M,
                    createdAtMs = o.optLong("at", 0L),
                    stepKey = o.optString("step", "").trim(),
                    maneuver = o.optString("man", "").trim()
                )
                if (isLegacyLr(item)) { removed++; continue }
                keep.add(item)
            }
            if (removed > 0) save(keep.sortedByDescending { it.createdAtMs })
            removed
        } catch (_: Exception) {
            0
        }
    }

    /**
     * 현재 교차로/위치의 한 차선 방향을 보정한다.
     * 같은 자리(40m)의 같은 차선 번호는 새 값으로 바꾼다.
     * v0.91: [stepKey] 가 있으면 같은 stepKey + 같은 차선은 거리와 무관하게 새 값으로 교체한다.
     */
    fun add(
        lat: Double,
        lng: Double,
        laneNumber: Int,
        code: String,
        radiusM: Double = DEFAULT_RADIUS_M,
        nowMs: Long = clock(),
        stepKey: String = "",
        maneuver: String = ""
    ): UserLaneOverride? {
        if (lat == 0.0 && lng == 0.0) return null
        val norm = LaneGuidePolicy.normalizeCell(code)
        if (norm == LaneGuidePolicy.CODE_NONE) return null
        val list = all().toMutableList()
        val key = stepKey.trim()
        list.removeAll {
            (key.isNotEmpty() && it.stepKey == key && it.laneNumber == laneNumber) ||
                (AheadGeometry.haversineM(lat, lng, it.lat, it.lng) <= DEDUPE_RADIUS_M && it.laneNumber == laneNumber)
        }
        val item = UserLaneOverride(
            lat = lat, lng = lng, laneNumber = laneNumber, code = norm,
            radiusM = radiusM.coerceIn(20.0, 300.0), createdAtMs = nowMs,
            stepKey = key, maneuver = maneuver.trim()
        )
        list.add(item)
        save(list.sortedByDescending { it.createdAtMs }.take(MAX_OVERRIDES))
        return item
    }

    /**
     * v5.2 (#13): **여러 차선 한 번에 교정** — 예: `"현재 직진안내야 1,2,3차선 직진이 맞아"` → 1·2·3차선 `S`.
     * @return 저장된 보정 목록(하나라도 저장하지 못하면 null)
     */
    fun addPattern(
        lat: Double,
        lng: Double,
        laneNumbers: List<Int>,
        code: String,
        radiusM: Double = DEFAULT_RADIUS_M,
        nowMs: Long = clock(),
        stepKey: String = "",
        maneuver: String = ""
    ): List<UserLaneOverride>? {
        val norm = LaneGuidePolicy.normalizeCell(code)
        if (norm == LaneGuidePolicy.CODE_NONE) return null
        val saved = ArrayList<UserLaneOverride>()
        for (n in laneNumbers.distinct().filter { it in 1..LaneGuidePolicy.MAX_LANES }) {
            add(lat, lng, n, norm, radiusM, nowMs, stepKey, maneuver)?.let { saved.add(it) }
        }
        return if (saved.isEmpty()) null else saved
    }

    /**
     * 지금 위치에 적용할 보정 목록.
     * v0.91: [stepKey](지금 안내 중인 회전 좌표 키)가 있으면
     *  - stepKey 가 있는 보정은 저장 당시 회전 좌표가 지금 회전 좌표와 [STEP_MATCH_M] 안일 때만(또는 stepKey 동일),
     *  - legacy(stepKey 없음) 보정은 GPS 반경 안이면서 지금 회전 좌표와 [LEGACY_TURN_MATCH_M] 안일 때만 채택한다.
     *  - 같은 차선 번호에 보정이 여럿이면 **최신 1개**만 남긴다.
     * @param turnLat 지금 안내 중인 회전 좌표(모르면 null)
     */
    fun find(
        lat: Double,
        lng: Double,
        stepKey: String = "",
        turnLat: Double? = null,
        turnLng: Double? = null
    ): List<UserLaneOverride> {
        if (lat == 0.0 && lng == 0.0) return emptyList()
        val key = stepKey.trim()
        val hasTurn = turnLat != null && turnLng != null && (turnLat != 0.0 || turnLng != 0.0)
        val active = all().filter { o ->
            val d = AheadGeometry.haversineM(lat, lng, o.lat, o.lng)
            if (o.stepKey.isNotEmpty()) {
                if (key.isNotEmpty() && o.stepKey == key) return@filter d <= o.radiusM + DEDUPE_RADIUS_M
                val pos = parseStepKey(o.stepKey) ?: return@filter false
                if (!hasTurn) return@filter false
                AheadGeometry.haversineM(turnLat!!, turnLng!!, pos.first, pos.second) <= STEP_MATCH_M
            } else {
                if (d > o.radiusM) return@filter false
                if (hasTurn) AheadGeometry.haversineM(turnLat!!, turnLng!!, o.lat, o.lng) <= LEGACY_TURN_MATCH_M
                else true
            }
        }
        if (active.isEmpty()) return emptyList()
        // 가장 최신 보정만 차선 번호별로 남긴다.
        val latestByLane = LinkedHashMap<Int, UserLaneOverride>()
        for (o in active.sortedByDescending { it.createdAtMs }) {
            latestByLane.putIfAbsent(o.laneNumber, o)
        }
        val deduped = latestByLane.values.toList()
        // 가까운 교차로 묶음만 — stepKey 로 이미 좁혀졌으면 거리 클러스터는 참고만 한다.
        val anchor = if (hasTurn) Pair(turnLat!!, turnLng!!) else Pair(lat, lng)
        val nearest = deduped.minOf { AheadGeometry.haversineM(anchor.first, anchor.second, it.lat, it.lng) }
        return deduped.filter {
            AheadGeometry.haversineM(anchor.first, anchor.second, it.lat, it.lng) <= nearest + DEDUPE_RADIUS_M
        }.sortedBy { it.createdAtMs }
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
                if (o.stepKey.isNotEmpty()) put("step", o.stepKey)
                if (o.maneuver.isNotEmpty()) put("man", o.maneuver)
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
            try { s.scrubLegacyLr() } catch (_: Exception) {}
            cached = s
            return s
        }
    }
    fun resetForTests() { cached = null }
}
