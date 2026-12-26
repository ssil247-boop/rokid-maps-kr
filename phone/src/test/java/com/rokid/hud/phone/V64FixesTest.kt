package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v6.4 수정 사항 단위 테스트(JVM).
 *  - 지시 1: 폰 자동 연결 판정 주소 저장·진단 문구·전송 재시도·onRouteCalculated 실패 격리(정적 확인)
 *  - 지시 2: 경인고속도로 진입 시 평행 국도 오인식 — HighwayMatchPolicy 점수제·히스테리시스
 *  - 지시 3: 피드백 일괄 업로드 정책(FeedbackBatchPolicy)·즉시 업로드 제거·AudioRecord 폴백(정적 확인)
 *  - 지시 4: 도착/종료 자동 종료 배선·설정 라벨(정적 확인)
 */
class V64FixesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    private fun inp(
        routeClass: RoadClass = RoadClass.GENERAL,
        speedKmh: Float = 85f,
        accuracyM: Float = 8f,
        nowMs: Long,
        rampDistM: Double = -1.0,
        motorwayName: String = "",
        nodeLinkRank: Int = 0,
        stepSaysHighwayEntry: Boolean = false,
        headingDeg: Float = 90f,
        tangentDeg: Float = 90f,
        altitudeM: Float = Float.NaN
    ) = HighwayMatchInput(
        routeClass = routeClass, speedKmh = speedKmh, accuracyM = accuracyM, nowMs = nowMs,
        headingDeg = headingDeg, routeTangentDeg = tangentDeg, rampDistM = rampDistM,
        motorwayName = motorwayName, nodeLinkRank = nodeLinkRank,
        stepSaysHighwayEntry = stepSaysHighwayEntry, altitudeM = altitudeM
    )

    @Test
    fun `V64_1 경인고속도로 진입 — 램프 이력·연속 80km_h 속도·정확도·방위가 합쳐지면 평행 국도 오인식을 고속도로로 보정하고 저속 3틱이면 해제한다`() {
        val p = HighwayMatchPolicy()
        // 부평IC 근처: 진입 램프 30m, 65km/h — 아직 점수 부족(ramp .35 + acc .10 + heading .05 = .50)
        val s1 = p.update(inp(speedKmh = 65f, nowMs = 0L, rampDistM = 30.0, motorwayName = "경인고속도로"))
        assertFalse("램프만으로는 아직 일반도로", s1.roadClass.isHighway)
        // 본선 진입 후 가속: 72 → 80 → 84 → 88 (12초 창 평균이 70km_h 를 넘으면 진입)
        val entered = listOf(72f to 2_000L, 80f to 4_000L, 84f to 6_000L, 88f to 8_000L).map { (sp, t) ->
            p.update(inp(speedKmh = sp, nowMs = t))
        }.firstOrNull { it.roadClass.isHighway && it.reason.startsWith("enter") }
        assertTrue("고속도로로 보정(진입)", entered != null && entered.overridden)
        assertTrue(entered!!.confidence >= HighwayMatchPolicy.ENTER_SCORE)
        assertEquals("경인고속도로", p.motorwayName)
        assertTrue(p.isActive)
        // 히스테리시스: 속도가 조금 떨어져도(75km/h) 유지
        val held = p.update(inp(speedKmh = 75f, nowMs = 10_000L))
        assertTrue("유지", held.roadClass.isHighway && held.overridden)
        assertTrue(held.reason.startsWith("hold"))
        // 저속(<40) 3틱 연속이면 해제
        p.update(inp(speedKmh = 30f, nowMs = 20_000L))
        p.update(inp(speedKmh = 28f, nowMs = 22_000L))
        val released = p.update(inp(speedKmh = 25f, nowMs = 24_000L))
        assertFalse("저속 3틱 → 해제", released.roadClass.isHighway)
        assertEquals("released_low_speed", released.reason)
    }

    @Test
    fun `V64_2 평범한 국도 주행에서는 고속도로로 오인하지 않고 경로가 고속도로면 그대로 둔다`() {
        val p = HighwayMatchPolicy()
        // 국도: 램프 없음, 60km/h, 정확도 10m — 7틱
        var last = p.update(inp(speedKmh = 60f, nowMs = 0L))
        for (i in 1..6) last = p.update(inp(speedKmh = 60f, nowMs = i * 2_000L))
        assertFalse("국도 일반도로 유지", last.roadClass.isHighway)

        // 경로 스텝이 고속도로면 항상 고속도로(보정 아님)
        val hw = p.update(inp(routeClass = RoadClass.HIGHWAY, speedKmh = 100f, nowMs = 20_000L))
        assertTrue(hw.roadClass.isHighway)
        assertFalse(hw.overridden)

        // 표준노드링크 rd_rank_h=101 + 정확도 + 방위만으로는(.55) 아직 진입 아님 — 램프 또는 연속 속도가 있어야 한다
        val p2 = HighwayMatchPolicy()
        val onlyRank = p2.update(inp(speedKmh = 65f, nowMs = 0L, nodeLinkRank = 101, altitudeM = 15f))
        assertTrue(onlyRank.confidence >= 0.60f) // 101(.40)+acc(.10)+heading(.05)+altitude(.05)
        assertEquals(RoadClass.HIGHWAY, onlyRank.roadClass)

        // 램프 이력은 180초가 지나면 만료된다
        val p3 = HighwayMatchPolicy()
        p3.update(inp(speedKmh = 65f, nowMs = 0L, rampDistM = 20.0))
        val old = p3.update(inp(speedKmh = 65f, nowMs = 200_000L))
        assertFalse("램프 이력 만료 — 연속 고속 없음", old.roadClass.isHighway)

        // 고속도로 진입을 명시한 스텝(고속도로 진입 안내문)은 램프 이력으로 인정
        val p4 = HighwayMatchPolicy()
        p4.update(inp(speedKmh = 62f, nowMs = 0L, stepSaysHighwayEntry = true))
        assertTrue(p4.update(inp(speedKmh = 63f, nowMs = 2_000L, stepSaysHighwayEntry = true)).confidence >= 0.5f)
    }

    @Test
    fun `V64_3 피드백 일괄 업로드는 오래된 JSON 부터 정렬하고 고아 m4a 는 올리지 않는다`() {
        val names = listOf(
            "feedback_300.json", "feedback_100.m4a", "feedback_200.json", "feedback_100.json",
            "notes.txt", "feedback_abc.json", "feedback_300.m4a"
        )
        assertEquals(listOf("feedback_100.json", "feedback_200.json", "feedback_300.json"), FeedbackBatchPolicy.pendingJsonNames(names))
        assertEquals("feedback_100.m4a", FeedbackBatchPolicy.audioNameFor("feedback_100.json", hasAudio = true))
        assertEquals(null, FeedbackBatchPolicy.audioNameFor("feedback_100.json", hasAudio = false))
        assertEquals(100L, FeedbackBatchPolicy.epochOf("feedback_100.json"))
        assertEquals(null, FeedbackBatchPolicy.epochOf("other.json"))
        assertEquals("balni_feedback_upload", FeedbackBatchPolicy.WORK_NAME)
        // 성공 시 업로드 수/남은 수, 실패 시 재시도 요청
        assertFalse(FeedbackBatchPolicy.BatchResult(uploaded = 3, failed = 0, remaining = 0).retry)
        assertTrue(FeedbackBatchPolicy.BatchResult(uploaded = 2, failed = 1, remaining = 1).retry)
    }

    @Test
    fun `V64_4 지시 1·2·3·4 배선이 소스에 반영되고 기존 원칙이 유지된다`() {
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        // 지시 1: 자동 연결 주소 저장·진단 문구·재시도 큐·실패 격리·resync 재무장
        assertTrue(svc.contains("putString(\"glasses_address\", addr)"))
        assertTrue(svc.contains("GlassesLinkStagePolicy.stageLabel"))
        assertTrue(svc.contains("fun scheduleRouteRetry()"))
        assertTrue(svc.contains("fun scheduleStepRetry()"))
        assertTrue(svc.contains("onRouteCalculated sendRoute 실패"))
        assertTrue(svc.contains("onRouteCalculated sendStepsList 실패"))
        assertTrue(svc.contains("onRouteCalculated sendSummary 실패"))
        // 지시 2: 고속도로 맵매칭 점수제 배선(상태메시지·위치갱신 2곳)
        assertTrue(svc.contains("HighwayMatchPolicy()"))
        assertTrue(svc.contains("fun resolveRoadClassDecision("))
        assertTrue(Regex("resolveRoadClassDecision\\(").findAll(svc).count() >= 3)
        assertTrue(svc.contains("RoadFeatureClient.cached(lat, lng)"))
        assertTrue(svc.contains("HybridMapPolicy.MATCH_RADIUS_M"))
        // 지시 4: 도착/종료 자동 종료
        assertTrue(svc.contains("fun scheduleEndAutoExit("))
        assertTrue(svc.contains("endAutoExitRunnable"))
        assertTrue(svc.contains("FeedbackUploadScheduler.enqueue(applicationContext)"))
        assertTrue(svc.contains("executeArrivalImmediateExit(navSession)"))
        assertTrue(svc.contains("if (announce) scheduleEndAutoExit(\"stopped\""))
        // 토큰 하드코딩 0
        assertFalse(Regex("ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]").containsMatchIn(svc))

        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(main.contains("private fun hasKnownGlasses(): Boolean"))
        assertTrue(main.contains("hasKnownGlasses()"))
        assertTrue(main.contains("contains(\"Rokid\", ignoreCase = true)"))

        val reporter = repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFieldReporter.kt").readText()
        assertTrue("AudioRecord 직접 녹음 폴백", reporter.contains("DirectPcmRecorder"))
        assertTrue(reporter.contains("AudioRecord("))
        assertTrue(reporter.contains("DIRECT_RECORD_START_DELAY_MS"))
        assertTrue(reporter.contains("direct_audio="))
        // v6.4: 주행 중에는 업로드하지 않는다(내비 종료 시 WorkManager 일괄 업로드)
        assertFalse(reporter.contains("uploader.uploadAsync(epoch"))

        val worker = repoFile("phone/src/main/java/com/rokid/hud/phone/FeedbackUploadWorker.kt").readText()
        assertTrue(worker.contains("class FeedbackUploadWorker"))
        assertTrue(worker.contains("uploadPendingBatch(repo, token)"))
        assertTrue(worker.contains("Result.retry()"))
        assertTrue(worker.contains("NetworkType.CONNECTED"))
        assertTrue(worker.contains("ExistingWorkPolicy.KEEP"))

        val fb = repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFeedback.kt").readText()
        assertTrue(fb.contains("fun uploadPendingBatch("))
        assertTrue(fb.contains("isPrivateRepo(repo, token)"))
        assertTrue(fb.contains("공개 저장소는 업로드 금지"))

        val detail = repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText()
        assertTrue(detail.contains("도착/종료 시 자동 종료 ON/OFF"))
        assertTrue(detail.contains("@+id/switchAutoExitOnArrival"))

        val phoneGradle = repoFile("phone/build.gradle.kts").readText()
        assertTrue(phoneGradle.contains("androidx.work:work-runtime-ktx"))
        assertTrue(phoneGradle.contains("versionCode = 85"))
        assertTrue(phoneGradle.contains("versionName = \"0.80\""))
        val glassesGradle = repoFile("glasses/build.gradle.kts").readText()
        assertTrue(glassesGradle.contains("versionCode = 85"))
        assertTrue(glassesGradle.contains("versionName = \"0.80\""))
    }
}
