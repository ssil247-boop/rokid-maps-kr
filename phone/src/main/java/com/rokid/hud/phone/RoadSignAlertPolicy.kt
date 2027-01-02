package com.rokid.hud.phone

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * v3.9: **보행자 주의구간 등 도로표지판·위험구간 안내** 정책.
 *
 * OSM 태그(`traffic_sign`, `hazard`, `crossing=marked/zebra`, `highway=crossing`,
 * `school_zone`, `sharp_curve`, `icy_road`, `falling_rocks`, `steep_incline`)와
 * 기존 어린이보호구역 내장 DB(전국 12,400곳)를 같은 [RoadSignFeature] 목록으로 합쳐
 * 전방 접근 시(예: 250m 안) 중복 없이 한 번씩만 TTS 로 알리고, 폰·안경 HUD 에 주의 표지를 띄운다.
 */
enum class RoadSignKind(
    val key: String,
    /** 폰·안경 HUD 표지 문구 */
    val labelKo: String,
    /** TTS 안내 문장 */
    val speech: String
) {
    PEDESTRIAN("pedestrian", "보행자 주의구간", "전방 보행자 주의구간입니다."),
    SHARP_CURVE("sharp_curve", "급커브 주의구간", "전방 급커브 주의구간입니다."),
    ICY_ROAD("icy_road", "결빙 주의구간", "전방 결빙 주의구간입니다."),
    FALLING_ROCKS("falling_rocks", "낙석 주의구간", "전방 낙석 주의구간입니다."),
    STEEP_INCLINE("steep_incline", "급경사 주의구간", "전방 급경사 주의구간입니다."),
    SCHOOL_ZONE("school_zone", "어린이보호구역", "전방 어린이보호구역입니다. 서행하세요."),
    /** v0.99 (#4 `v0.99-TRAFFIC-CALMING-3PATH-01`): OSM `traffic_calming` */
    TRAFFIC_CALMING("traffic_calming", "과속방지턱", "전방 과속방지턱입니다. 서행하세요."),
    /**
     * v0.99 (#7 `v0.99-NODELINK-TURNINFO-BUNDLE-01`): 표준노드링크 회전제한 공식 보조 경고.
     * 목록에 없다고 회전·유턴이 허용된다는 뜻이 아니다(제한이 있는 곳만 수록 ≈ 4.5%).
     */
    TURN_RESTRICTED("turn_restricted", "회전 제한", "전방 교차로 회전 제한 구간입니다.");

    companion object {
        fun fromKey(key: String?): RoadSignKind? = entries.firstOrNull { it.key == key }
    }
}

/** 도로표지판·위험구간 한 곳 — OSM 요소 또는 어린이보호구역 DB 에서 만든다. */
data class RoadSignFeature(
    val key: String,
    val kind: RoadSignKind,
    val lat: Double,
    val lng: Double,
    /** 시설/표지 이름(모르면 빈 문자열). 어린이보호구역은 대상시설명이 들어온다. */
    val name: String = "",
    /** v0.99 (#7): 회전제한처럼 종류별 문구가 다른 표지의 전용 음성 문장(비면 [RoadSignKind.speech]) */
    val speech: String = ""
)

object RoadSignAlertPolicy {

    /** 전방 안내를 시작하는 거리(m) — 진입 전 150~250m 권고 범위의 상한. */
    const val ALERT_RANGE_M = 250.0
    /** 전방으로 보는 좌우 반각(도). 이보다 옆·반대 방향 표지는 무시한다. */
    const val AHEAD_HALF_ANGLE_DEG = 80.0
    /** 이 거리 안에서 가까이 지나면 이미 지난 표지로 본다. */
    const val PASSED_M = 12.0

