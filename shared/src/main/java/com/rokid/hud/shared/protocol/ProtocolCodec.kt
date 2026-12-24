package com.rokid.hud.shared.protocol

import org.json.JSONArray
import org.json.JSONObject

sealed class ParsedMessage {
    data class State(val msg: StateMessage) : ParsedMessage()
    data class Route(val msg: RouteMessage) : ParsedMessage()
    data class Step(val msg: StepMessage) : ParsedMessage()
    data class Notification(val msg: NotificationMessage) : ParsedMessage()
    data class Settings(val msg: SettingsMessage) : ParsedMessage()
    data class WifiCreds(val msg: WifiCredsMessage) : ParsedMessage()
    data class TileReq(val msg: TileRequestMessage) : ParsedMessage()
    data class TileResp(val msg: TileResponseMessage) : ParsedMessage()
    data class ApkStart(val msg: ApkStartMessage) : ParsedMessage()
    data class ApkChunk(val msg: ApkChunkMessage) : ParsedMessage()
    data class ApkEnd(val msg: ApkEndMessage) : ParsedMessage()
    /** v2.21: 안경 앱 버전 보고 (안경 → 폰) */
    data class VersionInfo(val msg: GlassesVersionMessage) : ParsedMessage()
    /** v2.21: 안경 앱 펌업 수신·검증 결과 (안경 → 폰) */
    data class ApkResult(val msg: ApkResultMessage) : ParsedMessage()
    data class StepsList(val msg: StepsListMessage) : ParsedMessage()
    data class Summary(val msg: SummaryMessage) : ParsedMessage()
    data class VoiceStart(val msg: VoiceActionMessage) : ParsedMessage()
    data class VoiceAction(val msg: VoiceActionMessage) : ParsedMessage()
    data class VoicePrompt(val msg: VoicePromptMessage) : ParsedMessage()
    /** v2.16: 안경 지도에 표시할 주요 지점 목록 */
    data class Landmarks(val msg: LandmarksMessage) : ParsedMessage()
    /** v2.22: 안경 지도 주변 주유소·충전소 가격 */
    data class FuelPrices(val msg: FuelPricesMessage) : ParsedMessage()
    /** v2.22: 안경 터치 메뉴·결과 넘기기 동작 (안경 → 폰) */
    data class HudAction(val msg: HudActionMessage) : ParsedMessage()
    /** v2.22: 안경 배터리 보고 (안경 → 폰) */
    data class GlassesStatus(val msg: GlassesStatusMessage) : ParsedMessage()
    /** v6.3: 안경 → 폰 — 경로·현재 안내 재전송 요청 */
    class Resync : ParsedMessage()
    /** v6.4.1: 폰 → 안경 — SPP 연결 직후 핸드셰이크 응답(유효 JSON 1줄을 받아야 BT 연결 확정) */
    data class HelloAck(val protocolVersion: Int = 1) : ParsedMessage()
    data class Unknown(val raw: String) : ParsedMessage()
}

object ProtocolCodec {

    private fun fin(v: Double, fallback: Double = 0.0): Double = if (v.isFinite()) v else fallback

