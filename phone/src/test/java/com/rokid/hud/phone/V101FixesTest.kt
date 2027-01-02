package com.rokid.hud.phone

import com.rokid.hud.shared.guide.BoldRoundedArrowPolicy
import com.rokid.hud.shared.guide.ConfusingRoadExpandPolicy
import com.rokid.hud.shared.guide.MidExpandVisualPolicy
import com.rokid.hud.shared.guide.SunkenUnderpassPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.01 (versionCode 107) 폰 모듈 검증 —
 *  - #1~#6 이 3경로(실주행 · 기본 모의주행 · `fromRoute` 모의주행) 공통으로 동작하도록
 *    폰의 세 상태 빌더가 같은 HudState 필드를 채운다(중앙 확장·요약 카드·방향 아이콘 모두 HudState 파생).
 *  - 보존: 음성 오버라이드 키/스키마·ITS_API_KEY 미포함·기존 OSM 기본값·안경 모듈 무변경.
 */
class V101FixesTest {

    private fun repoFile(rel: String): File {
        var dir = File("").absoluteFile
        while (true) {
            val f = File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile ?: error("파일 없음: $rel")
        }
    }

    private val svc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val hudView by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }

    @Test
    fun `V101_3경로 실주행·기본 모의주행·fromRoute 빌더가 중앙 확장·요약 카드 필드를 모두 채운다`() {
        // 실주행(currentStateMessage) · 모의주행(demoStateMessage) 본문
        val liveStart = svc.indexOf("private fun currentStateMessage(")
        val demoStart = svc.indexOf("private fun demoStateMessage(")
        assertTrue("실주행 빌더", liveStart > 0)
        assertTrue("모의주행 빌더", demoStart > 0)
        val liveBody = svc.substring(liveStart, (liveStart + 20000).coerceAtMost(svc.length))
        val demoBody = svc.substring(demoStart, (demoStart + 20000).coerceAtMost(svc.length))
        for (field in listOf("highwayGuideKind =", "highwayGuideSide =", "underpassName =", "nextTurnInstruction =")) {
            assertTrue("실주행 $field", liveBody.contains(field))
            assertTrue("모의주행 $field", demoBody.contains(field))
        }
        // 리싱크 빌더까지 포함해 같은 필드를 2곳 이상에서 채운다(실주행 · 리싱크)
        val guideCount = Regex("""highwayGuideKind = highwayGuide\?\.kind\?\.key\.orEmpty\(\),""").findAll(svc).count()
        assertTrue("실주행·리싱크 highwayGuideKind 수 = $guideCount", guideCount >= 2)
        val underCount = Regex("""underpassName = if \(liveSection\.active && liveSection\.kind == "underpass"\) liveSection\.name else entry\?\.underpassName\.orEmpty\(\),""").findAll(svc).count()
        assertTrue("실주행·리싱크 underpassName 수 = $underCount", underCount >= 2)
        // 모의주행은 프레임(fromRoute 포함 공용 DemoFrame)에서 그대로 받는다 — 기본·fromRoute 같은 경로
        assertTrue(svc.contains("highwayGuideKind = if (demoDriving) frame.highwayGuideKind else \"\""))
        assertTrue(svc.contains("highwayGuideSide = if (demoDriving) frame.highwayGuideSide else \"\""))
        assertTrue(svc.contains("nextTurnInstruction = nextTurnInstruction,"))
        // fromRoute 모의주행도 같은 DemoFrame 필드를 쓴다
        val demo = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationDemoPlayer.kt").readText()
        assertTrue("fromRoute 도 DemoFrame", demo.contains("fun fromRoute("))
        assertTrue(demo.contains("DemoStructureParityPolicy.fields("))
        // 안경 HudView 는 이 HudState 필드만으로 중앙 확장·요약 카드를 그린다(폰 분기 없음)
        assertTrue(hudView.contains("MidExpandVisualPolicy") && hudView.contains("summaryLines(e, midExpandAreaName())"))
    }

    @Test
    fun `V101_2 중앙 확장 지하차도 옆길은 옛 아치 제거·썬큰 포털·화살표 옹벽 바깥이고 기존 소스 단언 유지`() {
        val midFn = hudView.substringAfter("private fun drawConfusingMidExpand(").substringBefore("private fun drawMidExpandLabel(")
        assertTrue(midFn.contains("underpassSideArrowPts(side = 1, lw = 220f, lh = 100f, topInset = 12f)"))
        assertFalse(midFn.contains("floatArrayOf(120f, 100f)"))
        assertTrue(midFn.contains("drawSunkenUnderpassPortal(canvas, b, e.name)"))
        val povFn = hudView.substringAfter("private fun drawPovUnderpassSide(").substringBefore("private fun drawPovOverpassBelow(")
        assertTrue(povFn.contains("underpassSideArrowPts(side = 1, lw = 172f, lh = 89f, topInset = 3f, n = 36)"))
        assertTrue(povFn.contains("povFilledArrow(canvas, arrow, bright, b.sz(12f), b.sz(26f), b.sz(20f), halo = true)"))
        assertTrue(SunkenUnderpassPolicy.fitsBox())
        assertTrue(SunkenUnderpassPolicy.sideArrowOutsideWalls())
    }

    @Test
    fun `V101_4 5 6 정책 SSOT 와 중앙 확장 요약 카드·순서 배지가 일관된다`() {
        // #4 IC 배지 — 거리 강조 + 공식 방면
        assertEquals("부평IC 480m · 계양 ↗", MidExpandVisualPolicy.icForkLabel("부평IC", 480, "계양", 1))
        // #5 순서 배지
        assertEquals("① 우측 출구", MidExpandVisualPolicy.firstBadge(1))
        assertEquals("② 좌회전", MidExpandVisualPolicy.secondBadge(-1))
        // #2 지하차도 옆길 요약
        val side = ConfusingRoadExpandPolicy.Expand(ConfusingRoadExpandPolicy.KIND_UNDERPASS_SIDE, 1, 0, "계양지하차도", "", "", 180)
        assertEquals(listOf("↗ 우측 옆길 유지", "계양지하차도"), MidExpandVisualPolicy.summaryLines(side))
        // #6 굵은 라운드 화살표 6방향
        for (d in BoldRoundedArrowPolicy.ALL) assertTrue("$d", BoldRoundedArrowPolicy.fitsBox(d) && BoldRoundedArrowPolicy.headingOk(d))
        // 중앙 확장 중 우측 칸은 요약 카드로 대체(중복 대형 거리 숨김)
        val layout = hudView.substringAfter("private fun drawTripleLayout(").substringBefore("private fun drawTripleSignBoard(")
        val branch = layout.substringAfter("if (midExpand != null && com.rokid.hud.shared.guide.ConfusingRoadExpandPolicy.canExpand(")
            .substringBefore("if (pov == null && perspectiveModeActive())")
        assertFalse(branch.contains("drawTripleCenterZone("))
        assertFalse(branch.contains("drawTripleRightPovZone("))
        assertTrue(branch.contains("drawTripleMidExpandSummaryCard("))
    }

    @Test
    fun `V101 보존 - 음성 오버라이드·ITS 미포함·기본 OSM·구버전 아치 없음`() {
        // 음성 오버라이드 저장 키/스키마 무변경 — 기존 저장소 파일 그대로
        assertTrue(repoFile("phone/src/main/java/com/rokid/hud/phone/UserLaneOverrideStore.kt").exists())
        assertTrue(repoFile("phone/src/main/java/com/rokid/hud/phone/SpeedLimitOverrideStore.kt").exists())
        assertTrue(repoFile("phone/src/main/java/com/rokid/hud/phone/UserSchoolZoneOverrideStore.kt").exists())
        // ITS CCTV 는 보류 유지 — ITS_API_KEY 0건
        val phoneSrc = File(repoFile("phone/src/main/java/com/rokid/hud/phone").absolutePath)
        assertFalse(phoneSrc.walkTopDown().filter { it.isFile && it.extension == "kt" }.any { it.readText().contains("ITS_API_KEY") })
        // 기존 OSM 기본값 유지(v1.00)
        val settings = repoFile("phone/src/main/java/com/rokid/hud/phone/MapEngineSettings.kt").readText()
        assertTrue(settings.contains("VECTOR_USER_AGENT"))
        assertFalse("구형 아치 선화 잔존", hudView.contains("cubicTo(b.x(18f), b.y(12f), b.x(92f), b.y(12f), b.x(92f), b.y(52f))"))
    }
}