    /**
     * v6.4.2: 같은 종류(예: PEDESTRIAN) 위험구간 안내 최소 간격 — 이 시간(60초)이 지나거나
     * [KIND_COOLDOWN_M] 이상 이동하기 전에는 같은 종류를 다시 안내하지 않는다.
     */
    const val KIND_COOLDOWN_MS = 60_000L
    const val KIND_COOLDOWN_M = 150.0
    /** v6.4.2: 같은 종류 표지가 이 거리(100m) 안에 있으면 같은 곳(중복 표지·재조회)으로 본다. */
    const val SAME_KIND_NEARBY_M = 100.0
    /** v6.4.2: 정차 보호 기준 속도(m/s) — 1.0m/s(3.6km/h) 미만이면 새 위험구간 안내를 내지 않는다. */
    const val STATIONARY_SPEED_MPS = 1.0f
    /** v6.4.2: 한 번 안내한 표지를 기억하는 거리 — 표지에서 이 거리(600m) 넘게 멀어지면 잊는다. */
    const val PRUNE_DISTANCE_M = 600.0

    /**
     * OSM 태그 → 위험구간 종류. 해당 없으면 null.
     * 여러 태그가 겹치면 더 급한 것(어린이보호구역 > 급커브 > 결빙 > 낙석 > 급경사 > 보행자)을 고른다.
     */
    fun classify(tags: Map<String, String>): RoadSignKind? {
        fun has(key: String): Boolean = tags[key]?.trim()?.isNotBlank() == true
        fun v(key: String): String = tags[key].orEmpty().lowercase()
        fun any(vararg keys: String): Boolean = keys.any { has(it) }

        val trafficSign = v("traffic_sign") + ";" + v("hazard")
        val crossing = v("crossing")
        val highway = v("highway")

        if (has("school_zone") || trafficSign.contains("school") || trafficSign.contains("children")) {
            return RoadSignKind.SCHOOL_ZONE
        }
        if (v("sharp_curve").let { it.isNotBlank() && it != "no" && it != "false" } ||
            trafficSign.contains("sharp_curve") || trafficSign.contains("sharp curve") ||
            trafficSign.contains("double_curve") || trafficSign.contains("reverse_curve")
        ) return RoadSignKind.SHARP_CURVE
        if (v("icy_road").let { it.isNotBlank() && it != "no" && it != "false" } ||
            trafficSign.contains("icy") || trafficSign.contains("slippery") || trafficSign.contains("ice")
        ) return RoadSignKind.ICY_ROAD
        if (v("falling_rocks").let { it.isNotBlank() && it != "no" && it != "false" } ||
            trafficSign.contains("falling_rocks") || trafficSign.contains("falling rock") ||
            trafficSign.contains("rockfall") || trafficSign.contains("landslide")
        ) return RoadSignKind.FALLING_ROCKS
        if (v("steep_incline").let { it.isNotBlank() && it != "no" && it != "false" } ||
            trafficSign.contains("steep") || trafficSign.contains("incline") || trafficSign.contains("grade")
        ) return RoadSignKind.STEEP_INCLINE
        // v0.99 (#4): 과속방지턱 — OSM traffic_calming (no/false 제외)
        if (v("traffic_calming").let { it.isNotBlank() && it != "no" && it != "false" }) {
            return RoadSignKind.TRAFFIC_CALMING
        }
        // 보행자 주의구간 — 횡단보도(crossing=marked/zebra, highway=crossing) 또는 보행자 표지
        if (crossing == "marked" || crossing == "zebra" || crossing == "uncontrolled" ||
            highway == "crossing" || any("pedestrian", "crossing") ||
            trafficSign.contains("pedestrian") || trafficSign.contains("crossing") ||
            trafficSign.contains("crosswalk") || trafficSign.contains("zebra")
        ) return RoadSignKind.PEDESTRIAN
        return null
    }

    /** HUD 표지 한 줄 — `"보행자 주의구간 180m"`. */
    fun displayText(kind: RoadSignKind, distanceM: Int, name: String = ""): String {
        val base = if (kind == RoadSignKind.SCHOOL_ZONE && name.isNotBlank()) name else kind.labelKo
        return "$base ${distanceM.coerceAtLeast(0)}m"
    }

