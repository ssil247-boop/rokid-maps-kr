package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.25 안경 HUD — **하단 경고 밴드** 단위 테스트.
 *
 * 사용자 요청(2026-12-17): *"어린이보호구역 등 경고 현출은 다른글과 겹치지않게 HUD 하단에서
 * 내비안내시 그 위에 경고 현출로 바꿔죠"*
 *
 * 검증:
 *  - 경고 배너가 하단 내비 안내(회전 화살표 박스·도보 화살표 상자) 영역과 **겹치지 않는다**
 *  - 상단 상태줄·안내 띠, 정중앙 보호 구간(30~70%)과도 겹치지 않는다
 *  - 480×640 · 640×480 · 480×480 어디서도 화면 안에 들어온다
 *  - 여러 경고가 동시에 있어도 **한 줄만** 나온다(경고끼리도 쌓지 않는다) — 우선순위 규칙
 *  - 문구는 폰·안경에서 쓰던 표기(어린이보호구역·단속카메라·구간단속·과속)를 그대로 쓴다
 */
class HudWarningLayoutTest {

    private val screens = listOf(
        480f to 640f,   // 안경 기본(세로)
        640f to 480f,   // 가로
        480f to 480f    // 정사각
    )

    private fun warn(w: Float, h: Float, walking: Boolean, arrowBox: Boolean) =
        HudRenderPolicy.warningBandRect(w, h, walking, arrowBox)

    // ── 겹침 0건 ──────────────────────────────────────────────────────────

    @Test
    fun `경고 배너는 하단 내비 안내와 겹치지 않는다`() {
        for ((w, h) in screens) {
            for (walking in listOf(false, true)) {
                for (arrowBox in listOf(false, true)) {
                    val band = warn(w, h, walking, arrowBox)
                    val nav = HudRenderPolicy.bottomNavRect(w, h, walking, arrowBox)
                    assertFalse(
                        "화면 ${w}x${h} walking=$walking arrow=$arrowBox — 경고 배너가 하단 내비와 겹침",
                        HudRenderPolicy.rectsIntersect(band, nav)
                    )
                    // 배너 아래 끝은 하단 내비 위쪽보다 위에 있다
                    assertTrue("화면 ${w}x${h}", band[3] <= nav[1])
                }
            }
        }
    }

    @Test
    fun `경고 배너는 상단 상태줄 안내 띠와 겹치지 않는다`() {
        for ((w, h) in screens) {
            for (walking in listOf(false, true)) {
                for (arrowBox in listOf(false, true)) {
                    val band = warn(w, h, walking, arrowBox)
                    val top = HudRenderPolicy.topBandRect(w, h)
                    assertFalse(
                        "화면 ${w}x${h} walking=$walking — 경고 배너가 상단 띠와 겹침",
                        HudRenderPolicy.rectsIntersect(band, top)
                    )
                }
            }
        }
    }

    @Test
    fun `경고 배너는 정중앙 보호 구간을 침범하지 않는다`() {
        for ((w, h) in screens) {
            for (walking in listOf(false, true)) {
                for (arrowBox in listOf(false, true)) {
                    val band = warn(w, h, walking, arrowBox)
                    // 배너는 정중앙 보호 구간(30%~70%) 아래에서 시작한다
                    assertTrue(
                        "화면 ${w}x${h} walking=$walking — 경고 배너가 중앙 구간으로 들어옴",
                        band[1] >= HudRenderPolicy.bottomElementsTop(h) - 0.5f
                    )
                    val center = HudRenderPolicy.centerFreeRect(w, h)
                    assertFalse(
                        "화면 ${w}x${h} — 경고 배너가 중앙 보호 구간과 겹침",
                        HudRenderPolicy.rectsIntersect(band, center)
                    )
                }
            }
        }
    }

    @Test
    fun `경고 배너는 어떤 화면에서도 화면 안에 들어온다`() {
        for ((w, h) in screens) {
            for (walking in listOf(false, true)) {
                for (arrowBox in listOf(false, true)) {
                    assertTrue(
                        "화면 ${w}x${h} walking=$walking arrow=$arrowBox",
                        HudRenderPolicy.warningBandOnScreen(w, h, walking, arrowBox)
                    )
                    val band = warn(w, h, walking, arrowBox)
                    assertTrue("배너 폭이 양수", band[2] > band[0])
                    assertEquals("배너 높이", HudRenderPolicy.WARNING_BAND_HEIGHT, band[3] - band[1], 0.001f)
                }
            }
        }
    }

