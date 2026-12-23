package com.rokid.hud.glasses

import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.70 파이프라인 통합 테스트 — `폰 StateMessage → ProtocolCodec.encodeState → decode → BluetoothClient 매핑 → HudState → HudView`.
 *
 * Android 런타임(BluetoothClient/HudView)을 직접 실행하지 않고, 프로토콜 왕복은 실제 코덱으로,
 * 배선은 소스 계약으로 검증한다. 실기기·실블루투스 렌더는 미확인.
 */
class V070PipelineTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    @Test
    fun `V070_P1 StateMessage 5필드와 휴게소 필드가 프로토콜을 왕복한다`() {
        val msg = StateMessage(
            latitude = 37.5, longitude = 127.0, bearing = 90f, speed = 10f, accuracy = 5f,
            guideSeq = 7, guideActive = true,
            arrivalSummary = "12분 · 664m · 886걸음 · 35kcal", arrivalEco = "도보 886걸음 · 35kcal",
            alightAlert = "내리세요 · 시청역",
            restAreaName = "횡성휴게소", restAreaDistM = 1200, restAreaText = "횡성휴게소 1.2km",
            originOutline = "37.5,126.6;37.51,126.6;37.51,126.61;37.5,126.6",
            destOutline = "37.52,126.67;37.521,126.67;37.521,126.671;37.52,126.67"
        )
        val decoded = (ProtocolCodec.decode(ProtocolCodec.encodeState(msg)) as ParsedMessage.State).msg
        assertEquals(7, decoded.guideSeq)
        assertTrue(decoded.guideActive)
        assertEquals(msg.arrivalSummary, decoded.arrivalSummary)
        assertEquals(msg.arrivalEco, decoded.arrivalEco)
        assertEquals(msg.alightAlert, decoded.alightAlert)
        assertEquals("횡성휴게소", decoded.restAreaName)
        assertEquals(1200, decoded.restAreaDistM)
        assertEquals("횡성휴게소 1.2km", decoded.restAreaText)
        // 구버전 메시지(필드 없음)는 기본값
        val plain = (ProtocolCodec.decode("""{"t":"state","lat":37.5,"lng":126.6,"bearing":0,"speed":0,"accuracy":5}""") as ParsedMessage.State).msg
        assertEquals(0, plain.guideSeq)
        assertEquals("", plain.restAreaName)
        assertEquals(-1, plain.restAreaDistM)
    }

    @Test
    fun `V070_P2 BluetoothClient 매핑이 복원 필드와 휴게소를 HudState 로 옮긴다`() {
        val bt = repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText()
        // v6.3 5필드(폰 빌더에서 누락됐던)가 안경에서 그대로 복사된다
        assertTrue(bt.contains("guideSeq = parsed.msg.guideSeq"))
        assertTrue(bt.contains("guideActive = parsed.msg.guideActive"))
        assertTrue(bt.contains("arrivalSummary = parsed.msg.arrivalSummary"))
        assertTrue(bt.contains("arrivalEco = parsed.msg.arrivalEco"))
        assertTrue(bt.contains("alightAlert = parsed.msg.alightAlert"))
        // v0.70 휴게소
        assertTrue(bt.contains("restAreaName = parsed.msg.restAreaName"))
        assertTrue(bt.contains("restAreaDistM = parsed.msg.restAreaDistM"))
        assertTrue(bt.contains("restAreaText = parsed.msg.restAreaText"))
        // 외곽선: 빈 값이면 직전 유지(안내 중), 안내 밖이면 비움
        assertTrue(bt.contains("originOutline = parsed.msg.originOutline.ifEmpty { if (parsed.msg.guideActive) currentState.originOutline else \"\" }"))
        assertTrue(bt.contains("destOutline = parsed.msg.destOutline.ifEmpty { if (parsed.msg.guideActive) currentState.destOutline else \"\" }"))
    }

    @Test
    fun `V070_P3 HudState 와 HudView 가 새 필드를 이어받는다`() {
        val state = HudState(
            restAreaName = "횡성휴게소", restAreaDistM = 1200, restAreaText = "횡성휴게소 1.2km",
            guideSeq = 7, guideActive = true, arrivalSummary = "요약", arrivalEco = "친환경", alightAlert = "내리세요"
        )
        assertEquals("횡성휴게소", state.restAreaName)
        assertEquals(1200, state.restAreaDistM)
        assertEquals(-1, HudState().restAreaDistM)
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("state.restAreaText"))
        assertTrue(view.contains("state.guideActive"))
        assertTrue(view.contains("state.arrivalSummary"))
        assertTrue(view.contains("state.alightAlert"))
    }

    @Test
    fun `V070_P4 폰 빌더의 5필드는 currentStateMessage 와 같은 값을 쓴다`() {
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        val loc = svc.substring(svc.indexOf("StateMessage(outLat, outLng, displayBearing, speedForNav"))
            .substringBefore("// v5.4: 순정 내비 연동 중")
        assertTrue(loc.contains("guideSeq = guideSeq"))
        assertTrue(loc.contains("guideActive = navigationManager?.isNavigating == true || isDemoRunning()"))
        assertTrue(loc.contains("arrivalSummary = arrivalSummaryText"))
        assertTrue(loc.contains("arrivalEco = arrivalEcoText"))
        assertTrue(loc.contains("alightAlert = navigationManager?.alightAlertText.orEmpty()"))
        // 이 값들이 실제로 폰 서비스에 정의된 필드/함수인지
        assertTrue(svc.contains("arrivalSummaryText"))
        assertTrue(svc.contains("arrivalEcoText"))
    }
}
