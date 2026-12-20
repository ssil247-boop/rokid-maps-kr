package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.2 (#18) **익명 도로 제보 자동 수집** 단위 테스트.
 *
 *  - RoadReportPrivacyFilter: 집·회사 300m 제외 · 좌표 4자리 · 개인정보 문구 제거 · 분류 화이트리스트
 *  - RoadReportQueue: 오프라인 적재 · 중복 제거 · 용량 상한
 *  - RoadReportUploader: 공유 ON/HTTPS URL 일 때만 전송 · 실패분 큐 유지(재시도) · 평문 http 거부
 *  - RoadReportIssueFormatter: 라벨 road-report / region:* / type:* 표준 이슈 포맷
 *  - 보안: APK 소스·Worker 에 GitHub 토큰/가짜 Worker URL 하드코딩 없음
 */
class V52RoadReportTest {

    private val home = 37.4500 to 126.7000
    private val work = 37.5500 to 126.8000

    private fun report(category: String, value: String, lat: Double, lng: Double, roadName: String = "") =
        RoadReport(
            id = "", category = category, value = value, lat = lat, lng = lng,
            roadName = roadName, appVersion = "5.2", createdAtMs = 1_700_000_000_000L
        )

    // ── 프라이버시 필터 ───────────────────────────────────────────────────

    @Test
    fun `프라이버시 - 집 회사 반경 300m 이내 제보는 익명 전송에서 제외된다`() {
        // 집 정확히 그 자리 → 제외
        assertNull(RoadReportPrivacyFilter.sanitize(report("speed_limit", "50", home.first, home.second), listOf(home, work)))
        // 집 반경 300m 근처(약 200m) → 제외
        assertNull(RoadReportPrivacyFilter.sanitize(report("mobile_camera", "add", 37.4518, 126.7000), listOf(home, work)))
        // 반경 밖(약 1.1km) → 허용
        val outside = RoadReportPrivacyFilter.sanitize(report("construction", "add", 37.4600, 126.7000), listOf(home, work))
        assertNotNull(outside)
        // 회사 반경 안 → 제외
        assertNull(RoadReportPrivacyFilter.sanitize(report("lane", "S,S,S", work.first, work.second), listOf(home, work)))
        // 저장된 집·회사가 없으면 제외 없음
        assertNotNull(RoadReportPrivacyFilter.sanitize(report("speed_limit", "60", home.first, home.second), emptyList()))
    }

    @Test
    fun `프라이버시 - 좌표는 소수 4자리로 반올림하고 개인정보 문구를 지운다`() {
        val raw = report(
            "construction", "공사중 연락처 010-1234-5678 이메일 hong@example.com 입니다",
            37.45678912, 126.70521234, "인천대로 이름: 홍길동"
        )
        val safe = RoadReportPrivacyFilter.sanitize(raw, emptyList())!!
        assertEquals(37.4568, safe.lat, 1e-9)
        assertEquals(126.7052, safe.lng, 1e-9)
        assertFalse(safe.value.contains("010-1234-5678"))
        assertFalse(safe.value.contains("hong@example.com"))
        assertFalse(safe.roadName.contains("홍길동"))
        // 분류 화이트리스트 밖은 거부
        assertNull(RoadReportPrivacyFilter.sanitize(report("device_id", "abc", 37.46, 126.70), emptyList()))
        // 전송 JSON 에는 개인정보 필드 자체가 없다
        val json = RoadReportIssueFormatter.toJson(safe)
        assertFalse(json.contains("@"))
        assertFalse(json.contains("010-"))
        assertTrue(json.contains("\"category\":\"construction\""))
        assertTrue(json.contains("\"lat\":37.4568"))
    }

    // ── 큐: 오프라인 적재·중복·상한 ────────────────────────────────────────

    @Test
    fun `큐 - 오프라인 적재 중복 제거와 용량 상한을 지킨다`() {
        val storage = MemoryRoadReportStore()
        val q = RoadReportQueue(storage, maxItems = 3)
        val now = 10_000_000L

        assertTrue(q.enqueue(RoadReportPrivacyFilter.sanitize(report("speed_limit", "50", 37.4563, 126.7052), emptyList())!!, now))
        // 같은 자리 같은 값 → 중복으로 버림
        assertFalse(q.enqueue(RoadReportPrivacyFilter.sanitize(report("speed_limit", "50", 37.45631, 126.70521), emptyList())!!, now + 1000))
        // 다른 값 → 새로 적재
        assertTrue(q.enqueue(RoadReportPrivacyFilter.sanitize(report("speed_limit", "60", 37.4563, 126.7052), emptyList())!!, now + 2000))
        assertTrue(q.enqueue(RoadReportPrivacyFilter.sanitize(report("construction", "add", 37.47, 126.71), emptyList())!!, now + 3000))
        assertTrue(q.enqueue(RoadReportPrivacyFilter.sanitize(report("accident", "add", 37.48, 126.72), emptyList())!!, now + 4000))
        assertEquals(3, q.size())
        // 상한 3 — 가장 오래된 것부터 버려진다
        val cats = q.pending().map { it.category }
        assertEquals(listOf("speed_limit", "construction", "accident"), cats)
        // 저장소를 새로 열어도 큐가 남아 있다(재시도 가능)
        val q2 = RoadReportQueue(storage, maxItems = 3)
        assertEquals(3, q2.size())
        // 업로드 기록이 있으면 같은 지문은 6시간 안에 다시 안 넣는다
        val uploaded = q2.pending()[0]
        q2.recordUploaded(uploaded, now)
        q2.remove(uploaded.id)
        assertFalse(q2.enqueue(uploaded, now + 1000))
        assertTrue(q2.enqueue(uploaded, now + RoadReportQueue.DEDUPE_WINDOW_MS + 1))
    }

    // ── 업로더: 공유 ON + HTTPS만, 실패 재시도 ─────────────────────────────

    @Test
    fun `업로더 - 공유 OFF 이거나 중계 URL 이 없으면 전송하지 않는다`() {
        val q = RoadReportQueue(MemoryRoadReportStore())
        q.enqueue(RoadReportPrivacyFilter.sanitize(report("construction", "add", 37.47, 126.71), emptyList())!!)
        var calls = 0
        val up = RoadReportUploader(q, RoadReportTransport { _, _ -> calls++; 200 })
        assertEquals("share_off", up.uploadPending(shareEnabled = false, relayUrl = "https://relay.example.workers.dev").skippedReason)
        assertEquals("no_relay", up.uploadPending(shareEnabled = true, relayUrl = "").skippedReason)
        assertEquals("insecure_url", up.uploadPending(shareEnabled = true, relayUrl = "http://relay.example.workers.dev").skippedReason)
        assertEquals(0, calls)
        assertEquals(1, q.size())
    }

    @Test
    fun `업로더 - 성공하면 큐에서 빼고 실패하면 큐에 남겨 재시도한다`() {
        val storage = MemoryRoadReportStore()
        val q = RoadReportQueue(storage)
        q.enqueue(RoadReportPrivacyFilter.sanitize(report("speed_limit", "50", 37.46, 126.71), emptyList())!!)
        q.enqueue(RoadReportPrivacyFilter.sanitize(report("construction", "add", 37.47, 126.72), emptyList())!!)
        val bodies = ArrayList<String>()
        // 첫 시도: 1건 성공(200), 1건 실패(500) → 실패분만 큐에 남는다
        var n = 0
        val flaky = RoadReportUploader(q, RoadReportTransport { _, body -> bodies.add(body); if (n++ == 0) 200 else 500 })
        val r1 = flaky.uploadPending(shareEnabled = true, relayUrl = "https://relay.example.workers.dev")
        assertEquals(2, r1.attempted)
        assertEquals(1, r1.succeeded)
        assertEquals(1, r1.failed)
        assertEquals(1, q.size())
        assertTrue(bodies[0].startsWith("{"))
        // 재시도: 이번엔 성공 → 큐 비움
        val ok = RoadReportUploader(q, RoadReportTransport { _, _ -> 201 })
        val r2 = ok.uploadPending(shareEnabled = true, relayUrl = "https://relay.example.workers.dev")
        assertEquals(1, r2.succeeded)
        assertEquals(0, q.size())
    }

    // ── GitHub Issue 표준 포맷 ─────────────────────────────────────────────

    @Test
    fun `이슈 포맷 - 라벨 road-report region type 과 지역명 본문이 표준화된다`() {
        val r = RoadReportPrivacyFilter.sanitize(
            report("construction", "add", 37.4563, 126.7052, "인천대로"), emptyList()
        )!!
        assertEquals("incheon", RoadReportIssueFormatter.regionKey(37.4563, 126.7052))
        assertEquals("인천광역시", RoadReportIssueFormatter.regionName(37.4563, 126.7052))
        val draft = RoadReportIssueFormatter.format(r)
        assertTrue(draft.labels.contains("road-report"))
        assertTrue(draft.labels.contains("region:incheon"))
        assertTrue(draft.labels.contains("type:construction"))
        assertTrue(draft.title.contains("인천광역시"))
        assertTrue(draft.title.contains("공사중"))
        assertTrue(draft.body.contains("37.4563, 126.7052"))
        assertTrue(draft.body.contains("인천대로"))
        assertEquals("seoul", RoadReportIssueFormatter.regionKey(37.5665, 126.9780))
    }

    // ── 보안: 토큰·가짜 URL 없음 ────────────────────────────────────────────

    @Test
    fun `보안 - 앱 코드에 GitHub 토큰과 가짜 Worker URL 을 넣지 않는다`() {
        val srcDir = repoFile("phone/src/main/java/com/rokid/hud/phone")
        val tokenPatterns = listOf(
            Regex("ghp_[A-Za-z0-9]{20,}"), Regex("github_pat_[A-Za-z0-9_]{20,}"),
            Regex("gho_[A-Za-z0-9]{20,}"), Regex("ghs_[A-Za-z0-9]{20,}")
        )
        srcDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { f ->
            val text = f.readText()
            tokenPatterns.forEach { p -> assertFalse("토큰 하드코딩: ${f.name}", p.containsMatchIn(text)) }
            // 가짜 중계 주소를 기본값으로 넣지 않는다(빈 값 기본 + 사용자가 입력)
            assertFalse("가짜 workers.dev URL: ${f.name}", Regex("""https://[a-z0-9\-]+\.workers\.dev""").containsMatchIn(text))
        }
        // 동의 안내 문구는 계약 그대로
        assertEquals(
            "속도·카메라·차선 등 도로 제보만 익명으로 전송됩니다. 집·회사 주변(300m)과 이름·계정·기기 ID는 보내지 않습니다.",
            RoadReportSettings.CONSENT_TEXT
        )
    }

    @Test
    fun `워커 - GitHub 토큰은 Secret 으로만 읽고 허용 스키마와 레이트 리밋이 있다`() {
        val worker = repoFile("workers/road-report-relay/index.js").readText()
        assertTrue(worker.contains("env.GITHUB_TOKEN"))
        assertTrue(worker.contains("ALLOWED_CATEGORIES"))
        assertTrue(worker.contains("RATE_LIMIT_PER_MIN"))
        assertTrue(worker.contains("road-report"))
        assertTrue(worker.contains("region:"))
        assertTrue(worker.contains("type:"))
        assertFalse(Regex("""ghp_[A-Za-z0-9]{20,}""").containsMatchIn(worker))
        assertFalse(Regex("""github_pat_[A-Za-z0-9_]{20,}""").containsMatchIn(worker))
        assertTrue(repoFile("workers/road-report-relay/wrangler.toml.example").readText().contains("GITHUB_REPO"))
        assertTrue(repoFile("workers/road-report-relay/README.md").readText().contains("wrangler secret put GITHUB_TOKEN"))
        // 설정 UI: 스위치·동의 문구·중계 URL(기본 공란)
        val detail = repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText()
        assertTrue(detail.contains("switchRoadReportShare"))
        assertTrue(detail.contains("etRoadReportRelayUrl"))
        assertTrue(detail.contains("익명 도로 제보 공유 ON/OFF"))
        assertTrue(detail.contains("도로 제보(제한속도 정정·카메라·차선 등)만 익명으로 전송됩니다. 집·회사 주변(300m)과 이름·계정·기기 ID는 보내지 않습니다."))
    }

    private fun repoFile(rel: String): java.io.File {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }
}
