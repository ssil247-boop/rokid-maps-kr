package com.rokid.hud.glasses

import com.rokid.hud.shared.guide.MapPoiIconPolicy
import com.rokid.hud.shared.guide.StructureSolidIconPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.90 (versionCode 96) 안경 HUD 회귀 테스트 — #2 약칭 라벨 · #4 진입/옆길 화살표 · #15 밝기 위계·줌 상한 · S2-N01 회전교차로 잔류.
 */
class V090GlassesTest {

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
    private val policy by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText() }
    private val outline by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/OutlineFilter.kt").readText() }

    @Test
    fun `V090_g1 미니맵 랜드마크는 헷갈리는 분류만 약칭 라벨을 달고 운전 중에는 최대 1개`() {
        val fn = hudView.substringAfter("private fun drawTripleWalkLandmarks(").substringBefore("private fun drawTriplePlaceOutline(")
        assertTrue("약칭 라벨 사용", fn.contains("MapPoiIconPolicy.shortLabel(cat, lm.name)"))
        assertTrue("헷갈리는 분류만", MapPoiIconPolicy.showsLabel(MapPoiIconPolicy.SCHOOL))
        assertFalse(MapPoiIconPolicy.showsLabel(MapPoiIconPolicy.SUBWAY))
        assertTrue("운전 중 밀도 컷 최대 1개", fn.contains("val maxIcons = if (isDriving()) 1 else items.size"))
        assertTrue("라벨 박스도 충돌 회피", fn.contains("labelW"))
        assertTrue("라벨 그리기", fn.contains("canvas.drawText(label, tx,"))
    }

    @Test
    fun `V090_g4 진입 그림은 옆길 힌트를 흐리게 표시하고 금지 X 는 검정 컷아웃만 쓴다`() {
        assertTrue(hudView.contains("private fun drawSolidSideHintArrow("))
        assertTrue(hudView.contains("private fun drawSolidCutoutX("))
        assertTrue(hudView.contains("StructureSolidIconPolicy.entryShowsDimSideArrow(solidStructureSpec())"))
        assertTrue(hudView.contains("StructureSolidIconPolicy.forbiddenUsesOnlyTwoColorCutout()"))
        // 진입 두 그림(지하차도 입구·고가 진입) 모두 옆길 힌트를 표시
        assertEquals(2, Regex("StructureSolidIconPolicy\\.entryShowsDimSideArrow\\(solidStructureSpec\\(\\)\\)").findAll(hudView).count())
        // 흑·녹 2색만
        assertTrue(hudView.contains("alpha = com.rokid.hud.shared.guide.StructureSolidIconPolicy.SIDE_HINT_ALPHA"))
        assertTrue(hudView.contains("color = com.rokid.hud.shared.guide.StructureSolidIconPolicy.CUTOUT_COLOR"))
        assertEquals(0xFF000000.toInt(), StructureSolidIconPolicy.CUTOUT_COLOR)
    }

    @Test
    fun `V090_g15 3층 밝기 위계와 회전 임박 굵기·줌 상한 1_9배`() {
        // 배경 일반 본선 #00AA44 < 보조 #007733 < 측도 #004422, 최고 밝기 #00FF66 은 경로·자차·회전·진행 차선 전용
        assertEquals(0x00AA44, OutlineFilter.ROAD_LINE_COLOR_MAIN and 0xFFFFFF)
        assertEquals(0x007733, OutlineFilter.ROAD_LINE_COLOR_MEDIUM and 0xFFFFFF)
        assertEquals(0x004422, OutlineFilter.ROAD_LINE_COLOR_MINOR and 0xFFFFFF)
        assertFalse("배경 도로에 #00FF66 사용 금지", OutlineFilter.ROAD_LINE_COLOR_MAIN == 0xFF00FF66.toInt())
        assertEquals(1.9f, HudRenderPolicy.TRIPLE_MAP_MAX_ZOOM_FACTOR, 0.0001f)
        assertTrue(policy.contains("return (withApproach * combined).coerceAtMost(base * TRIPLE_MAP_MAX_ZOOM_FACTOR)"))
        assertTrue(HudRenderPolicy.tripleTurnImminentBold(80.0))
        assertTrue(HudRenderPolicy.tripleTurnImminentBold(12.0))
        assertFalse(HudRenderPolicy.tripleTurnImminentBold(81.0))
        assertTrue(HudRenderPolicy.tripleRouteCoreStroke(true) > HudRenderPolicy.tripleRouteCoreStroke(false))
        assertTrue(HudRenderPolicy.tripleRouteCasingStroke(true) > HudRenderPolicy.tripleRouteCasingStroke(false))
        assertTrue(hudView.contains("val turnBold = isDriving() && HudRenderPolicy.tripleTurnImminentBold(state.distToNextStep, (state.speed * 3.6f).toDouble())"))
        assertTrue(hudView.contains("tripleRouteCorePaint.strokeWidth = HudRenderPolicy.tripleRouteCoreStroke(turnBold)"))
    }

    @Test
    fun `V090_S2N01 회전교차로 도식과 방면 글자는 지난 문구가 아니라 화면 기준 문구를 쓴다`() {
        assertTrue(hudView.contains("activeInstruction().contains(\"회전교차로\") || activeInstruction().contains(\"로터리\")"))
        assertTrue(hudView.contains("HudRenderPolicy.tripleShowsRoundaboutNumberlessDiagram(\n            activeManeuver(), activeInstruction(), state.roundaboutExit\n        )"))
        assertTrue(hudView.contains("(if (state.turnCleared) \"\" else state.landmark).ifBlank { state.nextLandmark }"))
        // 기존 지난 문구(state.instruction) 기준 판정 제거
        assertFalse(hudView.contains("state.instruction.contains(\"회전교차로\") || state.instruction.contains(\"로터리\")"))
    }
}
