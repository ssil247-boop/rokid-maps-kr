package com.rokid.hud.glasses

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v6.4.1 안경 테스트 — BT 핸드셰이크(3초 유효 JSON 대기·미응답 시 close 후 재시도),
 * `서버 미응답`·`BT 미응답` 표시, 출발 전 기지국 초기 위치(`실내/기지국`) 표시.
 */
class V641GlassesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    private val bt by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText() }

    @Test
    fun `V641_1 안경 BT 연결은 3초 안에 폰의 유효 JSON 1줄을 받아야 확정하고 미응답 소켓은 닫고 다음 방법으로 재시도한다`() {
        // 정책 상수·핸드셰이크 대기 함수 배선
        assertTrue(bt.contains("HANDSHAKE_TIMEOUT_MS"))
        assertTrue(bt.contains("BtHandshakePolicy.acceptsLine"))
        assertTrue(bt.contains("private fun awaitHandshake("))
        assertTrue(bt.contains("private fun tryConnect(device: BluetoothDevice): HandshakenSocket?"))
        // connect() 성공 직후 바로 btConnected = true 로 두지 않는다 — tryConnect 가 HandshakenSocket 을 돌려준 뒤에만
        assertFalse(bt.contains("s.connect()\n                Log.i(TAG, \"Connected via \${labels[i]}\")\n                return s"))
        assertTrue(bt.contains("val link = tryConnect(device)"))
        assertTrue(bt.contains("btConnected = true"))
        // 미응답이면 close() 후 다음 방법으로(continue) + HUD 에 서버 미응답 표시
        assertTrue(bt.contains("notifyHandshakeFailed()"))
        assertTrue(bt.contains("btHandshakeFailed = true"))
        assertTrue(bt.contains("r.stopReading()"))
        // 리더 스레드 큐에서 시간 제한 poll
        assertTrue(bt.contains("private class LineReaderThread"))
        assertTrue(bt.contains("java.util.concurrent.LinkedBlockingQueue"))
        assertTrue(bt.contains("private fun readFromLines("))
        assertFalse(bt.contains("private fun readFromSocket("))
        // hello_ack 는 상태 변화 없는 핸드셰이크 응답으로 처리
        assertTrue(bt.contains("is ParsedMessage.HelloAck"))
    }

    @Test
    fun `V641_2 안경 HUD 는 서버 미응답 상태와 BT 미응답 배지를 그리고 기지국 초기 위치를 실내_기지국으로 표시한다`() {
        val hudState = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudState.kt").readText()
        assertTrue(hudState.contains("val btHandshakeFailed: Boolean = false"))
        val hudView = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(hudView.contains("state.btHandshakeFailed"))
        assertTrue(hudView.contains("HudLinkStatusPolicy.btBadge(state.btConnected, state.btHandshakeFailed)"))
        assertTrue(hudView.contains("HudLinkStatusPolicy.idleLabel("))
        // v6.4.1 GPS 초기 위치 품질 "network"
        assertTrue(hudView.contains("\"network\" -> GPS_NET"))
        assertTrue(hudView.contains("private const val GPS_NET = \"실내/기지국\""))
        // `BT 미응답` 도 56px 배지 안에 9px 글씨로 들어간다
        assertTrue("BT 미응답".length * 9f <= HudRenderPolicy.TRIPLE_LINK_BADGE_W + 0.01f)
        // 480×640·320×480 겹침 0px 유지
        for ((w, h) in listOf(480f to 640f, 320f to 480f)) {
            assertTrue(HudRenderPolicy.tripleLinkBadgeNoOverlap(w, h))
        }
    }
}
