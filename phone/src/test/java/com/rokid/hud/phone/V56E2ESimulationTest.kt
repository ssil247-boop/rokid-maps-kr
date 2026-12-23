package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.6 **종합 시나리오 시뮬레이션 (멀티 라운드 E2E)** — 연동 모드 Heading-Up 미니맵 · 교차로/고속도로 분기 박스 ·
 * 도착 후 5초 자동 종료(폰·안경) 한 사이클을 부품 단위로 이어 검증한다.
 *
 *  시나리오 A: 연동 HUD 파이프라인 (overlay → StateMessage → 프로토콜 → 안경 정책 가시성)
 *             직진(박스 0·미니맵 ON) / 교차로 300m(교차로 박스+미니맵) / 고속도로·IC 600m(고속도로 박스+미니맵)
 *  시나리오 B: 스위치 OFF 조합 (미니맵 OFF · 분기 박스 OFF · 보조 차선 OFF) — 각각의 가시성
 *  시나리오 C: 도착 후 자동 종료 — 자체 내비 ON(5초 뒤 1회만) / OFF(0건) / 카운트다운 취소(0건)
 *  시나리오 D: 순정 내비 연동 도착 — `목적지 도착`·`안내 종료` 문구 / 도착 문구 뒤 알림 제거 / ETA 문구는 아님
 *  시나리오 E: v5.5 회귀 — 원스톱·오디오 양보·보조 차선·단속 칩 그대로
 *
 * 각 시나리오는 **라운드 1 → 발견 사항 반영 → 라운드 2(회귀)** 로 두 번 돌린다.
 */
class V56E2ESimulationTest {

    // ── 안경 쪽 정책을 그대로 옮긴 미니 시뮬레이터 (glasses HudRenderPolicy 와 같은 규칙) ──

    private object GlassesSim {
        const val TURN_RANGE = 300
        const val HIGHWAY_RANGE = 1000

        fun boxVisible(mirrorOn: Boolean, kind: String, distM: Int): Boolean {
            if (!mirrorOn) return false
            return when (kind) {
                "junction" -> distM in 0..TURN_RANGE
                "highway" -> distM in 0..HIGHWAY_RANGE
                else -> false
            }
        }

        fun miniMapVisible(mirrorOn: Boolean, miniMapOn: Boolean): Boolean = mirrorOn && miniMapOn

        fun centerEtaLine(eta: String, remain: String): String {
            val e = eta.trim()
            var r = remain.trim()
            if (r.startsWith("남은")) r = r.removePrefix("남은").trim()
            if (r.contains("·")) r = r.substringBefore("·").trim()
            return when {
                e.isNotEmpty() && r.isNotEmpty() -> "$e · $r"
                e.isNotEmpty() -> e
                r.isNotEmpty() -> r
                else -> ""
            }
        }

        fun legacyLaneHintVisible(mirrorOn: Boolean, boxActive: Boolean, maneuver: String, distM: Int, hint: String): Boolean {
            if (!mirrorOn || boxActive) return false
            if (hint.isBlank() || distM !in 0..300) return false
            val m = maneuver.lowercase()
            return listOf("left", "right", "uturn").any { m.contains(it) }
        }
    }

    private fun noti(
        maneuver: String = "",
        distanceM: Int = -1,
        roadName: String = "",
        rawText: String = "",
        eta: String = "도착 19:12",
        remain: String = "남은 38분 · 24.5km",
        source: MirrorNavSource = MirrorNavSource.NAVER
    ) = MirrorNavState(
        source = source, mode = "driving", maneuver = maneuver, distanceM = distanceM,
        roadName = roadName, etaText = eta, remainText = remain, rawText = rawText
    )

