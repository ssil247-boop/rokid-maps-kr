package com.rokid.hud.shared

import com.rokid.hud.shared.protocol.ApkChunkMessage
import com.rokid.hud.shared.protocol.ApkEndMessage
import com.rokid.hud.shared.protocol.ApkResultMessage
import com.rokid.hud.shared.protocol.ApkStartMessage
import com.rokid.hud.shared.protocol.GlassesVersionMessage
import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.update.ApkTransfer
import com.rokid.hud.shared.update.ReleaseInfo
import com.rokid.hud.shared.update.ReleaseManifest
import com.rokid.hud.shared.update.UpdatePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * v2.21 — 「업데이트 확인 · 안경 자동 펌업」 검증.
 *
 * 1) 릴리스 노트·자산·sha256.txt 파싱
 * 2) 버전 비교와 자동 펌업 판단 규칙
 * 3) APK 조각내기·재조립·SHA-256
 * 4) 폰 → 안경 프로토콜 왕복과 **모의 펌업 시뮬레이션**(깨진 바이트 감지 포함)
 */
class UpdateSystemTest {

    private val releaseJson = """
    {
      "tag_name": "apk-latest",
      "name": "Rokid HUD Maps KR — apk-latest",
      "body": "## Balni 내비 v2.21\n\n- v2.21 도보 지도 확대\n\nVERSION_CODE=23\nVERSION_NAME=2.21\n",
      "published_at": "2026-12-17T03:00:00Z",
      "assets": [
        {"name": "rokid-hud-maps-phone-debug.apk", "size": 18300000, "updated_at": "2026-12-17T03:00:00Z",
         "browser_download_url": "https://github.com/ssil247-boop/rokid-maps-kr/releases/download/apk-latest/rokid-hud-maps-phone-debug.apk"},
        {"name": "rokid-hud-maps-glasses-debug.apk", "size": 7600000, "updated_at": "2026-12-17T03:00:00Z",
         "browser_download_url": "https://github.com/ssil247-boop/rokid-maps-kr/releases/download/apk-latest/rokid-hud-maps-glasses-debug.apk"},
        {"name": "sha256.txt", "size": 200, "updated_at": "2026-12-17T03:00:00Z",
         "browser_download_url": "https://github.com/ssil247-boop/rokid-maps-kr/releases/download/apk-latest/sha256.txt"}
      ]
    }
    """.trimIndent()

    // ── 1) 릴리스 파싱 ────────────────────────────────────────────────

    @Test
    fun parsesReleaseNotesForVersionCodeAndName() {
        val info = ReleaseManifest.parseReleaseJson(releaseJson)
        assertNotNull(info)
        info!!
        assertEquals("apk-latest", info.tagName)
        assertEquals(23, info.versionCode)
        assertEquals("2.21", info.versionName)
        assertEquals("v2.21", info.displayVersion())
        assertNotNull(info.phoneApk)
        assertNotNull(info.glassesApk)
        assertNotNull(info.sha256Asset)
        assertEquals(7_600_000L, info.glassesApk!!.size)
    }

    @Test
    fun githubErrorResponsesAreNotReleases() {
        assertNull(ReleaseManifest.parseReleaseJson("""{"message":"Not Found"}"""))
        assertNull(ReleaseManifest.parseReleaseJson("not json"))
    }

    @Test
    fun sha256FileIsParsedAndCompared() {
        val text = """
            # Balni 내비 v2.21 APK 해시
            ${"a".repeat(64)}  rokid-hud-maps-phone-debug.apk
            ${"b".repeat(64)} *rokid-hud-maps-glasses-debug.apk
            잘못된줄
        """.trimIndent()
        val map = ReleaseManifest.parseSha256(text)
        assertEquals(2, map.size)
        assertEquals("a".repeat(64), ReleaseManifest.sha256For(text, "rokid-hud-maps-phone-debug.apk"))
        assertEquals("b".repeat(64), ReleaseManifest.sha256For(text, "rokid-hud-maps-glasses-debug.apk"))
        assertTrue(ReleaseManifest.sha256Matches("A".repeat(64), "a".repeat(64)))
        assertFalse(ReleaseManifest.sha256Matches("a".repeat(64), "b".repeat(64)))
        assertFalse(ReleaseManifest.sha256Matches("", ""))
    }

    // ── 2) 버전 비교·자동 펌업 판단 ───────────────────────────────────

    @Test
    fun versionComparisonAndStatusText() {
        assertTrue(UpdatePolicy.isNewer(23, 22))
        assertFalse(UpdatePolicy.isNewer(22, 22))
        assertFalse(UpdatePolicy.isNewer(null, 22))
        assertFalse(UpdatePolicy.isNewer(0, 22))

        val remote = ReleaseInfo(versionCode = 23, versionName = "2.21")
        assertEquals("최신 버전 사용 중 (v2.21)", UpdatePolicy.phoneStatusText(23, "2.21", remote))
        assertEquals(
            "새 버전 있음 (v2.21) → 지금 업데이트",
            UpdatePolicy.phoneStatusText(22, "2.20", remote)
        )
        assertEquals("새 버전 v2.21 있음 · 지금 업데이트", UpdatePolicy.bannerText(22, remote))
        assertEquals("", UpdatePolicy.bannerText(23, remote))
        assertEquals("업데이트 정보를 확인하지 못했습니다", UpdatePolicy.phoneStatusText(23, "2.21", null))
        assertEquals("안경 v2.21", UpdatePolicy.glassesVersionText(23, "2.21"))
        assertEquals("안경 버전 미확인", UpdatePolicy.glassesVersionText(null))
    }

