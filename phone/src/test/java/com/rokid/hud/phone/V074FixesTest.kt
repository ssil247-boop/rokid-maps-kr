package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.74 phone 회귀 테스트 —
 *  - ARRIVE-PREC-01: 정확도 ≤3m 면 목적지 1m 도달 시 도착, >3m 면 최근접 통과+정지 폴백
 *  - DEMO-01: 모의주행 적정 속도(도로 제한속도·도로 종류·회전 감속) 실제 경로 재생에 반영
 *  - TRANSIT-FILTER-01: 필터 칩별로 다른 부분집합(전체/최단시간/최소환승/버스만/지하철만) · 선택 경로 시간 ↔ 상단 버튼 시간 일치
 *  - PHONE-UI-01: 경로 카드 제목(모의주행·도보 잔류 버그) · 헤더 배지 어두운 캡슐 배경
 *  - SEARCH-RECENT-01: 빈 검색어 돋보기 탭 → 최근 검색 최대 10개(최신순)
 */
class V074FixesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    private val main: String by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText() }
    private val layout: String by lazy { repoFile("phone/src/main/res/layout/activity_main.xml").readText() }
    private val service: String by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }

    // ── ARRIVE-PREC-01: 1m 정밀 도착 + 정확도 폴백 ──────────────────────────

    @Test
    fun `V074_f1 정확도 3m 이하면 반경이 1m 이고 그보다 나쁘면 기존 폴백 반경을 쓴다`() {
        assertEquals(3.0, ArrivalGatePolicy.PRECISION_ACCURACY_M, 1e-9)
        assertEquals(1.0, ArrivalGatePolicy.PRECISION_RADIUS_M, 1e-9)
        assertTrue(ArrivalGatePolicy.isPrecisionArrival(2.0))
        assertTrue(ArrivalGatePolicy.isPrecisionArrival(3.0))
        assertFalse(ArrivalGatePolicy.isPrecisionArrival(3.1))
        assertFalse(ArrivalGatePolicy.isPrecisionArrival(Double.NaN))
        assertFalse("집·회사는 정밀 1m 기준을 쓰지 않는다", ArrivalGatePolicy.isPrecisionArrival(2.0, isHomeWork = true))
        // 일반 목적지: 정확도 ≤3m → 1m, 그보다 나쁘면 8m/오프도로 보정 그대로
        assertEquals(1.0, ArrivalGatePolicy.pinRadiusM(false, 0.0, 3.0), 1e-9)
        assertEquals(1.0, ArrivalGatePolicy.pinRadiusM(false, 12.0, 2.0), 1e-9)
        assertEquals(8.0, ArrivalGatePolicy.pinRadiusM(false, 0.0, 8.0), 1e-9)
        assertEquals(8.0, ArrivalGatePolicy.pinRadiusM(false, 0.0, Double.NaN), 1e-9)
        // 집·회사는 정확도가 좋아도 60m 그대로
        assertEquals(60.0, ArrivalGatePolicy.pinRadiusM(true, 0.0, 2.0), 1e-9)
    }

    @Test
    fun `V074_f2 정밀 GPS 는 1m 안에서만 도착이고 2m 이상은 도착이 아니다`() {
        // 정확도 2m: 2.5m → 아직 아님(기존 8m 였다면 조기 도착)
        val early = ArrivalGatePolicy.Tracker()
        repeat(5) { assertFalse(early.onFix(2.5, 2.5, 0.5, false, true, accuracyM = 2.0, timeMs = 1_000L + it * 1_000L)) }
        // 정확도 2m: 0.8m → 2틱 + 1.5초 유지 후 도착
        val t = ArrivalGatePolicy.Tracker()
        assertFalse(t.onFix(0.8, 0.8, 0.4, false, true, accuracyM = 2.0, timeMs = 1_000L))
        assertFalse(t.onFix(0.8, 0.8, 0.4, false, true, accuracyM = 2.0, timeMs = 2_000L))
        assertTrue(t.onFix(0.8, 0.8, 0.4, false, true, accuracyM = 2.0, timeMs = 3_000L))
        // 정확도 3.0 경계도 1m 기준
        val edge = ArrivalGatePolicy.Tracker()
        assertFalse(edge.onFix(1.4, 1.4, 0.4, false, true, accuracyM = 3.0, timeMs = 1_000L))
        // 정확도 3.1m → 폴백(8m) — 6m 정지 2틱+유지로 도착
        val fb = ArrivalGatePolicy.Tracker()
        assertFalse(fb.onFix(6.0, 6.0, 0.5, false, true, accuracyM = 3.1, timeMs = 1_000L))
        assertFalse(fb.onFix(6.0, 6.0, 0.5, false, true, accuracyM = 3.1, timeMs = 2_000L))
        assertTrue(fb.onFix(6.0, 6.0, 0.5, false, true, accuracyM = 3.1, timeMs = 3_000L))
    }

    @Test
    fun `V074_f3 정확도가 나쁠 때 최근접 통과 후 그 자리에 멈추면 도착으로 보고 지나쳐 멈추면 아니다`() {
        // 폴백(정확도 8m): 5m까지 통과 → 8m에서 정지(최근접 5m + 허용 5m 안) → 도착
        val t = ArrivalGatePolicy.Tracker()
        assertFalse(t.onFix(5.0, 4.0, 6.0, false, true, accuracyM = 8.0, timeMs = 1_000L))
        assertEquals(5.0, t.closestApproachM, 1e-9)
        assertFalse(t.onFix(8.0, 6.0, 0.5, false, true, accuracyM = 8.0, timeMs = 2_000L))
        assertFalse(t.onFix(8.0, 6.0, 0.5, false, true, accuracyM = 8.0, timeMs = 3_000L))
        assertTrue(t.onFix(8.0, 6.0, 0.5, false, true, accuracyM = 8.0, timeMs = 4_000L))
        // 지나쳐 20m 에서 정지(최근접 5m + 5m = 10m 밖) → 도착 아님(빨간불 정차 오판 방지)
        val passed = ArrivalGatePolicy.Tracker()
        assertFalse(passed.onFix(5.0, 4.0, 6.0, false, true, accuracyM = 8.0, timeMs = 1_000L))
        repeat(5) { assertFalse(passed.onFix(20.0, 0.0, 0.5, false, true, accuracyM = 8.0, timeMs = 2_000L + it * 1_000L)) }
        // reset 하면 최근접 기록도 지워진다
        passed.reset()
        assertTrue(passed.closestApproachM.isNaN())
    }

    @Test
    fun `V074_f4 도보 게이트와 도착 1회 래치는 그대로 유지된다`() {
        val walk = ArrivalGatePolicy.Tracker()
        assertFalse(walk.onFix(12.0, 12.0, 1.4, false, true, accuracyM = 2.0, timeMs = 1_000L, walking = true))
        assertTrue(walk.onFix(10.0, 10.0, 1.4, false, true, accuracyM = 2.0, timeMs = 2_000L, walking = true))
        val latch = ArrivalAnnounceLatch()
        assertTrue(latch.allow(1))
        assertFalse(latch.allow(1))
        assertTrue(latch.allow(2))
    }

    // ── DEMO-01: 실제 경로 모의주행 적정 속도 ──────────────────────────────

    private val mPerDegLat = 111_320.0
    private fun offset(lat: Double, lng: Double, northM: Double, eastM: Double): Waypoint =
        Waypoint(
            lat + northM / mPerDegLat,
            lng + eastM / (mPerDegLat * kotlin.math.cos(Math.toRadians(lat)))
        )

    private fun step(
        instruction: String, maneuver: String, distance: Double,
        lat: Double = 0.0, lng: Double = 0.0,
        roadName: String = "", roadClass: String = ""
    ) = NavigationStep(
        instruction, maneuver, distance, 0.0, lat, lng,
        roadName = roadName, roadClass = roadClass
    )

    @Test
    fun `V074_f5 고속도로 구간은 100km_h·일반도로 50~60·회전 직전 감속으로 모의주행한다`() {
        val lat = 37.4563
        val lng = 126.7052
        val p0 = offset(lat, lng, 0.0, 0.0)
        val p1 = offset(lat, lng, 2000.0, 0.0)
        val p2 = offset(lat, lng, 2000.0, 1000.0)
        val p3 = offset(lat, lng, 3500.0, 1000.0)
        val route = RouteResult(
            waypoints = listOf(p0, p1, p2, p3),
            steps = listOf(
                step("출발 — 시청 앞", "depart", 2000.0, p0.latitude, p0.longitude, roadName = "만수로"),
                step("우회전 — 입구", "right", 1000.0, p1.latitude, p1.longitude, roadName = "경부고속도로", roadClass = "highway"),
                step("좌회전 — 출구", "left", 1500.0, p2.latitude, p2.longitude, roadName = "경부고속도로", roadClass = "highway"),
                step("목적지 도착", "arrive", 0.0, p3.latitude, p3.longitude)
            ),
            totalDistance = 4500.0, totalDuration = 300.0, mode = TravelMode.DRIVING.key
        )
        val demo = NavigationDemoPlayer.fromRoute(route, TravelMode.DRIVING, lat, lng, "목적지")
        val segs = demo.segments
        // 1구간(만수로=간선 60) → 우회전 직전 감속 33(60×0.55)
        assertEquals(60f, segs[0].speedStartKmh, 0.01f)
        assertEquals(33f, segs[0].speedEndKmh, 0.01f)
        assertTrue("우회전 직전 감속 ${segs[0].speedEndKmh}", segs[0].speedEndKmh < segs[0].speedStartKmh)
        // 2구간(고속도로 100) — 우회전을 막 벗어난 속도에서 이어서 가속해 좌회전 직전 55(100×0.55)
        assertEquals(segs[0].speedEndKmh, segs[1].speedStartKmh, 0.001f)
        assertEquals(55f, segs[1].speedEndKmh, 0.01f)
        assertEquals(100, segs[1].speedLimitKmh)
        assertEquals(60, segs[0].speedLimitKmh)
        // 3구간(고속도로 100) — 좌회전을 벗어난 55에서 출발해 도착에서 0
        assertEquals(segs[1].speedEndKmh, segs[2].speedStartKmh, 0.001f)
        assertEquals(0f, segs[2].speedEndKmh, 0.001f)
        // 구간 사이 속도·시간이 끊기지 않는다
        for (i in 1 until segs.size) {
            assertEquals(segs[i - 1].endMs, segs[i].startMs)
            assertEquals(segs[i - 1].speedEndKmh, segs[i].speedStartKmh, 0.001f)
        }
    }

    @Test
    fun `V074_f6 도로 이름이 없는 구간은 일반도로 50km_h 로 모의주행한다`() {
        val lat = 37.4563
        val lng = 126.7052
        val p0 = offset(lat, lng, 0.0, 0.0)
        val p1 = offset(lat, lng, 500.0, 0.0)
        val route = RouteResult(
            waypoints = listOf(p0, p1),
            steps = listOf(
                step("출발", "depart", 500.0, p0.latitude, p0.longitude),
                step("목적지 도착", "arrive", 0.0, p1.latitude, p1.longitude)
            ),
            totalDistance = 500.0, totalDuration = 60.0, mode = TravelMode.DRIVING.key
        )
        val demo = NavigationDemoPlayer.fromRoute(route, TravelMode.DRIVING, lat, lng, "도착지")
        assertEquals(50f, demo.segments[0].speedStartKmh, 0.01f)
        assertEquals(50, demo.segments[0].speedLimitKmh)
    }

    // ── TRANSIT-FILTER-01: 필터별 다른 부분집합 · 시간 일치 ───────────────

    private fun transitOption(
        durationSec: Double, category: String, transfers: Int, rides: List<String>
    ): TransitRouteOption {
        val steps = ArrayList<NavigationStep>()
        steps.add(NavigationStep("도보", "straight", 200.0, 120.0, 37.45, 126.70, transitType = "WALK"))
        for ((i, t) in rides.withIndex()) {
            steps.add(
                NavigationStep(
                    "$t 승차", "depart", 1000.0, 300.0, 37.45, 126.70,
                    transitType = t, transitLine = if (t == "SUBWAY") "1호선" else "72",
                    boardStop = "승차$i", alightStop = "하차$i", stopCount = 3
                )
            )
        }
        steps.add(NavigationStep("목적지 도착", "arrive", 0.0, 0.0, 37.45, 126.70))
        val result = RouteResult(
            waypoints = listOf(Waypoint(37.45, 126.70), Waypoint(37.46, 126.71)),
            steps = steps, totalDistance = 3000.0, totalDuration = durationSec,
            mode = TravelMode.TRANSIT.key, fareWon = 1500
        )
        return TransitRouteOption(
            result = result, modeCategory = category, modeLabel = category, badges = emptyList(),
            fareWon = 1500, transferCount = transfers, durationSec = durationSec,
            chainSummary = "", firstRide = null
        )
    }

    @Test
    fun `V074_f7 필터 칩마다 실제로 다른 후보 집합과 개수를 돌려준다`() {
        // 스크린샷과 같은 구성: 25분(버스) · 27분(버스) · 28분(버스+지하철 1환승) · 31분(버스) · 33분(지하철)
        val options = listOf(
            transitOption(1500.0, "BUS", 0, listOf("BUS")),
            transitOption(1620.0, "BUS", 0, listOf("BUS")),
            transitOption(1680.0, "MIXED", 1, listOf("BUS", "SUBWAY")),
            transitOption(1860.0, "BUS", 0, listOf("BUS")),
            transitOption(1980.0, "SUBWAY", 0, listOf("SUBWAY"))
        )
        assertEquals(5, V53TransitOptionPolicy.countFor(options, TransitFilter.ALL))
        // 최단시간: 가장 빠른 후보와 1분 이내 → 25분 1개(전체와 다르다)
        assertEquals(listOf(1500.0), V53TransitOptionPolicy.apply(options, TransitFilter.FASTEST).map { it.durationSec })
        assertEquals(1, V53TransitOptionPolicy.countFor(options, TransitFilter.FASTEST))
        // 최소환승: 환승 0회인 후보 4개(버스 3 + 지하철 1)
        assertEquals(4, V53TransitOptionPolicy.countFor(options, TransitFilter.FEWEST_TRANSFERS))
        // 버스만: 버스/고속버스만 타는 후보 3개(혼합·지하철 제외)
        assertEquals(3, V53TransitOptionPolicy.countFor(options, TransitFilter.BUS_ONLY))
        // 지하철만: 1개
        assertEquals(listOf(1980.0), V53TransitOptionPolicy.apply(options, TransitFilter.SUBWAY_ONLY).map { it.durationSec })
        assertEquals(1, V53TransitOptionPolicy.countFor(options, TransitFilter.SUBWAY_ONLY))
        // 필터마다 부분집합이 실제로 달라진다(옛 v0.73: 전체·최단시간·최소환승이 모두 5개로 동일)
        val sets = TransitFilter.entries.map { f -> V53TransitOptionPolicy.apply(options, f).map { it.durationSec }.toSet() }
        assertTrue("전체 ≠ 최단시간", sets[0] != sets[1])
        assertTrue("전체 ≠ 최소환승", sets[0] != sets[2])
        assertTrue("전체 ≠ 버스만", sets[0] != sets[3])
        // 카드 목록도 필터 순서·내용을 따른다
        assertEquals(1, V53TransitOptionPolicy.cards(options, TransitFilter.FASTEST).size)
        // 빈 결과 안내 유지
        val busOnly = listOf(transitOption(1500.0, "BUS", 0, listOf("BUS")))
        assertTrue(V53TransitOptionPolicy.apply(busOnly, TransitFilter.SUBWAY_ONLY).isEmpty())
        assertEquals("버스만 1", V53TransitOptionPolicy.chipLabel(busOnly, TransitFilter.BUS_ONLY))
    }

    @Test
    fun `V074_f8 칩 클릭 배선과 상단 버튼 소요시간이 선택한 카드와 일치한다`() {
        // 칩 클릭 → 필터 변경 → 첫 후보 선택 → 재그리기 + 선택 반영(터치 종료 뒤)
        val chips = main.substringAfter("private fun renderTransitFilterChips(").substringBefore("private fun loadTransitOptions(")
        assertTrue(chips.contains("val first = V53TransitOptionPolicy.apply(transitOptions, f).firstOrNull()"))
        assertTrue(chips.contains("transitFilterRow.post {"))
        assertTrue(chips.contains("renderTransitOptions()"))
        assertTrue(chips.contains("applySelectedTransitOption()"))
        assertTrue("활성 칩 표시", chips.contains("val active = f == transitFilter"))
        // 선택 후보를 반영할 때 상단 대중교통 버튼 시간도 같은 값으로 맞춘다
        val sel = main.substringAfter("private fun applySelectedTransitOption()").substringBefore("// ── v5.3 (#9·#11)")
        assertTrue(sel.contains("modeEstimateSec[TravelMode.TRANSIT] = opt.durationSec"))
        assertTrue(sel.contains("applyModeChipLabels()"))
        // 목록 로드 직후·추정 응답 콜백에서도 목록의 선택 경로 시간을 우선한다(25분↔27분 불일치 해소)
        assertTrue(main.contains("options.firstOrNull()?.let { modeEstimateSec[TravelMode.TRANSIT] = it.durationSec }"))
        assertTrue(main.contains("if (transitOptionsForDest == dest) {\n                    transitOptions.getOrNull(selectedTransitIndex)?.let { out[TravelMode.TRANSIT] = it.durationSec }"))
        // 카드 탭 → 선택 변경 + 필터 개수 표시
        assertTrue(main.contains("transitOptionsTitle.text = if (cards.isEmpty()) \"대중교통 경로\" else \"대중교통 경로 \${cards.size}개 · 총 소요시간 순\""))
        assertTrue(main.contains("V53TransitOptionPolicy.countFor(transitOptions, f)"))
    }

    // ── PHONE-UI-01: 카드 제목 · 헤더 배지 가독성 ───────────────────────────

    @Test
    fun `V074_f9 경로 카드 제목은 지금 모드에 맞고 모의주행 문구가 남지 않는다`() {
        assertTrue(main.contains("private fun updateRouteCardTitle()"))
        val fn = main.substringAfter("private fun updateRouteCardTitle()").substringBefore("private fun loadModeEstimates(")
        assertTrue("모의주행 중에는 모드 라벨", fn.contains("demoRunning -> \"🧪 모의주행 · \${travelMode.labelKo}\""))
        // 대중교통 목록을 그릴 때마다 제목을 다시 맞춘다(지난 도보 모의주행 문구 잔류 방지)
        val render = main.substringAfter("private fun renderTransitOptions()").substringBefore("private fun onTransitOptionTapped(")
        assertTrue(render.contains("updateRouteCardTitle()"))
        // onDemoStarted 는 직접 문구를 박지 않고 제목 함수를 쓴다
        val demo = main.substringAfter("override fun onDemoStarted(modeKey: String)").substringBefore("override fun onDemoVoice(")
        assertFalse(demo.contains("routeDestText.text = \"🧪 모의주행"))
        assertTrue(demo.contains("updateRouteCardTitle()"))
        // 이동수단 변경·차량 카드·안내 종료 때도 제목을 맞춘다
        assertTrue(main.substringAfter("travelModeGroup.setOnCheckedChangeListener").substringBefore("// v5.3 (#3·#10)").contains("updateRouteCardTitle()"))
        assertTrue(main.substringAfter("private fun renderDrivingOptions()").take(700).contains("updateRouteCardTitle()"))
        assertTrue(main.contains("resetNavUi()\n                updateRouteCardTitle()"))
    }

    @Test
    fun `V074_f10 헤더 지도·길안내 문구와 배터리 배지에 어두운 반투명 캡슐 배경이 있다`() {
        val pill = repoFile("phone/src/main/res/drawable/bg_header_pill.xml").readText()
        assertTrue(pill.contains("#B3000000"))
        assertTrue(pill.contains("<corners"))
        val sub = layout.substringAfter("android:id=\"@+id/mainSubtitle\"").substringBefore("/>")
        assertTrue("지도 · 길안내 배경", sub.contains("android:background=\"@drawable/bg_header_pill\""))
        assertTrue("겹침 여유", sub.contains("android:layout_marginTop=\"2dp\""))
        assertTrue(sub.contains("android:paddingStart=\"8dp\""))
        val bat = layout.substringAfter("android:id=\"@+id/headerBatteryText\"").substringBefore("/>")
        assertTrue("배터리 배지 배경", bat.contains("android:background=\"@drawable/bg_header_pill\""))
        assertTrue(bat.contains("android:paddingStart=\"8dp\""))
        // 기존 타이틀 캡슐은 그대로
        assertTrue(layout.contains("android:background=\"@drawable/bg_header_title\""))
    }

    // ── SEARCH-RECENT-01: 빈 검색어 돋보기 → 최근 검색 10개 ─────────────────

    @Test
    fun `V074_f11 빈 검색어로 돋보기를 누르면 최근 검색 최대 10개를 최신순으로 펼친다`() {
        val fn = main.substringAfter("private fun performSearch()").substringBefore("hideKeyboard()\n        showingSaved = false")
        assertTrue("빈 검색어 분기", fn.contains("if (query.isBlank())"))
        assertTrue("버튼 다시 활성", fn.contains("btnSearch.isEnabled = true"))
        assertTrue("키보드 숨김", fn.contains("hideKeyboard()"))
        assertTrue("최근 검색 표시", fn.contains("showRecentSearches()"))
        assertTrue(main.contains("btnSearch.setOnClickListener { performSearch() }"))
        val recent = main.substringAfter("private fun showRecentSearches()").substringBefore("private fun showRecentItemActions(")
        assertTrue("최신순", recent.contains(".sortedByDescending { it.searchedAt }"))
        assertTrue("최대 10개", recent.contains(".take(RecentSearchStore.MAX_ITEMS)"))
        assertEquals(10, RecentSearchStore.MAX_ITEMS)
        // 돋보기 버튼·검색창 배선
        assertTrue(layout.contains("android:id=\"@+id/btnSearch\""))
        assertTrue(layout.contains("android:id=\"@+id/searchInput\""))
    }

    // ── 버전 ─────────────────────────────────────────────────────────────
    @Test
    fun `V074_f12 버전은 0_74 과 versionCode 79 다`() {
        val phoneGradle = repoFile("phone/build.gradle.kts").readText()
        val glassesGradle = repoFile("glasses/build.gradle.kts").readText()
        assertTrue(phoneGradle.contains("versionCode = 92"))
        assertTrue(phoneGradle.contains("versionName = \"0.86.1\""))
        assertTrue(glassesGradle.contains("versionCode = 92"))
        assertTrue(glassesGradle.contains("versionName = \"0.86.1\""))
    }
}