    /**
     * 전방 위험구간 추적기 — 같은 표지는 한 번만 TTS 로 알리고, 500m 밖으로 벗어나면 다시 무장한다.
     * (안경 HUD 표지는 [nearestAhead] 로 매 위치마다 따로 계산한다.)
     *
     * v6.4.2: 실기기에서 `"전방 보행자 주의구간입니다."` 가 계속 반복되던 원인을 막는다.
     *  - 예전에는 features 목록에서 표지가 잠깐 빠지면(Overpass 재조회·GPS 흔들림) announced 키를 지워
     *    같은 표지가 다음 틱에 다시 안내됐다 → 이제 **표지에서 [PRUNE_DISTANCE_M] 넘게 멀어질 때까지 유지**한다.
     *  - 250m 안 여러 횡단보도(서로 다른 Feature ID)가 줄줄이 안내되던 문제 → **같은 종류 60초/150m 쿨다운**과
     *    **같은 종류 100m 이내 근접 표지 억제**를 더한다.
     *  - 정차 중(속도 < [STATIONARY_SPEED_MPS])에는 새 위험구간 안내를 내지 않는다.
     */
    class Tracker {
        data class Alert(val feature: RoadSignFeature, val distanceM: Int, val speech: String)

        private data class KindState(val atMs: Long, val lat: Double, val lng: Double)
        private data class Anchor(val kind: RoadSignKind, val lat: Double, val lng: Double)

        /** Feature ID → 표지 좌표 (거리 기준으로만 잊는다) */
        private val announced = HashMap<String, Pair<Double, Double>>()
        private val kindStates = java.util.EnumMap<RoadSignKind, KindState>(RoadSignKind::class.java)
        private val anchors = ArrayDeque<Anchor>()

        /** 테스트·진단용 */ fun announcedKeys(): Set<String> = announced.keys.toSet()

        /** 테스트·진단용: 마지막으로 이 종류를 안내한 시각(ms), 없으면 0 */
        fun lastAnnouncedKindAtMs(kind: RoadSignKind): Long = kindStates[kind]?.atMs ?: 0L

        fun reset() {
            announced.clear()
            kindStates.clear()
            anchors.clear()
        }

