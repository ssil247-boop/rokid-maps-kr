package com.rokid.hud.shared

import com.rokid.hud.shared.guide.AdminRegionRenamePolicy
import com.rokid.hud.shared.guide.BtGlassesPriorityPolicy
import com.rokid.hud.shared.guide.ConfusingForkPolicy
import com.rokid.hud.shared.guide.SignBoardPolicy
import com.rokid.hud.shared.guide.TripleRoadSignPolicy
import com.rokid.hud.shared.guide.TurnDirectionLabelPolicy
import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.92 (versionCode 98) 공용 정책 회귀 테스트.
 *  - #3 AdminRegionRenamePolicy(인천 4구·전남광주통합특별시·화성 4구·안양 명학/병목안동·2023~24 개편분·타 지역 동명 구 미변환)
 *    · 인근 랜드마크 우선(chooseDirectionName 단일 선택)
 *  - #2 헷갈리는 길 2단 `이어서 ○○` 표 · 연속 음성 예고(CHAIN_MAX_GAP_M)
 *  - #1 차량 BT 연결 시 안경 우선 정책
 *  - StateMessage.nextTurnInstruction 프로토콜 왕복
 */
class V092PoliciesTest {

    // ── #3 행정구역·명칭 현행화 ─────────────────────────────────────────────

    @Test
    fun `V092_3 인천 4개 구 - 서구 남부 서해구 북부 검단구 동구 제물포구 중구 내륙 제물포구 영종 영종구`() {
        // 아라뱃길 남부(효성동·가정동 일대) → 서해구
        assertEquals("서해구청", AdminRegionRenamePolicy.rename("서구청", 37.530, 126.700))
        assertEquals("인천 서해구", AdminRegionRenamePolicy.rename("인천 서구", 37.530, 126.700))
        // 아라뱃길 북부(검단) → 검단구
        assertEquals("검단구청", AdminRegionRenamePolicy.rename("서구청", 37.600, 126.700))
        assertEquals("인천 검단구", AdminRegionRenamePolicy.rename("인천 서구", 37.600, 126.700))
        // 인천 동구 → 제물포구
        assertEquals("제물포구청", AdminRegionRenamePolicy.rename("동구청", 37.474, 126.640))
        // 인천 중구 내륙 → 제물포구, 영종도 → 영종구
        assertEquals("제물포구청", AdminRegionRenamePolicy.rename("중구청", 37.475, 126.630))
        assertEquals("영종구청", AdminRegionRenamePolicy.rename("중구청", 37.493, 126.557))
        assertEquals("인천 영종구", AdminRegionRenamePolicy.rename("인천 중구", 37.493, 126.557))
        // "서구청"은 "서해구청"으로, 이미 현행이면 그대로
        assertEquals("서해구청", AdminRegionRenamePolicy.rename("서해구청", 37.530, 126.700))
        assertEquals("검단구청", AdminRegionRenamePolicy.rename("검단구청", 37.600, 126.700))
    }

    @Test
    fun `V092_3 타 지역 동명 구는 바꾸지 않는다 - 대전 광주 대구 부산의 서구 동구 중구 보존`() {
        // 대전 서구청
        assertEquals("대전 서구청", AdminRegionRenamePolicy.rename("대전 서구청", 36.351, 127.384, "대전광역시"))
        // 광주 서구청 — 시도명만 전남광주통합특별시로 현행화, 구는 그대로
        assertEquals("전남광주통합특별시 서구청", AdminRegionRenamePolicy.rename("광주광역시 서구청", 35.152, 126.888))
        // 부산 동구청 · 대구 중구청
        assertEquals("동구청", AdminRegionRenamePolicy.rename("동구청", 35.129, 129.045, "부산광역시"))
        assertEquals("중구청", AdminRegionRenamePolicy.rename("중구청", 35.869, 128.596, "대구광역시"))
        // 좌표·시도 없이도 타 지역명 "강동구청"(서울)은 건드리지 않는다
        assertEquals("강동구청", AdminRegionRenamePolicy.rename("강동구청", 37.530, 127.120, "서울특별시"))
        // 인천 문맥이 아니면 서구·동구·중구는 그대로
        assertEquals("서구청", AdminRegionRenamePolicy.rename("서구청"))
        assertEquals("동구청", AdminRegionRenamePolicy.rename("동구청"))
        assertEquals("중구청", AdminRegionRenamePolicy.rename("중구청"))
    }

