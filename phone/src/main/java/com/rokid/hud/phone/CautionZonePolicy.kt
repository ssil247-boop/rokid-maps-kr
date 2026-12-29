package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.Waypoint
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * v5.0: **급커브 · 사고다발 주의 구간** 정책.
 *
 * - 급커브: 경로 웨이포인트의 곡률(회전각)로 찾거나, OSM `sharp_curve` 표지([RoadSignFeature])를 합친다.
 * - 사고다발: 공공데이터(사고다발지역 JSON 어댑터 — [parseAccidentProneJson]) 기반 구간.
 * - 접근 시 **주의 배지**(`급커브 주의구간 300m` / `사고다발 구간 300m`)를 띄우고,
 *   **600m → 300m → 직전(80m)** 세 단계를 구간마다 **한 번씩만** 음성으로 예고한다(중복 없음).
 * - 구간이 700m 밖으로 멀어지면 기록을 지워 다시 접근할 때 다시 안내한다.
 *
 * 안드로이드에 의존하지 않는다 — JVM 단위 테스트(`V50CautionZoneTest`).
 */
enum class CautionKind(val key: String, val labelKo: String) {
    SHARP_CURVE("sharp_curve", "급커브 주의구간"),
    ACCIDENT("accident", "사고다발 구간");

    companion object {
        fun fromKey(key: String?): CautionKind? = entries.firstOrNull { it.key == key }
    }
}

/** 주의 구간 한 곳 — 위치·종류·이름(모르면 빈 문자열). */
data class CautionZone(
    val id: String,
    val kind: CautionKind,
    val lat: Double,
    val lng: Double,
    val name: String = ""
)

object CautionZonePolicy {

    /** 주의 배지를 띄우는 최대 거리(m) */
    const val ALERT_RANGE_M = 600.0
    /** 이 거리 밖으로 벗어나면 기록을 지워 다시 무장한다 */
    const val REARM_RANGE_M = 700.0
    /** 단계별 예고 거리(m) — 600m · 300m · 직전(80m) */
    const val STAGE_600_M = 600.0
    const val STAGE_300_M = 300.0
    const val STAGE_IMMINENT_M = 80.0

    /** 경로 곡률로 급커브를 찾을 때의 최소 꺾임각(도)과 구간 창 거리(m). */
    const val CURVE_MIN_ANGLE_DEG = 45.0
    const val CURVE_WINDOW_M = 60.0
    /** v6.2 P1-04: 산악 헤어핀 — 윈도 안 **누적 방위 변화** 기준(정점각 단독 판정 폐지) */
    const val HAIRPIN_CUMULATIVE_DEG = 60.0
    const val HAIRPIN_WINDOW_M = 60.0
    /** v6.2 P1-04: 곡률반경 이하면 헤어핀 후보(m) */
    const val HAIRPIN_RADIUS_M = 25.0
    /** v6.2 P1-04: 병합 거리(m) — 80m→25m(연속 헤어핀 5개를 각각 안내) */
    const val CURVE_MERGE_M = 25.0
    /** v6.2 P1-04: 정점 하나의 꺾임만으로 급커브를 볼 때의 최소 각도(보통 90° 교차로 꺾임 제외) */
    const val SINGLE_VERTEX_MIN_DEG = 120.0
    /** v0.90 (W-06): 다중 꼭짓점 헤어핀 판정의 최소 **순 방위 변화**(도) — 보통 90° 우회전 오탐 차단 */
    const val HAIRPIN_NET_TURN_DEG = 120.0

    /** 전방으로 보는 좌우 반각(도) */
    const val AHEAD_HALF_ANGLE_DEG = 80.0

    enum class Stage(val key: String, val triggerM: Double) {
        ADVANCE_600("600", STAGE_600_M),
        ADVANCE_300("300", STAGE_300_M),
        IMMINENT("imminent", STAGE_IMMINENT_M)
    }

    /** 음성 예고 문장. */
    fun speech(kind: CautionKind, stage: Stage, name: String = ""): String {
        val n = name.trim()
        val where = if (n.isNotEmpty()) "$n " else ""
        return when (kind) {
            CautionKind.SHARP_CURVE -> when (stage) {
                Stage.ADVANCE_600 -> "약 600미터 앞에 ${where}급커브 구간입니다."
                Stage.ADVANCE_300 -> "약 300미터 앞에 ${where}급커브 구간입니다. 속도를 줄이세요."
                Stage.IMMINENT -> "곧 ${where}급커브입니다. 감속하세요."
            }
            CautionKind.ACCIDENT -> when (stage) {
                Stage.ADVANCE_600 -> "약 600미터 앞에 ${where}사고다발 구간입니다."
                Stage.ADVANCE_300 -> "약 300미터 앞에 ${where}사고다발 구간입니다. 주의하세요."
                Stage.IMMINENT -> "곧 ${where}사고다발 구간입니다. 서행하세요."
            }
        }
    }

