package com.rokid.hud.phone

/**
 * v0.86.1 (v0.87-HIGHWAY-SCHOOLZONE-SUPPRESS-01 선반영):
 * **고속도로·도시고속도로·자동차전용도로 주행 중 어린이보호구역(스쿨존) 안내 완전 차단** — 순수 정책(실주행·모의주행 공용).
 *
 * 실주행 제보(`feedback_1798429827067.json`): 경인 고속도로 본선(제한 100km/h, 64km/h) 주행 중
 * `schoolZone=false, zoneDist=99` 로 인근 어린이보호구역이 99m 앞으로 잡혔다.
 * 고속도로·도시고속도로·자동차전용도로에는 어린이보호구역이 없으므로, 공식 스쿨존 DB·OSM 표지(POI)·
 * 사용자/음성 제보로 등록된 스쿨존까지 **모두** 음성·아이콘·배지·`zoneDist` 표시를 차단한다.
 *
 * - [V53HighwayGuidancePolicy.isHighwayName] 재사용: `고속도로`·`고속화도로`·`도시고속도로`·`자동차전용도로`
 *   및 서울 도시고속도로 이름(`올림픽대로`·`강변북로` 등). 단 `인천대로`(옛 경인고속도로 일반도로 전환)는 제외된다.
 * - 도로 이름의 `대로` 는 그것만으로 고속으로 보지 않는다 — **일반 도심 50~60km/h 도로 오차단 금지**.
 *   도로 등급(TMAP 0 고속국도·1 도시고속)이나 도로 구분이 없을 때의 고속 제한(90km/h 이상)으로만 판정한다.
 * - 도로 구분이 `general` 로 명시되면 제한속도 잔류값으로 오차단하지 않는다(IC 진출 후 즉시 정상 복원).
 */
object SchoolZoneHighwayGuard {

    /** 고속도로 기본 제한속도 기준(km/h) — [HighwayClassifier.HIGHWAY_SPEED_LIMIT_MIN_KMH] 와 같은 값. */
    const val HIGHWAY_SPEED_LIMIT_MIN_KMH = 90

    /** `고속` 글자가 없는 자동차전용도로 이름 — [HighwayClassifier] 의 목록과 같은 기준. */
    private val AUTO_ONLY_ROAD_NAMES = listOf(
        "강변북로", "올림픽대로", "자유로", "북부간선도로", "동부간선도로", "서부간선도로",
        "남부순환로", "내부순환로", "수도권제1순환", "수도권제2순환"
    )

    /**
     * 지금 주행 도로가 고속도로·도시고속도로·자동차전용도로인가.
     *
     * @param roadClass `highway` | `general` | `motorway` | `trunk` | ""(모름)
     * @param roadName 지금 도로명(예: `경인 고속도로`, `계양대로`)
     * @param tmapRoadCategory TMAP 도로 등급(0 고속국도·1 도시고속, 모르면 -1)
     * @param speedLimitKmh 현재 제한속도(모르면 -1) — 도로 구분이 없을 때만 고속 판정에 쓴다
     */
    fun isHighwayRoad(
        roadClass: String?,
        roadName: String?,
        tmapRoadCategory: Int = -1,
        speedLimitKmh: Int = -1
    ): Boolean {
        val rc = roadClass?.trim()?.lowercase().orEmpty()
        if (rc == "highway" || rc == "expressway" || rc == "motorway" || rc == "trunk") return true
        val name = roadName?.trim().orEmpty()
        if (name.isNotEmpty()) {
            if (V53HighwayGuidancePolicy.isHighwayName(name)) return true
            if (AUTO_ONLY_ROAD_NAMES.any { name.contains(it) }) return true
        }
        // 도로 구분이 일반도로로 명시되면 고속으로 보지 않는다 — TMAP 등급 캐시(300m·30초)와 제한속도 잔류값으로
        // IC 진출 후까지 막히지 않게 즉시 정상 복원한다. (이름이 고속도로인 경우는 위에서 이미 고속으로 판정)
        if (rc == "general") return false
        if (tmapRoadCategory == 0 || tmapRoadCategory == 1) return true
        // 도로 구분을 모를 때만: `대로`·`고속` 이름이면서 고속 제한(90km/h 이상)이면 고속으로 본다.
        if (name.isNotEmpty() && speedLimitKmh >= HIGHWAY_SPEED_LIMIT_MIN_KMH &&
            (name.contains("대로") || name.contains("고속") || name.contains("자동차전용"))
        ) return true
        return false
    }

    /** 지금 도로에서 스쿨존(공식 데이터·POI·사용자/음성 제보 포함) 안내를 모두 차단할지. */
    fun suppress(
        roadClass: String?,
        roadName: String?,
        tmapRoadCategory: Int = -1,
        speedLimitKmh: Int = -1
    ): Boolean = isHighwayRoad(roadClass, roadName, tmapRoadCategory, speedLimitKmh)
}