    @Test
    fun `V092_3 전남광주통합특별시·전북·강원·군위·안양 행정동 현행화`() {
        assertEquals("전남광주통합특별시", AdminRegionRenamePolicy.rename("광주광역시", 35.16, 126.85))
        assertEquals("전남광주통합특별시 목포시", AdminRegionRenamePolicy.rename("전라남도 목포시", 34.81, 126.39))
        assertEquals("전북특별자치도 전주시", AdminRegionRenamePolicy.rename("전라북도 전주시", 35.82, 127.15))
        assertEquals("강원특별자치도 춘천시", AdminRegionRenamePolicy.rename("강원도 춘천시", 37.88, 127.73))
        assertEquals("대구 군위군", AdminRegionRenamePolicy.rename("군위군", 36.17, 128.69))
        // 이미 대구 군위군 이면 중복 접두 금지
        assertEquals("대구 군위군", AdminRegionRenamePolicy.rename("대구 군위군", 36.17, 128.69))
        // 안양8동·안양9동 → 명학동·병목안동
        assertEquals("명학동", AdminRegionRenamePolicy.rename("안양8동", 37.39, 126.95))
        assertEquals("병목안동", AdminRegionRenamePolicy.rename("안양9동", 37.39, 126.95))
    }

    @Test
    fun `V092_3 화성시 4개 구 - 좌표 구역으로 만세 효행 병점 동탄구 변환`() {
        // 동탄(동쪽)
        assertEquals("화성시 동탄구", AdminRegionRenamePolicy.rename("화성시", 37.205, 127.100))
        assertEquals("동탄구", AdminRegionRenamePolicy.hwaseongDistrictOf(37.205, 127.100))
        // 병점(동탄 서쪽)
        assertEquals("화성시 병점구", AdminRegionRenamePolicy.rename("화성시", 37.210, 126.990))
        assertEquals("병점구", AdminRegionRenamePolicy.hwaseongDistrictOf(37.210, 126.990))
        // 북부(봉담·비봉 등) → 효행구
        assertEquals("화성시 효행구", AdminRegionRenamePolicy.rename("화성시", 37.220, 126.860))
        assertEquals("효행구", AdminRegionRenamePolicy.hwaseongDistrictOf(37.220, 126.860))
        // 남서부(남양·향남 등) → 만세구
        assertEquals("화성시 만세구", AdminRegionRenamePolicy.rename("화성시", 37.080, 126.820))
        assertEquals("만세구", AdminRegionRenamePolicy.hwaseongDistrictOf(37.080, 126.820))
        // 화성시 밖이면 그대로
        assertEquals("화성시", AdminRegionRenamePolicy.rename("화성시", 37.566, 126.978))
        // 화성시청은 시청 이름이라 그대로
        assertEquals("화성시청", AdminRegionRenamePolicy.rename("화성시청", 37.205, 127.100))
    }

    // ── #3 인근 랜드마크 우선 ───────────────────────────────────────────────

