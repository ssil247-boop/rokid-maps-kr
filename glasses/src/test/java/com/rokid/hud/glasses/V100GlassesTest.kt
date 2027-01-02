package com.rokid.hud.glasses

import com.rokid.hud.shared.guide.UnderpassSideArrowPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.00 (versionCode 106) 안경 HUD 테스트 — #4 `v1.00-UNDERPASS-SIDE-LEFT-DOUBLE-MIRROR-01`.
 *
 * 발니님 발견(2027-01-02 10:49 v0.99 `preview_03` 육안 검수): 지하차도 옆길 좌측(`side_left`) 중앙 확장에서
 * `PovBox(mirror = side < 0)` 가 이미 X축을 대칭하는데 `underpassSideArrowPts(side = if (mirror) -1 else 1, …)`
 * 가 `-1` 을 한 번 더 넘겨 이중 반전(+1)되며 중앙 화살표가 아치 안(우측)으로 그려졌다.
 * 수정: 로컬 점열은 항상 `side = 1` 로 고정하고 미러링은 PovBox 만 담당(하단 3분할·POV 와 같은 규칙).
 */
class V100GlassesTest {

    private fun repoFile(rel: String): File {
        var dir = File("").absoluteFile
        while (dir != null) {
            val f = File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val hudView by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }

    @Test
    fun `V100_4 중앙 확장 지하차도 옆길은 로컬 side=1 로 그리고 미러는 PovBox 만 한다`() {
        val expandFn = hudView.substringAfter("private fun drawConfusingMidExpand(").substringBefore("private fun drawMidExpandLabel(")
        assertTrue("로컬 side=1 고정", expandFn.contains("underpassSideArrowPts(side = 1, lw = 220f, lh = 100f, topInset = 12f)"))
        assertFalse("이중 반전 제거", expandFn.contains("underpassSideArrowPts(side = if (mirror) -1 else 1"))
        assertTrue("PovBox 가 미러 담당", expandFn.contains("PovBox(floatArrayOf(r[0] + 6f, top + 2f, r[2] - 6f, bottom - 2f), 220f, 100f, mirror)"))
        // POV·하단 3분할과 같은 규칙(로컬 side=1 + PovBox 미러)
        val povFn = hudView.substringAfter("private fun drawPovUnderpassSide(").substringBefore("private fun drawPovOverpassBelow(")
        assertTrue(povFn.contains("underpassSideArrowPts(side = 1, lw = 172f, lh = 89f, topInset = 3f, n = 36)"))
        // 지하차도 아치 안에 진행 화살표를 그리지 않는 정책 유지
        assertFalse(UnderpassSideArrowPolicy.ARCH_FORWARD_ARROW_ALLOWED)
    }

    @Test
    fun `V100_4 side_left 확장에서 화살표는 아치(우측) 밖 왼쪽으로 휘고 이중 반전이면 우측으로 간다`() {
        // 실제 중앙 확장 레이아웃(480×640)의 PovBox 매핑을 그대로 계산한다
        val w = 480f; val h = 640f
        val r = HudRenderPolicy.confusingExpandRect(w, h)
        val top = r[1]; val bottom = r[3]
        val box = floatArrayOf(r[0] + 6f, top + 2f, r[2] - 6f, bottom - 2f)
        val lw = 220f; val lh = 100f
        val s = minOf((box[2] - box[0]) / lw, (box[3] - box[1]) / lh)
        val ox = box[0] + ((box[2] - box[0]) - lw * s) / 2f
        val oy = box[1] + ((box[3] - box[1]) - lh * s) / 2f
        // PovBox(mirror = true) — side_left
        fun px(localX: Float): Float = ox + (lw - localX) * s
        val cx = w / 2f

        val fixed = UnderpassSideArrowPolicy.sample(1, 32) // 수정: 로컬 항상 side=1
        val fixedStartX = px(fixed.first()[0] * lw)
        val fixedTipX = px(fixed.last()[0] * lw)
        assertTrue("수정 후 화살표 끝(↖)은 왼쪽 절반: tip=$fixedTipX cx=$cx", fixedTipX < cx - 40f)
        assertTrue("수정 후 화살표 시작(중앙)은 아치 왼쪽 가장자리 근처: start=$fixedStartX", fixedStartX > cx && fixedStartX < cx + 60f)
        assertTrue("화살표는 시작보다 왼쪽으로 휜다", fixedTipX < fixedStartX - 80f)

        // 지하차도 아치(로컬 18..92 → 미러 시 128..202)는 오른쪽 절반에 남는다
        val archLeft = px(92f); val archRight = px(18f)
        val archCenter = (archLeft + archRight) / 2f
        assertTrue("아치는 오른쪽 절반: ${archLeft}..${archRight}", archLeft > cx && archRight > archLeft)
        assertTrue("화살표 끝이 아치 중심보다 왼쪽", fixedTipX < archCenter - 100f)

        // 이중 반전(버그: 미러된 상자에 side=-1)이면 끝이 다시 오른쪽(아치 안)으로 간다 — 회귀 방지용 수치 근거
        val buggy = UnderpassSideArrowPolicy.sample(-1, 32)
        val buggyTipX = px(buggy.last()[0] * lw)
        assertTrue("이중 반전이면 끝이 오른쪽(아치 안): $buggyTipX", buggyTipX > cx + 40f)
        assertTrue("버그와 수정의 방향이 반대", (buggyTipX > cx) != (fixedTipX > cx))

        // y 매핑(위로 상승)은 미러와 무관
        val fixedTipY = oy + (12f + fixed.last()[1] * (lh - 12f)) * s
        val fixedStartY = oy + (12f + fixed.first()[1] * (lh - 12f)) * s
        assertTrue("화살표는 위로 올라간다: tip=$fixedTipY start=$fixedStartY", fixedTipY < fixedStartY)
        assertEquals("PovBox 비율 유지", s > 0f, true)
    }
}
