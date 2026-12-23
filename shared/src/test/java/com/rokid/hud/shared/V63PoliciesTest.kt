package com.rokid.hud.shared

import com.rokid.hud.shared.guide.ArrivalSummaryPolicy
import com.rokid.hud.shared.guide.GuideResyncPolicy
import com.rokid.hud.shared.guide.HudBrightnessPolicy
import com.rokid.hud.shared.guide.NearbyRadiusPolicy
import com.rokid.hud.shared.guide.SubwayHudPolicy
import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.SettingsMessage
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v6.3 공용 정책 테스트 — 안경 밝기 주야간 자동 커브 · 도착 완료 요약 · 주변 단계 반경 ·
 * 지하철 HUD · 경로/안내 누락 resync · 프로토콜 신규 필드 왕복.
 */
class V63PoliciesTest {

    // ── 지시 4: 안경 화면 밝기 주야간 자동 커브 ─────────────────────────────
    @Test
    fun `V63_1 일출일몰 계산과 주야간 밝기 커브가 낮은 밝게 밤은 어둡게 한다`() {
        // 겨울(12월 22일경, dayOfYear 356) 인천 부근 일출 ~07:4x, 일몰 ~17:2x
        val winter = HudBrightnessPolicy.sunriseSunsetMinutes(356, 37.52, 126.68)
        assertNotNull(winter)
        val (sr, ss) = winter!!
        assertTrue("겨울 일출 $sr", sr in (7 * 60 + 20)..(8 * 60))
        assertTrue("겨울 일몰 $ss", ss in (17 * 60 + 0)..(17 * 60 + 50))
        // v6.8 C6 최종 지시: 일출 후 = 평소 밝기(1.0), 일출 전·일몰 후 = 최소 밝기 4/10(0.40)
        val day = HudBrightnessPolicy.brightnessFor(12 * 60, sr, ss, inTunnel = false)
        val night = HudBrightnessPolicy.brightnessFor(22 * 60, sr, ss, inTunnel = false)
        assertEquals(1.0f, day, 0.001f)
        assertEquals(0.40f, night, 0.001f)
        assertEquals(HudBrightnessPolicy.MIN_BRIGHTNESS, night, 0.001f)
        assertEquals(4, HudBrightnessPolicy.MIN_BRIGHTNESS_LEVEL)
        assertEquals(4, HudBrightnessPolicy.brightnessLevel(night))
        assertEquals(10, HudBrightnessPolicy.brightnessLevel(day))
        assertTrue(night < day)
        // 일출 시각부터 일몰 시각까지는 평소 밝기, 그 밖은 최소 밝기 4
        assertEquals(1.0f, HudBrightnessPolicy.brightnessFor(sr, sr, ss, false), 0.001f)
        assertEquals(1.0f, HudBrightnessPolicy.brightnessFor(sr + 30, sr, ss, false), 0.001f)
        assertEquals(1.0f, HudBrightnessPolicy.brightnessFor(ss - 1, sr, ss, false), 0.001f)
        assertEquals(0.40f, HudBrightnessPolicy.brightnessFor(ss, sr, ss, false), 0.001f)
        assertEquals(0.40f, HudBrightnessPolicy.brightnessFor(sr - 1, sr, ss, false), 0.001f)
        // 터널은 더 어둡게
        val tunnel = HudBrightnessPolicy.brightnessFor(12 * 60, sr, ss, inTunnel = true)
        assertTrue(tunnel < night + 0.01f)
        // 강도: 최소 밝기 4/10 아래로는 내리지 않는다(클램프)
        val nightStrong = HudBrightnessPolicy.brightnessFor(22 * 60, sr, ss, false, strength = 1.5f)
        val nightWeak = HudBrightnessPolicy.brightnessFor(22 * 60, sr, ss, false, strength = 0.5f)
        assertEquals(0.40f, nightStrong, 0.001f)
        assertEquals(0.40f, nightWeak, 0.001f)
        // 수동 고정이면 밝기를 바꾸지 않는다(-1)
        assertEquals(HudBrightnessPolicy.NO_CHANGE, HudBrightnessPolicy.brightnessFor(22 * 60, sr, ss, false, manualFixed = true), 0.0001f)
        // 주변광 센서: 아주 어두우면 낮에도 최소 밝기(더 어두운 쪽 채택)
        val darkLux = HudBrightnessPolicy.brightnessFor(12 * 60, sr, ss, false, lux = 1.0f)
        assertEquals(0.40f, darkLux, 0.001f)
        // 밝은 주변광이어도 일몰 후에는 최소 밝기 4 유지 (v6.8 최종 지시 — v6.3 밤-낮 커브 동작 폐기)
        val brightLux = HudBrightnessPolicy.brightnessFor(23 * 60, sr, ss, false, lux = 400f)
        assertEquals(0.40f, brightLux, 0.001f)
        assertTrue(HudBrightnessPolicy.textAlphaFor(0.4f) < HudBrightnessPolicy.textAlphaFor(1.0f))
    }