    @Test
    fun `V092_3 원거리 서해구청 방면보다 인근 랜드마크를 먼저 고른다`() {
        // 랜드마크가 있으면 안내문의 `서구청 방면` 보다 인근 랜드마크 우선
        val withLm = TurnDirectionLabelPolicy.screenLabel(
            "좌회전 — 서구청 방면", "봉오대로", "효성1동 주민센터", null, 37.530, 126.700
        )
        assertEquals("효성1동 주민센터 방향", withLm)
        assertEquals("효성1동 주민센터 방면", TurnDirectionLabelPolicy.label(
            "좌회전 — 서구청 방면", "봉오대로", "효성1동 주민센터", null, 37.530, 126.700
        ))
        // 랜드마크가 없으면 안내문 방면을 쓰되 행정명칭은 현행화(서구청 → 서해구청)
        assertEquals("서해구청 방향", TurnDirectionLabelPolicy.screenLabel(
            "좌회전 — 서구청 방면", "봉오대로", null, null, 37.530, 126.700
        ))
        // 인천 밖 좌표면 서구청을 바꾸지 않는다
        assertEquals("서구청 방향", TurnDirectionLabelPolicy.screenLabel(
            "좌회전 — 서구청 방면", "봉오대로", null, null, 36.351, 127.384
        ))
        // 기존 우선순위 유지(대시 지점명·도로명·랜드마크 폴백) — v0.96 (#1·#4): 교차로 위치명은 방면 1순위에서 빠지고 도로명이 먼저
        assertEquals("봉오대로", TurnDirectionLabelPolicy.label("가정역 사거리에서 좌회전", "봉오대로"))
        assertEquals("롯데마트 방향", TurnDirectionLabelPolicy.screenLabel("좌회전 — 롯데마트", "봉오대로"))
        // v0.96 (#4): 도로명은 접미 없이 최후 폴백(`봉오대로`) — 화면 `봉오대로 방향`·음성 `봉오대로 방면` 으로 같게 쓰인다
        assertEquals("봉오대로", TurnDirectionLabelPolicy.label("봉오대로 방면으로 우회전", "가정로"))
        assertEquals("삼산경찰서 방향", TurnDirectionLabelPolicy.screenLabel("우회전", "", "삼산경찰서"))
    }

    @Test
    fun `V092_3 문형 표지판 제목도 같은 단일 선택 함수를 쓴다`() {
        // 랜드마크가 있으면 문형 제목도 랜드마크
        val b1 = SignBoardPolicy.build(
            maneuver = "left", instruction = "좌회전 — 서구청 방면", landmark = "효성1동 주민센터",
            roadName = "봉오대로", distM = 180.0, speedKmh = 40.0, lat = 37.530, lng = 126.700
        )
        assertNotNull(b1)
        assertEquals("효성1동 주민센터", b1!!.title)
        // 랜드마크가 없으면 인천 좌표 가드 안에서 서구청 → 서해구청
        val b2 = SignBoardPolicy.build(
            maneuver = "left", instruction = "좌회전 — 서구청 방면",
            roadName = "봉오대로", distM = 180.0, speedKmh = 40.0, lat = 37.530, lng = 126.700
        )
        assertNotNull(b2)
        assertEquals("서해구청", b2!!.title)
        // 다중 방면(·)은 제목/보조로 나뉜다(기존 문형 모양 유지)
        val b3 = SignBoardPolicy.build(
            maneuver = "left", instruction = "좌회전 — 청라·인천공항·영종 방면",
            roadName = "봉오대로", distM = 180.0, speedKmh = 40.0
        )
        assertNotNull(b3)
        assertEquals("청라", b3!!.title)
        assertEquals("인천공항·영종", b3.mine!!.sub1)
    }

    @Test
    fun `V092_3 우측 도로표지판 상자 - IC 출구 이름 우선과 행정명칭 현행화`() {
        // icLabel 이 있으면 방면 라벨보다 우선(지어내지 않고 안내문에서 뽑은 이름만)
        val spec = TripleRoadSignPolicy.build(
            maneuver = "right", distanceText = "180m", dirLabel = "계산국민체육센터 방향",
            roadName = "경인고속도로", fallbackText = "", icLabel = "부평IC"
        )
        assertEquals(listOf("부평IC"), spec.nameLines)
        // icLabel 이 없으면 기존처럼 dirLabel
        val spec2 = TripleRoadSignPolicy.build(
            maneuver = "right", distanceText = "180m", dirLabel = "계산국민체육센터 방향",
            roadName = "경인고속도로", fallbackText = ""
        )
        assertEquals(listOf("계산국민체육센터"), spec2.nameLines)
        // cleanName 도 좌표 가드 안에서 현행화
        assertEquals("서해구청", TripleRoadSignPolicy.cleanName("서구청 방향", 37.530, 126.700))
        assertEquals("서구청", TripleRoadSignPolicy.cleanName("서구청 방향", 36.351, 127.384))
    }