    /** 폰 overlay → StateMessage → 프로토콜 왕복 → 안경이 받는 상태. */
    private fun pipeline(
        noti: MirrorNavState,
        miniMapOn: Boolean = true,
        boxOn: Boolean = true,
        laneHintOn: Boolean = true,
        speedMps: Float = 13.9f
    ): StateMessage {
        val over = MirrorNavPolicy.overlay(
            noti = noti,
            db = MirrorNavPolicy.DbFallback(),
            laneHintEnabled = laneHintOn,
            laneHint = if (laneHintOn && MirrorNavPolicy.isTurnForLaneHint(noti.maneuver))
                MirrorNavPolicy.kakaoLaneHint(noti.maneuver) else null,
            speedMps = speedMps,
            miniMapEnabled = miniMapOn,
            junctionBoxEnabled = boxOn
        )
        val msg = StateMessage(
            latitude = 37.4563, longitude = 126.7052, bearing = 0f, speed = speedMps, accuracy = 5f,
            speedLimitKmh = over.speedLimitKmh, distToNextStep = over.distanceM.toDouble(),
            overSpeed = over.overSpeed, stateManeuver = over.maneuver, roadName = over.roadName,
            travelMode = over.travelMode, iconMode = over.iconMode,
            mirrorMode = true, mirrorSource = over.mirrorSource,
            mirrorEtaText = over.mirrorEtaText, mirrorRemainText = over.mirrorRemainText,
            mirrorLaneHint = over.mirrorLaneHint, mirrorLaneCodes = over.mirrorLaneCodes,
            mirrorChipText = over.mirrorChipText, mirrorChipKind = over.mirrorChipKind,
            mirrorMiniMap = over.mirrorMiniMap, mirrorBoxKind = over.mirrorBoxKind,
            mirrorBoxVariant = over.mirrorBoxVariant, mirrorBoxTitle = over.mirrorBoxTitle,
            mirrorBoxSubtitle = over.mirrorBoxSubtitle, mirrorBoxLaneHint = over.mirrorBoxLaneHint,
            mirrorBoxLaneCodes = over.mirrorBoxLaneCodes, mirrorBoxDistM = over.mirrorBoxDistM
        )
        val json = ProtocolCodec.encodeState(msg)
        return (ProtocolCodec.decode(json) as ParsedMessage.State).msg
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 시나리오 A — 직진 / 교차로 300m / 고속도로·IC 600m
    // ═══════════════════════════════════════════════════════════════════════

    private fun scenarioA(round: Int) {
        // ① 직진 400m — 박스 완전 숨김 + 미니맵 ON + 가운데 작은 도착/남은 시간 줄
        val straight = pipeline(noti(maneuver = "straight", distanceM = 400, roadName = "만수로",
            rawText = "만수로 · 직진 · 400m"))
        assertTrue("라운드 $round", straight.mirrorMode)
        assertTrue(straight.mirrorMiniMap)
        assertEquals("", straight.mirrorBoxKind)
        assertEquals(-1, straight.mirrorBoxDistM)
        assertFalse(GlassesSim.boxVisible(true, straight.mirrorBoxKind, straight.mirrorBoxDistM))
        assertTrue(GlassesSim.miniMapVisible(true, straight.mirrorMiniMap))
        assertEquals("도착 19:12 · 38분", GlassesSim.centerEtaLine(straight.mirrorEtaText, straight.mirrorRemainText))

        // ② 교차로 우회전 300m — 교차로 분기 박스 + 보조 차선 4칸 + 미니맵
        val junction = pipeline(noti(maneuver = "right", distanceM = 300, roadName = "만수사거리",
            rawText = "만수사거리 · 우회전 · 300m"))
        assertEquals("junction", junction.mirrorBoxKind)
        assertEquals("right", junction.mirrorBoxVariant)
        assertEquals("만수사거리", junction.mirrorBoxTitle)
        assertEquals("우회전", junction.mirrorBoxSubtitle)
        // v5.7: 차선 수 미확인(기본값)이면 4칸을 지어내지 않고 단순 방향 힌트만
        assertEquals("우회전 → 우측 차선", junction.mirrorBoxLaneHint)
        assertEquals("", junction.mirrorBoxLaneCodes)
        assertEquals(300, junction.mirrorBoxDistM)
        assertTrue(junction.mirrorMiniMap)
        assertTrue(GlassesSim.boxVisible(true, junction.mirrorBoxKind, junction.mirrorBoxDistM))
        // 상세 박스가 뜨면 v5.4 보조 차선 힌트는 겹치지 않게 숨긴다
        assertFalse(GlassesSim.legacyLaneHintVisible(true, true, junction.stateManeuver, junction.mirrorBoxDistM, junction.mirrorLaneHint))

        // ③ 고속도로 진입 600m — 고속도로/IC 분기 박스 + 권장 차선
        val highway = pipeline(noti(maneuver = "highway_enter", distanceM = 600, roadName = "서인천IC",
            rawText = "경인고속도로 진입 · 서인천IC · 서울 방면 · 600m", source = MirrorNavSource.NAVER))
        assertEquals("highway", highway.mirrorBoxKind)
        assertEquals("highway_enter", highway.mirrorBoxVariant)
        assertEquals("경인고속도로 진입", highway.mirrorBoxTitle)
        assertEquals("서인천IC · 서울 방면", highway.mirrorBoxSubtitle)
        assertEquals("우측 진입로 합류", highway.mirrorBoxLaneHint)
        // v5.7: 고속도로 박스도 차선 수 미확인 시 4칸을 지어내지 않는다
        assertEquals("", highway.mirrorBoxLaneCodes)
        assertEquals(600, highway.mirrorBoxDistM)
        assertTrue(GlassesSim.boxVisible(true, highway.mirrorBoxKind, highway.mirrorBoxDistM))

        // ④ IC 출구 800m (티맵 알림)
        val icExit = pipeline(noti(maneuver = "ic_exit", distanceM = 800, roadName = "서인천IC",
            rawText = "서인천IC 출구 · 서울 방면 · 800m", source = MirrorNavSource.TMAP))
        assertEquals("highway", icExit.mirrorBoxKind)
        assertEquals("ic_exit", icExit.mirrorBoxVariant)
        assertEquals("서인천IC 진출", icExit.mirrorBoxTitle)
        assertEquals("우측 차선으로 진출", icExit.mirrorBoxLaneHint)
        assertEquals("tmap", icExit.mirrorSource)

        // ⑤ 범위 밖(교차로 301m · 고속도로 1001m) — 숨김
        val farTurn = pipeline(noti(maneuver = "right", distanceM = 301, roadName = "만수사거리",
            rawText = "만수사거리 우회전 301m"))
        assertEquals("", farTurn.mirrorBoxKind)
        assertFalse(GlassesSim.boxVisible(true, farTurn.mirrorBoxKind, farTurn.mirrorBoxDistM))
        val farHighway = pipeline(noti(maneuver = "highway_enter", distanceM = 1001, roadName = "서인천IC",
            rawText = "경인고속도로 진입 · 서인천IC · 1001m"))
        assertEquals("", farHighway.mirrorBoxKind)
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 시나리오 B — 스위치 OFF 조합
    // ═══════════════════════════════════════════════════════════════════════

    private fun scenarioB(round: Int) {
        val r = noti(maneuver = "right", distanceM = 300, roadName = "만수사거리",
            rawText = "만수사거리 · 우회전 · 300m")
        // 미니맵 OFF — 오른쪽은 v5.4 도착 시각·남은 시간·나침반 그대로
        val noMini = pipeline(r, miniMapOn = false)
        assertFalse(noMini.mirrorMiniMap)
        assertFalse(GlassesSim.miniMapVisible(true, noMini.mirrorMiniMap))
        assertTrue("라운드 $round", GlassesSim.miniMapVisible(true, true))
        // 분기 박스 OFF — 박스 없음 → v5.4 보조 차선 힌트로 폴백(같은 회전 300m)
        val noBox = pipeline(r, boxOn = false)
        assertEquals("", noBox.mirrorBoxKind)
        assertFalse(GlassesSim.boxVisible(true, noBox.mirrorBoxKind, noBox.mirrorBoxDistM))
        assertEquals("우회전 → 우측 차선", noBox.mirrorLaneHint)
        assertTrue(GlassesSim.legacyLaneHintVisible(true, false, noBox.stateManeuver, 300, noBox.mirrorLaneHint))
        // 분기 박스 ON + 보조 차선 힌트 OFF — 박스는 뜨고 차선 4칸만 비움
        val noLane = pipeline(noti(maneuver = "left", distanceM = 200, roadName = "만수사거리",
            rawText = "만수사거리 좌회전 200m"), laneHintOn = false)
        assertEquals("junction", noLane.mirrorBoxKind)
        assertEquals("좌회전", noLane.mirrorBoxSubtitle)
        assertEquals("", noLane.mirrorBoxLaneHint)
        assertEquals("", noLane.mirrorBoxLaneCodes)
        // 둘 다 OFF
        val bothOff = pipeline(r, miniMapOn = false, boxOn = false, laneHintOn = false)
        assertFalse(bothOff.mirrorMiniMap)
        assertEquals("", bothOff.mirrorBoxKind)
        assertEquals("", bothOff.mirrorLaneHint)
        // 가운데 60% 완전 비움 — 분기 박스도 보조 차선도 없음
        assertFalse(GlassesSim.boxVisible(true, bothOff.mirrorBoxKind, bothOff.mirrorBoxDistM))
        assertFalse(GlassesSim.legacyLaneHintVisible(true, false, bothOff.stateManeuver, 300, bothOff.mirrorLaneHint))
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 시나리오 C — 도착 후 자동 종료 (자체 내비): ON 1회 / OFF 0건 / 취소 0건
    // ═══════════════════════════════════════════════════════════════════════

    /** 폰 서비스 + 안경 앱의 자동 종료 순서를 기록하는 시뮬레이터. */
    private class AutoExitSim(
        private val settingOn: Boolean,
        private val phoneSettingOn: Boolean = settingOn
    ) {
        val seq = AutoExitSequencer()
        val phoneSteps = ArrayList<String>()
        val glassesSteps = ArrayList<String>()
        var activityFinished = false
        var streamingActive = true
        var gpsActive = true
        var audioFocusHeld = true
        var wakeLockHeld = true

        fun arrival(reason: String, nowMs: Long) {
            if (seq.onArrival(reason, nowMs, settingOn)) {
                phoneSteps.add("countdown_banner")
                glassesSteps.add("hud_banner:${AutoExitOnArrivalPolicy.COUNTDOWN_MESSAGE}")
            }
        }

        fun tick(nowMs: Long) {
            if (seq.isCountingDown) {
                val sec = AutoExitOnArrivalPolicy.remainingSeconds(seq.countdown.triggerAtMs, nowMs)
                if (sec > 0) glassesSteps.add("hud_banner:${AutoExitOnArrivalPolicy.bannerText(sec)}")
            }
            if (seq.tick(nowMs, phoneSettingOn)) {
                // executeAutoExit: 안경 종료 신호(axX) → 오디오 양보 → 스트리밍·GPS·WakeLock 정리 → Activity 종료
                glassesSteps.add("exit_signal(axX)")
                phoneSteps.add("exit_signal")
                glassesSteps.add("finishAndRemoveTask")
                phoneSteps.add("release audio")
                phoneSteps.add("disconnectAndStop")
                streamingActive = false
                gpsActive = false
                audioFocusHeld = false
                wakeLockHeld = false
                phoneSteps.add("finishAndRemoveTask")
                activityFinished = true
            }
        }

        fun cancel() {
            if (seq.cancel()) phoneSteps.add("cancel")
        }
    }

    private fun scenarioC(round: Int) {
        // ON — 도착 5초 뒤 폰·안경 1회만 종료
        val on = AutoExitSim(settingOn = true)
        on.arrival(AutoExitOnArrivalPolicy.REASON_SELF_NAV, 10_000L)
        on.tick(11_000L)
        on.tick(14_000L)
        assertFalse("라운드 $round 5초 전 종료 금지", on.activityFinished)
        on.tick(15_000L)
        assertTrue(on.activityFinished)
        assertEquals(1, on.seq.fireCount)
        assertEquals(listOf("countdown_banner", "exit_signal", "release audio", "disconnectAndStop", "finishAndRemoveTask"), on.phoneSteps)
        assertTrue(on.glassesSteps.contains("finishAndRemoveTask"))
        assertTrue(on.glassesSteps.first().startsWith("hud_banner:도착했습니다 — 5초 후 자동 종료"))
        // 스트리밍·GPS·오디오·WakeLock 모두 해제
        assertFalse(on.streamingActive || on.gpsActive || on.audioFocusHeld || on.wakeLockHeld)
        // 1회만 — 더 틱해도 중복 종료 0건
        on.tick(16_000L)
        on.tick(30_000L)
        on.arrival(AutoExitOnArrivalPolicy.REASON_SELF_NAV, 31_000L)
        on.tick(40_000L)
        assertEquals(1, on.seq.fireCount)
        assertEquals(1, on.phoneSteps.count { it == "finishAndRemoveTask" })

        // OFF — 도착해도 종료 0건
        val off = AutoExitSim(settingOn = false)
        off.arrival(AutoExitOnArrivalPolicy.REASON_SELF_NAV, 10_000L)
        off.tick(15_000L)
        off.tick(20_000L)
        assertEquals(0, off.seq.fireCount)
        assertFalse(off.activityFinished)
        assertTrue(off.phoneSteps.isEmpty())
        assertTrue(off.glassesSteps.isEmpty())
        assertTrue(off.streamingActive && off.audioFocusHeld && off.wakeLockHeld)

        // 취소 — 카운트다운 중 취소하면 종료 0건, 같은 도착으로 재트리거 0건
        val cancel = AutoExitSim(settingOn = true)
        cancel.arrival(AutoExitOnArrivalPolicy.REASON_SELF_NAV, 10_000L)
        cancel.tick(13_000L)
        cancel.cancel()
        cancel.tick(15_000L)
        cancel.tick(20_000L)
        cancel.arrival(AutoExitOnArrivalPolicy.REASON_SELF_NAV, 21_000L)
        cancel.tick(30_000L)
        assertEquals(0, cancel.seq.fireCount)
        assertFalse(cancel.activityFinished)
        assertTrue(cancel.streamingActive && cancel.audioFocusHeld)
        assertTrue(cancel.phoneSteps.contains("cancel"))

        // 카운트다운 중 설정을 끄면 종료 0건
        val turnedOff = AutoExitSim(settingOn = true, phoneSettingOn = false)
        turnedOff.arrival(AutoExitOnArrivalPolicy.REASON_SELF_NAV, 10_000L)
        turnedOff.tick(15_000L)
        assertEquals(0, turnedOff.seq.fireCount)
        assertFalse(turnedOff.activityFinished)
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 시나리오 D — 순정 내비 연동 도착 문구 / 알림 제거 / ETA 제외
    // ═══════════════════════════════════════════════════════════════════════

    private fun scenarioD(round: Int) {
        // 목적지 도착 문구 — 바로 카운트다운
        val seq = AutoExitSequencer()
        val arrivalTexts = listOf(
            "네이버지도 목적지 도착",
            "티맵 목적지에 도착했습니다",
            "카카오내비 도착",
            "안내를 종료합니다",
            "안내 종료합니다",
            "목적지 도착 · 안내를 종료합니다"
        )
        for (t in arrivalTexts) {
            assertTrue("라운드 $round text=$t", AutoExitOnArrivalPolicy.isArrivalText(t))
        }
        // ETA·일반 안내 문구는 도착이 아니다
        for (t in listOf("도착 19:12", "도착 19:12 · 38분 · 24.5km", "만수사거리 · 우회전 · 300m", "도착까지 120m")) {
            assertFalse("라운드 $round text=$t", AutoExitOnArrivalPolicy.isArrivalText(t))
        }

        // 도착 문구 → 카운트다운 → 5초 뒤 1회 종료
        val t0 = 100_000L
        assertTrue(seq.onArrival(AutoExitOnArrivalPolicy.REASON_MIRROR_ARRIVAL_TEXT, t0, true))
        assertFalse(seq.tick(t0 + 4_999L, true))
        assertTrue(seq.tick(t0 + 5_000L, true))
        assertEquals(1, seq.fireCount)
        assertFalse(seq.tick(t0 + 6_000L, true))

        // 도착 문구를 본 뒤 알림이 사라졌을 때 — 별도 세션에서 트리거
        val seq2 = AutoExitSequencer()
        val removedAfterArrival = AutoExitOnArrivalPolicy.mirrorRemovedAfterArrival(true)
        assertTrue(removedAfterArrival)
        assertTrue(seq2.onArrival(AutoExitOnArrivalPolicy.REASON_MIRROR_NOTI_REMOVED, t0, true))
        // 도착 문구를 못 본 채 알림이 사라지면 트리거하지 않는다
        assertFalse(AutoExitOnArrivalPolicy.mirrorRemovedAfterArrival(false))
        val seq3 = AutoExitSequencer()
        if (AutoExitOnArrivalPolicy.mirrorRemovedAfterArrival(false)) {
            seq3.onArrival(AutoExitOnArrivalPolicy.REASON_MIRROR_NOTI_REMOVED, t0, true)
        }
        assertEquals(0, seq3.fireCount)
        assertFalse(seq3.isCountingDown)

        // 순정 알림 상태 ETA("도착 19:12")가 미러 상태로 들어와도 자동 종료가 시작되지 않는다
        val etaState = noti(maneuver = "straight", distanceM = 400, roadName = "만수로",
            rawText = "만수로 · 직진 · 400m · 도착 19:12 · 38분 · 24.5km")
        assertFalse(AutoExitOnArrivalPolicy.isArrivalText(etaState.rawText))
        val seq4 = AutoExitSequencer()
        if (AutoExitOnArrivalPolicy.isArrivalText(etaState.rawText)) {
            seq4.onArrival(AutoExitOnArrivalPolicy.REASON_MIRROR_ARRIVAL_TEXT, t0, true)
        }
        assertFalse(seq4.isCountingDown)
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 시나리오 E — v5.5 회귀 0건
    // ═══════════════════════════════════════════════════════════════════════

    private fun scenarioE(round: Int) {
        // v5.4 보조 차선 힌트·v5.4 필드 그대로 (v5.6 박스 스위치 OFF 와 무관하게 v5.4 필드는 동일)
        val r = noti(maneuver = "right", distanceM = 250, roadName = "만수사거리",
            rawText = "만수사거리 · 우회전 · 250m")
        val over = MirrorNavPolicy.overlay(r, MirrorNavPolicy.DbFallback(), laneHintEnabled = true)
        assertEquals("우회전 → 우측 차선", over.mirrorLaneHint)
        // v5.7: 차선 수 미확인 폴백은 4칸을 지어내지 않는다
        assertEquals("", over.mirrorLaneCodes)
        assertEquals("도착 19:12", over.mirrorEtaText)
        assertEquals("남은 38분 · 24.5km", over.mirrorRemainText)
        assertTrue("라운드 $round", over.mirrorMiniMap)
        assertEquals("junction", over.mirrorBoxKind)
        // v5.5 오디오 완전 양보·원스톱 판단 그대로
        assertTrue(MirrorNavPolicy.shouldReleaseAudioForMirror(true))
        assertFalse(MirrorNavPolicy.shouldReleaseAudioForMirror(false))
        assertTrue(MirrorNavPolicy.shouldHandOffToNative(mirrorOn = true, hasDestination = true))
        assertFalse(MirrorNavPolicy.shouldHandOffToNative(mirrorOn = false, hasDestination = true))
        assertTrue(MirrorNavPolicy.muteSelfVoiceInMirrorMode(true))
        // 연동 OFF(직진 아님·거리 밖) — v5.4 대로 가운데 비움
        val straight = MirrorNavPolicy.overlay(noti(maneuver = "straight", distanceM = 120), MirrorNavPolicy.DbFallback(), true)
        assertEquals("", straight.mirrorBoxKind)
        assertEquals("", straight.mirrorLaneHint)
    }

    @Test
    fun `라운드 1 — v5_6 전체 시나리오`() {
        scenarioA(1); scenarioB(1); scenarioC(1); scenarioD(1); scenarioE(1)
    }

    @Test
    fun `라운드 2 — 회귀 검증`() {
        scenarioA(2); scenarioB(2); scenarioC(2); scenarioD(2); scenarioE(2)
    }
}