    // ── 지시 2·3②: 도착 완료 화면 요약 ──────────────────────────────────────
    @Test
    fun `V63_2 도착 요약은 모드별 줄과 친환경 한 줄을 만들고 걸음 거리 불일치를 보정한다`() {
        // 도보: 12분 · 664m · 851걸음 · 34kcal (걸음 수 없으면 거리로 추정)
        val walk = ArrivalSummaryPolicy.summaryLine("walking", 12 * 60.0, 664.0)
        assertTrue(walk.startsWith("12분 · 664m · "))
        assertTrue(walk.contains("걸음"))
        assertTrue(walk.contains("kcal"))
        // 걸음·거리 25% 넘게 불일치 → 걸음 기반 거리 우선
        // 948걸음 × 0.78m = 739m, GPS 381m → 94% 차이 → 739m 로
        assertEquals(739.0, ArrivalSummaryPolicy.resolveWalkDistance(381.0, 948), 1.0)
        assertEquals(381.0, ArrivalSummaryPolicy.resolveWalkDistance(381.0, 488), 1.0) // 488걸음×0.78=380.6m 일치
        // kcal·CO₂ 계수: 1000걸음 40kcal, 도보 1km → 170g
        assertEquals(40, ArrivalSummaryPolicy.walkKcal(1000))
        assertEquals(170, ArrivalSummaryPolicy.co2SavedGrams("walking", 1000.0))
        assertEquals(85, ArrivalSummaryPolicy.co2SavedGrams("transit", 1000.0))
        assertEquals(0, ArrivalSummaryPolicy.co2SavedGrams("driving", 5000.0))
        // 친환경 한 줄: 도보·자전거·대중교통만, 차량은 없음
        assertTrue(ArrivalSummaryPolicy.ecoLine("walking", 1000.0).startsWith("자동차 대신 걸어서 CO₂"))
        assertTrue(ArrivalSummaryPolicy.ecoLine("bicycle", 2000.0).contains("자전거로"))
        assertTrue(ArrivalSummaryPolicy.ecoLine("transit", 5000.0).contains("대중교통으로"))
        assertEquals("", ArrivalSummaryPolicy.ecoLine("driving", 5000.0))
        // 차량 요약: 시간·거리 (+연비)
        val drive = ArrivalSummaryPolicy.summaryLine("driving", 12 * 60.0, 5200.0, efficiencyText = "15.2km/L")
        assertEquals("12분 · 5.2km · 15.2km/L", drive)
        // 거리 표기·유지 시간
        assertEquals("664m", ArrivalSummaryPolicy.distanceLabel(664.0))
        assertEquals("1.2km", ArrivalSummaryPolicy.distanceLabel(1234.0))
        assertEquals(30_000L, ArrivalSummaryPolicy.arrivalKeepMs("walking"))
        assertEquals(30_000L, ArrivalSummaryPolicy.arrivalKeepMs("transit"))
        assertEquals(4_000L, ArrivalSummaryPolicy.arrivalKeepMs("driving"))
        // 비현실적 문구 방지: 1분 436m 도보 → 걸음 수에 맞춘 거리
        assertEquals(0, ArrivalSummaryPolicy.estimateSteps(436.0) - 559)
    }

