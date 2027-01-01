package com.rokid.hud.phone

import com.rokid.hud.shared.guide.PerspectiveLanePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.97 (versionCode 103) 폰 배선 테스트.
 *  - #1 `v0.97-SMOOTH-TURN-ARROW-AND-LANE-ICON-01`: 폰 지도 경로선 ROUND 조인·캡(부드러운 꺾임)
 *  - #2 `v0.97-DEDUP-BANGMYEON-TTS-01`: "방면으로 방면으로" 중복 음성 제거 · 3경로 공통
 *  - #3 `v0.97-MAP-LANDMARK-APARTMENT-ICON-01`: OSM 아파트 조회·랭킹·폰 지도 마커·3경로 공급
 */
class V097FixesTest {

    private fun repoFile(rel: String): java.io.File {
        var dir = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val nav by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText() }
    private val svc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val demo by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationDemoPlayer.kt").readText() }
    private val voice by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/StepVoiceTracker.kt").readText() }
    private val main by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText() }
    private val client by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MajorLandmarkClient.kt").readText() }
    private val ranker by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MajorLandmarkRanker.kt").readText() }

    // ── #2 : "방면으로 방면으로" 중복 TTS 제거 ────────────────────────────────

    @Test
    fun `V097_2 directionActionPhrase 는 방면으로 중복을 만들지 않는다`() {
        val cases = listOf(
            Triple("청라 방면으로", "좌회전", "청라 방면으로 좌회전"),
            Triple("청라 방면", "좌회전", "청라 방면으로 좌회전"),
            Triple("청라 방향으로", "좌회전", "청라 방면으로 좌회전"),
            Triple("청라쪽", "우회전", "청라 방면으로 우회전"),
            Triple("청라", "방면으로 좌회전", "청라 방면으로 좌회전"),
            Triple("청라", "방면 좌회전", "청라 방면으로 좌회전"),
            Triple("청라", "청라 방면으로 좌회전", "청라 방면으로 좌회전"),
            Triple("청라", "좌회전", "청라 방면으로 좌회전"),
            Triple("청라 방면으로", "방면으로 좌회전", "청라 방면으로 좌회전"),
            Triple("청라 방면", "방면으로 우회전", "청라 방면으로 우회전"),
            Triple("청라", "진입", "청라 방면 진입"),
            Triple("청라 방면으로", "고속도로 출구", "청라 방면 고속도로 출구"),
            Triple("", "좌회전", "좌회전"),
            Triple("청라", "", "청라")
        )
        for ((dir, phrase, expected) in cases) {
            val out = StepVoiceRules.directionActionPhrase(dir, phrase)
            assertEquals("dir='$dir' phrase='$phrase'", expected, out)
            assertFalse("방면으로 중복: $out", out.contains("방면으로 방면으로"))
            assertFalse("방면 중복: $out", out.contains("방면 방면"))
            assertFalse("방향으로 중복: $out", out.contains("방향으로 방향으로"))
        }
    }

    @Test
    fun `V097_2 사전·시점 문장 모두 방면으로가 한 번만 발화된다`() {
        val cases = listOf(
            "청라 방면으로", "청라 방면", "청라", "청라 방향으로", "청라쪽"
        )
        for (dir in cases) {
            val adv = StepVoiceRules.advanceText(
                "좌회전 — 청라 방면으로", "left", 80.0, RoadClass.GENERAL, direction = dir
            )
            assertEquals("사전 '$dir' → $adv", 1, Regex("방면으로").findAll(adv).count())
            assertTrue(adv.contains("좌회전입니다."))
            val at = StepVoiceRules.atTurnText("좌회전 — 청라 방면으로", "left", direction = dir)
            assertEquals("시점 '$dir' → $at", 1, Regex("방면으로").findAll(at).count())
            assertTrue(at.contains("좌회전입니다."))
        }
        // phrase 자체에 방면 절이 들어 있는 분기/진입로 라벨도 중복 없음
        val fork = StepVoiceRules.advanceText(
            "방면으로 좌회전 — 청라", "fork", 200.0, RoadClass.GENERAL, direction = "청라 방면으로"
        )
        assertFalse("분기 중복: $fork", fork.contains("방면으로 방면으로"))
        assertEquals(1, Regex("방면으로").findAll(fork).count())
    }

    @Test
    fun `V097_2 중복 제거는 실주행·기본 모의주행·fromRoute 3경로 공용 경로에 있다`() {
        // 실주행 — NavigationManager → StepVoiceTracker.announce → StepVoiceRules.advanceText/atTurnText
        assertTrue(nav.contains("val text = stepVoice.announce("))
        assertTrue(voice.contains("StepVoiceRules.atTurnText(instruction, maneuver, underpass, direction, nextCue)"))
        assertTrue(voice.contains("StepVoiceRules.advanceText(instruction, maneuver, distM, roadClass, fork, underpass, direction, speedKmh, nextCue)"))
        // 모의주행(기본·fromRoute 공용) — NavigationDemoPlayer 도 같은 StepVoiceRules 를 쓴다
        assertTrue(demo.contains("StepVoiceRules.atTurnText(next.instruction, next.maneuver, underpass, direction, nextCue)"))
        assertTrue(demo.contains("StepVoiceRules.advanceText(next.instruction, next.maneuver, distM, roadClass, fork, underpass, direction, speedKmh, nextCue)"))
        // 공용 정책 직접 호출 + 최종 안전 가드
        assertTrue(voice.contains("VoicePhraseDedupPolicy.normalizeDirection(dir)"))
        assertTrue(voice.contains("VoicePhraseDedupPolicy.collapse("))
        assertTrue(voice.contains("VoicePhraseDedupPolicy.hasParticle(body)"))
    }

    // ── #1 : 폰 지도 경로선 ROUND 꺾임 ───────────────────────────────────────

    @Test
    fun `V097_1 폰 지도 경로 폴리라인은 모두 ROUND 캡과 ROUND 조인을 쓴다`() {
        // v0.97: 조인 설정이 케이싱·코어·혼잡·도보·대기 경로 모두에 있다
        val joins = Regex("outlinePaint\\.strokeJoin = Paint\\.Join\\.ROUND").findAll(main).count()
        assertTrue("ROUND 조인 설정 $joins 곳(≥5)", joins >= 5)
        assertFalse("MITER 조인 0", main.contains("outlinePaint.strokeJoin = Paint.Join.MITER"))
        // 대기 경로선(v5.3 #11)에도 ROUND 캡·조인
        val idleIdx = main.indexOf("private fun drawIdleRouteOnMap")
        assertTrue(idleIdx > 0)
        val idleBlock = main.substring(idleIdx, (idleIdx + 1400).coerceAtMost(main.length))
        assertTrue(idleBlock.contains("outlinePaint.strokeCap = Paint.Cap.ROUND"))
        assertTrue(idleBlock.contains("outlinePaint.strokeJoin = Paint.Join.ROUND"))
        // 도보 점선에도 ROUND 조인
        val walkIdx = main.indexOf("// 도보 — 파란 원형 도트 점선")
        val walkBlock = main.substring(walkIdx, (walkIdx + 500).coerceAtMost(main.length))
        assertTrue(walkBlock.contains("outlinePaint.strokeCap = Paint.Cap.ROUND"))
        assertTrue(walkBlock.contains("outlinePaint.strokeJoin = Paint.Join.ROUND"))
    }

    // ── #3 : 아파트 랜드마크 (OSM 무료 데이터) ───────────────────────────────

    @Test
    fun `V097_3 아파트는 OSM Overpass 무료 데이터에서만 조회하고 랭킹에서 별도로 고른다`() {
        // 합법·무료 OSM 데이터 — v0.98 (#1/A2): 아파트는 전용 경량 쿼리(fetchApartments, relation 포함·out center tags 80)
        assertTrue(client.contains("internal fun fetchApartments("))
        assertTrue(client.contains("relation(\$around)") && client.contains("out center tags 80"))
        assertTrue(client.contains("ApartmentPoiPolicy.isNumericDongName(name)"))
        assertTrue(client.contains("return \"apartment\""))
        // 비공식 크롤링·하드코딩 추정 없음
        assertFalse(client.contains("scrap"))
        assertFalse(client.contains("ITS_API_KEY"))
        // 랭킹: 주요 지점 최대 5 + 아파트 최대 4곳 별도, 축약 이름 사용
        assertTrue(ranker.contains("const val MAX_APARTMENTS = 4"))
        assertTrue(ranker.contains("ApartmentLabelShortener.shorten(c.name)"))
        assertTrue(ranker.contains("LandmarkItem(c.lat, c.lng, label, \"apartment\")"))

        // 실제 랭킹 동작 — 주요 지점 5곳이 먼저, 아파트는 뒤에 가까운 순 최대 4곳
        val cands = listOf(
            LandmarkCandidate("인천서부경찰서", 37.530, 126.730, "police", 100.0),
            LandmarkCandidate("인천역", 37.531, 126.731, "station", 120.0),
            LandmarkCandidate("인천청라국제도시한화포레나아파트", 37.532, 126.734, "apartment", 150.0),
            LandmarkCandidate("가정동한신휴플러스아파트", 37.5325, 126.735, "apartment", 50.0),
            LandmarkCandidate("계양산반도유보라아이비파크아파트", 37.533, 126.736, "apartment", 300.0),
            LandmarkCandidate("너무먼아파트", 37.550, 126.760, "apartment", 2500.0)
        )
        val ranked = MajorLandmarkRanker.rank(cands)
        assertEquals(2, ranked.count { it.kind == "police" || it.kind == "station" })
        val aps = ranked.filter { it.kind == "apartment" }
        assertTrue("아파트 최대 4곳: ${aps.size}", aps.size in 3..4)
        assertEquals("한신휴플러스", aps[0].name)
        assertEquals("한화포레나", aps[1].name)
        assertEquals("계양산반도유보라", aps[2].name)
        assertTrue("주요 지점이 아파트보다 먼저", ranked.indexOfFirst { it.kind == "apartment" } >= 2)
    }

    @Test
    fun `V097_3 폰 지도 아파트 마커는 건물 아이콘+축약 이름과 저줌·겹침 숨김을 쓴다`() {
        assertTrue(main.contains("private fun updateApartmentPoiMarkers()"))
        assertTrue(main.contains("ApartmentPoiPolicy.selectForMap(items, navMapZoom, lat, lng, destLat = destLat, destLng = destLng)"))
        assertTrue(main.contains("private fun buildApartmentMarkerIcon(label: String)"))
        assertTrue(main.contains("updateApartmentPoiMarkers()"))
        assertTrue("지도 갱신 루프에서 호출", main.contains("updateLandmarkPoiMarkers()\n                // v0.97 (#3): 주요 아파트"))
        // 주요 지점 마커 갱신에서는 아파트를 제외해 저줌·겹침 숨김이 우회되지 않는다
        assertTrue(main.contains("if (cat.isEmpty() || cat == com.rokid.hud.shared.guide.MapPoiIconPolicy.APARTMENT) continue"))
        assertTrue("건물 픽토그램", main.contains("// 건물 픽토그램 — 낮은 동 + 높은 동 + 창문 점 + 바닥선"))
    }

    @Test
    fun `V097_3 아파트 목록은 실주행·기본 모의주행·fromRoute 3경로 모두 같은 경로로 안경에 전달된다`() {
        // 실주행: 현재 위치 기준 조회 / 모의주행(기본·fromRoute 공용): demoPlayer.positionAt 가상 좌표 기준 조회
        assertTrue(svc.contains("val pos = try { demo.positionAt(elapsed) }"))
        assertTrue(svc.contains("MajorLandmarkClient.fetch(lat, lng, radiusM = radiusM, tmapKey = tmapKey, destLat = destLat, destLng = destLng)"))
        assertTrue(svc.contains("\"landmarks\" to { cachedLandmarks?.let { ProtocolCodec.encodeLandmarks(it) } }"))
        assertTrue(svc.contains("sendLandmarks(items)"))
        assertTrue(svc.contains("fun sendLandmarks(items: List<LandmarkItem>)"))
        // 안경 HUD 하단 교차로 칩은 같은 landmarks 목록에서 아파트만 고른다
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("ApartmentPoiPolicy.selectForHud("))
        // 3경로 모두 compact 회전 차선(교차로 영역) 조건이 같은 SSOT(PerspectiveLanePolicy)를 쓴다
        assertTrue(PerspectiveLanePolicy.autoTrigger(lanePublic = true, laneTurns = "L,S,S", maneuver = "left", distToNextStep = 80.0, speedKmh = 45.0))
    }
}
