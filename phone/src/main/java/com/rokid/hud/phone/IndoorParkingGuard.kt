package com.rokid.hud.phone

/**
 * v3.9: **주차장·건물 내 판정 시 내비 안내 차단** (`IndoorParkingGuard`).
 *
 * - OSM `amenity=parking` · `parking=underground/multi-storey` · `building=*` 내부이거나,
 * - 실내 GPS 정확도 저하(`accuracy > 25m`) + 저속/정체 상태가 이어지면
 *   지금 차가 주차장·건물 안에 있다고 판단한다(2회 연속 확인 후 진입, 3회 연속 실외 확인 후 해제 — 히스테리시스).
 * - 그 동안 회전·유턴 등 턴바이턴 음성 안내를 막고, 폰·안경에는
 *   `🅿️ 주차장/건물 내 — 도로 진입 시 안내 시작` 상태만 조용히 보여 준다.
 * - 도로로 나오면(실외 조건이 이어지면) 즉시 정상 안내를 재개한다.
 */
class IndoorParkingGuard {

    companion object {
        /** 실내 GPS 로 보는 정확도 기준(m) */
        const val ACCURACY_INDOOR_M = 25f
        /** v6.2 P1-01: 나쁜 GPS 만으로 실내로 판정할 때 허용하는 정지 속도(m/s) — 7.2km/h 주행 오판 방지 */
        const val GPS_INDOOR_STOP_SPEED_MPS = 1.0f
        /** 저속·정체로 보는 속도 기준(m/s) */
        const val LOW_SPEED_MPS = 2.5f
        /** OSM 주차장/지하·다층 주차장 반경(m) */
        const val OSM_PARKING_RADIUS_M = 70.0 // v6.0 P0-10: 중심점 25m → 70m(대형·아파트 지하주차장 내부까지)
        /** OSM 건물 반경(m) — 도로 바로 옆 건물 오탐을 줄이려 좁게 */
        const val OSM_BUILDING_RADIUS_M = 14.0
        /** v5.9 (7): 야외 주차장 과차단 완화 — 주차장·건물 안에서 보는 최대 속도(m/s) 8.0 → 6.0(약 21.6km/h) */
        const val OSM_INDOOR_MAX_SPEED_MPS = 6.0f
        /** 실내로 판정하기 위한 연속 확인 횟수 */
        const val ENTER_HITS = 2
        /** 실외로 판정하기 위한 연속 확인 횟수 */
        const val EXIT_HITS = 3

        /** 폰 상단 배너 문구 */
        const val LABEL = "🅿️ 주차장/건물 내 — 도로 진입 시 안내 시작"
        /** 안경 HUD 문구(글꼴에 이모지가 없는 단색 HUD 대비) */
        const val HUD_LABEL = "주차장·건물 내 — 도로 진입 시 안내 시작"

        /** 차단해야 하는 턴바이턴 음성 안내에 흔히 나오는 말. */
        private val TURN_WORDS = listOf(
            "회전", "유턴", "직진입니다", "진입하세요", "분기", "출구", "차선",
            "경로를 벗어", "재탐색", "방향 안내", "지하차도", "고속도로",
            // v6.0 P0-10: 주차장 진출입로 안내도 차단 대상에 추가
            "갈림길", "진입로", "진출"
        )
        /** 차단하면 안 되는 안내(시작·도착·종료·구간단속·톨게이트·보호구역·위험구간). */
        private val KEEP_WORDS = listOf(
            "도착", "안내를 마칩니다", "길안내를 시작하겠습니다", "구간단속", "통행료",
            "어린이보호구역", "보행자 주의", "급커브", "결빙", "낙석", "급경사"
        )

        /** 이 문장이 턴바이턴(방향 전환) 음성 안내인가 — 가드가 켜져 있을 때 막는다. */
        fun isTurnGuidance(text: String): Boolean {
            if (text.isBlank()) return false
            if (KEEP_WORDS.any { text.contains(it) }) return false
            return TURN_WORDS.any { text.contains(it) }
        }
    }

    /** 지금 주차장·건물 안으로 판정 중인가. */
    var isActive: Boolean = false
        private set

    /** 마지막 판정 근거(테스트·로그용): `parking` · `building` · `indoor_gps` · `outdoor` */
    var lastReason: String = ""
        private set

    private var indoorStreak = 0
    private var outdoorStreak = 0