    // ── 지시 5: 주변 목적지 단계별 반경 ─────────────────────────────────────
    @Test
    fun `V63_3 주변 검색은 1km에서 3km 전국으로 확장하고 차량은 3km에서 10km로 넓히며 고유 지명은 바로 전국이다`() {
        assertEquals(listOf<Int?>(1000, 3000, null), NearbyRadiusPolicy.stages("walking"))
        assertEquals(listOf<Int?>(1000, 3000, null), NearbyRadiusPolicy.stages("transit"))
        assertEquals(listOf<Int?>(3000, 10000, null), NearbyRadiusPolicy.stages("driving"))
        assertEquals(listOf<Int?>(3000, 10000, null), NearbyRadiusPolicy.stages("walking", isEv = true))
        // 1km 안에 3곳 이상 → 확장 없음
        val stages = NearbyRadiusPolicy.stages("walking")
        assertEquals(-1, NearbyRadiusPolicy.nextStage(0, 3, stages))
        // 2곳이면 다음 단계(3km), 3km 에서도 2곳이면 전국
        assertEquals(1, NearbyRadiusPolicy.nextStage(0, 2, stages))
        assertEquals(2, NearbyRadiusPolicy.nextStage(1, 2, stages))
        assertEquals(-1, NearbyRadiusPolicy.nextStage(2, 0, stages))
        // 고유 지명 즉시 전국
        assertTrue(NearbyRadiusPolicy.isUniqueLandmark("인천공항"))
        assertTrue(NearbyRadiusPolicy.isUniqueLandmark("강남역"))
        assertFalse(NearbyRadiusPolicy.isUniqueLandmark("카페"))
        // 거리 정렬·표기
        val sorted = NearbyRadiusPolicy.filterAndSort(listOf(1500.0, 80.0, 127.0), 1000) { it }
        assertEquals(listOf(80.0, 127.0), sorted)
        assertEquals("127m", NearbyRadiusPolicy.distanceLabel(127.0))
        assertEquals("1.2km", NearbyRadiusPolicy.distanceLabel(1200.0))
        assertEquals("주변 1km", NearbyRadiusPolicy.stageLabel(1000))
        assertEquals("전국", NearbyRadiusPolicy.stageLabel(null))
    }

    // ── 지시 9: 지하철 탑승 HUD ────────────────────────────────────────────
    @Test
    fun `V63_4 지하철 HUD 는 내리세요 알림과 느린 깜번임과 예상 폴백과 글자 크기를 제공한다`() {
        // 내릴 역 2정거장 전에는 알림 없음, 1정거장 전부터 '내리세요'
        assertEquals("", SubwayHudPolicy.alightAlert(true, 2, "시청역"))
        assertTrue(SubwayHudPolicy.alightAlert(true, 1, "시청역").contains("내리세요"))
        assertTrue(SubwayHudPolicy.alightAlert(true, 0, "시청역").contains("시청역"))
        // 버스는 지하철 전용 알림 대상이 아니다
        assertEquals("", SubwayHudPolicy.alightAlert(false, 0, "시청역"))
        // 깜번임 주기 0.9초(반주기 450ms) — 같은 반주기 안은 같은 상태
        assertTrue(SubwayHudPolicy.blinkOn(1_000L, true))
        assertFalse(SubwayHudPolicy.blinkOn(1_500L, true))
        assertFalse(SubwayHudPolicy.blinkOn(1_000L, false))
        assertEquals(900L, SubwayHudPolicy.BLINK_HALF_PERIOD_MS * 2)
        // 실시간 도착 남은 시간: 3:30 / 미지원은 '예상'
        assertEquals("3:30", SubwayHudPolicy.arrivalLabel(210, realtime = true))
        assertEquals("예상", SubwayHudPolicy.arrivalLabel(210, realtime = false))
        assertEquals("예상", SubwayHudPolicy.arrivalLabel(null, realtime = true))
        // 남은 역 줄
        val line = SubwayHudPolicy.remainingStopsLine(3, 5)
        assertTrue(line.contains("남은 역 3개"))
        assertEquals(3, line.count { it == '●' })
        assertEquals(2, line.count { it == '○' })
        // 환승역
        assertEquals("환승 1호선 · 첫 열차 3:30", SubwayHudPolicy.transferLine("1호선", "3:30"))
        assertEquals("환승 2호선", SubwayHudPolicy.transferLine("2호선", ""))
        // 타는 문·출구는 API 값만(없으면 빈칸 — 추정 금지)
        assertEquals("", SubwayHudPolicy.boardDoorText(null))
        assertEquals("4-2", SubwayHudPolicy.boardDoorText("4-2"))
        assertEquals("", SubwayHudPolicy.exitText(""))
        // 글자 크기
        assertEquals(1.0f, SubwayHudPolicy.textScale(false), 0f)
        assertEquals(1.25f, SubwayHudPolicy.textScale(true), 0f)
        // BT 끊김 시 로컬 예상
        assertEquals(240, SubwayHudPolicy.offlineRemainSec(2))
        assertTrue(SubwayHudPolicy.offlineLabel(2).startsWith("예상"))
    }

