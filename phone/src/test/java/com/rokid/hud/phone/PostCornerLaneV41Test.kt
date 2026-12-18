package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * v4.1 **교차로 통과 후 카메라 차선폭·중심 보정** — `RoadVanishingEstimator.estimateLane`·
 * `CornerCameraAssistPolicy`(10초 창·1~2회 스냅샷)·`CornerCameraAssist.updatePostCorner`·서비스 배선 테스트.
 */
class PostCornerLaneV41Test {

    private val W = RoadVanishingEstimator.SAMPLE_W
    private val H = RoadVanishingEstimator.SAMPLE_H

    /** 행 y 의 중심 cx, 반폭 half(px)로 합성 도로 이미지(안 210, 밖 60)를 만든다. */
    private fun roadImage(cx: (Int) -> Float, half: (Int) -> Float, w: Int = W, h: Int = H): IntArray {
        val lum = IntArray(w * h)
        for (y in 0 until h) {
            val c = cx(y)
            val hw = half(y)
            for (x in 0 until w) {
                lum[y * w + x] = if (abs(x - c) <= hw) 210 else 60
            }
        }
        return lum
    }

    @Test
    fun `기준 차선폭 도로는 widthScale 1_0 · centerOffset 0 근처다`() {
        // 기준 폭 0.55 * W = 35.2px → 반폭 17.6
        val img = roadImage(cx = { W / 2f - 0.5f }, half = { _ -> 17.6f })
        val g = RoadVanishingEstimator.estimateLane(img, W, H)
        assertTrue("신뢰도 ${g.confidence}", g.confidence > 0.5f)
        assertEquals(1.0f, g.widthScale, 0.06f)
        assertTrue("offset=${g.centerOffset}", abs(g.centerOffset) < 0.05f)
    }

    @Test
    fun `좁은 차선은 widthScale 이 작아지고 넓은 차선은 커지며 0_75~1_25 로 제한된다`() {
        val narrow = roadImage(cx = { W / 2f - 0.5f }, half = { _ -> 12f })
        val gn = RoadVanishingEstimator.estimateLane(narrow, W, H)
        assertTrue("좁은 차선 widthScale=${gn.widthScale}", gn.widthScale in 0.75f..0.95f)
        assertTrue(gn.widthScale < 1.0f)

        val wide = roadImage(cx = { W / 2f - 0.5f }, half = { _ -> 24f })
        val gw = RoadVanishingEstimator.estimateLane(wide, W, H)
        assertTrue("넓은 차선 widthScale=${gw.widthScale}", gw.widthScale in 1.05f..1.25f)

        val veryNarrow = roadImage(cx = { W / 2f - 0.5f }, half = { _ -> 2f })
        val gvn = RoadVanishingEstimator.estimateLane(veryNarrow, W, H)
        assertTrue(gvn.widthScale >= RoadVanishingEstimator.MIN_LANE_WIDTH_SCALE)
        val veryWide = roadImage(cx = { W / 2f - 0.5f }, half = { _ -> 31f })
        val gvw = RoadVanishingEstimator.estimateLane(veryWide, W, H)
        assertTrue(gvw.widthScale <= RoadVanishingEstimator.MAX_LANE_WIDTH_SCALE)
    }

    @Test
    fun `차로 중심이 오른쪽으로 치우치면 centerOffset 이 양수, 왼쪽이면 음수다`() {
        val right = roadImage(cx = { W / 2f - 0.5f + 8f }, half = { _ -> 17.6f })
        val gr = RoadVanishingEstimator.estimateLane(right, W, H)
        assertTrue("offset=${gr.centerOffset}", gr.centerOffset in 0.08f..0.6f)
        assertTrue(gr.centerOffset > 0f)

        val left = roadImage(cx = { W / 2f - 0.5f - 8f }, half = { _ -> 17.6f })
        val gl = RoadVanishingEstimator.estimateLane(left, W, H)
        assertTrue("offset=${gl.centerOffset}", gl.centerOffset in -0.6f..-0.08f)

        // 좌우 대칭이면 0
        val center = roadImage(cx = { W / 2f - 0.5f }, half = { _ -> 17.6f })
        assertTrue(abs(RoadVanishingEstimator.estimateLane(center, W, H).centerOffset) < 0.05f)
    }

    @Test
    fun `평평한 화면이나 너무 작은 배열은 차선 보정 1_0·0_0 폴백이다`() {
        val flat = IntArray(W * H) { 120 }
        val g = RoadVanishingEstimator.estimateLane(flat, W, H)
        assertEquals(LaneGeometry.IDENTITY, g)
        assertEquals(1f, g.widthScale, 1e-6f)
        assertEquals(0f, g.centerOffset, 1e-6f)

        assertEquals(LaneGeometry.IDENTITY, RoadVanishingEstimator.estimateLane(IntArray(10), 4, 2))
        assertEquals(LaneGeometry.IDENTITY, RoadVanishingEstimator.estimateLane(IntArray(0), 0, 0))
        // 신뢰도 낮은 값은 sanitizeLane 이 IDENTITY 로 정리
        assertEquals(LaneGeometry.IDENTITY, RoadVanishingEstimator.sanitizeLane(LaneGeometry(1.2f, 0.5f, 0.05f)))
        val clamped = RoadVanishingEstimator.sanitizeLane(LaneGeometry(9f, -9f, 0.9f))
        assertEquals(RoadVanishingEstimator.MAX_LANE_WIDTH_SCALE, clamped.widthScale, 1e-6f)
        assertEquals(-1f, clamped.centerOffset, 1e-6f)
    }