    // ── #2 헷갈리는 길 2단 `이어서 ○○` ─────────────────────────────────────

    @Test
    fun `V092_2 이어서 표지·연속 음성 간격 상한은 300m 이고 기존 연속 분기 도식 150m 는 그대로다`() {
        // 기존 ConfusingForkPolicy.MAX_GAP_M 은 건드리지 않는다
        assertEquals(150.0, ConfusingForkPolicy.MAX_GAP_M, 0.0)
        assertEquals(300.0, ConfusingForkPolicy.CHAIN_MAX_GAP_M, 0.0)
        assertTrue(ConfusingForkPolicy.isChainGap(60.0))
        assertTrue(ConfusingForkPolicy.isChainGap(150.0))
        assertTrue(ConfusingForkPolicy.isChainGap(300.0))
        assertFalse(ConfusingForkPolicy.isChainGap(301.0))
        assertFalse(ConfusingForkPolicy.isChainGap(3.0))
        assertFalse(ConfusingForkPolicy.isChainGap(Double.NaN))
        // 150m 초과 ~ 300m: 연속 분기 도식(detect)은 null 이지만 `이어서` 표지는 살아 있다
        assertEquals(null, ConfusingForkPolicy.detect(
            highway = false, structureKind = "", underpass = "", highwayEntry = "",
            instruction = "부평IC 출구 우회전", firstManeuver = "right",
            secondManeuver = "left", gapM = 220.0,
            secondInstruction = "좌회전 — 계산국민체육센터", highwaySide = ""
        ))
        assertTrue(ConfusingForkPolicy.isChainGap(220.0))
    }

    @Test
    fun `V092_2 다음 기동 이름 - 좌회전 우회전 유턴 직진 회전교차로 진출 합류 진입`() {
        assertEquals("이어서 좌회전", ConfusingForkPolicy.chainNextLabel("left"))
        assertEquals("이어서 우회전", ConfusingForkPolicy.chainNextLabel("right"))
        assertEquals("이어서 유턴", ConfusingForkPolicy.chainNextLabel("uturn"))
        assertEquals("이어서 직진", ConfusingForkPolicy.chainNextLabel("straight"))
        assertEquals("이어서 회전교차로", ConfusingForkPolicy.chainNextLabel("roundabout"))
        // ramp/fork 좌우는 안내문에서만 판독(없으면 지어내지 않는다)
        assertEquals("이어서 우측 진출", ConfusingForkPolicy.chainNextLabel("ramp", "오른쪽 고속도로 출구"))
        assertEquals("이어서 진입", ConfusingForkPolicy.chainNextLabel("ramp"))
        // 도착·출발은 예고하지 않는다
        assertEquals("", ConfusingForkPolicy.chainNextLabel("arrive"))
        assertEquals("", ConfusingForkPolicy.chainNextLabel(""))
        assertEquals("", ConfusingForkPolicy.chainNextLabel(null))
    }

    // ── #1 차량 BT 연결 시 안경 우선 정책 ───────────────────────────────────

    @Test
    fun `V092_1 차량 BT 가 붙어도 안경 SPP 를 끊지 않고 캐시 상태를 다시 보낸다`() {
        assertTrue(BtGlassesPriorityPolicy.shouldProtectSpp(glassesLinked = true))
        assertFalse(BtGlassesPriorityPolicy.shouldProtectSpp(glassesLinked = false))
        assertTrue(BtGlassesPriorityPolicy.shouldResendCachedState(glassesLinked = true))
        assertFalse(BtGlassesPriorityPolicy.shouldResendCachedState(glassesLinked = false))
        assertTrue(BtGlassesPriorityPolicy.isCarBtEvent(android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED))
        assertTrue(BtGlassesPriorityPolicy.isCarBtEvent(android.bluetooth.BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED))
        assertTrue(BtGlassesPriorityPolicy.isCarBtEvent(android.bluetooth.BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED))
        assertFalse(BtGlassesPriorityPolicy.isCarBtEvent("android.intent.action.SCREEN_ON"))
    }