    fun encodeState(msg: StateMessage): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.STATE)
        // v6.0 P5-04: NaN/Infinity 는 org.json 이 JSONException 을 던져 상태 1건이 통째로 유실되므로 먼저 유한값으로 바꾼다
        put(ProtocolConstants.FIELD_LATITUDE, fin(msg.latitude))
        put(ProtocolConstants.FIELD_LONGITUDE, fin(msg.longitude))
        put(ProtocolConstants.FIELD_BEARING, fin(msg.bearing.toDouble()))
        put(ProtocolConstants.FIELD_SPEED, fin(msg.speed.toDouble(), -1.0))
        put(ProtocolConstants.FIELD_ACCURACY, fin(msg.accuracy.toDouble()))
        put(ProtocolConstants.FIELD_SPEED_LIMIT, msg.speedLimitKmh)
        put(ProtocolConstants.FIELD_DIST_NEXT_STEP, fin(msg.distToNextStep, -1.0))
        put(ProtocolConstants.FIELD_OVERSPEED, msg.overSpeed)
        if (msg.transitStopInfo.isNotEmpty()) put(ProtocolConstants.FIELD_TRANSIT_STOP_INFO, msg.transitStopInfo)
        if (msg.travelMode.isNotEmpty()) put(ProtocolConstants.FIELD_TRAVEL_MODE, msg.travelMode)
        if (msg.gpsQuality.isNotEmpty()) put(ProtocolConstants.FIELD_GPS_QUALITY, msg.gpsQuality)
        if (msg.cameraDistM >= 0) put(ProtocolConstants.FIELD_CAMERA_DIST, msg.cameraDistM)
        if (msg.cameraLimitKmh > 0) put(ProtocolConstants.FIELD_CAMERA_LIMIT, msg.cameraLimitKmh)
        if (msg.sectionRemainingM >= 0) put(ProtocolConstants.FIELD_SECTION_REM, msg.sectionRemainingM)
        if (msg.sectionAvgKmh >= 0f && msg.sectionAvgKmh.isFinite()) put(ProtocolConstants.FIELD_SECTION_AVG, msg.sectionAvgKmh.toDouble())
        if (msg.schoolZoneDistM >= 0) put(ProtocolConstants.FIELD_SCHOOL_DIST, msg.schoolZoneDistM)
        if (msg.schoolZoneName.isNotEmpty()) put(ProtocolConstants.FIELD_SCHOOL_NAME, msg.schoolZoneName)
        if (msg.inSchoolZone) put(ProtocolConstants.FIELD_IN_SCHOOL_ZONE, true)
        // v6.1 N-10: turnLat/turnLng NaN/Inf 이면 JSONObject.put 이 JSONException 을 던져 State 1건이 통째로 유실된다
        if (msg.turnLat.isFinite() && msg.turnLng.isFinite() && (msg.turnLat != 0.0 || msg.turnLng != 0.0)) {
            put(ProtocolConstants.FIELD_TURN_LAT, fin(msg.turnLat))
            put(ProtocolConstants.FIELD_TURN_LNG, fin(msg.turnLng))
        }
        if (msg.roadClass.isNotEmpty()) put(ProtocolConstants.FIELD_ROAD_CLASS, msg.roadClass)
        if (msg.roadName.isNotEmpty()) put(ProtocolConstants.FIELD_ROAD_NAME, msg.roadName)
        if (msg.laneTurns.isNotEmpty()) put(ProtocolConstants.FIELD_LANE_TURNS, msg.laneTurns)
        if (msg.lanePublic) put(ProtocolConstants.FIELD_LANE_PUBLIC, true)
        if (msg.viaPoints.isNotEmpty()) put(ProtocolConstants.FIELD_VIA_POINTS, msg.viaPoints)
        if (msg.underpass.isNotEmpty()) put(ProtocolConstants.FIELD_UNDERPASS, msg.underpass)
        if (msg.underpassName.isNotEmpty()) put(ProtocolConstants.FIELD_UNDERPASS_NAME, msg.underpassName)
        if (msg.highwayEntry.isNotEmpty()) put(ProtocolConstants.FIELD_HIGHWAY_ENTRY, msg.highwayEntry)
        // v4.6: 고가·터널·진출·합류 구조물 예고 — 안경 미니맵 강조용
        if (msg.structureKind.isNotEmpty()) put(ProtocolConstants.FIELD_STRUCTURE_KIND, msg.structureKind)
        if (msg.structureName.isNotEmpty()) put(ProtocolConstants.FIELD_STRUCTURE_NAME, msg.structureName)
        // v3.0: 도착까지 남은 예상 시간(분) — 안경 3분할 HUD 도착 예정 시각
        if (msg.etaMinutes >= 0) put(ProtocolConstants.FIELD_ETA_MINUTES, msg.etaMinutes)
        // v3.2: 다다음 회전 예고 — 가까운 연속 회전(≤400m)이 있을 때만 싣는다
        if (msg.nextTurnManeuver.isNotEmpty()) put(ProtocolConstants.FIELD_NEXT_TURN_MANEUVER, msg.nextTurnManeuver)
        if (msg.nextTurnDistM >= 0) put(ProtocolConstants.FIELD_NEXT_TURN_DIST, msg.nextTurnDistM)
        if (msg.nextTurnCaution) put(ProtocolConstants.FIELD_NEXT_TURN_CAUTION, true)
        // v3.5: 하단 3분할 왼쪽 아이콘 모드·대중교통 실시간 도착 HUD 한 줄
        if (msg.iconMode.isNotEmpty()) put(ProtocolConstants.FIELD_ICON_MODE, msg.iconMode)
        if (msg.transitArrivalText.isNotEmpty()) put(ProtocolConstants.FIELD_TRANSIT_ARRIVAL, msg.transitArrivalText)
        // v3.6: 사용자 제보 이동식 단속 카메라 여부
        if (msg.cameraIsMobile) put(ProtocolConstants.FIELD_CAMERA_MOBILE, true)
        // v3.9: 전방 톨게이트 · 도로표지판/위험구간 · 주차장/건물 내 상태
        if (msg.tollName.isNotEmpty()) put(ProtocolConstants.FIELD_TOLL_NAME, msg.tollName)
        if (msg.tollFareWon >= 0) put(ProtocolConstants.FIELD_TOLL_FARE, msg.tollFareWon)
        if (msg.tollDistM >= 0) put(ProtocolConstants.FIELD_TOLL_DIST, msg.tollDistM)
        if (msg.roadSignKind.isNotEmpty()) put(ProtocolConstants.FIELD_ROAD_SIGN_KIND, msg.roadSignKind)
        if (msg.roadSignText.isNotEmpty()) put(ProtocolConstants.FIELD_ROAD_SIGN_TEXT, msg.roadSignText)
        if (msg.roadSignDistM >= 0) put(ProtocolConstants.FIELD_ROAD_SIGN_DIST, msg.roadSignDistM)
        if (msg.indoorParking) put(ProtocolConstants.FIELD_INDOOR_PARKING, true)
        // v3.9: 도보 3분할 중앙 목적지 줄 — 목적지 이름·남은 거리(m)
        if (msg.destName.isNotEmpty()) put(ProtocolConstants.FIELD_DEST_NAME, msg.destName)
        if (msg.remainingDestDistM >= 0) put(ProtocolConstants.FIELD_DEST_REM, msg.remainingDestDistM)
        // v3.9: 도보 중앙 AR 화살표 — 표시 여부와 목표 상대 각도
        if (msg.walkArActive) {
            put(ProtocolConstants.FIELD_WALK_AR_ACTIVE, true)
            put(ProtocolConstants.FIELD_WALK_AR_REL, fin(msg.walkArRelativeBearing.toDouble()))
        }
        // v4.0: 차량 중앙 AR 안내 — 표시 여부·모드·차선변경 방향·회전 상대 각도
        if (msg.driveArActive) {
            put(ProtocolConstants.FIELD_DRIVE_AR_ACTIVE, true)
            if (msg.driveArMode.isNotEmpty()) put(ProtocolConstants.FIELD_DRIVE_AR_MODE, msg.driveArMode)
            if (msg.driveArLaneDir != 0) put(ProtocolConstants.FIELD_DRIVE_AR_LANE_DIR, msg.driveArLaneDir)
            put(ProtocolConstants.FIELD_DRIVE_AR_REL, fin(msg.driveArRelativeBearing.toDouble()))
        }
        // v4.0: 코너 카메라 보조 AR 보정 각도 — 0이 아니면 싣는다
        if (msg.cameraAssistOffsetDeg != 0f && msg.cameraAssistOffsetDeg.isFinite()) {
            put(ProtocolConstants.FIELD_CAMERA_ASSIST_OFFSET, msg.cameraAssistOffsetDeg.toDouble())
        }
        // v4.1: 교차로 통과 후 카메라 차선폭·중심 보정 — 기본값(1.0·0.0)이 아니면 싣는다
        if (msg.laneWidthScale != 1.0f && msg.laneWidthScale.isFinite()) {
            put(ProtocolConstants.FIELD_LANE_WIDTH_SCALE, msg.laneWidthScale.toDouble())
        }
        if (msg.laneCenterOffset != 0.0f && msg.laneCenterOffset.isFinite()) {
            put(ProtocolConstants.FIELD_LANE_CENTER_OFFSET, msg.laneCenterOffset.toDouble())
        }
        // v4.2: AR 애니메이션 OFF — 기본(true)이면 생략한다
        if (!msg.arAnimationEnabled) put(ProtocolConstants.FIELD_AR_ANIMATION, false)
        // v4.3: 필요할 때만 차량 AR 켜기 — 기본(false)이면 생략한다
        if (msg.arTurnOnlyEnabled) put(ProtocolConstants.FIELD_AR_TURN_ONLY, true)
        // v4.3: 카메라 보조 AR 스위치 — 기본(false)이면 생략한다
        if (msg.cameraAssistEnabled) put(ProtocolConstants.FIELD_CAMERA_ASSIST_ENABLED, true)
        // v5.0: 실시간 신호등 — 상태·남은 초·방향/라벨(없으면 생략)
        if (msg.signalState.isNotEmpty()) put(ProtocolConstants.FIELD_SIGNAL_STATE, msg.signalState)
        if (msg.signalRemainSec >= 0) put(ProtocolConstants.FIELD_SIGNAL_REMAIN, msg.signalRemainSec)
        if (msg.signalLabel.isNotEmpty()) put(ProtocolConstants.FIELD_SIGNAL_LABEL, msg.signalLabel)
        // v5.0: 자동 확대 강도(0..1) — 기본 0이면 생략
        if (msg.dynamicZoom > 0.001f && msg.dynamicZoom.isFinite()) {
            put(ProtocolConstants.FIELD_DYNAMIC_ZOOM, msg.dynamicZoom.toDouble())
        }
        // v5.0: 급커브·사고다발 주의 배지 — 없으면 생략
        if (msg.cautionKind.isNotEmpty()) put(ProtocolConstants.FIELD_CAUTION_KIND, msg.cautionKind)
        if (msg.cautionText.isNotEmpty()) put(ProtocolConstants.FIELD_CAUTION_TEXT, msg.cautionText)
        if (msg.cautionDistM >= 0) put(ProtocolConstants.FIELD_CAUTION_DIST, msg.cautionDistM)
        // v5.0: 확장 안내 스위치 — 기본(true)이면 생략한다
        if (!msg.v5ExtrasEnabled) put(ProtocolConstants.FIELD_V5_EXTRAS, false)
        // v5.2: 교차로 안내 방향(3분할 중앙·AR 화살표·차선폭 통일 기준)
        if (msg.stateManeuver.isNotEmpty()) put(ProtocolConstants.FIELD_STATE_MANEUVER, msg.stateManeuver)
        // v6.1 N-03: 탄력 게이트 전 원래 방향(차선 강조·요약 전용)
        if (msg.rawManeuver.isNotEmpty()) put(ProtocolConstants.FIELD_RAW_MANEUVER, msg.rawManeuver)
        // v5.8: 안경 원터치+음성 AR 방향 수정 — 없으면 생략
        if (msg.arDirectionOverride.isNotEmpty()) put(ProtocolConstants.FIELD_AR_DIRECTION_OVERRIDE, msg.arDirectionOverride)
        // v5.2: 사용자 도로 알림(공사중·사고·정체 등) — 없으면 생략
        if (msg.roadAlertKind.isNotEmpty()) put(ProtocolConstants.FIELD_ROAD_ALERT_KIND, msg.roadAlertKind)
        if (msg.roadAlertText.isNotEmpty()) put(ProtocolConstants.FIELD_ROAD_ALERT_TEXT, msg.roadAlertText)
        if (msg.roadAlertDistM >= 0) put(ProtocolConstants.FIELD_ROAD_ALERT_DIST, msg.roadAlertDistM)
        // v6.2: 폰 배터리 잔량(모르면 생략)
        if (msg.phoneBatteryPct in 0..100) put(ProtocolConstants.FIELD_PHONE_BATTERY, msg.phoneBatteryPct)
        // v5.2: 신호 정보 추정 여부·출처
        if (msg.signalEstimated) put(ProtocolConstants.FIELD_SIGNAL_ESTIMATED, true)
        if (msg.signalSource.isNotEmpty()) put(ProtocolConstants.FIELD_SIGNAL_SOURCE, msg.signalSource)
        // v5.3: 대중교통 승차 안내 · 고속도로·IC/JC 안내 한 줄
        if (msg.transitBoardText.isNotEmpty()) put(ProtocolConstants.FIELD_TRANSIT_BOARD, msg.transitBoardText)
        if (msg.highwayGuide.isNotEmpty()) put(ProtocolConstants.FIELD_HIGHWAY_GUIDE, msg.highwayGuide)
        if (msg.highwayGuideKind.isNotEmpty()) put(ProtocolConstants.FIELD_HIGHWAY_GUIDE_KIND, msg.highwayGuideKind)
        if (msg.highwayGuideSide.isNotEmpty()) put(ProtocolConstants.FIELD_HIGHWAY_GUIDE_SIDE, msg.highwayGuideSide)
        // v5.4: 순정 내비 알림 연동 모드 — 기본 false 는 생략(구버전 완전 호환), 나머지도 빈 값이면 생략
        if (msg.mirrorMode) put(ProtocolConstants.FIELD_MIRROR_MODE, true)
        if (msg.mirrorSource.isNotEmpty()) put(ProtocolConstants.FIELD_MIRROR_SOURCE, msg.mirrorSource)
        if (msg.mirrorEtaText.isNotEmpty()) put(ProtocolConstants.FIELD_MIRROR_ETA_TEXT, msg.mirrorEtaText)
        if (msg.mirrorRemainText.isNotEmpty()) put(ProtocolConstants.FIELD_MIRROR_REMAIN_TEXT, msg.mirrorRemainText)
        if (msg.mirrorLaneHint.isNotEmpty()) put(ProtocolConstants.FIELD_MIRROR_LANE_HINT, msg.mirrorLaneHint)
        if (msg.mirrorLaneCodes.isNotEmpty()) put(ProtocolConstants.FIELD_MIRROR_LANE_CODES, msg.mirrorLaneCodes)
        if (msg.mirrorChipText.isNotEmpty()) put(ProtocolConstants.FIELD_MIRROR_CHIP_TEXT, msg.mirrorChipText)
        if (msg.mirrorChipKind.isNotEmpty()) put(ProtocolConstants.FIELD_MIRROR_CHIP_KIND, msg.mirrorChipKind)
        // v5.6: 연동 모드 미니맵(기본 true 생략) · 분기 상세 박스
        if (!msg.mirrorMiniMap) put(ProtocolConstants.FIELD_MIRROR_MINI_MAP, false)
        if (msg.mirrorBoxKind.isNotEmpty()) put(ProtocolConstants.FIELD_MIRROR_BOX_KIND, msg.mirrorBoxKind)
        if (msg.mirrorBoxVariant.isNotEmpty()) put(ProtocolConstants.FIELD_MIRROR_BOX_VARIANT, msg.mirrorBoxVariant)
        if (msg.mirrorBoxTitle.isNotEmpty()) put(ProtocolConstants.FIELD_MIRROR_BOX_TITLE, msg.mirrorBoxTitle)
        if (msg.mirrorBoxSubtitle.isNotEmpty()) put(ProtocolConstants.FIELD_MIRROR_BOX_SUBTITLE, msg.mirrorBoxSubtitle)
        if (msg.mirrorBoxLaneHint.isNotEmpty()) put(ProtocolConstants.FIELD_MIRROR_BOX_LANE_HINT, msg.mirrorBoxLaneHint)
        if (msg.mirrorBoxLaneCodes.isNotEmpty()) put(ProtocolConstants.FIELD_MIRROR_BOX_LANE_CODES, msg.mirrorBoxLaneCodes)
        if (msg.mirrorBoxDistM >= 0) put(ProtocolConstants.FIELD_MIRROR_BOX_DIST, msg.mirrorBoxDistM)
        // v5.6: 도착 후 자동 종료 카운트다운 배너 · 종료 신호
        if (msg.autoExitText.isNotEmpty()) put(ProtocolConstants.FIELD_AUTO_EXIT_TEXT, msg.autoExitText)
        if (msg.autoExitNow) put(ProtocolConstants.FIELD_AUTO_EXIT_NOW, true)
        // v6.3: 경로·안내 세대 번호 · 도착 완료 요약 · 내릴 역 알림 — 없으면 생략(구버전 호환)
        if (msg.guideSeq > 0) put(ProtocolConstants.FIELD_GUIDE_SEQ, msg.guideSeq)
        if (msg.guideActive) put(ProtocolConstants.FIELD_GUIDE_ACTIVE, true)
        if (msg.arrivalSummary.isNotEmpty()) put(ProtocolConstants.FIELD_ARRIVAL_SUMMARY, msg.arrivalSummary)
        if (msg.arrivalEco.isNotEmpty()) put(ProtocolConstants.FIELD_ARRIVAL_ECO, msg.arrivalEco)
        if (msg.alightAlert.isNotEmpty()) put(ProtocolConstants.FIELD_ALIGHT_ALERT, msg.alightAlert)
        // v6.7 (2)(5)(7): 이동식 카메라 즉시 표시 · 통행료 출처 · 고속도로 이정표
        if (msg.mobileCameraNotice) put(ProtocolConstants.FIELD_MOBILE_CAMERA_NOTICE, true)
        if (msg.tollFareSource.isNotEmpty()) put(ProtocolConstants.FIELD_TOLL_FARE_SOURCE, msg.tollFareSource)
        if (msg.highwayAheads.isNotEmpty()) put(ProtocolConstants.FIELD_HIGHWAY_AHEADS, msg.highwayAheads)
        // v0.69 (6)(8): 현재 위치/도로명 표시 · 출발/도착 상세 명칭과 건물 외곽선
        if (msg.locationLabel.isNotEmpty()) put(ProtocolConstants.FIELD_LOCATION_LABEL, msg.locationLabel)
        if (msg.originDetail.isNotEmpty()) put(ProtocolConstants.FIELD_ORIGIN_DETAIL, msg.originDetail)
        if (msg.destDetail.isNotEmpty()) put(ProtocolConstants.FIELD_DEST_DETAIL, msg.destDetail)
        if (msg.originOutline.isNotEmpty()) put(ProtocolConstants.FIELD_ORIGIN_OUTLINE, msg.originOutline)
        if (msg.destOutline.isNotEmpty()) put(ProtocolConstants.FIELD_DEST_OUTLINE, msg.destOutline)
        // v0.70 (휴게소-01): 고속도로 휴게소 안내
        if (msg.restAreaName.isNotEmpty()) put(ProtocolConstants.FIELD_REST_AREA_NAME, msg.restAreaName)
        if (msg.restAreaDistM >= 0) put(ProtocolConstants.FIELD_REST_AREA_DIST, msg.restAreaDistM)
        if (msg.restAreaText.isNotEmpty()) put(ProtocolConstants.FIELD_REST_AREA_TEXT, msg.restAreaText)
        // v0.71 (SIGN-01 / EYE-01): 방면 이정표지판 · 배터리 절약/눈 피로 방지 모드
        if (msg.signBoard.isNotEmpty()) put(ProtocolConstants.FIELD_SIGN_BOARD, msg.signBoard)
        if (msg.eyeMode != 0) put(ProtocolConstants.FIELD_EYE_MODE, msg.eyeMode)
        if (msg.eyeBadge.isNotEmpty()) put(ProtocolConstants.FIELD_EYE_BADGE, msg.eyeBadge)
    }.toString()

    fun encodeRoute(msg: RouteMessage): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.ROUTE)
        put(ProtocolConstants.FIELD_WAYPOINTS, JSONArray().apply {
            for (wp in msg.waypoints) {
                put(JSONObject().apply {
                    // v6.1 N-10: NaN/Inf 웨이포인트 좌표가 Route 메시지 전체를 깨뜨리지 않게 유한값 보정
                    put(ProtocolConstants.FIELD_LATITUDE, fin(wp.latitude))
                    put(ProtocolConstants.FIELD_LONGITUDE, fin(wp.longitude))
                })
            }
        })
        put(ProtocolConstants.FIELD_DISTANCE, fin(msg.totalDistance))
        put(ProtocolConstants.FIELD_DURATION, fin(msg.totalDuration))
        put(ProtocolConstants.FIELD_MODE, msg.mode)
        // v3.8: 도보 구간(점선 표시) — 없으면 생략한다
        if (msg.walkRanges.isNotEmpty()) put(ProtocolConstants.FIELD_WALK_RANGES, msg.walkRanges)
        // v5.9 (8): 실시간 교통 혼잡 구간 — 없으면 생략한다
        if (msg.trafficRanges.isNotEmpty()) put(ProtocolConstants.FIELD_TRAFFIC_RANGES, msg.trafficRanges)
    }.toString()

    fun encodeStep(msg: StepMessage): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.STEP)
        put(ProtocolConstants.FIELD_INSTRUCTION, msg.instruction)
        put(ProtocolConstants.FIELD_MANEUVER, msg.maneuver)
        put(ProtocolConstants.FIELD_STEP_DISTANCE, fin(msg.distance))
        putTransitFields(
            transitType = msg.transitType,
            transitLine = msg.transitLine,
            boardStop = msg.boardStop,
            alightStop = msg.alightStop,
            stopCount = msg.stopCount,
            departTime = msg.departTime,
            arriveTime = msg.arriveTime,
            realtime = msg.realtime
        )
        if (msg.landmark.isNotEmpty()) put(ProtocolConstants.FIELD_LANDMARK, msg.landmark)
        putLanes(msg.lanes)
        // v2.21: 도보 화살표·음성 안내용 다음 회전 정보(빈 값이면 싣지 않는다 — 예전 프로토콜과 동일).
        if (msg.nextManeuver.isNotEmpty()) put(ProtocolConstants.FIELD_NEXT_MANEUVER, msg.nextManeuver)
        if (msg.nextInstruction.isNotEmpty()) put(ProtocolConstants.FIELD_NEXT_INSTRUCTION, msg.nextInstruction)
        if (msg.nextLandmark.isNotEmpty()) put(ProtocolConstants.FIELD_NEXT_LANDMARK, msg.nextLandmark)
        if (msg.cameraIsMobile) put(ProtocolConstants.FIELD_CAMERA_MOBILE, true)
    }.toString()

    private fun JSONObject.putTransitFields(
        transitType: String,
        transitLine: String,
        boardStop: String,
        alightStop: String,
        stopCount: Int,
        departTime: String,
        arriveTime: String,
        realtime: String
    ) {
        if (transitType.isNotEmpty()) put(ProtocolConstants.FIELD_TRANSIT_TYPE, transitType)
        if (transitLine.isNotEmpty()) put(ProtocolConstants.FIELD_TRANSIT_LINE, transitLine)
        if (boardStop.isNotEmpty()) put(ProtocolConstants.FIELD_BOARD_STOP, boardStop)
        if (alightStop.isNotEmpty()) put(ProtocolConstants.FIELD_ALIGHT_STOP, alightStop)
        if (stopCount > 0) put(ProtocolConstants.FIELD_STOP_COUNT, stopCount)
        if (departTime.isNotEmpty()) put(ProtocolConstants.FIELD_DEPART_TIME, departTime)
        if (arriveTime.isNotEmpty()) put(ProtocolConstants.FIELD_ARRIVE_TIME, arriveTime)
        if (realtime.isNotEmpty()) put(ProtocolConstants.FIELD_REALTIME, realtime)
    }

    private fun JSONObject.putLanes(lanes: List<LaneInfo>) {
        if (lanes.isEmpty()) return
        put(ProtocolConstants.FIELD_LANES, JSONArray().apply {
            for (lane in lanes) {
                put(JSONObject().apply {
                    put(ProtocolConstants.FIELD_LANE_DIRS, JSONArray().apply {
                        for (d in lane.directions) put(d)
                    })
                    put(ProtocolConstants.FIELD_LANE_VALID, lane.valid)
                })
            }
        })
    }

    private fun JSONObject.readLanes(): List<LaneInfo> {
        val arr = optJSONArray(ProtocolConstants.FIELD_LANES) ?: return emptyList()
        val lanes = ArrayList<LaneInfo>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val dirsArr = o.optJSONArray(ProtocolConstants.FIELD_LANE_DIRS)
            val dirs = ArrayList<String>()
            if (dirsArr != null) {
                for (j in 0 until dirsArr.length()) dirs.add(dirsArr.optString(j))
            }
            lanes.add(
                LaneInfo(
                    directions = dirs,
                    valid = o.optBoolean(ProtocolConstants.FIELD_LANE_VALID, true)
                )
            )
        }
        return lanes
    }

    fun encodeNotification(msg: NotificationMessage): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.NOTIFICATION)
        put(ProtocolConstants.FIELD_TITLE, msg.title ?: "")
        put(ProtocolConstants.FIELD_TEXT, msg.text ?: "")
        put(ProtocolConstants.FIELD_PACKAGE_NAME, msg.packageName ?: "")
        put(ProtocolConstants.FIELD_TIME_MS, msg.timeMs)
    }.toString()

    fun encodeSettings(msg: SettingsMessage): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.SETTINGS)
        put(ProtocolConstants.FIELD_TTS_ENABLED, msg.ttsEnabled)
        put(ProtocolConstants.FIELD_USE_IMPERIAL, msg.useImperial)
        put(ProtocolConstants.FIELD_USE_MINI_MAP, msg.useMiniMap)
        put(ProtocolConstants.FIELD_MINI_MAP_STYLE, msg.miniMapStyle)
        put(ProtocolConstants.FIELD_STREAM_NOTIFICATIONS, msg.streamNotifications)
        put(ProtocolConstants.FIELD_SHOW_UPCOMING_STEPS, msg.showUpcomingSteps)
        put(ProtocolConstants.FIELD_SHOW_TURN_ALERT, msg.showTurnAlert)
        put(ProtocolConstants.FIELD_TILE_CACHE_SIZE_MB, msg.tileCacheSizeMb)
        put(ProtocolConstants.FIELD_SHOW_SPEED, msg.showSpeed)
        put(ProtocolConstants.FIELD_SHOW_SPEED_LIMIT, msg.showSpeedLimit)
        put(ProtocolConstants.FIELD_TRAVEL_MODE, msg.travelMode)
        put(ProtocolConstants.FIELD_OVERSPEED_ALERT, msg.overspeedAlert)
        put(ProtocolConstants.FIELD_OVERSPEED_CHIME_ONLY, msg.overspeedChimeOnly)
        put(ProtocolConstants.FIELD_MAP_STYLE, msg.mapStyle)
        put(ProtocolConstants.FIELD_OVERSPEED_TOLERANCE, msg.overspeedToleranceKmh)
        put(ProtocolConstants.FIELD_HUD_OFFSET_X, msg.hudOffsetX)
        // v3.9: 도보 중앙 AR 화살표 스위치
        put(ProtocolConstants.FIELD_WALK_AR_ARROW, msg.walkArArrow)
        // v4.0: 차량 중앙 AR 안내 스위치
        put(ProtocolConstants.FIELD_DRIVE_AR_ARROW, msg.driveArArrow)
        // v4.3: 필요할 때만 차량 AR 켜기 · 카메라 보조 AR 스위치
        put(ProtocolConstants.FIELD_AR_TURN_ONLY, msg.arTurnOnlyEnabled)
        put(ProtocolConstants.FIELD_CAMERA_ASSIST_ENABLED, msg.cameraAssistEnabled)
        // v5.7: 안경 상시 대기 ON/OFF
        put(ProtocolConstants.FIELD_GLASSES_STANDBY, msg.glassesStandby)
        // v6.2 H01: 폰 TTS 발화 중 여부(기본 true — 안경 자체 TTS 와 이중 발화 방지)
        put(ProtocolConstants.FIELD_PHONE_TTS_ACTIVE, msg.phoneTtsActive)
        // v6.3: 안경 밝기 자동 커브 · 지하철 HUD 글자/음성 설정
        put(ProtocolConstants.FIELD_BRIGHTNESS_AUTO, msg.brightnessAuto)
        put(ProtocolConstants.FIELD_BRIGHTNESS_STRENGTH, msg.brightnessStrength.toDouble())
        put(ProtocolConstants.FIELD_SUBWAY_TEXT_BIG, msg.subwayTextBig)
        put(ProtocolConstants.FIELD_SUBWAY_VOICE, msg.subwayVoice)
    }.toString()

    /** v6.3: 안경 → 폰 — 경로·현재 안내를 다시 보내 달라는 요청 */
    fun encodeResync(): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.RESYNC)
    }.toString()

    /** v6.4.1: 폰 → 안경 핸드셰이크 응답 — 연결 직후 가장 먼저 보내는 가벼운 JSON 1줄 */
    fun encodeHelloAck(protocolVersion: Int = ProtocolConstants.HELLO_PROTOCOL_VERSION): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.HELLO_ACK)
        put(ProtocolConstants.FIELD_HELLO_PROTOCOL, protocolVersion)
    }.toString()

    fun encodeWifiCreds(msg: WifiCredsMessage): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.WIFI_CREDS)
        put(ProtocolConstants.FIELD_WIFI_SSID, msg.ssid)
        put(ProtocolConstants.FIELD_WIFI_PASS, msg.passphrase)
        put(ProtocolConstants.FIELD_WIFI_ENABLED, msg.enabled)
    }.toString()

    fun encodeTileReq(msg: TileRequestMessage): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.TILE_REQ)
        put(ProtocolConstants.FIELD_TILE_ID, msg.id)
        put(ProtocolConstants.FIELD_TILE_Z, msg.z)
        put(ProtocolConstants.FIELD_TILE_X, msg.x)
        put(ProtocolConstants.FIELD_TILE_Y, msg.y)
    }.toString()

    fun encodeTileResp(msg: TileResponseMessage): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.TILE_RESP)
        put(ProtocolConstants.FIELD_TILE_ID, msg.id)
        put(ProtocolConstants.FIELD_TILE_DATA, msg.data ?: "")
    }.toString()

    fun encodeVoiceStart(): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.VOICE_START)
    }.toString()

    fun encodeVoiceAction(msg: VoiceActionMessage): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.VOICE_ACTION)
        put(ProtocolConstants.FIELD_VOICE_ACTION, msg.action)
        if (msg.mode.isNotEmpty()) put(ProtocolConstants.FIELD_VOICE_MODE, msg.mode)
    }.toString()

    fun encodeVoicePrompt(msg: VoicePromptMessage): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.VOICE_PROMPT)
        put(ProtocolConstants.FIELD_VOICE_STATE, msg.state)
        put(ProtocolConstants.FIELD_VOICE_DEST, msg.destination)
        put(ProtocolConstants.FIELD_VOICE_MODE, msg.mode)
        put(ProtocolConstants.FIELD_VOICE_MSG, msg.message)
    }.toString()

    fun encodeApkStart(msg: ApkStartMessage): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.APK_START)
        put(ProtocolConstants.FIELD_APK_SIZE, msg.totalSize)
        put(ProtocolConstants.FIELD_APK_CHUNKS, msg.totalChunks)
        if (msg.versionCode > 0) put(ProtocolConstants.FIELD_APK_VERSION_CODE, msg.versionCode)
        if (msg.versionName.isNotEmpty()) put(ProtocolConstants.FIELD_APK_VERSION_NAME, msg.versionName)
        if (msg.sha256.isNotEmpty()) put(ProtocolConstants.FIELD_APK_SHA256, msg.sha256)
    }.toString()

    fun encodeApkChunk(msg: ApkChunkMessage): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.APK_CHUNK)
        put(ProtocolConstants.FIELD_APK_INDEX, msg.index)
        put(ProtocolConstants.FIELD_TILE_DATA, msg.data)
    }.toString()

    fun encodeApkEnd(msg: ApkEndMessage = ApkEndMessage()): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.APK_END)
        if (msg.totalChunks > 0) put(ProtocolConstants.FIELD_APK_CHUNKS, msg.totalChunks)
        if (msg.sha256.isNotEmpty()) put(ProtocolConstants.FIELD_APK_SHA256, msg.sha256)
    }.toString()

    /** v2.21: 안경 → 폰 버전 보고 */
    fun encodeVersionInfo(msg: GlassesVersionMessage): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.VERSION_INFO)
        put(ProtocolConstants.FIELD_APK_VERSION_CODE, msg.versionCode)
        put(ProtocolConstants.FIELD_APK_VERSION_NAME, msg.versionName)
    }.toString()

    /** v2.21: 안경 → 폰 펌업 수신 결과 */
    fun encodeApkResult(msg: ApkResultMessage): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.APK_RESULT)
        put(ProtocolConstants.FIELD_APK_OK, msg.ok)
        put(ProtocolConstants.FIELD_APK_MESSAGE, msg.message)
    }.toString()

    fun encodeStepsList(msg: StepsListMessage): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.STEPS_LIST)
        put(ProtocolConstants.FIELD_CURRENT_INDEX, msg.currentIndex)
        put(ProtocolConstants.FIELD_STEPS, JSONArray().apply {
            for (s in msg.steps) {
                put(JSONObject().apply {
                    put(ProtocolConstants.FIELD_INSTRUCTION, s.instruction)
                    put(ProtocolConstants.FIELD_MANEUVER, s.maneuver)
                    put(ProtocolConstants.FIELD_STEP_DISTANCE, s.distance)
                    putTransitFields(
                        transitType = s.transitType,
                        transitLine = s.transitLine,
                        boardStop = s.boardStop,
                        alightStop = s.alightStop,
                        stopCount = s.stopCount,
                        departTime = s.departTime,
                        arriveTime = s.arriveTime,
                        realtime = s.realtime
                    )
                    if (s.landmark.isNotEmpty()) put(ProtocolConstants.FIELD_LANDMARK, s.landmark)
                    putLanes(s.lanes)
                })
            }
        })
    }.toString()

    fun encodeSummary(msg: SummaryMessage): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.SUMMARY)
        put(ProtocolConstants.FIELD_MODE, msg.mode)
        put(ProtocolConstants.FIELD_DISTANCE, fin(msg.totalDistance))
        put(ProtocolConstants.FIELD_DURATION, fin(msg.totalDuration))
        if (msg.chain.isNotEmpty()) put(ProtocolConstants.FIELD_SUMMARY_CHAIN, msg.chain)
        if (msg.fareWon > 0) put(ProtocolConstants.FIELD_SUMMARY_FARE, msg.fareWon)
        put(ProtocolConstants.FIELD_SUMMARY_POINTS, JSONArray().apply {
            for (p in msg.points) {
                put(JSONObject().apply {
                    put(ProtocolConstants.FIELD_SUMMARY_KIND, p.kind)
                    put(ProtocolConstants.FIELD_SUMMARY_TITLE, p.title)
                    put(ProtocolConstants.FIELD_SUMMARY_DETAIL, p.detail)
                    put(ProtocolConstants.FIELD_SUMMARY_DIST, fin(p.distance))
                })
            }
        })
    }.toString()

    /** v2.16: 주요 지점 목록 — 가까운·중요한 순 최대 5개. */
    fun encodeLandmarks(msg: LandmarksMessage): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.LANDMARKS)
        put(ProtocolConstants.FIELD_LANDMARKS, JSONArray().apply {
            for (lm in msg.items) {
                put(JSONObject().apply {
                    put(ProtocolConstants.FIELD_LATITUDE, lm.lat)
                    put(ProtocolConstants.FIELD_LONGITUDE, lm.lng)
                    put(ProtocolConstants.FIELD_LM_NAME, lm.name)
                    if (lm.kind.isNotEmpty()) put(ProtocolConstants.FIELD_LM_KIND, lm.kind)
                })
            }
        })
    }.toString()

    /** v2.22: 주변 주유소·충전소 가격 목록 — 최저가 우선 최대 6곳. */
    fun encodeFuelPrices(msg: FuelPricesMessage): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.FUEL_PRICES)
        put(ProtocolConstants.FIELD_FUEL_KIND, msg.fuelKind)
        put(ProtocolConstants.FIELD_FUEL_ITEMS, JSONArray().apply {
            for (f in msg.items) {
                put(JSONObject().apply {
                    put(ProtocolConstants.FIELD_LATITUDE, f.lat)
                    put(ProtocolConstants.FIELD_LONGITUDE, f.lng)
                    put(ProtocolConstants.FIELD_FUEL_NAME, f.name)
                    put(ProtocolConstants.FIELD_FUEL_KIND, f.kind)
                    put(ProtocolConstants.FIELD_FUEL_PRICE, f.priceWon)
                    put(ProtocolConstants.FIELD_FUEL_CHEAPEST, f.isCheapest)
                    put(ProtocolConstants.FIELD_FUEL_DIST, f.distanceM)
                })
            }
        })
    }.toString()

    /** v2.22: 안경 터치 메뉴·결과 넘기기 동작 (안경 → 폰) */
    fun encodeHudAction(msg: HudActionMessage): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.HUD_ACTION)
        put(ProtocolConstants.FIELD_HUD_ACTION, msg.action)
        put(ProtocolConstants.FIELD_HUD_ACTION_VALUE, msg.value)
        if (msg.text.isNotEmpty()) put(ProtocolConstants.FIELD_HUD_ACTION_TEXT, msg.text)
    }.toString()

    /** v2.22: 안경 배터리 보고 (안경 → 폰) */
    fun encodeGlassesStatus(msg: GlassesStatusMessage): String = JSONObject().apply {
        put(ProtocolConstants.FIELD_TYPE, ProtocolConstants.MessageType.GLASSES_STATUS)
        put(ProtocolConstants.FIELD_GLASSES_BATTERY, msg.batteryPct)
    }.toString()

    fun decode(line: String): ParsedMessage {
        return try {
            val json = JSONObject(line)
            when (json.optString(ProtocolConstants.FIELD_TYPE)) {
                ProtocolConstants.MessageType.STATE -> ParsedMessage.State(
                    StateMessage(
                        latitude = json.getDouble(ProtocolConstants.FIELD_LATITUDE),
                        longitude = json.getDouble(ProtocolConstants.FIELD_LONGITUDE),
                        bearing = json.getDouble(ProtocolConstants.FIELD_BEARING).toFloat(),
                        speed = json.getDouble(ProtocolConstants.FIELD_SPEED).toFloat(),
                        accuracy = json.getDouble(ProtocolConstants.FIELD_ACCURACY).toFloat(),
                        speedLimitKmh = json.optInt(ProtocolConstants.FIELD_SPEED_LIMIT, -1),
                        distToNextStep = json.optDouble(ProtocolConstants.FIELD_DIST_NEXT_STEP, -1.0),
                        overSpeed = json.optBoolean(ProtocolConstants.FIELD_OVERSPEED, false),
                        transitStopInfo = json.optString(ProtocolConstants.FIELD_TRANSIT_STOP_INFO, ""),
                        travelMode = json.optString(ProtocolConstants.FIELD_TRAVEL_MODE, ""),
                        gpsQuality = json.optString(ProtocolConstants.FIELD_GPS_QUALITY, ""),
                        cameraDistM = json.optInt(ProtocolConstants.FIELD_CAMERA_DIST, -1),
                        cameraLimitKmh = json.optInt(ProtocolConstants.FIELD_CAMERA_LIMIT, -1),
                        sectionRemainingM = json.optInt(ProtocolConstants.FIELD_SECTION_REM, -1),
                        sectionAvgKmh = json.optDouble(ProtocolConstants.FIELD_SECTION_AVG, -1.0).toFloat(),
                        schoolZoneDistM = json.optInt(ProtocolConstants.FIELD_SCHOOL_DIST, -1),
                        schoolZoneName = json.optString(ProtocolConstants.FIELD_SCHOOL_NAME, ""),
                        inSchoolZone = json.optBoolean(ProtocolConstants.FIELD_IN_SCHOOL_ZONE, false),
                        turnLat = json.optDouble(ProtocolConstants.FIELD_TURN_LAT, 0.0),
                        turnLng = json.optDouble(ProtocolConstants.FIELD_TURN_LNG, 0.0),
                        roadClass = json.optString(ProtocolConstants.FIELD_ROAD_CLASS, ""),
                        roadName = json.optString(ProtocolConstants.FIELD_ROAD_NAME, ""),
                        laneTurns = json.optString(ProtocolConstants.FIELD_LANE_TURNS, ""),
                        lanePublic = json.optBoolean(ProtocolConstants.FIELD_LANE_PUBLIC, false),
                        viaPoints = json.optString(ProtocolConstants.FIELD_VIA_POINTS, ""),
                        underpass = json.optString(ProtocolConstants.FIELD_UNDERPASS, ""),
                        underpassName = json.optString(ProtocolConstants.FIELD_UNDERPASS_NAME, ""),
                        highwayEntry = json.optString(ProtocolConstants.FIELD_HIGHWAY_ENTRY, ""),
                        structureKind = json.optString(ProtocolConstants.FIELD_STRUCTURE_KIND, ""),
                        structureName = json.optString(ProtocolConstants.FIELD_STRUCTURE_NAME, ""),
                        // v3.0: 도착까지 남은 예상 시간(분) — 없으면 -1
                        etaMinutes = json.optInt(ProtocolConstants.FIELD_ETA_MINUTES, -1),
                        // v3.2: 다다음 회전 예고 — 없으면 빈 문자열·-1
                        nextTurnManeuver = json.optString(ProtocolConstants.FIELD_NEXT_TURN_MANEUVER, ""),
                        nextTurnDistM = json.optInt(ProtocolConstants.FIELD_NEXT_TURN_DIST, -1),
                        nextTurnCaution = json.optBoolean(ProtocolConstants.FIELD_NEXT_TURN_CAUTION, false),
                        // v3.5: 하단 3분할 왼쪽 아이콘 모드·대중교통 실시간 도착 HUD 한 줄 — 없으면 빈 문자열
                        iconMode = json.optString(ProtocolConstants.FIELD_ICON_MODE, ""),
                        transitArrivalText = json.optString(ProtocolConstants.FIELD_TRANSIT_ARRIVAL, ""),
                        // v3.6: 사용자 제보 이동식 단속 카메라 여부
                        cameraIsMobile = json.optBoolean(ProtocolConstants.FIELD_CAMERA_MOBILE, false),
                        // v3.9: 전방 톨게이트 · 도로표지판/위험구간 · 주차장/건물 내 상태
                        tollName = json.optString(ProtocolConstants.FIELD_TOLL_NAME, ""),
                        tollFareWon = json.optInt(ProtocolConstants.FIELD_TOLL_FARE, -1),
                        tollDistM = json.optInt(ProtocolConstants.FIELD_TOLL_DIST, -1),
                        roadSignKind = json.optString(ProtocolConstants.FIELD_ROAD_SIGN_KIND, ""),
                        roadSignText = json.optString(ProtocolConstants.FIELD_ROAD_SIGN_TEXT, ""),
                        roadSignDistM = json.optInt(ProtocolConstants.FIELD_ROAD_SIGN_DIST, -1),
                        indoorParking = json.optBoolean(ProtocolConstants.FIELD_INDOOR_PARKING, false),
                        destName = json.optString(ProtocolConstants.FIELD_DEST_NAME, ""),
                        remainingDestDistM = json.optInt(ProtocolConstants.FIELD_DEST_REM, -1),
                        walkArActive = json.optBoolean(ProtocolConstants.FIELD_WALK_AR_ACTIVE, false),
                        walkArRelativeBearing = json.optDouble(ProtocolConstants.FIELD_WALK_AR_REL, 0.0).toFloat(),
                        // v4.0: 차량 중앙 AR 안내 — 모드·차선변경 방향·회전 상대 각도
                        driveArActive = json.optBoolean(ProtocolConstants.FIELD_DRIVE_AR_ACTIVE, false),
                        driveArMode = json.optString(ProtocolConstants.FIELD_DRIVE_AR_MODE, ""),
                        driveArLaneDir = json.optInt(ProtocolConstants.FIELD_DRIVE_AR_LANE_DIR, 0),
                        driveArRelativeBearing = json.optDouble(ProtocolConstants.FIELD_DRIVE_AR_REL, 0.0).toFloat(),
                        // v4.0: 코너 카메라 보조 AR 보정 각도
                        cameraAssistOffsetDeg = json.optDouble(ProtocolConstants.FIELD_CAMERA_ASSIST_OFFSET, 0.0).toFloat(),
                        // v4.1: 교차로 통과 후 카메라 차선폭·중심 보정 (기본 1.0·0.0)
                        laneWidthScale = json.optDouble(ProtocolConstants.FIELD_LANE_WIDTH_SCALE, 1.0).toFloat(),
                        laneCenterOffset = json.optDouble(ProtocolConstants.FIELD_LANE_CENTER_OFFSET, 0.0).toFloat(),
                        // v4.2: AR 애니메이션 스위치 — 없으면 기본 true
                        arAnimationEnabled = json.optBoolean(ProtocolConstants.FIELD_AR_ANIMATION, true),
                        // v4.3: 필요할 때만 차량 AR 켜기 · 카메라 보조 AR 스위치 — 없으면 기본 false
                        arTurnOnlyEnabled = json.optBoolean(ProtocolConstants.FIELD_AR_TURN_ONLY, false),
                        cameraAssistEnabled = json.optBoolean(ProtocolConstants.FIELD_CAMERA_ASSIST_ENABLED, false),
                        // v5.0: 실시간 신호등 · 자동 확대 강도 · 급커브/사고다발 주의 배지 — 없으면 기본값
                        signalState = json.optString(ProtocolConstants.FIELD_SIGNAL_STATE, ""),
                        signalRemainSec = json.optInt(ProtocolConstants.FIELD_SIGNAL_REMAIN, -1),
                        signalLabel = json.optString(ProtocolConstants.FIELD_SIGNAL_LABEL, ""),
                        dynamicZoom = json.optDouble(ProtocolConstants.FIELD_DYNAMIC_ZOOM, 0.0).toFloat(),
                        cautionKind = json.optString(ProtocolConstants.FIELD_CAUTION_KIND, ""),
                        cautionText = json.optString(ProtocolConstants.FIELD_CAUTION_TEXT, ""),
                        cautionDistM = json.optInt(ProtocolConstants.FIELD_CAUTION_DIST, -1),
                        // v5.0: 확장 안내 스위치 — 없으면 기본 true
                        v5ExtrasEnabled = json.optBoolean(ProtocolConstants.FIELD_V5_EXTRAS, true),
                        // v5.2: 교차로 안내 방향 · 사용자 도로 알림 · 신호 추정 여부/출처
                        stateManeuver = json.optString(ProtocolConstants.FIELD_STATE_MANEUVER, ""),
                        // v6.1 N-03: 탄력 게이트 전 원래 방향(차선 강조·요약 전용)
                        rawManeuver = json.optString(ProtocolConstants.FIELD_RAW_MANEUVER, ""),
                        arDirectionOverride = json.optString(ProtocolConstants.FIELD_AR_DIRECTION_OVERRIDE, ""),
                        roadAlertKind = json.optString(ProtocolConstants.FIELD_ROAD_ALERT_KIND, ""),
                        roadAlertText = json.optString(ProtocolConstants.FIELD_ROAD_ALERT_TEXT, ""),
                        roadAlertDistM = json.optInt(ProtocolConstants.FIELD_ROAD_ALERT_DIST, -1),
                        phoneBatteryPct = json.optInt(ProtocolConstants.FIELD_PHONE_BATTERY, -1),
                        signalEstimated = json.optBoolean(ProtocolConstants.FIELD_SIGNAL_ESTIMATED, false),
                        signalSource = json.optString(ProtocolConstants.FIELD_SIGNAL_SOURCE, ""),
                        // v5.3: 대중교통 승차 안내 · 고속도로·IC/JC 안내 한 줄 — 없으면 빈 문자열
                        transitBoardText = json.optString(ProtocolConstants.FIELD_TRANSIT_BOARD, ""),
                        highwayGuide = json.optString(ProtocolConstants.FIELD_HIGHWAY_GUIDE, ""),
                        highwayGuideKind = json.optString(ProtocolConstants.FIELD_HIGHWAY_GUIDE_KIND, ""),
                        highwayGuideSide = json.optString(ProtocolConstants.FIELD_HIGHWAY_GUIDE_SIDE, ""),
                        // v5.4: 순정 내비 알림 연동 — 없으면 기본값(false·빈 문자열)
                        mirrorMode = json.optBoolean(ProtocolConstants.FIELD_MIRROR_MODE, false),
                        mirrorSource = json.optString(ProtocolConstants.FIELD_MIRROR_SOURCE, ""),
                        mirrorEtaText = json.optString(ProtocolConstants.FIELD_MIRROR_ETA_TEXT, ""),
                        mirrorRemainText = json.optString(ProtocolConstants.FIELD_MIRROR_REMAIN_TEXT, ""),
                        mirrorLaneHint = json.optString(ProtocolConstants.FIELD_MIRROR_LANE_HINT, ""),
                        mirrorLaneCodes = json.optString(ProtocolConstants.FIELD_MIRROR_LANE_CODES, ""),
                        mirrorChipText = json.optString(ProtocolConstants.FIELD_MIRROR_CHIP_TEXT, ""),
                        mirrorChipKind = json.optString(ProtocolConstants.FIELD_MIRROR_CHIP_KIND, ""),
                        mirrorMiniMap = json.optBoolean(ProtocolConstants.FIELD_MIRROR_MINI_MAP, true),
                        mirrorBoxKind = json.optString(ProtocolConstants.FIELD_MIRROR_BOX_KIND, ""),
                        mirrorBoxVariant = json.optString(ProtocolConstants.FIELD_MIRROR_BOX_VARIANT, ""),
                        mirrorBoxTitle = json.optString(ProtocolConstants.FIELD_MIRROR_BOX_TITLE, ""),
                        mirrorBoxSubtitle = json.optString(ProtocolConstants.FIELD_MIRROR_BOX_SUBTITLE, ""),
                        mirrorBoxLaneHint = json.optString(ProtocolConstants.FIELD_MIRROR_BOX_LANE_HINT, ""),
                        mirrorBoxLaneCodes = json.optString(ProtocolConstants.FIELD_MIRROR_BOX_LANE_CODES, ""),
                        mirrorBoxDistM = json.optInt(ProtocolConstants.FIELD_MIRROR_BOX_DIST, -1),
                        autoExitText = json.optString(ProtocolConstants.FIELD_AUTO_EXIT_TEXT, ""),
                        autoExitNow = json.optBoolean(ProtocolConstants.FIELD_AUTO_EXIT_NOW, false),
                        // v6.3: 경로·안내 세대 번호 · 도착 완료 요약 · 내릴 역 알림
                        guideSeq = json.optInt(ProtocolConstants.FIELD_GUIDE_SEQ, 0),
                        guideActive = json.optBoolean(ProtocolConstants.FIELD_GUIDE_ACTIVE, false),
                        arrivalSummary = json.optString(ProtocolConstants.FIELD_ARRIVAL_SUMMARY, ""),
                        arrivalEco = json.optString(ProtocolConstants.FIELD_ARRIVAL_ECO, ""),
                        alightAlert = json.optString(ProtocolConstants.FIELD_ALIGHT_ALERT, ""),
                        mobileCameraNotice = json.optBoolean(ProtocolConstants.FIELD_MOBILE_CAMERA_NOTICE, false),
                        tollFareSource = json.optString(ProtocolConstants.FIELD_TOLL_FARE_SOURCE, ""),
                        highwayAheads = json.optString(ProtocolConstants.FIELD_HIGHWAY_AHEADS, ""),
                        // v0.69 (6)(8): 현재 위치/도로명 표시 · 출발/도착 상세와 건물 외곽선 (없으면 빈 문자열)
                        locationLabel = json.optString(ProtocolConstants.FIELD_LOCATION_LABEL, ""),
                        originDetail = json.optString(ProtocolConstants.FIELD_ORIGIN_DETAIL, ""),
                        destDetail = json.optString(ProtocolConstants.FIELD_DEST_DETAIL, ""),
                        originOutline = json.optString(ProtocolConstants.FIELD_ORIGIN_OUTLINE, ""),
                        destOutline = json.optString(ProtocolConstants.FIELD_DEST_OUTLINE, ""),
                        // v0.70 (휴게소-01)
                        restAreaName = json.optString(ProtocolConstants.FIELD_REST_AREA_NAME, ""),
                        restAreaDistM = json.optInt(ProtocolConstants.FIELD_REST_AREA_DIST, -1),
                        restAreaText = json.optString(ProtocolConstants.FIELD_REST_AREA_TEXT, ""),
                        // v0.71 (SIGN-01 / EYE-01)
                        signBoard = json.optString(ProtocolConstants.FIELD_SIGN_BOARD, ""),
                        eyeMode = json.optInt(ProtocolConstants.FIELD_EYE_MODE, 0),
                        eyeBadge = json.optString(ProtocolConstants.FIELD_EYE_BADGE, "")
                    )
                )
                ProtocolConstants.MessageType.ROUTE -> {
                    val wpArray = json.getJSONArray(ProtocolConstants.FIELD_WAYPOINTS)
                    val waypoints = (0 until wpArray.length()).map { i ->
                        val wp = wpArray.getJSONObject(i)
                        Waypoint(
                            wp.getDouble(ProtocolConstants.FIELD_LATITUDE),
                            wp.getDouble(ProtocolConstants.FIELD_LONGITUDE)
                        )
                    }
                    ParsedMessage.Route(
                        RouteMessage(
                            waypoints = waypoints,
                            totalDistance = json.getDouble(ProtocolConstants.FIELD_DISTANCE),
                            totalDuration = json.getDouble(ProtocolConstants.FIELD_DURATION),
                            mode = json.optString(ProtocolConstants.FIELD_MODE, "driving"),
                            // v3.8: 도보 구간 범위 — 없으면 빈 문자열
                            walkRanges = json.optString(ProtocolConstants.FIELD_WALK_RANGES, ""),
                            // v5.9 (8): 실시간 교통 혼잡 구간 — 없으면 빈 문자열
                            trafficRanges = json.optString(ProtocolConstants.FIELD_TRAFFIC_RANGES, "")
                        )
                    )
                }
                ProtocolConstants.MessageType.STEP -> ParsedMessage.Step(
                    StepMessage(
                        instruction = json.getString(ProtocolConstants.FIELD_INSTRUCTION),
                        maneuver = json.getString(ProtocolConstants.FIELD_MANEUVER),
                        distance = json.getDouble(ProtocolConstants.FIELD_STEP_DISTANCE),
                        transitType = json.optString(ProtocolConstants.FIELD_TRANSIT_TYPE, ""),
                        transitLine = json.optString(ProtocolConstants.FIELD_TRANSIT_LINE, ""),
                        boardStop = json.optString(ProtocolConstants.FIELD_BOARD_STOP, ""),
                        alightStop = json.optString(ProtocolConstants.FIELD_ALIGHT_STOP, ""),
                        stopCount = json.optInt(ProtocolConstants.FIELD_STOP_COUNT, 0),
                        departTime = json.optString(ProtocolConstants.FIELD_DEPART_TIME, ""),
                        arriveTime = json.optString(ProtocolConstants.FIELD_ARRIVE_TIME, ""),
                        realtime = json.optString(ProtocolConstants.FIELD_REALTIME, ""),
                        landmark = json.optString(ProtocolConstants.FIELD_LANDMARK, ""),
                        lanes = json.readLanes(),
                        nextManeuver = json.optString(ProtocolConstants.FIELD_NEXT_MANEUVER, ""),
                        nextInstruction = json.optString(ProtocolConstants.FIELD_NEXT_INSTRUCTION, ""),
                        nextLandmark = json.optString(ProtocolConstants.FIELD_NEXT_LANDMARK, ""),
                        cameraIsMobile = json.optBoolean(ProtocolConstants.FIELD_CAMERA_MOBILE, false)
                    )
                )
                ProtocolConstants.MessageType.NOTIFICATION -> ParsedMessage.Notification(
                    NotificationMessage(
                        title = json.optString(ProtocolConstants.FIELD_TITLE, null),
                        text = json.optString(ProtocolConstants.FIELD_TEXT, null),
                        packageName = json.optString(ProtocolConstants.FIELD_PACKAGE_NAME, null),
                        timeMs = json.getLong(ProtocolConstants.FIELD_TIME_MS)
                    )
                )
                ProtocolConstants.MessageType.SETTINGS -> ParsedMessage.Settings(
                    SettingsMessage(
                        ttsEnabled = json.optBoolean(ProtocolConstants.FIELD_TTS_ENABLED, false),
                        useImperial = json.optBoolean(ProtocolConstants.FIELD_USE_IMPERIAL, false),
                        useMiniMap = json.optBoolean(ProtocolConstants.FIELD_USE_MINI_MAP, false),
                        miniMapStyle = json.optString(ProtocolConstants.FIELD_MINI_MAP_STYLE, "strip"),
                        streamNotifications = json.optBoolean(ProtocolConstants.FIELD_STREAM_NOTIFICATIONS, true),
                        showUpcomingSteps = json.optBoolean(ProtocolConstants.FIELD_SHOW_UPCOMING_STEPS, false),
                        showTurnAlert = json.optBoolean(ProtocolConstants.FIELD_SHOW_TURN_ALERT, false),
                        tileCacheSizeMb = json.optInt(ProtocolConstants.FIELD_TILE_CACHE_SIZE_MB, 100),
                        showSpeed = json.optBoolean(ProtocolConstants.FIELD_SHOW_SPEED, true),
                        showSpeedLimit = json.optBoolean(ProtocolConstants.FIELD_SHOW_SPEED_LIMIT, true),
                        travelMode = json.optString(ProtocolConstants.FIELD_TRAVEL_MODE, "driving"),
                        overspeedAlert = json.optBoolean(ProtocolConstants.FIELD_OVERSPEED_ALERT, true),
                        overspeedChimeOnly = json.optBoolean(ProtocolConstants.FIELD_OVERSPEED_CHIME_ONLY, true),
                        mapStyle = json.optString(ProtocolConstants.FIELD_MAP_STYLE, "road"),
                        overspeedToleranceKmh = json.optInt(ProtocolConstants.FIELD_OVERSPEED_TOLERANCE, 3),
                        hudOffsetX = json.optInt(ProtocolConstants.FIELD_HUD_OFFSET_X, 0),
                        walkArArrow = json.optBoolean(ProtocolConstants.FIELD_WALK_AR_ARROW, true),
                        driveArArrow = json.optBoolean(ProtocolConstants.FIELD_DRIVE_AR_ARROW, true),
                        arTurnOnlyEnabled = json.optBoolean(ProtocolConstants.FIELD_AR_TURN_ONLY, false),
                        cameraAssistEnabled = json.optBoolean(ProtocolConstants.FIELD_CAMERA_ASSIST_ENABLED, false),
                        glassesStandby = json.optBoolean(ProtocolConstants.FIELD_GLASSES_STANDBY, true),
                        phoneTtsActive = json.optBoolean(ProtocolConstants.FIELD_PHONE_TTS_ACTIVE, true),
                        // v6.3: 안경 밝기 자동 커브 · 지하철 HUD 글자/음성
                        brightnessAuto = json.optBoolean(ProtocolConstants.FIELD_BRIGHTNESS_AUTO, true),
                        brightnessStrength = json.optDouble(ProtocolConstants.FIELD_BRIGHTNESS_STRENGTH, 1.0).toFloat(),
                        subwayTextBig = json.optBoolean(ProtocolConstants.FIELD_SUBWAY_TEXT_BIG, false),
                        subwayVoice = json.optBoolean(ProtocolConstants.FIELD_SUBWAY_VOICE, true)
                    )
                )
                ProtocolConstants.MessageType.RESYNC -> ParsedMessage.Resync()
                ProtocolConstants.MessageType.HELLO_ACK -> ParsedMessage.HelloAck(
                    json.optInt(ProtocolConstants.FIELD_HELLO_PROTOCOL, ProtocolConstants.HELLO_PROTOCOL_VERSION)
                )
                ProtocolConstants.MessageType.WIFI_CREDS -> ParsedMessage.WifiCreds(
                    WifiCredsMessage(
                        ssid = json.optString(ProtocolConstants.FIELD_WIFI_SSID, ""),
                        passphrase = json.optString(ProtocolConstants.FIELD_WIFI_PASS, ""),
                        enabled = json.optBoolean(ProtocolConstants.FIELD_WIFI_ENABLED, false)
                    )
                )
                ProtocolConstants.MessageType.TILE_REQ -> ParsedMessage.TileReq(
                    TileRequestMessage(
                        id = json.getString(ProtocolConstants.FIELD_TILE_ID),
                        z = json.getInt(ProtocolConstants.FIELD_TILE_Z),
                        x = json.getInt(ProtocolConstants.FIELD_TILE_X),
                        y = json.getInt(ProtocolConstants.FIELD_TILE_Y)
                    )
                )
                ProtocolConstants.MessageType.TILE_RESP -> ParsedMessage.TileResp(
                    TileResponseMessage(
                        id = json.getString(ProtocolConstants.FIELD_TILE_ID),
                        data = json.optString(ProtocolConstants.FIELD_TILE_DATA, null).takeIf { it?.isNotEmpty() == true }
                    )
                )
                ProtocolConstants.MessageType.APK_START -> ParsedMessage.ApkStart(
                    ApkStartMessage(
                        totalSize = json.getLong(ProtocolConstants.FIELD_APK_SIZE),
                        totalChunks = json.getInt(ProtocolConstants.FIELD_APK_CHUNKS),
                        versionCode = json.optInt(ProtocolConstants.FIELD_APK_VERSION_CODE, 0),
                        versionName = json.optString(ProtocolConstants.FIELD_APK_VERSION_NAME, ""),
                        sha256 = json.optString(ProtocolConstants.FIELD_APK_SHA256, "")
                    )
                )
                ProtocolConstants.MessageType.APK_CHUNK -> ParsedMessage.ApkChunk(
                    ApkChunkMessage(
                        index = json.getInt(ProtocolConstants.FIELD_APK_INDEX),
                        data = json.getString(ProtocolConstants.FIELD_TILE_DATA)
                    )
                )
                ProtocolConstants.MessageType.APK_END -> ParsedMessage.ApkEnd(
                    ApkEndMessage(
                        totalChunks = json.optInt(ProtocolConstants.FIELD_APK_CHUNKS, 0),
                        sha256 = json.optString(ProtocolConstants.FIELD_APK_SHA256, "")
                    )
                )
                ProtocolConstants.MessageType.VERSION_INFO -> ParsedMessage.VersionInfo(
                    GlassesVersionMessage(
                        versionCode = json.optInt(ProtocolConstants.FIELD_APK_VERSION_CODE, 0),
                        versionName = json.optString(ProtocolConstants.FIELD_APK_VERSION_NAME, "")
                    )
                )
                ProtocolConstants.MessageType.APK_RESULT -> ParsedMessage.ApkResult(
                    ApkResultMessage(
                        ok = json.optBoolean(ProtocolConstants.FIELD_APK_OK, false),
                        message = json.optString(ProtocolConstants.FIELD_APK_MESSAGE, "")
                    )
                )
                ProtocolConstants.MessageType.STEPS_LIST -> {
                    val stepsArr = json.getJSONArray(ProtocolConstants.FIELD_STEPS)
                    val steps = (0 until stepsArr.length()).map { i ->
                        val s = stepsArr.getJSONObject(i)
                        StepInfo(
                            instruction = s.getString(ProtocolConstants.FIELD_INSTRUCTION),
                            maneuver = s.getString(ProtocolConstants.FIELD_MANEUVER),
                            distance = s.getDouble(ProtocolConstants.FIELD_STEP_DISTANCE),
                            transitType = s.optString(ProtocolConstants.FIELD_TRANSIT_TYPE, ""),
                            transitLine = s.optString(ProtocolConstants.FIELD_TRANSIT_LINE, ""),
                            boardStop = s.optString(ProtocolConstants.FIELD_BOARD_STOP, ""),
                            alightStop = s.optString(ProtocolConstants.FIELD_ALIGHT_STOP, ""),
                            stopCount = s.optInt(ProtocolConstants.FIELD_STOP_COUNT, 0),
                            departTime = s.optString(ProtocolConstants.FIELD_DEPART_TIME, ""),
                            arriveTime = s.optString(ProtocolConstants.FIELD_ARRIVE_TIME, ""),
                            realtime = s.optString(ProtocolConstants.FIELD_REALTIME, ""),
                            landmark = s.optString(ProtocolConstants.FIELD_LANDMARK, ""),
                            lanes = s.readLanes()
                        )
                    }
                    ParsedMessage.StepsList(StepsListMessage(
                        steps = steps,
                        currentIndex = json.getInt(ProtocolConstants.FIELD_CURRENT_INDEX)
                    ))
                }
                ProtocolConstants.MessageType.VOICE_START -> ParsedMessage.VoiceStart(VoiceActionMessage("retry"))
                ProtocolConstants.MessageType.VOICE_ACTION -> ParsedMessage.VoiceAction(
                    VoiceActionMessage(
                        action = json.optString(ProtocolConstants.FIELD_VOICE_ACTION, ""),
                        mode = json.optString(ProtocolConstants.FIELD_VOICE_MODE, "")
                    )
                )
                ProtocolConstants.MessageType.VOICE_PROMPT -> ParsedMessage.VoicePrompt(
                    VoicePromptMessage(
                        state = json.optString(ProtocolConstants.FIELD_VOICE_STATE, "idle"),
                        destination = json.optString(ProtocolConstants.FIELD_VOICE_DEST, ""),
                        mode = json.optString(ProtocolConstants.FIELD_VOICE_MODE, "driving"),
                        message = json.optString(ProtocolConstants.FIELD_VOICE_MSG, "")
                    )
                )
                ProtocolConstants.MessageType.SUMMARY -> {
                    val arr = json.optJSONArray(ProtocolConstants.FIELD_SUMMARY_POINTS) ?: JSONArray()
                    val points = (0 until arr.length()).map { i ->
                        val p = arr.getJSONObject(i)
                        SummaryPoint(
                            kind = p.optString(ProtocolConstants.FIELD_SUMMARY_KIND, ""),
                            title = p.optString(ProtocolConstants.FIELD_SUMMARY_TITLE, ""),
                            detail = p.optString(ProtocolConstants.FIELD_SUMMARY_DETAIL, ""),
                            distance = p.optDouble(ProtocolConstants.FIELD_SUMMARY_DIST, 0.0)
                        )
                    }
                    ParsedMessage.Summary(
                        SummaryMessage(
                            points = points,
                            mode = json.optString(ProtocolConstants.FIELD_MODE, "driving"),
                            totalDistance = json.optDouble(ProtocolConstants.FIELD_DISTANCE, 0.0),
                            totalDuration = json.optDouble(ProtocolConstants.FIELD_DURATION, 0.0),
                            chain = json.optString(ProtocolConstants.FIELD_SUMMARY_CHAIN, ""),
                            fareWon = json.optInt(ProtocolConstants.FIELD_SUMMARY_FARE, 0)
                        )
                    )
                }
                ProtocolConstants.MessageType.LANDMARKS -> {
                    val arr = json.optJSONArray(ProtocolConstants.FIELD_LANDMARKS) ?: JSONArray()
                    val items = (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        val name = o.optString(ProtocolConstants.FIELD_LM_NAME, "")
                        if (name.isBlank()) return@mapNotNull null
                        LandmarkItem(
                            lat = o.optDouble(ProtocolConstants.FIELD_LATITUDE, 0.0),
                            lng = o.optDouble(ProtocolConstants.FIELD_LONGITUDE, 0.0),
                            name = name,
                            kind = o.optString(ProtocolConstants.FIELD_LM_KIND, "")
                        )
                    }
                    ParsedMessage.Landmarks(LandmarksMessage(items))
                }
                ProtocolConstants.MessageType.FUEL_PRICES -> {
                    val arr = json.optJSONArray(ProtocolConstants.FIELD_FUEL_ITEMS) ?: JSONArray()
                    val items = (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        val name = o.optString(ProtocolConstants.FIELD_FUEL_NAME, "")
                        if (name.isBlank()) return@mapNotNull null
                        FuelStationItem(
                            lat = o.optDouble(ProtocolConstants.FIELD_LATITUDE, 0.0),
                            lng = o.optDouble(ProtocolConstants.FIELD_LONGITUDE, 0.0),
                            name = name,
                            kind = o.optString(ProtocolConstants.FIELD_FUEL_KIND, "gasoline"),
                            priceWon = o.optInt(ProtocolConstants.FIELD_FUEL_PRICE, 0),
                            isCheapest = o.optBoolean(ProtocolConstants.FIELD_FUEL_CHEAPEST, false),
                            distanceM = o.optInt(ProtocolConstants.FIELD_FUEL_DIST, 0)
                        )
                    }
                    ParsedMessage.FuelPrices(
                        FuelPricesMessage(items, json.optString(ProtocolConstants.FIELD_FUEL_KIND, "gasoline"))
                    )
                }
                ProtocolConstants.MessageType.HUD_ACTION -> ParsedMessage.HudAction(
                    HudActionMessage(
                        action = json.optString(ProtocolConstants.FIELD_HUD_ACTION, ""),
                        value = json.optInt(ProtocolConstants.FIELD_HUD_ACTION_VALUE, 0),
                        text = json.optString(ProtocolConstants.FIELD_HUD_ACTION_TEXT, "")
                    )
                )
                ProtocolConstants.MessageType.GLASSES_STATUS -> ParsedMessage.GlassesStatus(
                    GlassesStatusMessage(
                        batteryPct = json.optInt(ProtocolConstants.FIELD_GLASSES_BATTERY, -1)
                    )
                )
                else -> ParsedMessage.Unknown(line)
            }
        } catch (e: Exception) {
            ParsedMessage.Unknown(line)
        }
    }
}
