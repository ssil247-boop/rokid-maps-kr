package com.rokid.hud.phone

/**
 * 어린이보호구역 진입 전 경고 상태를 만든다 (v2.22).
 *
 * 공식 표준데이터(내장 DB)에서 현재 위치 주변 보호구역을 받아,
 *  - 진행 방향 앞 [warnDistM] 안에 들어오면 구역마다 **한 번** 경고하고([State.firstWarn]),
 *  - 구역 반경 안으로 들어서면 "안에 있음"([State.inZone])으로 알린다([State.justEntered] 는 들어선 순간).
 *
 * 판정은 [AheadGeometry.isAhead] 를 그대로 쓴다(카메라와 같은 규칙). 진행 방위를 모르면 앞 판정을 하지 않고,
 * 구역 안(반경) 여부만 본다.
 */
class SchoolZoneTracker(private val warnDistM: Int = 300) {

    companion object {
        /** v5.7: 같은 보호구역을 다시 안내할 수 있게 기록을 지우는 거리(m) — 요청 반경+여유(1000m). */
        const val REARM_RANGE_M = 1000.0
    }

    data class State(
        val zone: SchoolZone,
        val distanceM: Int,
        val inZone: Boolean,
        val justEntered: Boolean,
        val firstWarn: Boolean
    )

    private val warnedKeys = HashSet<String>()
    private var currentKey = ""
    private var inZone = false

    /** 지금 안내 중인(또는 앞에 있는) 구역 — 없으면 null. */
    val currentZoneKey: String get() = currentKey
    /** 지금 구역 안인지. */
    val insideZone: Boolean get() = inZone

    /**
     * 위치가 갱신될 때마다 호출한다.
     * @param zones [KoreaSchoolZoneDb.getZonesNear] 결과(가까운 순, 반경 warnDistM+구역반경 이상).
     * @return 새로 알릴 것이 있으면 [State] — 아무것도 없으면 null.
     */
    fun update(lat: Double, lng: Double, headingDeg: Float?, zones: List<SchoolZone>, nowMs: Long = 0L): State? {
        if (lat == 0.0 && lng == 0.0) {
            clear()
            return null
        }
        var inside: Pair<SchoolZone, Double>? = null
        var ahead: Pair<SchoolZone, Double>? = null
        // v6.2 S-05: 150m 안에 여러 보호구역이 중첩(부산 4중첩 등)될 때 가장 가까운 구역이 바뀌면
        //  이름이 8회 깜빡였다 — 현재 래치된 구역이 아직 반경 안이면 그 구역을 유지한다.
        var latchedInside: Pair<SchoolZone, Double>? = null
        for (z in zones) {
            val d = AheadGeometry.haversineM(lat, lng, z.lat, z.lng)
            if (d <= z.radiusM) {
                if (inside == null || d < inside.second) inside = z to d
                if (z.key == currentKey && latchedInside == null) latchedInside = z to d
                continue
            }
            if (d > warnDistM) continue
            if (headingDeg != null && !AheadGeometry.isAhead(lat, lng, headingDeg, z.lat, z.lng)) continue
            if (ahead == null || d < ahead.second) ahead = z to d
        }

        val insideZone = latchedInside ?: inside
        if (insideZone != null) {
            val zone = insideZone.first
            val wasInZone = inZone
            currentKey = zone.key
            inZone = true
            val firstWarn = warnedKeys.add(zone.key)
            return State(
                zone = zone,
                distanceM = insideZone.second.toInt().coerceAtLeast(0),
                inZone = true,
                justEntered = !wasInZone,
                firstWarn = firstWarn
            )
        }

        inZone = false
        val target = ahead
        if (target == null) {
            currentKey = ""
            // 1km 넘게 멀어지면 같은 구역을 다시 지날 때 또 경고할 수 있게 기록을 지운다.
            // v5.7: 목록에 없는 키는 즉시 지우지 않는다 — 조회 반경(1000m) 밖인지 알 수 없기 때문이다.
            warnedKeys.removeAll { key ->
                val zone = zones.firstOrNull { it.key == key } ?: return@removeAll false
                AheadGeometry.haversineM(lat, lng, zone.lat, zone.lng) > REARM_RANGE_M
            }
            return null
        }
        currentKey = target.first.key
        val firstWarn = warnedKeys.add(target.first.key)
        return State(
            zone = target.first,
            distanceM = target.second.toInt(),
            inZone = false,
            justEntered = false,
            firstWarn = firstWarn
        )
    }

    fun clear() {
        currentKey = ""
        inZone = false
        warnedKeys.clear()
    }

    /** HUD·음성에 쓰는 짧은 문구. 예: "300m 앞 어린이보호구역(효제초등학교)". */
    fun alertText(state: State): String = when {
        state.inZone -> "${state.zone.displayName} 안 — 서행"
        else -> "${state.distanceM}m 앞 ${state.zone.displayName}"
    }

    /** 음성 안내 문장. 예: "300미터 앞 어린이보호구역, 서행하세요." */
    fun speechText(state: State): String = when {
        state.inZone -> "어린이보호구역입니다. 시속 30킬로미터 이하로 서행하세요."
        state.distanceM >= 1000 -> "${state.distanceM / 1000}킬로미터 앞 어린이보호구역입니다. 서행하세요."
        state.distanceM >= 100 -> "${state.distanceM}미터 앞 어린이보호구역입니다. 서행하세요."
        else -> "곧 어린이보호구역입니다. 서행하세요."
    }
}
