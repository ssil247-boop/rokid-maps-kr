package com.rokid.hud.glasses

/**
 * v0.86 (BT-DISCONNECT-CLEAR-HUD-01): **BT 연결이 끊겼을 때 안경 HUD 정리 정책** — 순수 Kotlin.
 *
 * 제3자 감사 P1-1: 예전에는 연결이 끊겨도 `btConnected=false` 만 바꾸고 마지막 `"300m 우회전"` 안내·거리·차선·경로를
 * 그대로 두었다. 운전자는 9px `BT 끊김` 배지 말고는 HUD 가 멈춘 것인지 알 수 없었다.
 *
 * 이 정책은 연결 해제 시점에 길안내 요소를 모두 비우고(옛 회전 안내 제거),
 *  - 화면에는 `폰 연결 끊김 — 안내 멈춤` 배너를 띄우고([shouldShowBanner])
 *  - `guideActive`·`guideSeq` 는 남겨 두어 재연결 직후 `resync` 로 경로·안내를 즉시 복원하게 한다.
 *
 * 위치·속도·설정(밝기·지도 옵션)처럼 길안내가 아닌 값은 그대로 둔다.
 */
object BtDisconnectHudPolicy {

    /** 연결 끊김 안내 문구 — 화면 중앙(상단 아래) 배너에 쓴다. */
    const val DISCONNECT_TEXT = "폰 연결 끊김 — 안내 멈춤"

    /** v0.86: 연결 해제 시 마지막 길안내 요소를 모두 지운 상태. */
    fun clearGuidanceOnDisconnect(s: HudState): HudState = s.copy(
        btConnected = false,
        btHandshakeFailed = false,
        // 길안내 문구·방향·거리
        instruction = "",
        maneuver = "",
        stateManeuver = "",
        rawManeuver = "",
        stepDistance = 0.0,
        distToNextStep = -1.0,
        turnCleared = false,
        viaPoints = "",
        // 차선·다음 회전 예고
        laneTurns = "",
        lanePublic = false,
        laneOffset = 0,
        nextTurnManeuver = "",
        nextTurnDistM = -1,
        nextTurnCaution = false,
        turnAheadManeuver = "",
        turnAheadDistM = -1,
        turnAheadInstruction = "",
        // 교차로·회전교차로·2연속 분기·노선번호
        turnLat = 0.0,
        turnLng = 0.0,
        roundaboutExit = -1,
        doubleJct = "",
        roadRef = "",
        // 경고·제한·카메라·보호구역
        cameraDistM = -1,
        cameraLimitKmh = -1,
        cameraIsMobile = false,
        cameraKind = "",
        schoolZoneDistM = -1,
        schoolZoneName = "",
        inSchoolZone = false,
        sectionRemainingM = -1,
        sectionAvgKmh = -1f,
        cautionKind = "",
        cautionText = "",
        cautionDistM = -1,
        signalState = "",
        signalRemainSec = -1,
        signalLabel = "",
        // 구조물·고속도로·휴게소·도로 알림
        underpass = "",
        underpassName = "",
        highwayEntry = "",
        structureKind = "",
        structureName = "",
        highwayGuide = "",
        highwayGuideKind = "",
        highwayGuideSide = "",
        signBoard = "",
        highwayAheads = "",
        restAreaName = "",
        restAreaDistM = -1,
        restAreaText = "",
        roadAlertKind = "",
        roadAlertText = "",
        roadAlertDistM = -1,
        tollName = "",
        tollFareWon = -1,
        tollDistM = -1,
        roadSignKind = "",
        roadSignText = "",
        roadSignDistM = -1,
        // 대중교통·도착·자동 종료 안내
        transitStopInfo = "",
        transitBoardText = "",
        transitArrivalText = "",
        transitPois = "",
        transitVehicle = "",
        destName = "",
        remainingDestDistM = -1,
        etaMinutes = -1,
        arrivalSummary = "",
        arrivalEco = "",
        alightAlert = "",
        autoExitText = "",
        autoExitNow = false,
        // 경로·지도 표시물(옛 경로선·랜드마크·주유소)
        waypoints = emptyList(),
        walkRanges = "",
        trafficRanges = "",
        landmarks = emptyList(),
        fuelStations = emptyList(),
        mobileCameraNotice = false,
        indoorParking = false,
        dynamicZoom = 0f,
        junctionZoom = 0f,
        guidanceEndedAtMs = 0L,
        closingMessage = null,
        voiceState = "idle",
        voiceMessage = "",
        // guideActive·guideSeq 는 resync 판정을 위해 유지한다(끊김 직후 재연결 → 즉시 resync).
        guideActive = s.guideActive,
        guideSeq = s.guideSeq
    )

    /** v0.86: 연결 끊김 배너를 띄울지 — 길안내 중이었고(`guideActive`) 지금 BT 가 끊긴 상태. */
    fun shouldShowBanner(s: HudState): Boolean = !s.btConnected && s.guideActive

    /** v0.86: 연결이 막 복구됐을 때(이전에 배너를 띄우던 상태) 즉시 resync 를 보낼지. */
    fun shouldRequestResyncOnReconnect(wasDisconnectedBanner: Boolean, nowConnected: Boolean, guideActive: Boolean): Boolean =
        wasDisconnectedBanner && nowConnected && guideActive
}
