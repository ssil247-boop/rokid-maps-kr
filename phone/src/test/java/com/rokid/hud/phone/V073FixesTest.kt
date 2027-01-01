package com.rokid.hud.phone

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.73 phone 회귀 테스트 —
 *  - CENTER-01: 가운데 보조 줄 중간 경유 지점 문구(실제 경로 스텝에서만, 지어낸 지명 없음)
 *  - LANE-01: 공개 차선 자료(lanes)가 있는 교차로에서만 lanePublic=true · 차선별 안내 음성 1회(쿨다운)
 *  - State 빌더 3곳(실시간 · GPS fix 인라인 · 모의주행)에 새 필드 배선
 */
class V073FixesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    private val nav: String by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText() }
    private val service: String by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }

    // ── CENTER-01: 중간 경유 지점 ──────────────────────────────────────────
    @Test
    fun `V073_f1 경유 지점은 실제 경로 스텝의 이름에서만 뽑고 없으면 빈 문자열이다`() {
        val fn = nav.substringAfter("fun viaPointsLabel(lat: Double, lng: Double): String").substringBefore("/** 경유 지점 이름 후보")
        assertTrue(fn.contains("if (!isNavigating || isWalkingGuidance || travelMode != TravelMode.DRIVING || steps.isEmpty()) return \"\""))
        assertTrue(fn.contains("IntermediatePointsPolicy.MAX_DIST_M"))
        // v0.95 (#7): 지난 경유지 필터 — 부호 있는 경로 진행거리 + AheadDistancePolicy
        assertTrue(fn.contains("alongRouteSignedDistanceTo(s.locationLat, s.locationLng, straight)"))
        assertTrue(fn.contains("AheadDistancePolicy.aheadDistance(signed, straight, ahead)"))
        assertTrue(fn.contains("IntermediatePointsPolicy.label(out)"))
        assertTrue("지명을 지어내면 안 된다", !fn.contains("가정교차로") && !fn.contains("계산역"))

        val name = nav.substringAfter("private fun viaNameForStep(s: NavigationStep): String").substringBefore("private fun ")
        assertTrue("시설물 이름 우선", name.indexOf("s.facilityName") in 0 until name.indexOf("s.guideName"))
        assertTrue("IC/JC 안내명", name.contains("s.guideName"))
        assertTrue("안내문 속 IC/JC", name.contains("HighwaySignboardPolicy.parseMention"))
        assertTrue("랜드마크", name.contains("s.landmark"))
        assertTrue("도로명", name.contains("s.roadName"))
    }

    // ── LANE-01: 공개 차선 자료 검증 게이트 ────────────────────────────────
    @Test
    fun `V073_f2 lanePublic 은 공개 차선 자료가 있을 때만 true 다`() {
        val fn = nav.substringAfter("fun lanePublicAt(lat: Double, lng: Double): Boolean").substringBefore("fun viaPointsLabel")
        assertTrue(fn.contains("if (!isNavigating || isWalkingGuidance || travelMode != TravelMode.DRIVING) return false"))
        assertTrue(fn.contains("ElasticDisplayPolicy.withinLaneRange(speedKmhForLane, turn.distanceM)"))
        assertTrue(fn.contains("val lanes = laneListFor(step, idx, lastFix?.bearingDeg)"))
        assertTrue("방향이 있는 실제 차선만 인정", fn.contains("lanes.any { it.directions.isNotEmpty() }"))
        assertTrue("사용자 1회 보정도 검증 자료로 인정(v0.91: 교차로 신원 포함)", fn.contains("laneOverridesAt(lat, lng, turn)"))
    }

    @Test
    fun `V073_f3 차선 안내 음성은 공개 차선 자료가 있는 스텝에서만 스텝당 한 번 발화한다`() {
        assertTrue(nav.contains("private val laneVoice = com.rokid.hud.shared.guide.LaneVoiceTracker()"))
        val fn = nav.substringAfter("// v0.73 (LANE-01): 교차로 진입 전 차선별 안내").substringBefore("// v4.6: 터널·고가도로·진출·합류 사전 안내")
        assertTrue(fn.contains("if (lanesForVoice.isNotEmpty())"))
        assertTrue(fn.contains("laneVoice.announce("))
        assertTrue(fn.contains("callback.onStepVoiceAnnouncement(laneText)"))
        // 발화 이력 초기화가 stepVoice.reset 과 같은 곳마다 걸려 있다
        assertTrue(nav.contains("stepVoice.reset()\n        laneVoice.reset()"))
        // 같은 스텝·쿨다운은 LaneVoiceTracker(shared)가 막는다
        val shared = repoFile("shared/src/main/java/com/rokid/hud/shared/guide/LaneVoiceGuidancePolicy.kt").readText()
        assertTrue(shared.contains("if (stepIndex == lastStepIndex) return null"))
        assertTrue(shared.contains("nowMs - lastSpokenAtMs < cooldownMs"))
    }

    // ── State 빌더 배선 ─────────────────────────────────────────────────────
    @Test
    fun `V073_f4 세 State 빌더 모두 lanePublic 과 viaPoints 를 싣는다`() {
        val current = service.substringAfter("private fun currentStateMessage()").substringBefore("private fun walkArStateFor")
        assertTrue(current.contains("nav?.lanePublicAt(lat, lng) == true"))
        assertTrue(current.contains("nav?.viaPointsLabel(lat, lng).orEmpty()"))
        assertTrue(current.contains("lanePublic = lanePublic,"))
        assertTrue(current.contains("viaPoints = viaPoints,"))

        val inline = service.substringAfter("val laneTurns = if (driving) navigationManager?.laneTurnsAt(outLat, outLng).orEmpty() else \"\"").substringBefore("// v5.4: 순정 내비 연동 중")
        assertTrue(inline.contains("navigationManager?.lanePublicAt(outLat, outLng) == true"))
        assertTrue(inline.contains("navigationManager?.viaPointsLabel(outLat, outLng).orEmpty()"))
        assertTrue(inline.contains("lanePublic = lanePublic,"))
        assertTrue(inline.contains("viaPoints = viaPoints,"))

        val demo = service.substringAfter("private fun demoStateMessage(").substringBefore("private fun ")
        assertTrue(demo.contains("lanePublic = frame.laneTurns.isNotBlank()"))
        // v0.83 (DEMO-VIAPOINTS-CLEAN-01): 모의주행 viaPoints 에 현재 도로명을 채우지 않는다
        assertTrue(demo.contains("viaPoints = \"\","))
    }

    @Test
    fun `V073_f5 안경 BluetoothClient 와 HudState 에 새 필드가 배선되어 있다`() {
        val client = repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText()
        val state = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudState.kt").readText()
        assertTrue(client.contains("lanePublic = parsed.msg.lanePublic"))
        assertTrue(client.contains("viaPoints = parsed.msg.viaPoints"))
        assertTrue(state.contains("val lanePublic: Boolean = false"))
        assertTrue(state.contains("val viaPoints: String = \"\""))
    }
}