    @Test
    fun autoPushOnlyWhenGlassesIsOlderAndNotAlreadyPushed() {
        // 최신 안경이면 밀지 않는다
        assertFalse(UpdatePolicy.shouldPushGlasses(23, 23, autoPushEnabled = true, glassesConnected = true))
        // 구버전 안경이면 밀어 준다
        assertTrue(UpdatePolicy.shouldPushGlasses(22, 23, autoPushEnabled = true, glassesConnected = true))
        // 버전을 모르는 예전 안경(v2.20 이하)도 한 번은 밀어 준다
        assertTrue(UpdatePolicy.shouldPushGlasses(null, 23, autoPushEnabled = true, glassesConnected = true))
        assertTrue(UpdatePolicy.shouldPushGlasses(-1, 23, autoPushEnabled = true, glassesConnected = true))
        // 설정 꺼짐·미연결·원격 모름은 안 민다
        assertFalse(UpdatePolicy.shouldPushGlasses(22, 23, autoPushEnabled = false, glassesConnected = true))
        assertFalse(UpdatePolicy.shouldPushGlasses(22, 23, autoPushEnabled = true, glassesConnected = false))
        assertFalse(UpdatePolicy.shouldPushGlasses(22, 0, autoPushEnabled = true, glassesConnected = true))
        // 같은 버전을 이미 성공적으로 보냈으면 반복하지 않는다
        assertFalse(UpdatePolicy.shouldPushGlasses(22, 23, true, true, alreadyPushedVersionCode = 23))
        // 그보다 새 릴리스가 나오면 다시 보낸다
        assertTrue(UpdatePolicy.shouldPushGlasses(23, 24, true, true, alreadyPushedVersionCode = 23))
    }

    // ── 3) APK 조각·해시 ────────────────────────────────────────────

    @Test
    fun chunksCoverEveryByteExactlyOnce() {
        val size = (ApkTransfer.CHUNK_BYTES * 2 + 123).toLong()
        val bytes = Random(7).nextBytes(size.toInt())
        val total = ApkTransfer.totalChunks(bytes)
        assertEquals(3, total)
        val rebuilt = ApkTransfer.assemble((0 until total).map { ApkTransfer.chunkAt(bytes, it) }, size)
        assertTrue(rebuilt.contentEquals(bytes))
        assertEquals(ApkTransfer.sha256Hex(bytes), ApkTransfer.sha256Hex(rebuilt))
        assertEquals(0, ApkTransfer.progressPercent(0, total))
        assertEquals(100, ApkTransfer.progressPercent(total, total))
        assertEquals(66, ApkTransfer.progressPercent(2, 3))
        assertNull(ApkTransfer.decodeChunk("!!!not-base64!!!"))
    }

    // ── 4) 프로토콜 왕복 + 모의 펌업 시뮬레이션 ───────────────────────

    @Test
    fun versionInfoAndApkResultRoundTrip() {
        val versionLine = ProtocolCodec.encodeVersionInfo(GlassesVersionMessage(23, "2.21"))
        val version = ProtocolCodec.decode(versionLine) as ParsedMessage.VersionInfo
        assertEquals(23, version.msg.versionCode)
        assertEquals("2.21", version.msg.versionName)

        val resultLine = ProtocolCodec.encodeApkResult(ApkResultMessage(true, "안경 앱 준비 완료"))
        val result = ProtocolCodec.decode(resultLine) as ParsedMessage.ApkResult
        assertTrue(result.msg.ok)
        assertEquals("안경 앱 준비 완료", result.msg.message)
    }

    /** 안경 BluetoothClient 가 하는 일을 그대로 흉내 낸 수신기. */
    private class FakeGlassesReceiver {
        var expectedSize = 0L
        var expectedSha = ""
        var expectedChunks = 0
        private val chunks = ArrayList<ByteArray>()
        var received = 0
        var result: ApkResultMessage? = null

        fun onLine(line: String) {
            when (val parsed = ProtocolCodec.decode(line)) {
                is ParsedMessage.ApkStart -> {
                    expectedSize = parsed.msg.totalSize
                    expectedSha = parsed.msg.sha256
                    expectedChunks = parsed.msg.totalChunks
                    chunks.clear()
                    received = 0
                }
                is ParsedMessage.ApkChunk -> {
                    ApkTransfer.decodeChunk(parsed.msg.data)?.let {
                        chunks.add(it)
                        received++
                    }
                }
                is ParsedMessage.ApkEnd -> {
                    val assembled = ApkTransfer.assemble(chunks, expectedSize)
                    val sha = ApkTransfer.sha256Hex(assembled)
                    val ok = assembled.size.toLong() == expectedSize &&
                        ReleaseManifest.sha256Matches(parsed.msg.sha256.ifBlank { expectedSha }, sha)
                    result = ApkResultMessage(ok, if (ok) "안경 앱 준비 완료" else "SHA-256 불일치")
                }
                else -> Unit
            }
        }
    }

