package com.rokid.hud.glasses

import android.content.ContextWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.71.1 긴급 핫픽스 회귀 테스트 — **안경앱 실행 즉시 NullPointerException 크래시**.
 *
 * v0.71 `HudView.kt` 는 `var state: HudState = HudState()` 보다 **위**에 선언된 Paint 필드 초기화에서
 * `hudBrightGreen`/`hudGreen`/`hudDimGreen` → `eyeDimFactor` → `state.eyeMode` 를 읽었다.
 * 생성자 실행 중에는 `state` 백킹 필드가 아직 null 이라 100% 크래시했다.
 *
 * 방지 규칙:
 *  1. `eyeDimFactor` 게터는 `state` 를 nullable 지역변수로 받아 null 을 방어한다(없으면 배율 1f).
 *  2. `state` 선언 줄 이전의 필드 초기화 코드는 `state` 를 직접 읽지 않는다(`lateinit` 없음).
 *  3. 실제로 `HudView` 를 생성해도 크래시하지 않고, `state.eyeMode` 에 따라 디밍 배율이 계산된다.
 */
class V0711HotfixTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative (cwd=${File("").absolutePath})")
    }

    private val hudView: String by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }

    /** JVM 단위 테스트용 최소 Context — View/Paint 스텁은 returnDefaultValues 로 기본값을 돌려준다. */
    private class TestContext : ContextWrapper(null)

    @Test
    fun `V0711_h1 eyeDimFactor 게터는 state 초기화 전에 불려도 null 을 방어한다`() {
        val fn = hudView.substringAfter("private val eyeDimFactor: Float").substringBefore("private val hudBrightGreen")
        assertTrue("nullable 지역변수로 받아야 한다", fn.contains("val s: HudState? = state"))
        assertTrue("s != null 일 때만 s.eyeMode 를 읽어야 한다", fn.contains("s != null && com.rokid.hud.shared.guide.EyeComfortPolicy.isDim(s.eyeMode)"))
        assertFalse("state 를 곧바로 읽으면 생성 중 NPE", fn.contains("isDim(state.eyeMode)"))
        assertTrue("state 가 없으면 디밍 없음(1f)", fn.contains("DIM_ALPHA_SCALE else 1f"))
    }

    @Test
    fun `V0711_h2 state 선언 이전 필드 초기화는 state 를 읽지 않고 lateinit 도 없다`() {
        val idx = hudView.indexOf("    var state: HudState = HudState()")
        assertTrue("state 선언 줄을 찾지 못했습니다", idx > 0)
        val before = hudView.substring(0, idx)
        // state 를 읽는 코드가 초기화 구역에 하나라도 있으면 생성자 크래시 위험
        assertFalse("state 선언 이전에 state. 참조가 있다", before.contains("state."))
        assertFalse("HudView 에 lateinit 이 있다", before.contains("lateinit") || hudView.contains("lateinit"))
        // 실제 크래시 지점: Paint 필드 초기화가 hud 색 게터를 부른다(25곳 이상)
        val paintInits = Regex("""Paint\([^)]*\)\.apply \{""").findAll(before).count()
        val hudColorRefs = Regex("""color = (hudBrightGreen|hudGreen|hudDimGreen)|\b(hudBrightGreen|hudGreen|hudDimGreen)$""", RegexOption.MULTILINE)
            .findAll(before).count()
        assertTrue("Paint 초기화 $paintInits 곳", paintInits >= 25)
        assertTrue("hud 색 게터 참조 $hudColorRefs 곳", hudColorRefs >= 20)
        // hud 색 게터 3종은 모두 eyeDimFactor 를 거친다
        assertTrue(hudView.contains("private val hudBrightGreen: Int get() = alphaScale(baseBrightGreen, textAlpha * eyeDimFactor)"))
        assertTrue(hudView.contains("private val hudGreen: Int get() = alphaScale(baseGreen, textAlpha * eyeDimFactor)"))
        assertTrue(hudView.contains("private val hudDimGreen: Int get() = alphaScale(baseDimGreen, textAlpha * eyeDimFactor)"))
    }

    @Test
    fun `V0711_h3 HudView 생성 시 크래시하지 않고 eyeMode 에 따라 디밍 배율이 바뀐다`() {
        val view = HudView(TestContext()) // v0.71 은 이 생성자에서 NullPointerException 이었다
        val getter = HudView::class.java.getDeclaredMethod("getEyeDimFactor")
        getter.isAccessible = true
        // 생성 직후 기본 state(eyeMode=0) → 디밍 없음
        assertEquals(1f, getter.invoke(view) as Float, 0.0001f)
        // 테두리+디밍 비트(2) → 배율 0.62
        view.state = HudState(eyeMode = com.rokid.hud.shared.guide.EyeComfortPolicy.MODE_BORDER_DIM)
        assertEquals(
            com.rokid.hud.shared.guide.EyeComfortPolicy.DIM_ALPHA_SCALE,
            getter.invoke(view) as Float, 0.0001f
        )
        // 최소 표시 비트(1)만 → 디밍 아님
        view.state = HudState(eyeMode = com.rokid.hud.shared.guide.EyeComfortPolicy.MODE_MINIMAL)
        assertEquals(1f, getter.invoke(view) as Float, 0.0001f)
    }

    @Test
    fun `V0711_h4 미니맵 외곽선 캐시는 출발지 도착지 두 도형을 매 프레임 다시 디코드하지 않는다`() {
        val fn = hudView.substringAfter("private fun drawTriplePlaceOutline(").substringBefore("private fun drawTripleRouteArrow")
        assertTrue("문자열별 캐시를 쓴다", fn.contains("outlineCacheByKey[encoded]"))
        assertTrue(fn.contains("PlaceOutlineCodec.decodeLayered(encoded)"))
        assertTrue(fn.contains("outlineCacheLayers"))
        assertTrue(hudView.contains("private val outlineCacheByKey = HashMap<String, List<Pair<Int, List<FloatArray>>>>()"))
    }
}
