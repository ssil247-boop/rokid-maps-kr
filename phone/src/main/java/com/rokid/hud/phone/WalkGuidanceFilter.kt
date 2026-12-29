package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.StateMessage

/**
 * v5.8 (4): **도보 모의주행(및 도보 안내) 차량 전용 안내 차단**.
 *
 * 도보 선택/도보 모드 모의주행 중에는 안경 HUD 에 차량 안내처럼 뜨는
 *  - 좌회전/우회전 차량용 지시(`stateManeuver`, 차량 AR 화살표 `driveAr*`)
 *  - 차선 변경 표시(`laneTurns`, 차선 분기·구조물·고속도로 안내)
 *  - `어린이보호구역` 경고(`schoolZone*`·`inSchoolZone`)
 *  - 단속카메라·구간단속·신호등·주의 배지·도로 알림
 * 를 모두 지우고 **도보 안내(안내 문구·회전 방향·도보 AR·남은 거리·목적지)** 만 남긴다.
 *
 * 실제 길안내 경로는 이미 `driving` 게이트로 대부분 막혀 있지만, 모의주행(`demoStateMessage`)은
 * 경로 DB 의 카메라·보호구역 위험요소를 그대로 실어 보내므로 이 필터를 거쳐야 한다.
 * 순수 Kotlin(안드로이드 비의존)이라 JVM 단위 테스트로 검증한다.
 */
object WalkGuidanceFilter {

    /**
     * 도보·자전거 안내인가 — `travelMode == walking`/`bicycle` 이거나 3분할 아이콘이 `walking`/`walk`/`bicycle`.
     * v0.89 (#11): 자전거도 차량 전용 항목(차선·카메라·보호구역·고속·톨게이트·신호)을 싣지 않는다.
     */
    fun isWalkState(msg: StateMessage): Boolean {
        val mode = msg.travelMode.trim().lowercase()
        val icon = msg.iconMode.trim().lowercase()
        return mode == TravelMode.WALKING.key || mode == "walk" || mode == TravelMode.BICYCLE.key || mode == "bike" ||
            icon == "walking" || icon == "walk" || icon == "bicycle" || icon == "bike"
    }

    /** 도보 안내 StateMessage 에서 차량 전용 항목을 모두 비운다. */
    fun suppressVehicleOnly(msg: StateMessage): StateMessage {
        if (!isWalkState(msg)) return msg
        return msg.copy(
            // 단속카메라·구간단속
            cameraDistM = -1,
            cameraLimitKmh = -1,
            cameraIsMobile = false,
            sectionRemainingM = -1,
            sectionAvgKmh = -1f,
            // 어린이보호구역 경고
            schoolZoneDistM = -1,
            schoolZoneName = "",
            inSchoolZone = false,
            // 차선 변경 표시·차량용 방향 지시
            laneTurns = "",
            stateManeuver = "",
            // 고속도로·지하차도·구조물·다다음 회전 차량 예고
            underpass = "",
            underpassName = "",
            highwayEntry = "",
            structureKind = "",
            structureName = "",
            highwayGuide = "",
            highwayGuideKind = "",
            nextTurnManeuver = "",
            nextTurnDistM = -1,
            // 톨게이트·도로표지판
            tollName = "",
            tollFareWon = -1,
            tollDistM = -1,
            roadSignKind = "",
            roadSignText = "",
            roadSignDistM = -1,
            // 신호등 배지·자동 확대·주의 배지·도로 알림
            signalState = "",
            signalRemainSec = -1,
            signalLabel = "",
            signalEstimated = false,
            signalSource = "",
            dynamicZoom = 0f,
            cautionKind = "",
            cautionText = "",
            cautionDistM = -1,
            roadAlertKind = "",
            roadAlertText = "",
            roadAlertDistM = -1,
            // 도로 등급(고속도로 배지)
            roadClass = "",
            // v0.89 (#11): 도보·자전거에는 차량용 제한속도·과속 플래그를 싣지 않는다
            speedLimitKmh = -1,
            overSpeed = false
        )
    }
}