    /**
     * 폰이 APK 를 조각내어 보내고 안경이 받아 검증하는 전 과정을 문자열 한 줄 단위로 재현한다.
     * (실제 SPP 전송과 같은 JSON 한 줄 = 메시지 하나)
     */
    private fun simulatePush(apk: ByteArray, corruptChunkIndex: Int = -1, versionCode: Int = 23): FakeGlassesReceiver {
        val sha = ApkTransfer.sha256Hex(apk)
        val total = ApkTransfer.totalChunks(apk)
        val receiver = FakeGlassesReceiver()
        receiver.onLine(
            ProtocolCodec.encodeApkStart(
                ApkStartMessage(
                    totalSize = apk.size.toLong(),
                    totalChunks = total,
                    versionCode = versionCode,
                    versionName = "2.21",
                    sha256 = sha
                )
            )
        )
        for (index in 0 until total) {
            var chunk = ApkTransfer.chunkAt(apk, index)
            if (index == corruptChunkIndex && chunk.isNotEmpty()) {
                // 전송 중 1바이트가 깨진 상황
                chunk = chunk.copyOf()
                chunk[0] = (chunk[0].toInt() xor 0xFF).toByte()
            }
            receiver.onLine(
                ProtocolCodec.encodeApkChunk(
                    ApkChunkMessage(index, java.util.Base64.getEncoder().encodeToString(chunk))
                )
            )
        }
        receiver.onLine(ProtocolCodec.encodeApkEnd(ApkEndMessage(totalChunks = total, sha256 = sha)))
        return receiver
    }

    @Test
    fun glassesReceivesEveryChunkAndVerifiesSha256() {
        val apk = Random(21).nextBytes(ApkTransfer.CHUNK_BYTES * 5 + 777)
        val receiver = simulatePush(apk)
        assertEquals(6, receiver.expectedChunks)
        assertEquals(6, receiver.received)
        assertTrue(receiver.result!!.ok)
        assertEquals("안경 앱 준비 완료", receiver.result!!.message)
    }

    @Test
    fun corruptedChunkIsRejected() {
        val apk = Random(23).nextBytes(ApkTransfer.CHUNK_BYTES * 3)
        val receiver = simulatePush(apk, corruptChunkIndex = 1)
        assertEquals(3, receiver.received)
        assertFalse(receiver.result!!.ok)
        assertTrue(receiver.result!!.message.contains("SHA-256"))
    }

    @Test
    fun pushLineSizeStaysWithinBluetoothLineBudget() {
        // SPP 한 줄이 지나치게 길면 안경의 BufferedReader 가 부담을 받는다 — 조각은 3KB(약 4.1K자)로 유지한다.
        val apk = Random(5).nextBytes(ApkTransfer.CHUNK_BYTES)
        val line = ProtocolCodec.encodeApkChunk(
            ApkChunkMessage(0, ApkTransfer.encodeChunk(apk, 0))
        )
        assertTrue("한 줄 ${line.length}자", line.length < 5_000)
        assertTrue(line.contains("\"apk_chunk\""))
    }
}

/**
 * 실제로 릴리스 `apk-latest` 에 올라간 GitHub API 응답(2026-12-17 캡처)으로 파싱을 확인한다.
 * — 앱이 읽는 값(VERSION_CODE / VERSION_NAME / 자산 이름)이 릴리스에 실제로 들어 있는지 검증.
 */
class LiveReleaseFixtureTest {

    private fun fixture(name: String): String =
        javaClass.classLoader!!.getResourceAsStream(name)!!.bufferedReader().readText()

    @Test
    fun liveReleaseCarriesVersionAndAssets() {
        val info = ReleaseManifest.parseReleaseJson(fixture("release_apk_latest.json"))
        assertNotNull(info)
        info!!
        assertEquals("apk-latest", info.tagName)
        assertEquals(23, info.versionCode)
        assertEquals("2.21", info.versionName)
        assertEquals("v2.21", info.displayVersion())
        assertNotNull("폰 APK 자산 없음", info.phoneApk)
        assertNotNull("안경 APK 자산 없음", info.glassesApk)
        assertNotNull("sha256.txt 자산 없음", info.sha256Asset)
        assertTrue(info.phoneApk!!.downloadUrl.startsWith("https://github.com/ssil247-boop/rokid-maps-kr/releases/download/apk-latest/"))
        // 현재 앱(v2.21, versionCode 23)은 이 릴리스보다 낮지 않다 → "최신 버전 사용 중"
        assertEquals("최신 버전 사용 중 (v2.21)", UpdatePolicy.phoneStatusText(23, "2.21", info))
        // 한 단계 예전 앱(v2.20)에게는 새 버전으로 보인다
        assertTrue(UpdatePolicy.isNewer(info.versionCode, 22))
    }
}