    /** 안경·폰 주의 배지 문구 — `급커브 주의구간 300m`. */
    fun badgeText(kind: CautionKind, distM: Int, name: String = ""): String {
        val base = if (kind == CautionKind.SHARP_CURVE && name.isNotBlank()) name else kind.labelKo
        return "$base ${distM.coerceAtLeast(0)}m"
    }

    /** 같은 구간을 골라내기 위한 키 — 좌표 4자리 반올림 + 종류. */
    fun idOf(kind: CautionKind, lat: Double, lng: Double): String =
        "${kind.key}:${"%.4f".format(lat)}:${"%.4f".format(lng)}"

    /**
     * 경로 웨이포인트의 곡률로 급커브 구간을 찾는다.
     * 이웃한 두 세그먼트의 진행 방위 차이가 [minAngleDeg] 이상이면 그 꼭짓점을 급커브로 본다.
     * 아주 짧은 지그재그(5m 안쪽)는 노이즈로 보고 건너뛴다.
     */
    fun sharpCurvesFromWaypoints(
        waypoints: List<Waypoint>,
        minAngleDeg: Double = CURVE_MIN_ANGLE_DEG,
        windowM: Double = CURVE_WINDOW_M
    ): List<CautionZone> {
        if (waypoints.size < 3) return emptyList()
        val n = waypoints.size
        val segLen = DoubleArray(n - 1) { i ->
            haversineM(waypoints[i].latitude, waypoints[i].longitude, waypoints[i + 1].latitude, waypoints[i + 1].longitude)
        }
        val segBearing = FloatArray(n - 1) { i ->
            bearingDeg(waypoints[i].latitude, waypoints[i].longitude, waypoints[i + 1].latitude, waypoints[i + 1].longitude)
        }
        val out = ArrayList<CautionZone>()
        for (i in 1 until n - 1) {
            // 5m 안쪽 마이크로 지그재그는 노이즈
            if (segLen[i - 1] < 5.0 && segLen[i] < 5.0) continue
            // v6.2 P1-04: 완도 안 누적 방위 변화(뒤쪽 window/2 + 앞쪽 window/2).
            //   반경 20m 헤어핀(정점 20°씩 9개, 세그먼트 6.9m) → 누적 ~180° 검지(기존 0회).
            val half = maxOf(windowM, HAIRPIN_WINDOW_M) / 2.0
            var from = i - 1
            var len = 0.0
            while (from > 0 && len + segLen[from] <= half) { len += segLen[from]; from-- }
            var to = i
            len = 0.0
            while (to < n - 2 && len + segLen[to] <= half) { len += segLen[to]; to++ }
            var cumulative = 0.0
            var vertexTurn = 0.0
            var turns = 0
            for (k in from until to) {
                val d = angleDiffDeg(segBearing[k], segBearing[k + 1]).toDouble()
                cumulative += d
                if (abs(d) >= 8.0) turns++
                if (k == i - 1) vertexTurn = d
            }
            val singleVertex = turns <= 1
            val tight = segLen[i - 1] <= 25.0 && segLen[i] <= 25.0
            // v0.90 (W-06): 다중 꼭짓점 후보는 **실제 곡률반경**과 **순 방위 변화(진입→진출)** 를 함께 본다.
            //   - 곡률반경 = 창 길이 / |누적 회전각(rad)| < HAIRPIN_RADIUS_M(25m) 이어야 헤어핀 후보다.
            //   - 순 방위 변화 |angleDiff(창 첫 세그먼트, 창 끝 세그먼트)| ≥ 120° 여야 한다 —
            //     평범한 도심 90° 우회전(촘촘한 경로선의 국소 지그재그로 누적각만 커짐)은 여기서 걸러진다.
            val windowLen = (from..to).sumOf { segLen[it] }
            val radiusM = if (abs(cumulative) > 1e-3) windowLen / Math.toRadians(abs(cumulative)) else Double.MAX_VALUE
            val netTurn = angleDiffDeg(segBearing[from.coerceIn(0, n - 2)], segBearing[to.coerceIn(0, n - 2)]).toDouble()
            val hairpinLike = radiusM < HAIRPIN_RADIUS_M && abs(netTurn) >= HAIRPIN_NET_TURN_DEG
            val sharp = if (singleVertex) {
                // 정점 40m 짜리 보통 90° 교차로 꺾임은 급커브로 보지 않는다(120° 이상만).
                abs(vertexTurn) >= SINGLE_VERTEX_MIN_DEG ||
                    (tight && abs(vertexTurn) >= 40.0 && radiusM < HAIRPIN_RADIUS_M)
            } else {
                abs(cumulative) >= maxOf(minAngleDeg, HAIRPIN_CUMULATIVE_DEG) && hairpinLike
            }
            if (!sharp) continue
            val b = waypoints[i]
            val id = idOf(CautionKind.SHARP_CURVE, b.latitude, b.longitude)
            if (out.none { it.id == id }) {
                out.add(CautionZone(id, CautionKind.SHARP_CURVE, b.latitude, b.longitude))
            }
        }
        // v6.2 P1-04: 25m 안에 붙어 있는 급커브만 하나로 묶는다(연속 70m 헤어핀은 각각 유지).
        val merged = ArrayList<CautionZone>()
        for (z in out) {
            val near = merged.firstOrNull { haversineM(it.lat, it.lng, z.lat, z.lng) < CURVE_MERGE_M }
            if (near == null) merged.add(z)
        }
        return merged
    }

