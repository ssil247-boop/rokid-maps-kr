package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.util.Locale

/**
 * v0.70 (opt P1-1 / P3-1): **State 빌더 골든 테스트** — 리플렉션으로 [StateMessage] 의 모든 필드를 얻어
 * `HudStreamingService` 의 세 빌더(`currentStateMessage`, GPS fix 인라인, `demoStateMessage`)가
 * 하나도 빠짐없이 같은 필드 집합을 싣는지 검사한다.
 *
 * v6.3 에서 `guideSeq`·`guideActive` 등 5개 필드가 GPS fix 인라인 빌더에서 누락돼 0.8초마다
 * 안경 값이 초기화되는 회귀가 있었다. 앞으로 같은 누락이 생기면 이 테스트가 즉시 실패한다.
 */
class StateBuilderGoldenTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative (cwd=${File("").absolutePath})")
    }

    private val serviceSrc: String by lazy {
        repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
    }

    /** StateMessage 의 모든 프로퍼티 이름(자바 필드 + 코틀린 getter 기준). */
    private val stateFields: List<String> by lazy {
        val names = LinkedHashSet<String>()
        for (f in StateMessage::class.java.declaredFields) {
            if (f.isSynthetic) continue
            val n = f.name
            if (n.startsWith("$") || n == "Companion") continue
            names.add(n)
        }
        // 일부 JVM 에서 declaredFields 가 비어 보이면 getter 에서도 보완
        for (m in StateMessage::class.java.declaredMethods) {
            val n = m.name
            if (n.startsWith("get") && m.parameterCount == 0) {
                val p = n.substring(3).replaceFirstChar { it.lowercase(Locale.US) }
                if (p !in names) names.add(p)
            }
        }
        names.toList()
    }

    /** 위치 생성자 인자 5개는 이름 없이 넘긴다. */
    private val positional = setOf("latitude", "longitude", "bearing", "speed", "accuracy")

    /** 빌더가 아니라 후처리(`applyMirrorOverlay`·`applyArDirectionOverride`·`broadcastState`)로 채워지는 필드. */
    private val postApplied = setOf(
        "mirrorMode", "mirrorSource", "mirrorEtaText", "mirrorRemainText", "mirrorLaneHint",
        "mirrorLaneCodes", "mirrorChipText", "mirrorChipKind", "mirrorMiniMap", "mirrorBoxKind",
        "mirrorBoxVariant", "mirrorBoxTitle", "mirrorBoxSubtitle", "mirrorBoxLaneHint",
        "mirrorBoxLaneCodes", "mirrorBoxDistM", "autoExitText", "autoExitNow", "arDirectionOverride"
    )

    private fun blockCurrent(): String {
        val start = serviceSrc.indexOf("private fun currentStateMessage()")
        assertTrue("currentStateMessage 를 찾지 못함", start >= 0)
        val end = serviceSrc.indexOf("private fun walkArStateFor", start)
        return serviceSrc.substring(start, if (end > start) end else serviceSrc.length)
    }

    private fun blockOnLocation(): String {
        val start = serviceSrc.indexOf("StateMessage(outLat, outLng, displayBearing, speedForNav")
        assertTrue("GPS fix 인라인 StateMessage 빌더를 찾지 못함", start >= 0)
        val end = serviceSrc.indexOf("// v5.4: 순정 내비 연동 중", start)
        assertTrue("GPS fix 빌더 끝 표지를 찾지 못함", end > start)
        return serviceSrc.substring(start, end)
    }

    private fun blockDemo(): String {
        val start = serviceSrc.indexOf("private fun demoStateMessage")
        assertTrue("demoStateMessage 를 찾지 못함", start >= 0)
        val end = serviceSrc.indexOf("\n    private fun ", start + 20)
        return serviceSrc.substring(start, if (end > start) end else serviceSrc.length)
    }

    @Test
    fun `V070_G1 StateMessage 필드를 리플렉션으로 얻는다`() {
        assertTrue("필드 수가 비정상: ${stateFields.size}", stateFields.size >= 105)
        assertTrue(stateFields.contains("guideSeq"))
        assertTrue(stateFields.contains("restAreaName"))
    }

    @Test
    fun `V070_G2 State 빌더 두 곳은 모든 필드를 빠짐없이 싣는다`() {
        // 실제 주행에서 안경으로 나가는 두 빌더(currentStateMessage · GPS fix 인라인)는 StateMessage 의
        //   모든 필드를 명시적으로 싣는다. 모의주행 빌더는 간이 시뮬레이션이라 핵심 필드만 검사한다(G2-b).
        val blocks = mapOf(
            "currentStateMessage" to blockCurrent(),
            "onLocation" to blockOnLocation()
        )
        val failures = ArrayList<String>()
        for ((name, block) in blocks) {
            for (f in stateFields) {
                if (f in positional || f in postApplied) continue
                val present = Regex("\\b" + Regex.escape(f) + "\\s*=").containsMatchIn(block)
                if (!present) failures.add("$name: $f 누락")
            }
        }
        if (failures.isNotEmpty()) fail("State 빌더 필드 누락:\n" + failures.joinToString("\n"))
    }

    @Test
    fun `V070_G2b 모의주행 빌더도 핵심 12필드를 싣는다`() {
        val critical = listOf(
            "guideSeq", "guideActive", "arrivalSummary", "arrivalEco", "alightAlert",
            "originDetail", "destDetail", "originOutline", "destOutline",
            "restAreaName", "restAreaDistM", "restAreaText"
        )
        val block = blockDemo()
        val missing = critical.filter { !Regex("\\b" + Regex.escape(it) + "\\s*=").containsMatchIn(block) }
        if (missing.isNotEmpty()) fail("모의주행 빌더 누락: $missing")
    }

    @Test
    fun `V070_G3 v6시대 누락됐던 5개 필드가 GPS fix 빌더에 복원됐다`() {
        val block = blockOnLocation()
        for (f in listOf("guideSeq", "guideActive", "arrivalSummary", "arrivalEco", "alightAlert")) {
            assertTrue("GPS fix 빌더에 $f = 가 있어야 한다", Regex("\\b$f\\s*=").containsMatchIn(block))
        }
        // 값도 currentStateMessage 와 같은 출처를 쓴다
        assertTrue(block.contains("guideSeq = guideSeq"))
        assertTrue(block.contains("arrivalSummary = arrivalSummaryText"))
        assertTrue(block.contains("arrivalEco = arrivalEcoText"))
        assertTrue(block.contains("alightAlert = navigationManager?.alightAlertText.orEmpty()"))
    }

    @Test
    fun `V070_G4 후처리 필드는 applyMirrorOverlay 와 broadcastState 가 채운다`() {
        assertTrue(serviceSrc.contains("fun applyMirrorOverlay("))
        assertTrue(serviceSrc.contains("applyArDirectionOverride("))
        assertTrue(serviceSrc.contains("base.copy(autoExitText = banner, autoExitNow = autoExitNowFlag)"))
        // 후처리 목록이 실제로 StateMessage 필드인지 교차 확인
        for (f in postApplied) assertTrue("$f 는 StateMessage 필드여야 한다", stateFields.contains(f))
    }
}