    @Test
    fun `도보 화살표 상자와 차량 화살표 박스 모두 하단 내비 높이에 반영된다`() {
        val driving = HudRenderPolicy.bottomNavHeight(walking = false, arrowBox = true)
        val none = HudRenderPolicy.bottomNavHeight(walking = false, arrowBox = false)
        val walking = HudRenderPolicy.bottomNavHeight(walking = true, arrowBox = false)
        assertTrue("도보 상자가 가장 높다", walking > driving)
        assertTrue("화살표 박스가 없을 때가 가장 낮다", none < driving)
        // 배너는 하단 내비가 높을수록 위로 올라간다
        val h = 640f
        assertTrue(
            warn(480f, h, walking = true, arrowBox = false)[1] <
                warn(480f, h, walking = false, arrowBox = true)[1]
        )
    }

    // ── 우선순위(한 줄만) ─────────────────────────────────────────────────

    @Test
    fun `여러 경고가 겹쳐도 가장 급한 한 줄만 나온다`() {
        // 과속 + 보호구역 안 + 카메라 → 과속
        val all = HudRenderPolicy.warningBanner(
            HudRenderPolicy.WarningInput(
                overSpeed = true, speedKmh = 38, speedLimitKmh = 30,
                inSchoolZone = true, schoolZoneName = "효제초등학교",
                cameraDistM = 80, cameraLimitKmh = 30
            )
        )
        assertEquals(HudRenderPolicy.WARNING_PRIORITY_OVERSPEED, all!!.priority)
        assertTrue(all.text.contains("과속"))
        assertTrue(all.blinking)

        // 보호구역 안 + 카메라 → 보호구역
        val zone = HudRenderPolicy.warningBanner(
            HudRenderPolicy.WarningInput(
                inSchoolZone = true, schoolZoneName = "효제초등학교", cameraDistM = 80
            )
        )
        assertEquals(HudRenderPolicy.WARNING_PRIORITY_SCHOOL_ZONE_IN, zone!!.priority)
        assertEquals("! 효제초등학교 안 · 서행", zone.text)

        // 구간단속 + 카메라 → 구간단속
        val section = HudRenderPolicy.warningBanner(
            HudRenderPolicy.WarningInput(sectionRemainingM = 820, sectionAvgKmh = 62f, cameraDistM = 120)
        )
        assertEquals(HudRenderPolicy.WARNING_PRIORITY_SECTION, section!!.priority)
        assertTrue(section.text.contains("구간단속"))
        assertTrue(section.text.contains("820m"))

        // 보호구역 진입 전 + 카메라 → 보호구역 진입 전
        val ahead = HudRenderPolicy.warningBanner(
            HudRenderPolicy.WarningInput(schoolZoneDistM = 120, schoolZoneName = "효제초등학교", cameraDistM = 300)
        )
        assertEquals(HudRenderPolicy.WARNING_PRIORITY_SCHOOL_ZONE_AHEAD, ahead!!.priority)
        assertEquals("! 120m 앞 효제초등학교", ahead.text)
        assertFalse(ahead.blinking)
    }

    @Test
    fun `카메라만 있으면 카메라 경고 한 줄`() {
        val cam = HudRenderPolicy.warningBanner(
            HudRenderPolicy.WarningInput(cameraDistM = 320, cameraLimitKmh = 50)
        )
        assertEquals(HudRenderPolicy.WARNING_PRIORITY_CAMERA, cam!!.priority)
        assertEquals("! 320m 전방 과속카메라 · 제한 50km/h", cam.text)
    }

    @Test
    fun `경고가 없으면 배너를 그리지 않는다`() {
        assertNull(HudRenderPolicy.warningBanner(HudRenderPolicy.WarningInput()))
        // v6.7 (1): 카메라 표시 상한이 속도별 탄력 범위 최대 1,000m 로 확대 — 1,001m 밖은 알리지 않는다
        assertNull(HudRenderPolicy.warningBanner(HudRenderPolicy.WarningInput(cameraDistM = 1001)))
        assertTrue(HudRenderPolicy.warningBanner(HudRenderPolicy.WarningInput(cameraDistM = 900)) != null)
        // 거리 미확인(-1)은 경고가 아니다
        assertNull(HudRenderPolicy.warningBanner(HudRenderPolicy.WarningInput(schoolZoneDistM = -1)))
    }

    @Test
    fun `1km 넘는 거리는 킬로미터로 줄여 쓴다`() {
        val far = HudRenderPolicy.warningBanner(
            HudRenderPolicy.WarningInput(schoolZoneDistM = 1240, schoolZoneName = "만수초등학교")
        )
        assertTrue(far!!.text.contains("1.2km"))
    }

    // ── 사각형 겹침 계산 자체 ─────────────────────────────────────────────

    @Test
    fun `사각형 겹침 계산은 경계 접촉을 겹침으로 보지 않는다`() {
        val a = floatArrayOf(0f, 0f, 100f, 50f)
        val b = floatArrayOf(0f, 50f, 100f, 100f)   // 아래에 딱 붙음
        assertFalse(HudRenderPolicy.rectsIntersect(a, b))
        val c = floatArrayOf(0f, 49f, 100f, 100f)   // 1px 겹침
        assertTrue(HudRenderPolicy.rectsIntersect(a, c))
    }
}