        /**
         * 위치 갱신 — 250m 안 전방에 새로 들어온 가장 가까운 위험구간이 있으면 [Alert] 를 돌려준다.
         * 어린이보호구역은 기존 어린이보호구역 안내가 음성을 맡으므로 [speakSchoolZones] 가 false 면
         * 음성 알림 대상에서 뺀다(표지는 [nearestAhead] 로 계속 보여 준다).
         *
         * @param speedMps 현재 속도(m/s). null 이거나 유한하지 않으면 정차 보호를 적용하지 않는다.
         */
        fun onLocation(
            lat: Double,
            lng: Double,
            headingDeg: Float?,
            features: List<RoadSignFeature>,
            nowMs: Long,
            speakSchoolZones: Boolean = false,
            /** v5.0: 이 종류는 다른 정책(급커브 CautionZonePolicy 등)이 음성을 맡으므로 여기서는 읽지 않는다. */
            skipKinds: Set<RoadSignKind> = emptySet(),
            /** v6.4.2: 정차(1.0m/s 미만) 보호용 현재 속도 */
            speedMps: Float? = null
        ): Alert? {
            // 주변에서 사라져도 바로 지우지 않는다 — 표지에서 600m 넘게 멀어질 때만 잊는다.
            // (v6.4.2: features 목록에서 잠깐 빠졌다가 다시 들어오면 같은 표지가 반복 발화하던 문제)
            val it = announced.entries.iterator()
            while (it.hasNext()) {
                val e = it.next()
                if (haversineM(lat, lng, e.value.first, e.value.second) > PRUNE_DISTANCE_M) it.remove()
            }
            while (anchors.isNotEmpty() && haversineM(lat, lng, anchors.first().lat, anchors.first().lng) > PRUNE_DISTANCE_M) {
                anchors.removeFirst()
            }

            // v6.4.2: 정차 보호 — 속도를 알 때 1.0m/s(3.6km/h) 미만이면 새 위험구간 안내를 내지 않는다.
            if (speedMps != null && speedMps.isFinite() && speedMps < STATIONARY_SPEED_MPS) return null

            var best: RoadSignFeature? = null
            var bestDist = Double.MAX_VALUE
            for (f in features) {
                if (f.kind == RoadSignKind.SCHOOL_ZONE && !speakSchoolZones) continue
                if (f.kind in skipKinds) continue
                val d = haversineM(lat, lng, f.lat, f.lng)
                if (d > ALERT_RANGE_M) continue
                if (!isAhead(lat, lng, headingDeg, f.lat, f.lng, d)) continue
                if (announced.containsKey(f.key)) continue
                // 같은 종류의 최근 안내 표지와 100m 이내 — 같은 곳(중복 노드·재조회)으로 보고 건너뛴다.
                if (anchors.any { it.kind == f.kind && haversineM(it.lat, it.lng, f.lat, f.lng) <= SAME_KIND_NEARBY_M }) continue
                // 같은 종류 쿨다운 — 60초가 지나거나 150m 이상 이동하기 전에는 다시 안내하지 않는다.
                val ks = kindStates[f.kind]
                if (ks != null) {
                    val elapsed = nowMs - ks.atMs
                    val moved = haversineM(ks.lat, ks.lng, lat, lng)
                    if (elapsed < KIND_COOLDOWN_MS && moved < KIND_COOLDOWN_M) continue
                }
                if (d < bestDist) {
                    bestDist = d
                    best = f
                }
            }
            val b = best ?: return null
            announced[b.key] = b.lat to b.lng
            kindStates[b.kind] = KindState(nowMs, lat, lng)
            anchors.addLast(Anchor(b.kind, b.lat, b.lng))
            // v0.99 (#7): 표지별 전용 문장(회전제한 등)이 있으면 그것을, 없으면 종류 기본 문장
            return Alert(b, bestDist.toInt(), b.speech.ifBlank { b.kind.speech })
        }

        /** 지금 HUD 에 띄울 가장 가까운 전방 위험구간(표지는 어린이보호구역 포함) — 없으면 null. */
        fun nearestAhead(
            lat: Double,
            lng: Double,
            headingDeg: Float?,
            features: List<RoadSignFeature>,
            rangeM: Double = ALERT_RANGE_M
        ): Pair<RoadSignFeature, Int>? {
            var best: RoadSignFeature? = null
            var bestDist = Double.MAX_VALUE
            for (f in features) {
                val d = haversineM(lat, lng, f.lat, f.lng)
                if (d > rangeM) continue
                if (!isAhead(lat, lng, headingDeg, f.lat, f.lng, d)) continue
                if (d < bestDist) {
                    bestDist = d
                    best = f
                }
            }
            return best?.let { it to bestDist.toInt() }
        }

        private fun isAhead(lat: Double, lng: Double, heading: Float?, fLat: Double, fLng: Double, dist: Double): Boolean {
            if (dist <= 15.0) return true
            if (heading == null || !heading.isFinite()) return true
            val bearing = bearingDeg(lat, lng, fLat, fLng)
            val d = ((bearing - heading) % 360f + 540f) % 360f - 180f
            return abs(d) <= AHEAD_HALF_ANGLE_DEG
        }

        private fun bearingDeg(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Float {
            val p1 = Math.toRadians(lat1)
            val p2 = Math.toRadians(lat2)
            val dLng = Math.toRadians(lng2 - lng1)
            val y = sin(dLng) * cos(p2)
            val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dLng)
            return ((Math.toDegrees(kotlin.math.atan2(y, x)) + 360.0) % 360.0).toFloat()
        }

        private fun haversineM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
            val r = 6371000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLng = Math.toRadians(lng2 - lng1)
            val a = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
            return r * 2.0 * Math.asin(kotlin.math.sqrt(a))
        }
    }
}