    @Test
    fun `V092_1 안경 연동 중 차량이 붙어도 안경 오디오 우선 - OFF·미연결이면 기존 차량 우선`() {
        // 안경 연동 + 우선 ON + 안경 A2DP → 안경
        assertEquals(
            BtGlassesPriorityPolicy.Route.GLASSES_A2DP,
            BtGlassesPriorityPolicy.audioRoute(true, true, glassesA2dp = true, glassesSco = false, carBtConnected = true)
        )
        // 안경 SCO 연결 → 안경
        assertEquals(
            BtGlassesPriorityPolicy.Route.GLASSES_SCO,
            BtGlassesPriorityPolicy.audioRoute(true, true, glassesA2dp = false, glassesSco = true, carBtConnected = true)
        )
        // 우선 OFF + 차량 연결 → 차량
        assertEquals(
            BtGlassesPriorityPolicy.Route.CAR_BT,
            BtGlassesPriorityPolicy.audioRoute(true, false, glassesA2dp = true, glassesSco = false, carBtConnected = true)
        )
        // 안경 미연결 + 차량 → 차량 폴백
        assertEquals(
            BtGlassesPriorityPolicy.Route.CAR_BT,
            BtGlassesPriorityPolicy.audioRoute(false, true, glassesA2dp = false, glassesSco = false, carBtConnected = true)
        )
        // 안경 미연결 + 차량 없음 → 폰 스피커
        assertEquals(
            BtGlassesPriorityPolicy.Route.PHONE_SPEAKER,
            BtGlassesPriorityPolicy.audioRoute(false, true, glassesA2dp = false, glassesSco = false, carBtConnected = false)
        )
        assertTrue(BtGlassesPriorityPolicy.shouldKeepGlassesAudio(true, true))
        assertFalse(BtGlassesPriorityPolicy.shouldKeepGlassesAudio(true, false))
        // OS 강제 전환(HFP 통화) 한계 분리
        assertTrue(BtGlassesPriorityPolicy.osMayForceCarSco(carBtConnected = true, inCall = true))
        assertFalse(BtGlassesPriorityPolicy.osMayForceCarSco(carBtConnected = true, inCall = false))
        assertTrue(BtGlassesPriorityPolicy.DEFAULT_GLASSES_PRIORITY)
    }

    // ── #2 프로토콜: nextTurnInstruction ───────────────────────────────────

    @Test
    fun `V092_2 StateMessage nextTurnInstruction 이 인코딩·디코딩 왕복에서 보존된다`() {
        val msg = StateMessage(
            latitude = 37.5, longitude = 126.7, bearing = 90f, speed = 8f, accuracy = 5f,
            nextTurnManeuver = "left", nextTurnDistM = 120, nextTurnCaution = true,
            nextTurnInstruction = "좌회전 — 계산국민체육센터"
        )
        val json = ProtocolCodec.encodeState(msg)
        val parsed = ProtocolCodec.decode(json) as ParsedMessage.State
        assertEquals("좌회전 — 계산국민체육센터", parsed.msg.nextTurnInstruction)
        assertEquals("left", parsed.msg.nextTurnManeuver)
        // 없으면 빈 문자열(하위 호환 — 필드 생략)
        val old = StateMessage(latitude = 37.5, longitude = 126.7, bearing = 90f, speed = 8f, accuracy = 5f)
        val oldJson = ProtocolCodec.encodeState(old)
        assertFalse(oldJson.contains("\"ntI\""))
        assertEquals("", (ProtocolCodec.decode(oldJson) as ParsedMessage.State).msg.nextTurnInstruction)
    }
}
