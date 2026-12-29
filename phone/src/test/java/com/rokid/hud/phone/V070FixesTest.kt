package com.rokid.hud.phone

import com.rokid.hud.shared.guide.HighwaySpeedLimitPolicy
import com.rokid.hud.shared.guide.HighwaySpeedRow
import com.rokid.hud.shared.guide.RestAreaPolicy
import com.rokid.hud.shared.guide.SchoolZoneGuardPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.cos
import kotlin.math.sin

/**
 * v0.70 phone 회귀 테스트 — 최적화 P1 배선 · 구간단속 SC-01~06 · 반대방향 카메라 SC-02 ·
 * 이동식 카메라 MC-01/03 · 지방국도 RD-01~04 · 고속도로 CSV 속도-01~10 · 휴게소-01.
 *
 * 실기기·실주행은 확인하지 않았다(정책·소스 계약·실DB 자산 범위의 JVM 검증).
 */
class V070FixesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative (cwd=${File("").absolutePath})")
    }

    private val svc: String by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }

    // ── A. 최적화 P1 배선 ────────────────────────────────────────────────
    @Test
    fun `V070_opt1 State 빌더 P1-1 5필드 복원과 클라이언트 없을 때 인코딩 생략`() {
        assertTrue(svc.contains("guideSeq = guideSeq,"))
        assertTrue(svc.contains("guideActive = navigationManager?.isNavigating == true || isDemoRunning(),"))
        assertTrue(svc.contains("arrivalSummary = arrivalSummaryText,"))
        assertTrue(svc.contains("arrivalEco = arrivalEcoText,"))
        assertTrue(svc.contains("alightAlert = navigationManager?.alightAlertText.orEmpty(),"))
        // v0.70 (opt P1-4): 무연결 시 State 인코딩·재전송 생략
        assertTrue(svc.contains("private fun broadcastState(force: Boolean = false) {"))
        assertTrue(svc.contains("if (clients.isEmpty()) return"))
        assertTrue(svc.contains("if (clients.isNotEmpty()) {"))
        assertTrue(svc.contains("private fun outlineBudgetPair("))
        assertTrue(svc.contains("if (stateJson != lastEncodedState)"))
    }

    @Test
    fun `V070_opt2 Fused fix 후 GPS_PROVIDER 폴백 해제와 중복 fix 차단`() {
        assertTrue(svc.contains("private fun disableSystemGpsFallback()"))
        assertTrue(svc.contains("fusedFixSeen = true"))
        assertTrue(svc.contains("if (fusedFixSeen && provider == android.location.LocationManager.GPS_PROVIDER) return"))
        assertTrue(svc.contains("systemLocationManager?.removeUpdates(l)"))
    }

    @Test
    fun `V070_opt3 BT 송신 단일 큐와 State coalesce`() {
        assertTrue(svc.contains("private val txExecutor = java.util.concurrent.Executors.newSingleThreadExecutor"))
        assertTrue(svc.contains("private fun broadcastNow(json: String): Int"))
        assertTrue(svc.contains("private fun enqueueState(json: String): Int"))
        assertTrue(svc.contains("txPendingState = json"))
        assertTrue(svc.contains("txStateScheduled.compareAndSet(false, true)"))
        // broadcast 는 큐에 넣기만 한다
        val b = svc.substring(svc.indexOf("private fun broadcast(json: String): Int"))
        val body = b.substring(0, b.indexOf("private fun enqueueState"))
        assertTrue(body.contains("txExecutor.execute { broadcastNow(json) }"))
        assertFalse(body.contains("writer.write("))
    }

    @Test
    fun `V070_opt4 누수 정리 Overpass close 와 batteryReportRunnable 제거`() {
        assertTrue(svc.contains("try { speedLimitClient.close() } catch (_: Exception) {}"))
        assertTrue(svc.contains("updateHandler.removeCallbacksAndMessages(null)"))
        val overpass = repoFile("phone/src/main/java/com/rokid/hud/phone/OverpassSpeedLimitClient.kt").readText()
        assertTrue(overpass.contains("fun close()"))
        assertTrue(overpass.contains("executor.shutdownNow()"))
        val activity = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText()
        assertTrue(activity.contains("mainHandler.removeCallbacks(batteryReportRunnable)"))
    }

    @Test
    fun `V070_opt5 전경 서비스 권한 회수 폴백`() {
        assertTrue(svc.contains("ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE\n                    )"))
        assertTrue(svc.contains("startForeground(location) 실패"))
    }

    // ── C. 구간단속 SC-01~06 ────────────────────────────────────────────
    @Test
    fun `V070_SC01 통과 판정에 직전 ahead 와 구간 서명 일치를 요구한다`() {
        assertTrue(svc.contains("private val cameraLastAhead = HashMap<String, Boolean>()"))
        assertTrue(svc.contains("val prevAhead = cameraLastAhead[key] == true"))
        assertTrue(svc.contains("val passedByDistance = prevAhead && !mobileSelfReport"))
        assertTrue(svc.contains("val passedBySign = prevAhead && !mobileSelfReport"))
        assertTrue(svc.contains("else if (cam.isSectionEnd && sectionTracker.isActive && sectionEndMatches(cam)) clearActiveSection()"))
        assertTrue(svc.contains("private fun sectionEndMatches(cam: SpeedCamera): Boolean"))
        assertTrue(svc.contains("private var activeSectionHash: Int = 0"))
    }

    @Test
    fun `V070_SC03 다차로 중복 시점은 80m 안에서 재시작하지 않는다`() {
        assertTrue(svc.contains("if (sectionTracker.isActive && activeSectionHash == cam.roadNameHash &&"))
        assertTrue(svc.contains("haversineM(activeSectionStartLat, activeSectionStartLng, cam.lat, cam.lng) < 80.0)"))
    }

    @Test
    fun `V070_SC04 보호구역 30 이 구간단속에 덮이지 않는다`() {
        val n = Regex("if \\(driving && sectionTracker\\.isActive && sectionLimitKmh > 0 && !inSchoolZone\\) speedLimit = sectionLimitKmh").findAll(svc).count()
        assertTrue("두 곳 모두 !inSchoolZone 이어야 한다: $n", n >= 2)
        assertTrue(svc.contains("sectionActive = sectionTracker.isActive"))
        assertFalse(svc.contains("sectionActive = sectionRemainingM >= 0"))
    }

    @Test
    fun `V070_SC05 길이 미상 구간은 종점 선언 길이 ±25퍼센트 일치 후보를 채택한다`() {
        val start = SpeedCamera(37.0, 127.0, 80, typeMask = SpeedCamera.TYPE_SECTION, sectionPos = SpeedCamera.SECTION_START, sectionLenM = 0, directionCode = 1, roadNameHash = 11)
        val endDeclared = SpeedCamera(37.01, 127.0, 80, typeMask = SpeedCamera.TYPE_SECTION, sectionPos = SpeedCamera.SECTION_END, sectionLenM = 1200, directionCode = 2, roadNameHash = 11)
        val far = SpeedCamera(37.02, 127.0, 80, typeMask = SpeedCamera.TYPE_SECTION, sectionPos = SpeedCamera.SECTION_END, sectionLenM = 1200, directionCode = 2, roadNameHash = 11)
        val chosen = SectionLengthEstimator.chooseEnd(start, listOf(endDeclared, far))
        assertTrue(chosen != null)
        assertEquals(endDeclared.lat, chosen!!.first.lat, 1e-9)
        // 선언 길이와 ±25% 밖이면 채택하지 않는다
        assertTrue(SectionLengthEstimator.chooseEnd(start, listOf(far)) == null)
    }

    @Test
    fun `V070_SC06 카메라 예고는 실제 거리와 종점 문구를 쓴다`() {
        val endText = SpeedCameraVoicePolicy.advanceText(
            limitKmh = 80, typeMask = SpeedCamera.TYPE_SECTION, isSection = true, isMobile = false,
            distanceM = 500, isSectionEnd = true
        )
        assertTrue(endText.contains("구간단속 종점"))
        assertTrue(endText.contains("500미터"))
        val startText = SpeedCameraVoicePolicy.advanceText(
            limitKmh = 80, typeMask = SpeedCamera.TYPE_SECTION, isSection = true, isMobile = false,
            distanceM = 600, isSectionEnd = false
        )
        assertTrue(startText.contains("구간단속 구간"))
        // 300m 안이면 600m 사전 예고를 생략한다
        assertTrue(svc.contains("if (bestDist > 300.0 && cameraAdvanceTracker.shouldAnnounce(best.key, bestDist, now))"))
        assertTrue(svc.contains("distanceM = bestDist.roundToInt(), isSectionEnd = best.isSectionEnd"))
    }

    // ── SC-02 반대방향 카메라 ───────────────────────────────────────────
    private fun camAt(lat: Double, lng: Double, lateralEastM: Double, drc: Int): SpeedCamera {
        val dLat = 200.0 / 110_540.0
        val dLng = lateralEastM / (111_320.0 * cos(Math.toRadians(lat)))
        return SpeedCamera(lat + dLat, lng + dLng, 60, directionCode = drc)
    }

    @Test
    fun `V070_SC02 반대방향 카메라 오인 3가지 허점을 막는다`() {
        val lat0 = 37.5; val lng0 = 127.0; val north = 0f
        // 1) 형제 없음, 왼쪽 -5m → 기각
        val oppositeOnly = camAt(lat0, lng0, -5.0, 2)
        assertFalse(SpeedLimitResolver.cameraDirectionMatches(oppositeOnly, lat0, lng0, north, listOf(oppositeOnly)))
        // 2) 15m 안 반대 쌍 — lateral 양수 쪽만
        val left = camAt(lat0, lng0, -5.0, 2)
        val right = camAt(lat0, lng0, 5.0, 1)
        assertFalse(SpeedLimitResolver.cameraDirectionMatches(left, lat0, lng0, north, listOf(left, right)))
        assertTrue(SpeedLimitResolver.cameraDirectionMatches(right, lat0, lng0, north, listOf(left, right)))
        // 3) 형제가 +3m(차선 폭 3.3m 도로)여도 오른쪽 형제로 인정 → 왼쪽 기각
        val left8 = camAt(lat0, lng0, -8.0, 2)
        val right3 = camAt(lat0, lng0, 3.0, 1)
        assertFalse(SpeedLimitResolver.cameraDirectionMatches(left8, lat0, lng0, north, listOf(left8, right3)))
        assertTrue(SpeedLimitResolver.cameraDirectionMatches(right3, lat0, lng0, north, listOf(left8, right3)))
    }

    // ── MC-01 / MC-03 이동식 카메라 ────────────────────────────────────
    @Test
    fun `V070_MC01 이동식 카메라 해제는 실제 MobileCameraStore remove 를 호출한다`() {
        assertTrue(svc.contains("mobileCameraStore.nearby(lat, lng, 120.0).firstOrNull()"))
        assertTrue(svc.contains("mobileCameraStore.remove(nearest)"))
        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(main.contains("이동식 최근 1건 삭제"))
        assertTrue(main.contains("store.remove(latest)"))
    }

    @Test
    fun `V070_MC03 이동식 카메라 측방 22m 완화와 제보 직후 자기 통과 스킵`() {
        // v0.83 (CAMERA-FORWARD-DIR-ONLY-01): 전방 판정은 CameraForwardDirPolicy 로 통일 — 이동식 측방 22m 상수 유지
        assertEquals(22.0, CameraForwardDirPolicy.MOBILE_LATERAL_M, 0.0)
        assertTrue(svc.contains("CameraForwardDirPolicy.evaluate(cam, lat, lng, heading, allCameras)"))
        assertTrue(svc.contains("val mobileSelfReport = cam.isMobile && prevD != null && prevD < 5.0"))
    }

    @Test
    fun `V070_MC02 이동식 카메라 20초 표시는 전 레이아웃에 나온다`() {
        val hud = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(hud.contains("private fun drawMobileCameraNoticeBanner("))
        assertTrue(hud.contains("if (mode != MapLayoutMode.BOTTOM_TRIPLE && isDriving() && state.mobileCameraNotice)"))
    }

    // ── RD-01~04 지방국도 ──────────────────────────────────────────────
    @Test
    fun `V070_RD01 도로등급 표준 제한속도가 법정 기준이고 차로수를 반영한다`() {
        assertEquals(60, RoadCategory.standardKmh(2))
        assertEquals(80, RoadCategory.standardKmh(2, lanes = 2))
        assertEquals(60, RoadCategory.standardKmh(4))
        assertEquals(80, RoadCategory.standardKmh(4, lanes = 2))
        assertEquals(60, RoadCategory.standardKmh(3, lanes = 1))
    }

    @Test
    fun `V070_RD02 보호구역 30 카메라와 등급 미상 보호구역 가드`() {
        // 국도 30 카메라 허용
        assertTrue(RoadCategory.isPlausible(30, 2))
        // 등급 미상은 보호구역 근거 없으면 30 을 덮지 않는다
        assertFalse(SchoolZoneGuardPolicy.effective(true, 140, -1))
        assertTrue(SchoolZoneGuardPolicy.effective(true, 140, -1, zoneEvidence = true))
        // 보호구역 카메라의 30 은 150m 밖에서 도로 제한으로 채택하지 않는다
        assertTrue(svc.contains("if (cameraAheadLimitKmh in 20..30 && best.protectedZone != 0 && bestDist > 150.0) cameraAheadLimitKmh = -1"))
        // v0.82 (#8): 보호구역 20~30 예외는 공용 정책(cameraLimitAcceptable)으로 이동
        assertTrue(svc.contains("best.protectedZone, bestDist"))
        assertTrue(svc.contains("protectedZone = best.protectedZone != 0 && bestDist <= 150.0"))
    }

    @Test
    fun `V070_RD04 도로명 해시 불일치 완화`() {
        assertTrue(svc.contains("val veryAligned = angle <= 12f && lateral <= 8.0"))
        assertTrue(svc.contains("(!hashMismatch || d <= 70.0 || (d <= 150.0 && veryAligned))"))
    }

    // ── 속도-01~10 ────────────────────────────────────────────────────
    @Test
    fun `V070_속도02 고속 공식 제한속도가 전방 카메라보다 우선한다`() {
        val r = SpeedLimitResolver()
        val choice = r.resolve(SpeedLimitInputs(tmapRoadCategory = 0, cameraAheadLimitKmh = 80, officialHighwayLimitKmh = 110))
        assertEquals(110, choice.limitKmh)
        assertEquals(SpeedLimitSource.OFFICIAL_HIGHWAY, choice.source)
        // 도로명 고속도로(등급 -1)도 공식 우선
        val c2 = r.resolve(SpeedLimitInputs(tmapRoadCategory = -1, highwayRoadClass = true, cameraAheadLimitKmh = 80, officialHighwayLimitKmh = 110))
        assertEquals(110, c2.limitKmh)
    }

    @Test
    fun `V070_속도04 유효 캐시일 때만 TMAP 등급 사용 소스 계약`() {
        // v0.71 (DG-01): 등급 유효성을 속도값(80m)과 분리(300m·30초) — TmapRoadLimitGate 로 위임
        assertTrue(svc.contains("private fun tmapCacheValid(lat: Double, lng: Double): Boolean"))
        assertTrue(svc.contains("private fun effectiveTmapCategory(lat: Double, lng: Double): Int"))
        assertTrue(svc.contains("val effectiveCategory = effectiveTmapCategory(lat, lng)"))
        assertTrue(svc.contains("val effCategory = effectiveTmapCategory(lat, lng)"))
        assertTrue(svc.contains("TmapRoadLimitGate.categoryValid(age, dist, tmapRoadCategory)"))
        assertTrue(svc.contains("tmapRoadCategory = -1"))
        assertTrue(svc.contains("tmapLimitAtMs = 0L"))
    }

    @Test
    fun `V070_속도08 인천대로 분리와 문맥 1~2스텝 제한`() {
        assertTrue(svc.contains("if (names.any { it.contains(\"인천대로\") }) return -1"))
        // v0.84 #17: 스텝 단위 슬라이싱
        assertTrue(svc.contains("navigationManager?.upcomingStepTextsByStep(4) ?: emptyList()"))
    }

    @Test
    fun `V070_속도09 OSM 램프 링크 페널티`() {
        assertTrue(highwayPenalty("motorway_link") > highwayPenalty("motorway") + 5.0)
        assertTrue(highwayPenalty("trunk_link") > highwayPenalty("trunk") + 5.0)
    }

    @Test
    fun `V070_속도10 오버라이드와 노드링크는 법정 10단위만`() {
        assertTrue(SpeedLimitOverrideStore.isValidKmh(80))
        assertFalse(SpeedLimitOverrideStore.isValidKmh(55))
        val r = SpeedLimitResolver()
        assertEquals(-1, r.resolve(SpeedLimitInputs(userOverrideKmh = 55)).limitKmh)
        assertEquals(SpeedLimitSource.USER_OVERRIDE, r.resolve(SpeedLimitInputs(userOverrideKmh = 80)).source)
    }

    // ── 휴게소-01 ────────────────────────────────────────────────────
    @Test
    fun `V070_휴게소 자산 215행과 서비스 배선`() {
        val csv = repoFile("phone/src/main/assets/rest_areas_15025446.csv").readText()
        val areas = RestAreaPolicy.parseCsv(csv)
        assertEquals(215, areas.size)
        assertTrue(areas.any { it.name.contains("횡성") && it.roadName == "영동선" })
        assertTrue(svc.contains("private fun updateRestAreaState("))
        assertTrue(svc.contains("restAreaName = restAreaName,"))
        assertTrue(svc.contains("restAreaDistM = restAreaDistM,"))
        assertTrue(svc.contains("restAreaText = restAreaText"))
        // 속도별 탄력: 80→1km, 100→1.5km, 120→2km
        assertEquals(1000.0, RestAreaPolicy.advanceRangeM(80.0), 0.001)
        assertEquals(1500.0, RestAreaPolicy.advanceRangeM(100.0), 0.001)
        assertEquals(2000.0, RestAreaPolicy.advanceRangeM(120.0), 0.001)
    }

    // ── 고속 CSV 실데이터 (속도-01/06) ────────────────────────────────
    @Test
    fun `V070_실CSV 울산호남중앙 문맥 오매칭이 없다`() {
        val csv = repoFile("phone/src/main/assets/highway_speed_limits_15085958.csv").readText()
        val rows: List<HighwaySpeedRow> = HighwaySpeedLimitPolicy.parseCsv(csv)
        // 도로명 문자열이 문맥에 들어가도 매칭되지 않는다(호출부에서 제외)
        assertEquals(100, HighwaySpeedLimitPolicy.resolveLimit(rows, "울산고속도로", listOf("울산고속도로")))
        // 계룡IC 는 호남 본선이 아니라 지선 → 호남고속도로 기본 100
        assertEquals(100, HighwaySpeedLimitPolicy.resolveLimit(rows, "호남고속도로", listOf("계룡IC")))
        // 호남고속도로지선 + 계룡IC → 80
        assertEquals(80, HighwaySpeedLimitPolicy.resolveLimit(rows, "호남고속도로지선", listOf("계룡IC")))
        // 영동선 오원4교 + 횡성휴게소 → 기점방향 80
        assertEquals(80, HighwaySpeedLimitPolicy.resolveLimit(rows, "영동고속도로", listOf("오원4교", "횡성휴게소 인근")))
        // 평택파주 별칭 → 성채소하IC 80
        assertEquals(80, HighwaySpeedLimitPolicy.resolveLimit(rows, "평택파주고속도로", listOf("성채소하IC")))
        // 서울외곽순환 별칭
        assertTrue(HighwaySpeedLimitPolicy.rowsForRoad(rows, "서울외곽순환고속도로").isNotEmpty())
    }

    // ── 화살표 엔진 매핑 (화살표-02~06, 14, 15) ─────────────────────────
    @Test
    fun `V070_화살표 TMAP 시계방향과 10시2시 입출구 방향, 회전교차로 문구`() {
        val tmap = repoFile("phone/src/main/java/com/rokid/hud/phone/TmapClient.kt").readText()
        assertTrue(tmap.contains("131 -> \"slight_right\""))
        assertTrue(tmap.contains("136 -> \"uturn\""))
        assertTrue(tmap.contains("141 -> \"slight_left\""))
        assertTrue(tmap.contains("142 -> \"straight\""))
        assertTrue(tmap.contains("17 -> \"slight_left\""))
        assertTrue(tmap.contains("18 -> \"slight_right\""))
        assertTrue(tmap.contains("101, 111 -> \"오른쪽 고속도로 입구\""))
        assertTrue(tmap.contains("105, 115 -> \"왼쪽 고속도로 출구\""))
        assertTrue(tmap.contains("val finalLabel = if (roundabout) \"회전교차로\" else label"))
        val naver = repoFile("phone/src/main/java/com/rokid/hud/phone/NaverDirectionsClient.kt").readText()
        assertTrue(naver.contains("41 -> \"slight_left\""))
        assertTrue(naver.contains("42 -> \"slight_right\""))
        val v53 = repoFile("phone/src/main/java/com/rokid/hud/phone/V53HighwayGuidancePolicy.kt").readText()
        assertTrue(v53.contains("t.contains(\"왼쪽\") || t.contains(\"좌측\")"))
        assertTrue(v53.contains("t.contains(\"오른쪽\") || t.contains(\"우측\")"))
        val structure = repoFile("phone/src/main/java/com/rokid/hud/phone/StructureAdvancePolicy.kt").readText()
        assertTrue(structure.contains("\"고가차로\""))
        val osrm = repoFile("phone/src/main/java/com/rokid/hud/phone/OsrmClient.kt").readText()
        assertTrue(osrm.contains("\"exit rotary\""))
    }

    // ── LA-02 / LA-05 / LA-09 / LA-12 / LA-13 ──────────────────────────
    @Test
    fun `V070_LA02 연속 교차로 간격이 좁아도 앞 회전을 지나기 전에는 넘어가지 않는다`() {
        // P까지 100m, Q는 P에서 100m 뒤 → P 45m 앞에서 currentStepIndex 가 Q 로 넘어가도 tracker 는 P 를 유지
        val tracker = GuidanceTurnTracker()
        val pLat = 37.0 + 100.0 / 110_540.0
        val qLat = 37.0 + 200.0 / 110_540.0
        // 처음엔 P 스텝(index 1)을 안내
        assertEquals(1, tracker.select(1, 3, { true }, { i -> if (i == 1) 100.0 else 100.0 }))
        // 스텝이 Q(index 2)로 넘어갔지만 P 까지 45m 남음 → P 유지
        assertEquals(1, tracker.select(2, 3, { true }, { i -> if (i == 1) 45.0 else 145.0 }))
        // P 를 지나 거리가 늘어남(지나감) → Q
        assertEquals(2, tracker.select(2, 3, { true }, { i -> if (i == 1) 70.0 else 130.0 }))
    }

    @Test
    fun `V070_LA05 폰 2_5D 카드가 같은 회전 기준과 게이트 없는 차선을 쓴다`() {
        assertTrue(svc.contains("val turn = nav.currentGuidanceTurn(lat, lng)"))
        assertTrue(svc.contains("val dist = turn?.distanceM ?: nav.getDisplayDistanceToNextStep(lat, lng)"))
        assertTrue(svc.contains("nav.rawLaneTurnsAt(lat, lng)"))
        val nav = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText()
        assertTrue(nav.contains("fun rawLaneTurnsAt(lat: Double, lng: Double): String = laneTurnsInternal(lat, lng, gated = false)"))
        val branch = repoFile("phone/src/main/java/com/rokid/hud/phone/LaneBranchPolicy.kt").readText()
        assertTrue(branch.contains("const val DEFAULT_LANES = 4"))
        assertTrue(branch.contains("listOf(\"U\", \"-\", \"-\", \"-\")"))
    }

    @Test
    fun `V070_LA09 TurnLandmark 캐시는 정렬 전 차선과 way 방위를 저장한다`() {
        val src = repoFile("phone/src/main/java/com/rokid/hud/phone/TurnLandmarkClient.kt").readText()
        assertTrue(src.contains("if (forwardRaw.isBlank()) continue"))
        assertTrue(src.contains("orientedDeg = if (segBearing.isNaN()) Double.NaN else ((segBearing + 180.0) % 360.0)"))
        val nav = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText()
        assertTrue(nav.contains("lanesForHeading(headingDeg)"))
        assertTrue(nav.contains("laneListFor(step, idx, lastFix?.bearingDeg)"))
    }

    @Test
    fun `V070_LA12 LA13 turn null 게이트와 roundabout u_turn 인식`() {
        val nav = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText()
        assertTrue(nav.contains("if (turn == null) return \"\""))
        val branch = repoFile("phone/src/main/java/com/rokid/hud/phone/LaneBranchPolicy.kt").readText()
        assertTrue(branch.contains("m.contains(\"roundabout\")"))
        val fork = repoFile("shared/src/main/java/com/rokid/hud/shared/guide/LaneForkPolicy.kt").readText()
        assertTrue(fork.contains("norm.contains(\"u_turn\")"))
    }

    @Test
    fun `V070_LA08 탄력 거리 경계 연속성`() {
        val e = com.rokid.hud.shared.guide.ElasticDisplayPolicy
        assertTrue(kotlin.math.abs(e.centerTurnRangeM(39.999) - e.centerTurnRangeM(40.001)) < 1.0)
        assertTrue(kotlin.math.abs(e.centerTurnRangeM(79.999) - e.centerTurnRangeM(80.001)) < 1.0)
    }

    @Test
    fun `V070_구간단속 방향 반대 카메라 기준선`() {
        // 같은 위치(≤15m) 반대 drc 쌍은 양수 측방만 우리 방향
        val lat0 = 37.5; val lng0 = 127.0; val north = 0f
        val sameSpotA = SpeedCamera(lat0 + 200.0 / 110_540.0, lng0 - 2.0 / (111_320.0 * cos(Math.toRadians(lat0))), 60, directionCode = 1)
        val sameSpotB = SpeedCamera(lat0 + 200.0 / 110_540.0, lng0 + 2.0 / (111_320.0 * cos(Math.toRadians(lat0))), 60, directionCode = 2)
        assertFalse(SpeedLimitResolver.cameraDirectionMatches(sameSpotA, lat0, lng0, north, listOf(sameSpotA, sameSpotB)))
        assertTrue(SpeedLimitResolver.cameraDirectionMatches(sameSpotB, lat0, lng0, north, listOf(sameSpotA, sameSpotB)))
    }
}