    // ── 지시 6·8: 경로·안내 누락 resync ────────────────────────────────────
    @Test
    fun `V63_5 길안내 중인데 경로나 안내가 비면 간격과 횟수 안에서 resync 를 요청한다`() {
        // 정상: 경로도 안내도 있음 → 요청 없음
        assertFalse(GuideResyncPolicy.shouldRequest(true, 5, 100, false, 0, 10_000, 0))
        // 안내만 비었음 → 요청
        assertTrue(GuideResyncPolicy.shouldRequest(true, 5, 100, true, 0, 10_000, 0))
        // 경로만 비었음 → 요청
        assertTrue(GuideResyncPolicy.shouldRequest(true, 5, 0, false, 0, 10_000, 0))
        // 길안내 중이 아니거나 구버전 폰(guideSeq=0) → 요청 없음
        assertFalse(GuideResyncPolicy.shouldRequest(false, 5, 0, true, 0, 10_000, 0))
        assertFalse(GuideResyncPolicy.shouldRequest(true, 0, 0, true, 0, 10_000, 0))
        // 최소 간격 3초
        assertFalse(GuideResyncPolicy.shouldRequest(true, 5, 0, true, 9_000, 10_000, 1))
        assertTrue(GuideResyncPolicy.shouldRequest(true, 5, 0, true, 7_000, 10_000, 1))
        // 최대 5회
        assertFalse(GuideResyncPolicy.shouldRequest(true, 5, 0, true, 0, 10_000, 5))
        assertTrue(GuideResyncPolicy.shouldResetAttempts(100, false))
        assertFalse(GuideResyncPolicy.shouldResetAttempts(0, true))
    }

    // ── 프로토콜 v6.3 왕복 ────────────────────────────────────────────────
    @Test
    fun `V63_6 State 와 Settings 신규 필드와 resync 메시지가 왕복된다`() {
        val state = StateMessage(
            latitude = 37.5, longitude = 126.7, bearing = 10f, speed = 1.2f, accuracy = 8f,
            guideSeq = 7, guideActive = true,
            arrivalSummary = "12분 · 664m · 851걸음 · 34kcal",
            arrivalEco = "자동차 대신 걸어서 CO₂ 113g 줄였어요",
            alightAlert = "내리세요 · 시청역"
        )
        val decoded = ProtocolCodec.decode(ProtocolCodec.encodeState(state)) as ParsedMessage.State
        assertEquals(7, decoded.msg.guideSeq)
        assertTrue(decoded.msg.guideActive)
        assertEquals(state.arrivalSummary, decoded.msg.arrivalSummary)
        assertEquals(state.arrivalEco, decoded.msg.arrivalEco)
        assertEquals("내리세요 · 시청역", decoded.msg.alightAlert)
        // 기본값이면 생략돼도 복원
        val plain = ProtocolCodec.decode(ProtocolCodec.encodeState(StateMessage(37.5, 126.7, 0f, 0f, 5f))) as ParsedMessage.State
        assertEquals(0, plain.msg.guideSeq)
        assertFalse(plain.msg.guideActive)
        assertEquals("", plain.msg.arrivalSummary)

        val settings = SettingsMessage(
            ttsEnabled = true, brightnessAuto = false, brightnessStrength = 1.25f,
            subwayTextBig = true, subwayVoice = false, phoneTtsActive = false
        )
        val s2 = (ProtocolCodec.decode(ProtocolCodec.encodeSettings(settings)) as ParsedMessage.Settings).msg
        assertFalse(s2.brightnessAuto)
        assertEquals(1.25f, s2.brightnessStrength, 0.001f)
        assertTrue(s2.subwayTextBig)
        assertFalse(s2.subwayVoice)
        assertFalse(s2.phoneTtsActive)

        // resync 메시지
        val r = ProtocolCodec.decode(ProtocolCodec.encodeResync())
        assertTrue(r is ParsedMessage.Resync)
    }
}
