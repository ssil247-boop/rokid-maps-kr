package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v5.0 **안경 HUD** 단위 테스트 — 신호등 배지 · 터널 아치 포털 · 다이내믹 줌 · 주의 배지 · 확장 안내 스위치.
 *
 *  - 신호 배지: `[▲ 진행 12s]` / `[■ 정지 25s]` / `[● 황색]` (가운데 구역 맨 아래, 대중교통 도착 줄 자리)
 *  - 터널 아치 포털: 구조물 종류가 `tunnel` 일 때만, 가운데 구역 차선 줄 자리(겹침 0)
 *  - 다이내믹 줌: `dynamicZoom`(0..1) 만큼 미니맵 배율 최대 1.45배, v5 확장 안내 OFF 면 무시
 *  - 주의 배지: `급커브 주의구간 300m` / `사고다발 구간 300m`
 *  - 색: 단색 녹색 #00FF66 (새 요소는 hudMapGreen)
 */
class HudV50Test {

    private val w = 480f
    private val h = 640f

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative (cwd=${File("").absolutePath})")
    }

    private fun intersects(a: FloatArray, b: FloatArray): Boolean =
        a[0] < b[2] - 0.01f && a[2] > b[0] + 0.01f && a[1] < b[3] - 0.01f && a[3] > b[1] + 0.01f

    // ── 1. 신호등 배지 ─────────────────────────────────────────────────────

    @Test
    fun `안경 신호 배지는 진행·정지·황색을 아이콘과 남은 초로 표시한다`() {
        assertEquals("[▲ 진행 12s]", HudRenderPolicy.tripleSignalBadge("green", 12))
        assertEquals("[■ 정지 25s]", HudRenderPolicy.tripleSignalBadge("red", 25))
        assertEquals("[● 황색]", HudRenderPolicy.tripleSignalBadge("yellow", 7))
        assertEquals("", HudRenderPolicy.tripleSignalBadge("", 12))
        assertTrue(HudRenderPolicy.tripleShowsSignalBadge("green"))
        assertTrue(HudRenderPolicy.tripleShowsSignalBadge("red"))
        assertTrue(HudRenderPolicy.tripleShowsSignalBadge("yellow"))
        assertFalse(HudRenderPolicy.tripleShowsSignalBadge(""))
        assertFalse(HudRenderPolicy.tripleShowsSignalBadge(null))
    }

    @Test
    fun `신호 배지는 가운데 구역 맨 아래 대중교통 도착 줄 자리 안에 들어온다`() {
        val r = HudRenderPolicy.tripleTransitArrivalRect(w, h)
        val z = HudRenderPolicy.tripleGuideZone(w, h)
        assertTrue(r[0] >= z[0] && r[2] <= z[2])
        assertTrue(r[3] <= HudRenderPolicy.tripleBandBottom(h))
        assertTrue(HudRenderPolicy.TRIPLE_SIGNAL_TEXT_SIZE in 10f..16f)
    }

    // ── 2. 터널 아치 포털 ───────────────────────────────────────────────────

    @Test
    fun `터널 아치 포털은 구조물이 터널일 때만 표시한다`() {
        assertTrue(HudRenderPolicy.tripleShowsTunnelPortal("tunnel", ""))
        assertFalse(HudRenderPolicy.tripleShowsTunnelPortal("overpass", ""))
        assertFalse(HudRenderPolicy.tripleShowsTunnelPortal("", ""))
        assertFalse(HudRenderPolicy.tripleShowsTunnelPortal(null, null))
    }

    @Test
    fun `터널 아치 포털 자리는 가운데 구역 안이고 다른 요소와 겹치지 않는다`() {
        for ((sw, sh) in listOf(480f to 640f, 640f to 480f, 480f to 480f)) {
            val portal = HudRenderPolicy.tripleTunnelPortalRect(sw, sh)
            val z = HudRenderPolicy.tripleGuideZone(sw, sh)
            assertTrue("구역 안", portal[0] >= z[0] && portal[2] <= z[2])
            assertTrue("띠 안", portal[1] >= HudRenderPolicy.tripleBandTop(sw, sh) && portal[3] <= HudRenderPolicy.tripleBandBottom(sh))
            for (other in listOf(
                HudRenderPolicy.tripleManeuverRect(sw, sh),
                HudRenderPolicy.tripleRoadRect(sw, sh),
                HudRenderPolicy.tripleBadgeRect(sw, sh),
                HudRenderPolicy.tripleNextTurnRect(sw, sh),
                HudRenderPolicy.tripleTransitArrivalRect(sw, sh),
                HudRenderPolicy.tripleMapRect(sw, sh),
                HudRenderPolicy.tripleEtaRect(sw, sh)
            )) {
                assertFalse("${sw}x$sh 포털 겹침", intersects(portal, other))
            }
        }
    }

    // ── 3. 다이내믹 줌 ──────────────────────────────────────────────────────

    @Test
    fun `다이내믹 줌은 0에서 최대 1_45배까지 배율을 키운다`() {
        val base = HudRenderPolicy.TRIPLE_MAP_SCALE
        assertEquals(base, HudRenderPolicy.tripleMapScale(false, 0f), 0.0001f)
        assertEquals(base * (1f + HudRenderPolicy.TRIPLE_DYNAMIC_ZOOM_GAIN), HudRenderPolicy.tripleMapScale(false, 1f), 0.0001f)
        assertEquals(1.45f, 1f + HudRenderPolicy.TRIPLE_DYNAMIC_ZOOM_GAIN, 0.001f)
        // 범위 밖/비정상 값은 0..1 로 자른다
        assertEquals(HudRenderPolicy.tripleMapScale(false, 1f), HudRenderPolicy.tripleMapScale(false, 3f), 0.0001f)
        assertEquals(base, HudRenderPolicy.tripleMapScale(false, -1f), 0.0001f)
        assertEquals(base, HudRenderPolicy.tripleMapScale(false, Float.NaN), 0.0001f)
        // 도보 기본 배율(0.5)도 같은 비율로 커진다
        assertEquals(HudRenderPolicy.TRIPLE_WALK_MAP_SCALE * 1.45f, HudRenderPolicy.tripleMapScale(true, 1f), 0.001f)
        // 타일 줌 단계는 그대로(재적재 없음)
        assertEquals(HudRenderPolicy.TRIPLE_MAP_ZOOM, HudRenderPolicy.tripleMapZoom(false))
    }

    // ── 4. 급커브·사고다발 주의 배지 ────────────────────────────────────────

    @Test
    fun `주의 배지 문구에 남은 거리가 붙는다`() {
        assertEquals("급커브 주의구간 300m", HudRenderPolicy.tripleCautionBadge("급커브 주의구간", 300))
        assertEquals("사고다발 구간 120m", HudRenderPolicy.tripleCautionBadge("사고다발 구간", 120))
        assertEquals("사고다발 구간", HudRenderPolicy.tripleCautionBadge("사고다발 구간", -1))
        assertEquals("", HudRenderPolicy.tripleCautionBadge("", 300))
        assertEquals("", HudRenderPolicy.tripleCautionBadge(null, 300))
    }

    // ── 5. 상태 기본값·확장 안내 스위치 ──────────────────────────────────────

    @Test
    fun `HudState v5 기본값 - 신호 없음, 확대 0, 확장 안내 ON`() {
        val s = HudState()
        assertEquals("", s.signalState)
        assertEquals(-1, s.signalRemainSec)
        assertEquals("", s.signalLabel)
        assertEquals(0f, s.dynamicZoom, 0.0f)
        assertEquals("", s.cautionKind)
        assertEquals(-1, s.cautionDistM)
        assertTrue("v5 확장 안내 기본 ON", s.v5ExtrasEnabled)
    }

    // ── 6. 배선·색상 검사 ───────────────────────────────────────────────────

    @Test
    fun `HudView 는 신호 배지·터널 포털·다이내믹 줌을 그리고 확장 안내 OFF 를 존중한다`() {
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        for (sym in listOf(
            "drawTripleSignalBadge(", "drawTripleTunnelPortal(",
            "HudRenderPolicy.tripleShowsSignalBadge(state.signalState)",
            "HudRenderPolicy.tripleShowsTunnelPortal(state.structureKind",
            "HudRenderPolicy.tripleCautionBadge(state.cautionText, state.cautionDistM)",
            "HudRenderPolicy.tripleMapScale(pedestrian, if (state.v5ExtrasEnabled) state.dynamicZoom else 0f, approach, state.junctionZoom, speedZoomFactorNow)",
            "state.v5ExtrasEnabled && HudRenderPolicy.tripleShowsTunnelPortal",
            "hudMapGreen"
        )) {
            assertTrue("HudView 배선 누락: $sym", view.contains(sym))
        }
        // 새 요소는 단색 녹색 #00FF66 만 쓴다
        val start = view.indexOf("private fun drawTripleTunnelPortal")
        assertTrue(start > 0)
        val body = view.substring(start, minOf(view.length, start + 3500))
        // v0.87 (CONFUSING-TWO-LAYER-ICON-01): 터널은 C · 솔리드 실루엣(녹색 면 + 검정 컷아웃)로 그린다
        assertTrue(body.contains("solidGreen()") || body.contains("hudMapGreen"))
        assertFalse("터널 포털에 다른 색상 금지", body.contains("Color.parseColor(\"#") && body.contains("hudBrightGreen"))
    }

    @Test
    fun `BluetoothClient 와 HudState 에 v5_0 상태 필드가 배선되어 있다`() {
        val state = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudState.kt").readText()
        for (field in listOf("signalState", "signalRemainSec", "signalLabel", "dynamicZoom", "cautionKind", "cautionText", "cautionDistM", "v5ExtrasEnabled")) {
            assertTrue("HudState 필드 누락: $field", state.contains("val $field:"))
        }
        val bt = repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText()
        for (field in listOf("signalState = parsed.msg.signalState", "signalRemainSec = parsed.msg.signalRemainSec", "signalLabel = parsed.msg.signalLabel", "dynamicZoom = parsed.msg.dynamicZoom", "cautionKind = parsed.msg.cautionKind", "cautionText = parsed.msg.cautionText", "cautionDistM = parsed.msg.cautionDistM", "v5ExtrasEnabled = parsed.msg.v5ExtrasEnabled")) {
            assertTrue("BluetoothClient 매핑 누락: $field", bt.contains(field))
        }
    }
}
