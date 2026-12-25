package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.69 안경 테스트 — 중앙 화살표 탄력 거리·대각선·좌우 절대 일치, 고가/지하차도 옆길 그림,
 * 현재 위치/도로명 배지, 출발/도착 상세·건물 외곽선.
 */
class V069GlassesTest {

    private fun repoFile(rel: String): java.io.File {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val hudView by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }

    @Test
    fun `V069_1 중앙 화살표는 탄력 거리와 대각선 보완을 쓰고 기하로 좌우를 뒤집지 않는다`() {
        val fn = hudView.substringAfter("private fun tripleCenterManeuver(): String").substringBefore("private fun activeInstruction")
        assertTrue(fn.contains("CenterManeuverPolicy.inferFromInstruction("))
        assertTrue(fn.contains("ElasticDisplayPolicy.gatedCenterManeuverForDisplay("))
        assertTrue(fn.contains("CenterManeuverPolicy.resolveCenter(gated, delta)"))
        // 원거리 게이트로 직진 표시 중이면 기하로 다시 회전 화살표를 띄우지 않는다
        // v0.70 (화살표-01): 게이트 전 rawManeuver 기준 가드
        assertTrue(fn.contains("if (gated == \"straight\" && com.rokid.hud.shared.guide.CenterManeuverPolicy.key(preGate.ifEmpty { raw }) != \"straight\")"))
        // v6.8 의 기하 우선 좌/우 직접 대입 제거
        assertFalse(fn.contains("return \"right\""))
        assertFalse(fn.contains("return \"left\""))
        // activeManeuver 도 대각선 보완 + 중앙 탄력 게이트를 쓴다
        val active = hudView.substringAfter("private fun activeManeuver(): String").substringBefore("private fun tripleCenterManeuver")
        assertTrue(active.contains("CenterManeuverPolicy.inferFromInstruction("))
        assertTrue(active.contains("gatedCenterManeuverForDisplay("))
    }

    @Test
    fun `V069_2 고가도로 진입과 옆길 지하차도 진입과 옆길은 서로 다른 그림과 문구로 표시한다`() {
        assertTrue(hudView.contains("private fun drawTripleOverpassSideGraphic("))
        assertTrue(hudView.contains("private fun drawTripleUnderpassSideGraphic("))
        assertTrue(hudView.contains("LaneForkKind.OVERPASS_SIDE -> drawTripleOverpassSideGraphic(canvas, w, h, forkKind)"))
        assertTrue(hudView.contains("LaneForkKind.UNDERPASS_SIDE -> drawTripleUnderpassSideGraphic(canvas, w, h, forkKind)"))
        assertTrue(hudView.contains("private fun drawTripleOverpassGraphic("))
        assertTrue(hudView.contains("private fun drawTripleUnderpassPortal("))
        // 진한 화살표(bold) 지원
        assertTrue(hudView.contains("bold: Boolean = false"))
        assertTrue(hudView.contains("val effectiveWeight = if (bold) weight * 1.35f else weight"))
        assertTrue(hudView.contains("val structureBold = state.underpass.isNotBlank() ||"))
        assertTrue(hudView.contains("state.structureKind == \"overpass\" || state.structureKind == \"overpass_side\""))
        // 문구
        assertEquals("고가도로 진입", HudRenderPolicy.tripleStructureLabel("overpass"))
        assertEquals("고가도로 옆길", HudRenderPolicy.tripleStructureLabel("overpass_side"))
        assertEquals("○○고가도로 옆길", HudRenderPolicy.tripleStructureLabel("overpass_side", "○○"))
        assertEquals("", HudRenderPolicy.tripleStructureLabel("tunnel"))
        assertEquals("지하차도 진입", HudRenderPolicy.underpassBadgeText("enter", ""))
        assertEquals("지하차도 우측 옆길", HudRenderPolicy.underpassBadgeText("side", ""))
        // 도로명 줄 우선순위: 지하차도 > 고속도로 진입 > 고가도로 진입/옆길 > 안내문 > 현재 위치
        assertEquals("고가도로 옆길", HudRenderPolicy.tripleRoadLabel("고가도로옆", "가정로", "", "", "", "overpass_side", "", "인천 서구 가정동"))
        assertEquals("고가도로 진입", HudRenderPolicy.tripleRoadLabel("직진", "가정로", "", "", "", "overpass", "", "인천 서구 가정동"))
    }

    @Test
    fun `V069_3 현재 위치 도로명 배지와 출발 도착 상세 건물 외곽선을 그린다`() {
        // 배지: 고속도로는 전체 이름, 일반도로는 행정동
        assertEquals("경부고속도로", HudRenderPolicy.locationBadgeText("경부고속도로", "highway", "경부고속도로"))
        assertEquals("인천 서구 가정동", HudRenderPolicy.locationBadgeText("인천 서구 가정동", "general", "가정로"))
        // locationLabel 이 비면 기존 배지로 폴백
        assertEquals("경부고속도로", HudRenderPolicy.locationBadgeText("", "highway", "경부고속도로"))
        assertEquals("", HudRenderPolicy.locationBadgeText("", "general", "가정로"))
        // HudView 가 locationBadgeText 를 쓴다
        assertTrue(hudView.contains("HudRenderPolicy.locationBadgeText(state.locationLabel, state.roadClass, state.roadName, state.highwayGuide)"))
        // 도착 상세 · 출발 상세
        assertTrue(hudView.contains("val arrivedDetail = if (arrived && state.destDetail.isNotBlank()) state.destDetail else \"\""))
        assertTrue(hudView.contains("if (state.currentStepIndex == 0 && state.originDetail.isNotBlank() && !state.turnCleared) badges.add(\"출발 \${state.originDetail}\")"))
        // 건물 윤곽
        assertTrue(hudView.contains("private fun drawTriplePlaceOutline("))
        assertTrue(hudView.contains("drawTriplePlaceOutline(canvas, state.destOutline, gpxX, gpxY, n, scale, cx, cy, hudBrightGreen)"))
        assertTrue(hudView.contains("drawTriplePlaceOutline(canvas, state.originOutline, gpxX, gpxY, n, scale, cx, cy, hudGreen)"))
        // v0.71 (APT-01): 밝기 레이어(아파트 단지 경계·개별 동) 디코드
        assertTrue(hudView.contains("PlaceOutlineCodec.decodeLayered(encoded)"))
        // 도로명 줄이 비면 현재 위치 라벨을 쓴다
        assertEquals("인천 서구 가정동", HudRenderPolicy.tripleRoadLabel("", "가정로", "", "", "", null, null, "인천 서구 가정동"))
        assertEquals("가정로", HudRenderPolicy.tripleRoadLabel("", "가정로", "", "", "", null, null, ""))
    }
}