    /**
     * 위치 한 번 갱신. @return 갱신 뒤 [isActive].
     *
     * @param accuracyM GPS 정확도(m). 모르면 0
     * @param speedMps 현재 속도(m/s). 모르면 -1
     * @param parkingDistM 가장 가까운 OSM `amenity=parking` 또는 `parking=underground/multi-storey` 까지 거리(m). 없으면 -1
     * @param buildingDistM 가장 가까운 OSM `building=*` 까지 거리(m). 없으면 -1
     */
    fun update(
        accuracyM: Float,
        speedMps: Float,
        parkingDistM: Double = -1.0,
        buildingDistM: Double = -1.0,
        /** v5.9 (7): 가까운 주차장이 지하·다층·옥상(덮인 주차장)인가. false 면 야외(노상·평면) 주차장으로 보고 차단하지 않는다. */
        parkingCovered: Boolean = true
    ): Boolean {
        val speedKnown = speedMps >= 0f
        val lowSpeed = speedKnown && speedMps < LOW_SPEED_MPS
        val slowEnoughForIndoorPlace = !speedKnown || speedMps < OSM_INDOOR_MAX_SPEED_MPS
        // v5.9 (7): 야외 평면 주차장(OSM parking=surface 등)은 실내가 아니므로 회전·출차 안내를 막지 않는다.
        val nearOutdoorParking = parkingDistM in 0.0..OSM_PARKING_RADIUS_M && !parkingCovered && slowEnoughForIndoorPlace
        // v6.1 N-05: 덮인 주차장 70m·속도 무관 규칙은 **이미 실내로 판정된 상태 유지(출차 25~30km/h)**에만 적용한다.
        // 신규 진입은 저속(≤6m/s)하거나 GPS 정확도가 나쁠(>25m) 때만 인정한다 — 50km/h 본선에서 65m 밖 도로변
        // 주차장이 안내를 차단하던 문제(D13) 수정.
        val coveredParkingNear = parkingDistM in 0.0..OSM_PARKING_RADIUS_M && parkingCovered
        val coveredParkingAllowed = coveredParkingNear &&
            (isActive || slowEnoughForIndoorPlace || accuracyM > ACCURACY_INDOOR_M)
        val nearParking = coveredParkingAllowed
        val nearBuilding = buildingDistM in 0.0..OSM_BUILDING_RADIUS_M && slowEnoughForIndoorPlace
        // v6.2 P1-01: 오지 임도·계곡에서 정확도 28m·7.2km/h(2m/s) 2틱 → 실내 주차장 오판(턴 안내 전면 차단) 수정.
        //  - 정확도 나쁜 주행 중 fix 만으로 실내로 판정하지 않는다 — 전자 정지(≤1m/s)일 때만 본다.
        //  - 그마저도 지침만 보여 주고(lastReason=indoor_gps) 턴 안내는 막지 않는다([shouldBlockSpeech]).
        val poorGpsIndoor = !nearOutdoorParking && accuracyM > ACCURACY_INDOOR_M &&
            (speedKnown && speedMps < GPS_INDOOR_STOP_SPEED_MPS)

        val reason = when {
            nearParking -> "parking"
            nearBuilding -> "building"
            poorGpsIndoor -> "indoor_gps"
            else -> ""
        }
        val indoorNow = reason.isNotBlank()

        if (indoorNow) {
            indoorStreak++
            outdoorStreak = 0
            if (!isActive && indoorStreak >= ENTER_HITS) {
                isActive = true
                lastReason = reason
            } else if (isActive && reason.isNotBlank()) {
                lastReason = reason
            }
        } else {
            indoorStreak = 0
            outdoorStreak++
            if (isActive && outdoorStreak >= EXIT_HITS) {
                isActive = false
                lastReason = "outdoor"
            }
        }
        return isActive
    }

    /**
     * v0.90 (W-05): 화면(안경 HUD) 안내를 가릴 "주차장·건물 내" 판정인가 —
     * OSM 주차장/건물 근거(parking·building)일 때만 true. GPS 정확도만 나쁜 `indoor_gps` 추정
     * (장대터널·고층빌딩 정체)은 안내를 가리지 않는다.
     */
    val indoorPlaceActive: Boolean
        get() = isActive && lastReason != "indoor_gps"

    /** 이 음성 문장을 지금 막아야 하는가 — v6.2: indoor_gps 추정만으로는 턴 안내를 막지 않는다. */
    fun shouldBlockSpeech(text: String): Boolean =
        isActive && lastReason != "indoor_gps" && isTurnGuidance(text)

    /** 안내가 끝나거나 새 경로를 시작할 때 초기화. */
    fun reset() {
        isActive = false
        indoorStreak = 0
        outdoorStreak = 0
        lastReason = ""
    }
}