    @Test
    fun `교차로 통과 후 10초 안에 최대 2회만 스냅샷을 찍는다`() {
        assertEquals(10_000L, CornerCameraAssistPolicy.POST_CORNER_WINDOW_MS)
        assertTrue(CornerCameraAssistPolicy.POST_CORNER_MAX_SNAPSHOTS in 1..2)
        assertEquals(2, CornerCameraAssistPolicy.POST_CORNER_MAX_SNAPSHOTS)

        fun ok(
            switchOn: Boolean = true, navigating: Boolean = true, indoor: Boolean = false,
            hasFix: Boolean = true, perm: Boolean = true, ms: Long = 1000L
        ) = CornerCameraAssistPolicy.shouldRecalibrateAfterCorner(switchOn, navigating, indoor, hasFix, perm, ms)

        assertTrue(ok(ms = 0L))
        assertTrue(ok(ms = 10_000L))
        assertFalse("10초 밖", ok(ms = 10_001L))
        assertFalse("통과 전(-)", ok(ms = -1L))
        assertFalse("스위치 OFF", ok(switchOn = false))
        assertFalse("안내 아님", ok(navigating = false))
        assertFalse("주차장·건물 내", ok(indoor = true))
        assertFalse("위치 없음", ok(hasFix = false))
        assertFalse("권한 없음", ok(perm = false))

        val interval = CornerCameraAssistPolicy.POST_CORNER_SNAPSHOT_INTERVAL_MS
        assertTrue("첫 스냅샷 즉시", CornerCameraAssistPolicy.dueForPostCornerSnapshot(0, 0L, 1000L))
        assertFalse(CornerCameraAssistPolicy.dueForPostCornerSnapshot(1, 1000L, 1000L + interval - 1))
        assertTrue(CornerCameraAssistPolicy.dueForPostCornerSnapshot(1, 1000L, 1000L + interval))
        assertFalse("2회 찍었으면 더 안 찍는다", CornerCameraAssistPolicy.dueForPostCornerSnapshot(2, 1000L, 1000L + interval * 10))
    }

    @Test
    fun `카메라 보조와 서비스가 교차로 통과 후 차선폭 중심 보정을 배선한다`() {
        val assist = repoFile("phone/src/main/java/com/rokid/hud/phone/CornerCameraAssist.kt").readText()
        assertTrue(assist.contains("fun updatePostCorner("))
        assertTrue(assist.contains("RoadVanishingEstimator.estimateLane("))
        assertTrue(assist.contains("RoadVanishingEstimator.sanitizeLane("))
        assertTrue(assist.contains("fun lastLaneGeometry("))
        assertTrue(assist.contains("POST_CORNER_WINDOW_MS"))
        assertTrue(assist.contains("POST_CORNER_MAX_SNAPSHOTS"))

        val est = repoFile("phone/src/main/java/com/rokid/hud/phone/RoadVanishingEstimator.kt").readText()
        assertTrue(est.contains("data class LaneGeometry("))
        assertTrue(est.contains("fun estimateLane("))
        assertTrue(est.contains("fun sanitizeLane("))
        assertTrue(est.contains("const val REF_LANE_WIDTH_FRAC"))
        assertTrue(est.contains("const val MIN_LANE_WIDTH_SCALE"))
        assertTrue(est.contains("const val MAX_LANE_WIDTH_SCALE"))

        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("private fun noteCornerPassed("))
        assertTrue(svc.contains("private fun postCornerLaneGeometry("))
        assertTrue(svc.contains("noteCornerPassed(lastSentStepManeuver)"))
        assertTrue(svc.contains("lastSentStepManeuver = step.maneuver"))
        assertTrue(svc.contains("CornerCameraAssistPolicy.shouldRecalibrateAfterCorner("))
        assertTrue(svc.contains("assist.updatePostCorner("))
        assertTrue(svc.contains("laneWidthScale = laneGeo.widthScale"))
        assertTrue(svc.contains("laneCenterOffset = laneGeo.centerOffset"))

        val msg = repoFile("shared/src/main/java/com/rokid/hud/shared/protocol/Messages.kt").readText()
        assertTrue(msg.contains("val laneWidthScale: Float = 1.0f"))
        assertTrue(msg.contains("val laneCenterOffset: Float = 0.0f"))
        val consts = repoFile("shared/src/main/java/com/rokid/hud/shared/protocol/ProtocolConstants.kt").readText()
        assertTrue(consts.contains("const val FIELD_LANE_WIDTH_SCALE = \"lnWSc\""))
        assertTrue(consts.contains("const val FIELD_LANE_CENTER_OFFSET = \"lnCOff\""))
        val codec = repoFile("shared/src/main/java/com/rokid/hud/shared/protocol/ProtocolCodec.kt").readText()
        assertTrue(codec.contains("FIELD_LANE_WIDTH_SCALE"))
        assertTrue(codec.contains("FIELD_LANE_CENTER_OFFSET"))
    }

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative (cwd=${File("").absolutePath})")
    }
}