    /** OSM `sharp_curve` 표지([RoadSignFeature])를 급커브 구간으로 바꾼다. */
    fun fromRoadSignFeatures(features: List<RoadSignFeature>): List<CautionZone> =
        features.filter { it.kind == RoadSignKind.SHARP_CURVE }.map {
            CautionZone(
                id = it.key,
                kind = CautionKind.SHARP_CURVE,
                lat = it.lat,
                lng = it.lng,
                name = it.name
            )
        }

    /**
     * 공공데이터 사고다발지역 JSON 어댑터 — 배열(또는 `rows`/`data`)에서 위경도를 가진 행을 꺼낸다.
     * 필드 이름은 데이터셋마다 달라 후보 키(대소문자 무시)를 모두 본다.
     */
    fun parseAccidentProneJson(body: String): List<CautionZone> {
        val trimmed = body.trim()
        val arr: JSONArray = try {
            when {
                trimmed.startsWith("[") -> JSONArray(trimmed)
                trimmed.startsWith("{") -> {
                    val o = JSONObject(trimmed)
                    o.optJSONArray("rows") ?: o.optJSONArray("data") ?: o.optJSONArray("items")
                        ?: JSONArray().put(o)
                }
                else -> return emptyList()
            }
        } catch (_: Exception) {
            return emptyList()
        }
        val latKeys = listOf("lat", "latitude", "wgs84Lat", "위도", "LAT", "LA", "yCoord")
        val lngKeys = listOf("lng", "lon", "longitude", "wgs84Lon", "경도", "LOT", "LO", "xCoord")
        val nameKeys = listOf("name", "spotNm", "accidentPlace", "지점명", "위치명", "TITLE", "nm")
        val out = ArrayList<CautionZone>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val lat = pickDouble(o, latKeys) ?: continue
            val lng = pickDouble(o, lngKeys) ?: continue
            if (lat == 0.0 && lng == 0.0) continue
            val name = pickString(o, nameKeys).orEmpty()
            out.add(CautionZone(idOf(CautionKind.ACCIDENT, lat, lng), CautionKind.ACCIDENT, lat, lng, name))
        }
        return out
    }

    /**
     * 공공데이터 사고다발지역 JSON 파일(예: 앱 전용 저장소 `files/accident_prone.json`)을 읽어 구간 목록을 만든다.
     * 파일이 없거나 형식이 다르면 빈 목록(지어낸 데이터는 쓰지 않는다).
     */
    fun loadAccidentProneFromFile(file: java.io.File): List<CautionZone> = try {
        if (file.exists() && file.length() in 1..8_000_000L) parseAccidentProneJson(file.readText(Charsets.UTF_8)) else emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    private fun pickDouble(o: JSONObject, keys: List<String>): Double? {
        val names = o.keys().asSequence().toList()
        for (k in keys) {
            val hit = names.firstOrNull { it.equals(k, ignoreCase = true) } ?: continue
            if (o.isNull(hit)) continue
            o.optString(hit, "").toDoubleOrNull()?.let { return it }
        }
        return null
    }

    private fun pickString(o: JSONObject, keys: List<String>): String? {
        val names = o.keys().asSequence().toList()
        for (k in keys) {
            val hit = names.firstOrNull { it.equals(k, ignoreCase = true) } ?: continue
            if (o.isNull(hit)) continue
            val v = o.optString(hit, "").trim()
            if (v.isNotEmpty() && v != "null") return v
        }
        return null
    }

    /** 전방(600m 안, 진행 방향 ±80°) 구간을 가까운 순으로 — (구간, 거리m). */
    fun zonesAhead(
        lat: Double,
        lng: Double,
        headingDeg: Float?,
        zones: List<CautionZone>,
        rangeM: Double = ALERT_RANGE_M
    ): List<Pair<CautionZone, Double>> {
        val out = ArrayList<Pair<CautionZone, Double>>()
        for (z in zones) {
            val d = haversineM(lat, lng, z.lat, z.lng)
            if (d > rangeM) continue
            if (!isAhead(lat, lng, headingDeg, z.lat, z.lng, d)) continue
            out.add(z to d)
        }
        out.sortBy { it.second }
        return out
    }

    fun isAhead(lat: Double, lng: Double, heading: Float?, fLat: Double, fLng: Double, dist: Double): Boolean {
        if (dist <= 15.0) return true
        if (heading == null || !heading.isFinite()) return true
        val bearing = bearingDeg(lat, lng, fLat, fLng)
        val d = ((bearing - heading) % 360f + 540f) % 360f - 180f
        return abs(d) <= AHEAD_HALF_ANGLE_DEG
    }

    /**
     * 단계별 중복 없는 예고 트래커.
     * - 같은 구간·단계는 한 번만 읽는다.
     * - 600m→250m 처럼 한 번에 여러 단계를 건너뛰면 가장 급한 단계 하나만 읽고, 건너뛴 단계도 이미 읽은 것으로 기록한다.
     * - 700m 밖으로 멀어지면 그 구간의 기록을 지워 다시 접근할 때 다시 안내한다.
     */
    class Tracker {
        data class Alert(val zone: CautionZone, val stage: Stage, val distanceM: Double, val speech: String)

        private val spoken = HashSet<String>()
        private val present = HashSet<String>()

        fun spokenKeys(): Set<String> = spoken.toSet()

        fun reset() {
            spoken.clear()
            present.clear()
        }

        /** 지금 600m 안 전방에 있는 구간 목록 (가까운 순)으로 단계 예고 목록을 만든다. */
        fun onLocation(
            lat: Double,
            lng: Double,
            headingDeg: Float?,
            zones: List<CautionZone>
        ): List<Alert> {
            // v5.7: 기록 유지(keep)는 전방 ±80° 방위가 아니라 **거리 ≤ REARM_RANGE_M(700m)** 기준이다.
            //   방위가 잠깐 흔들려 600m 앞 구간이 시야각 밖으로 나갔다 돌아와도 같은 예고를 다시 읽지 않는다.
            val withinRearm = zones.filter { haversineM(lat, lng, it.lat, it.lng) <= REARM_RANGE_M }
            val keep = withinRearm.map { it.id }.toSet()
            spoken.retainAll { entry -> keep.any { entry.startsWith("$it|") } }
            present.retainAll(keep)
            val ahead = zonesAhead(lat, lng, headingDeg, zones, REARM_RANGE_M)

            val out = ArrayList<Alert>()
            for ((zone, dist) in ahead) {
                if (dist > ALERT_RANGE_M) continue
                if (present.add(zone.id)) {
                    // 처음 본 구간 — 아래 단계 판정
                }
                val due = Stage.entries.filter { stage ->
                    dist <= stage.triggerM && spoken.add("${zone.id}|${stage.key}")
                }
                if (due.isEmpty()) continue
                // 가장 급한 단계(가장 작은 triggerM) 하나만 읽는다. 나머지(건너뛴 단계)는 이미 읽음 처리됨.
                val urgent = due.last()
                out.add(Alert(zone, urgent, dist, speech(zone.kind, urgent, zone.name)))
            }
            return out
        }
    }

    // ── 거리·방위 유틸 ────────────────────────────────────────────────

    fun haversineM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
        return r * 2.0 * kotlin.math.asin(sqrt(a))
    }

    fun bearingDeg(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Float {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dLng = Math.toRadians(lng2 - lng1)
        val y = sin(dLng) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dLng)
        return ((Math.toDegrees(atan2(y, x)) + 360.0) % 360.0).toFloat()
    }

    private fun angleDiffDeg(a: Float, b: Float): Float {
        val d = ((b - a) % 360f + 540f) % 360f - 180f
        return d
    }

    /** 반올림한 거리(m) — 배지·테스트용. */
    fun roundDist(dist: Double): Int = dist.roundToInt()
}
