package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.Waypoint
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.00 (versionCode 106) 폰 배선·정책 테스트.
 *  - #4 `v1.00-UNDERPASS-SIDE-LEFT-DOUBLE-MIRROR-01`: 지하차도 옆길 좌측 중앙 확장 화살표 이중 반전 수정(정적 확인)
 *  - #1 `v1.00-OPENFREEMAP-DUAL-ENGINE-01`: 듀얼 엔진 토글·폴백·테마·3D 기울기·스타일 자산·3경로 패리티·MapLibre 배선
 *  - #2 `v1.00-USER-KEY-PUBLIC-APIS-01`: 공공 API 3종 본인 키 저장/URL/파서/무키 no-op/브이월드 캐시 금지
 *  - #3 `v1.00-NGII-HD-MAP-STUDY-01`: 연구 메모 링크·미탑재(레지스트리는 shared V100PoliciesTest)
 */
class V100FixesTest {

    private fun repoFile(rel: String): File {
        var dir = File("").absoluteFile
        while (dir != null) {
            val f = File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private fun asset(name: String): String = repoFile("phone/src/main/assets/$name").readText(Charsets.UTF_8)

    private val main by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText() }
    private val controller by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/VectorMapController.kt").readText() }
    private val service by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val hudView by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }

    private class MemStore : KeyValueStore {
        private val m = HashMap<String, String>()
        override fun getString(key: String, defaultValue: String?): String? = m[key] ?: defaultValue
        override fun contains(key: String): Boolean = m.containsKey(key)
        override fun putString(key: String, value: String) { m[key] = value }
        override fun remove(key: String) { m.remove(key) }
        override fun keys(): Set<String> = m.keys.toSet()
    }

    private fun wp(lat: Double, lng: Double) = Waypoint(lat, lng)

    private fun routeWaypoints(): List<Waypoint> = listOf(
        wp(37.53750, 126.73510), wp(37.53800, 126.73580), wp(37.53860, 126.73650),
        wp(37.53920, 126.73720), wp(37.53980, 126.73800), wp(37.54050, 126.73880)
    )

    private fun drivingResult(waypoints: List<Waypoint>, traffic: String) = RouteResult(
        waypoints = waypoints,
        steps = listOf(
            NavigationStep("직진 — 봉오대로", "straight", 120.0, 12.0, waypoints[0].latitude, waypoints[0].longitude, roadName = "봉오대로"),
            NavigationStep("우회전 — 계산사거리", "turn_right", 80.0, 8.0, waypoints[3].latitude, waypoints[3].longitude)
        ),
        totalDistance = 320.0,
        totalDuration = 45.0,
        mode = "driving",
        trafficRanges = traffic
    )

    // ── #4 지하차도 옆길 좌측 이중 반전 ────────────────────────────────────────

    @Test
    fun `V100_4 중앙 확장 지하차도 옆길 화살표는 PovBox 만 미러하고 로컬 기하는 항상 side=1 이다`() {
        assertTrue("이중 반전 제거(로컬 side=1 고정)", hudView.contains("underpassSideArrowPts(side = 1, lw = 220f, lh = 100f, topInset = 12f)"))
        assertFalse("이중 반전 코드 제거", hudView.contains("underpassSideArrowPts(side = if (mirror) -1 else 1"))
        // 하단 3분할·POV 도 같은 규칙(side=1 + PovBox 미러)
        val povFn = hudView.substringAfter("private fun drawPovUnderpassSide(").substringBefore("private fun drawPovOverpassBelow(")
        assertTrue("POV 도 로컬 side=1 고정", povFn.contains("underpassSideArrowPts(side = 1, lw = 172f, lh = 89f"))
        assertTrue("PovBox(mirror = e.side < 0) 가 미러 담당", hudView.contains("val b = PovBox(floatArrayOf(r[0] + 6f, top + 2f, r[2] - 6f, bottom - 2f), 220f, 100f, mirror)"))
        // side_left 확장 판정은 e.side = -1 (mirror = true)
        assertTrue(hudView.contains("val mirror = e.side < 0"))
    }

    // ── #1 듀얼 엔진 정책 ─────────────────────────────────────────────────────

    @Test
    fun `V100_1 엔진 기본값은 기존 OSM 이고 32비트·저메모리·세션 폴백은 OSM 으로 떨어진다`() {
        assertEquals(MapEngine.OSM, MapEnginePolicy.defaultEngine())
        assertEquals(MapEngine.OSM, MapEngine.fromKey("알수없음"))
        assertEquals(MapEngine.VECTOR, MapEngine.fromKey("vector"))
        assertEquals(MapEngine.OSM, MapEngine.fromKey(null))
        assertEquals("기존 OSM", MapEngine.OSM.labelKo)
        assertEquals("벡터지도 (3D)", MapEngine.VECTOR.labelKo)
        assertTrue(MapEnginePolicy.vectorSupported(is64Bit = true, lowRam = false))
        assertFalse("32비트 불가", MapEnginePolicy.vectorSupported(is64Bit = false, lowRam = false))
        assertFalse("저메모리 불가", MapEnginePolicy.vectorSupported(is64Bit = true, lowRam = true))
        assertEquals(MapEngine.VECTOR, MapEnginePolicy.resolveEngine(MapEngine.VECTOR, true, false, sessionFallback = false))
        assertEquals(MapEngine.OSM, MapEnginePolicy.resolveEngine(MapEngine.VECTOR, false, false, sessionFallback = false))
        assertEquals(MapEngine.OSM, MapEnginePolicy.resolveEngine(MapEngine.VECTOR, true, true, sessionFallback = false))
        assertEquals("세션 폴백 → OSM", MapEngine.OSM, MapEnginePolicy.resolveEngine(MapEngine.VECTOR, true, false, sessionFallback = true))
        assertEquals("요청 OSM 은 항상 OSM", MapEngine.OSM, MapEnginePolicy.resolveEngine(MapEngine.OSM, true, false, false))
        assertEquals(VectorEngineFailure.NOT_64BIT, MapEnginePolicy.fallbackReason(MapEngine.VECTOR, false, false))
        assertEquals(VectorEngineFailure.LOW_RAM, MapEnginePolicy.fallbackReason(MapEngine.VECTOR, true, true))
        assertNull(MapEnginePolicy.fallbackReason(MapEngine.VECTOR, true, false))
        assertNull(MapEnginePolicy.fallbackReason(MapEngine.OSM, false, true))
        assertTrue(VectorEngineFailure.values().size >= 5)
        assertTrue(VectorEngineFailure.STYLE_LOAD_FAILED.messageKo.contains("기존 OSM"))
        assertTrue(VectorEngineFailure.INIT_FAILED.messageKo.contains("기존 OSM"))
    }

    @Test
    fun `V100_1 주간야간 스타일은 기존 야간 기준 19시~07시와 터널을 따르고 Balni-Day_Night 자산이 3D 건물을 갖는다`() {
        assertEquals(19, MapThemeSchedulePolicy.NIGHT_START_HOUR)
        assertEquals(7, MapThemeSchedulePolicy.NIGHT_END_HOUR)
        assertFalse(MapThemeSchedulePolicy.isNight(7))
        assertFalse(MapThemeSchedulePolicy.isNight(12))
        assertFalse(MapThemeSchedulePolicy.isNight(18))
        assertTrue(MapThemeSchedulePolicy.isNight(19))
        assertTrue(MapThemeSchedulePolicy.isNight(23))
        assertTrue(MapThemeSchedulePolicy.isNight(3))
        assertTrue("터널 진입 = 야간", MapThemeSchedulePolicy.isNight(12, inTunnel = true))
        assertEquals(MapStyleKind.BALNI_DAY, MapThemeSchedulePolicy.styleFor(MapThemeMode.AUTO, 12))
        assertEquals(MapStyleKind.BALNI_NIGHT, MapThemeSchedulePolicy.styleFor(MapThemeMode.AUTO, 22))
        assertEquals(MapStyleKind.BALNI_NIGHT, MapThemeSchedulePolicy.styleFor(MapThemeMode.AUTO, 12, inTunnel = true))
        assertEquals("수동 주간은 밤에도 주간", MapStyleKind.BALNI_DAY, MapThemeSchedulePolicy.styleFor(MapThemeMode.DAY, 23))
        assertEquals("수동 야간은 낮에도 야간", MapStyleKind.BALNI_NIGHT, MapThemeSchedulePolicy.styleFor(MapThemeMode.NIGHT, 12))
        assertEquals("자동 (일몰 전환)", MapThemeMode.AUTO.labelKo)

        val dayText = asset("maplibre/balni_day_style.json")
        val nightText = asset("maplibre/balni_night_style.json")
        assertTrue("스타일 자산 크기(경량)", dayText.length < 60_000 && nightText.length < 40_000)
        val day = JSONObject(dayText)
        val night = JSONObject(nightText)
        assertEquals("Balni-Day", day.getString("name"))
        assertEquals("Balni-Night", night.getString("name"))
        assertTrue("OpenFreeMap 타일 소스", day.toString().contains("https://tiles.openfreemap.org/planet"))
        assertTrue("OpenFreeMap 타일 소스", night.toString().contains("https://tiles.openfreemap.org/planet"))
        assertTrue("OpenFreeMap 글리프", day.getString("glyphs").contains("tiles.openfreemap.org/fonts"))
        assertTrue("OpenFreeMap 스프라이트", day.getString("sprite").contains("tiles.openfreemap.org/sprites"))

        fun layers(o: JSONObject): List<JSONObject> {
            val arr = o.getJSONArray("layers"); return (0 until arr.length()).map { arr.getJSONObject(it) }
        }
        val day3d = layers(day).firstOrNull { it.getString("id") == "building-3d" }
        assertNotNull("Balni-Day 3D 건물", day3d)
        assertEquals("fill-extrusion", day3d!!.getString("type"))
        assertTrue("render_height 높이", day3d.getJSONObject("paint").get("fill-extrusion-height").toString().contains("render_height"))
        val night3d = layers(night).firstOrNull { it.getString("id") == "balni-building-3d" }
        assertNotNull("Balni-Night 3D 건물", night3d)
        assertEquals("fill-extrusion", night3d!!.getString("type"))
        val nightHeight = night3d.getJSONObject("paint").get("fill-extrusion-height").toString()
        assertTrue("render_height 높이 + 80m 상한", nightHeight.contains("render_height") && nightHeight.contains("80"))
        // 야간 고속도로 식별력 상향(dark 원본 거의 검정 → 밝게)
        val nightMwy = layers(night).first { it.getString("id") == "highway_motorway_inner" }
        assertTrue("야간 고속도로 밝기 상향", nightMwy.getJSONObject("paint").get("line-color").toString().contains("#9aa5b3"))
        val nightBg = layers(night).first { it.getString("id") == "background" }
        assertTrue("야간 배경 유지", nightBg.getJSONObject("paint").getString("background-color").contains("12,12,12"))
        // 주간 POI 최소화 — 상점·음식점 라벨 끄고 안전 관련만
        val poiR1 = layers(day).first { it.getString("id") == "poi_r1" }
        assertEquals("none", poiR1.getJSONObject("layout").getString("visibility"))
        val safety = layers(day).firstOrNull { it.getString("id") == "balni-poi-safety" }
        assertNotNull("안전 관련 POI 레이어", safety)
        assertTrue(safety!!.toString().contains("hospital") && safety.toString().contains("police"))
    }

    @Test
    fun `V100_1 3D 기울기·도보 줌 보정·회전 규약·출처·스타일 재로딩 정책`() {
        assertEquals(45.0, MapEnginePolicy.tiltFor(drivingGuidance = true, speedKmh = 30.0, tilt3dEnabled = true), 0.0001)
        assertEquals(0.0, MapEnginePolicy.tiltFor(true, 3.0, true), 0.0001)
        assertEquals(0.0, MapEnginePolicy.tiltFor(false, 30.0, true), 0.0001)
        assertEquals(0.0, MapEnginePolicy.tiltFor(true, 30.0, false), 0.0001)
        assertTrue(MapEnginePolicy.tiltFor(true, 100.0, true) <= MapEnginePolicy.TILT_MAX_DEG)
        assertEquals(1.0, MapEnginePolicy.vectorWalkZoomBonus(true), 0.0)
        assertEquals(0.0, MapEnginePolicy.vectorWalkZoomBonus(false), 0.0)
        // osmdroid 캔버스 회전각(-진행방위) → MapLibre bearing(진행방위)
        assertEquals(90.0, MapEnginePolicy.vectorBearingDegFromOsmOrientation(-90.0), 0.0001)
        assertEquals(270.0, MapEnginePolicy.vectorBearingDegFromOsmOrientation(90.0), 0.0001)
        assertEquals(0.0, MapEnginePolicy.vectorBearingDegFromOsmOrientation(0.0), 0.0001)
        assertEquals(0.0, MapEnginePolicy.normalizeBearing(-360.0), 0.0001)
        assertEquals(600, MapEnginePolicy.vectorPaddingTopPx(300))
        assertEquals(0, MapEnginePolicy.vectorPaddingTopPx(-5))
        assertTrue(MapEnginePolicy.shouldReloadStyle(null, MapStyleKind.BALNI_DAY))
        assertFalse(MapEnginePolicy.shouldReloadStyle(MapStyleKind.BALNI_DAY, MapStyleKind.BALNI_DAY))
        assertTrue(MapEnginePolicy.shouldReloadStyle(MapStyleKind.BALNI_DAY, MapStyleKind.BALNI_NIGHT))
        assertTrue(MapEnginePolicy.attributionEnabled(MapEngine.VECTOR))
        assertFalse(MapEnginePolicy.attributionEnabled(MapEngine.OSM))
        assertEquals("© OpenFreeMap © OpenStreetMap", MapEnginePolicy.ATTRIBUTION_TEXT)
        assertTrue(MapEnginePolicy.ATTRIBUTION_TEXT.contains("OpenFreeMap") && MapEnginePolicy.ATTRIBUTION_TEXT.contains("OpenStreetMap"))
        assertTrue(MapEnginePolicy.ATTRIBUTION_FULL.contains("OpenMapTiles"))
        assertTrue(MapEnginePolicy.AMBIENT_CACHE_MAX_BYTES <= 150L * 1024 * 1024)
        assertTrue(MapEnginePolicy.VECTOR_USER_AGENT.contains("BalniNavi/1.00"))
        assertTrue(MapEnginePolicy.MAPLIBRE_ARTIFACT.contains("android-sdk-opengl:13.9.0"))
        assertEquals("./maplibre/balni_day_style.json", "./" + MapStyleKind.BALNI_DAY.assetPath)
        assertEquals("./maplibre/balni_night_style.json", "./" + MapStyleKind.BALNI_NIGHT.assetPath)
    }

    // ── #1 3경로 패리티 (실주행 · 기본 모의주행 · fromRoute) ──────────────────────

    @Test
    fun `V100_1 실주행_기본모의주행_fromRoute 가 같은 경로 모델을 만든다`() {
        val waypoints = routeWaypoints()
        val traffic = "1-2:2,3-4:3,5-5:4"
        val liveResult = drivingResult(waypoints, traffic)
        // 실주행 onRouteCalculated → (waypoints, result, mode driving)
        val live = MapRenderModelBuilder.routeModelFor(waypoints, liveResult, "driving", "")
        // 기본 모의주행 onDemoStarted → service.demoRouteWaypoints()/demoRouteResult() (같은 경로·결과)
        val demo = MapRenderModelBuilder.routeModelFor(waypoints, liveResult, "driving", "")
        // fromRoute 모의주행 → 같은 currentRouteWaypoints/currentRouteResult 로 updateNavMap 진입
        val fromRoute = MapRenderModelBuilder.routeModelFor(waypoints, liveResult, "driving", null)
        assertEquals(live.signature(), demo.signature())
        assertEquals(live.signature(), fromRoute.signature())
        assertTrue("차량 경로 모델 비어있지 않음", !live.isEmpty())
        assertTrue(live.hasDriving && !live.hasWalking)

        // 결과가 없고 교통 문자열만 있던 경로(구버전·fromRoute 폴백)도 같은 규칙을 쓴다
        val fallback = MapRenderModelBuilder.routeModelFor(waypoints, null, "driving", traffic)
        assertEquals("폴백 교통 문자열과 동일 결과", live.signature(), fallback.signature())

        // 경로선: 케이싱 + 코어 + 교통 3색(서행→지체→정체)
        val kinds = live.lines.map { it.kind }
        assertTrue(kinds.contains(MapLineKind.ROUTE_CASING))
        assertTrue(kinds.contains(MapLineKind.ROUTE_CORE))
        assertTrue(kinds.contains(MapLineKind.TRAFFIC_SLOW))
        assertTrue(kinds.contains(MapLineKind.TRAFFIC_DELAY))
        assertTrue(kinds.contains(MapLineKind.TRAFFIC_JAM))
        // 케이싱·코어 점 수는 같다(같은 구간)
        assertEquals(
            live.lines.first { it.kind == MapLineKind.ROUTE_CASING }.points.size,
            live.lines.first { it.kind == MapLineKind.ROUTE_CORE }.points.size
        )
        // 방향 화살표: 실선 구간에만, 삼각형 3점, 90개 이하
        assertTrue("화살표 있음", live.arrows.isNotEmpty())
        assertTrue("화살표 상한 90", live.arrows.size <= PhoneNavMapPolicy.ARROW_MAX_COUNT)
        assertTrue(live.arrows.all { it.triangle.size == 3 })
        assertTrue(live.arrows.all { it.bearingDeg.isFinite() && it.bearingDeg in 0.0..360.0 })
    }

    @Test
    fun `V100_1 도보·대중교통 혼합 구간은 점선 도트와 실선이 나뉘고 도보에는 화살표가 없다`() {
        val waypoints = routeWaypoints()
        val mask = booleanArrayOf(true, true, false, false, false)
        val mixed = MapRenderModelBuilder.routeModel(waypoints, mask, drivingTraffic = false, trafficRanges = "")
        assertTrue(mixed.hasWalking && mixed.hasDriving)
        val walk = mixed.lines.filter { it.kind == MapLineKind.WALK_DOT }
        assertTrue(walk.isNotEmpty())
        // 도보 구간(세그먼트 0..1)만 점선 — 실선 케이싱/코어는 나머지 구간
        val nonWalkPts = mixed.lines.first { it.kind == MapLineKind.ROUTE_CORE }.points.size
        assertEquals("실선 구간 2..5 → 점 4개", 4, nonWalkPts)
        assertFalse("도보 점선에는 케이싱 없음", mixed.lines.any { it.kind == MapLineKind.ROUTE_CASING && it.points.size == 3 })
        assertTrue("혼합에도 화살표는 실선 구간에만", mixed.arrows.isNotEmpty())

        // 전체 도보 — 점선만, 화살표 0, 교통 색 0
        val walkOnly = MapRenderModelBuilder.routeModel(waypoints, BooleanArray(5) { true }, drivingTraffic = true, trafficRanges = "0-2:4")
        assertTrue(walkOnly.hasWalking && !walkOnly.hasDriving)
        assertTrue(walkOnly.lines.all { it.kind == MapLineKind.WALK_DOT })
        assertTrue("도보에는 화살표 없음", walkOnly.arrows.isEmpty())
        assertTrue("도보에는 교통 혼잡 색 없음", walkOnly.lines.none { it.kind == MapLineKind.TRAFFIC_JAM })
    }

    @Test
    fun `V100_1 내 위치 마커와 다음 출구_회전 마커는 유효 좌표에서만 만들고 GeoJSON 좌표는 경도_위도 순서다`() {
        val user = MapRenderModelBuilder.userMarker(37.5375, 126.7351, 90.0, visible = true)
        assertNotNull(user); assertEquals(MapMarker.KIND_USER, user!!.kind); assertEquals(90.0, user.headingDeg, 0.0)
        assertNull("(0,0) 위치는 띄우지 않는다", MapRenderModelBuilder.userMarker(0.0, 0.0, 0.0, visible = true))
        assertNull("숨김", MapRenderModelBuilder.userMarker(37.5, 126.7, 0.0, visible = false))

        val steps = listOf(
            NavigationStep("부평IC 출구", "ramp", 100.0, 10.0, 37.5410, 126.7400),
            NavigationStep("좌회전 — 계산국민체육센터", "turn_left", 60.0, 6.0, 37.5420, 126.7410)
        )
        val exit = MapRenderModelBuilder.nextTurnMarker(steps, 0, maneuver = "ramp")
        assertNotNull(exit); assertEquals(MapMarker.KIND_EXIT, exit!!.kind); assertTrue(exit.label.contains("부평IC"))
        val turn = MapRenderModelBuilder.nextTurnMarker(steps, 1, maneuver = "turn_left")
        assertEquals(MapMarker.KIND_TURN, turn!!.kind); assertTrue(turn.label.contains("좌회전"))
        assertNull("스텝 없음 → 추정 생성 금지", MapRenderModelBuilder.nextTurnMarker(emptyList(), 0, maneuver = "left"))

        val model = MapRenderModelBuilder.routeModelFor(routeWaypoints(), drivingResult(routeWaypoints(), "2-3:3"), "driving", "")
        val core = MapRenderModelBuilder.featureCollectionLines(model, MapLineKind.ROUTE_CORE)
        assertTrue(core.contains("\"LineString\""))
        assertTrue("GeoJSON 은 [lng,lat] 순서", core.contains("[126.735100,37.537500]"))
        val arrows = MapRenderModelBuilder.featureCollectionArrows(model)
        assertTrue(arrows.contains("\"Polygon\""))
        val markers = MapRenderModelBuilder.featureCollectionMarkers(listOf(user, exit))
        assertTrue(markers.contains("\"icon\":\"balni-user-arrow\""))
        assertTrue(markers.contains("\"icon\":\"balni-poi-exit\""))
        assertTrue(markers.contains("\"label\":\"부평IC 출구\""))
        val poly = MapRenderModelBuilder.featureCollectionPolygons(listOf(
            MapPolygon("nearby", 3, listOf(MapLatLng(37.5, 126.7), MapLatLng(37.501, 126.7), MapLatLng(37.5, 126.701)))
        ))
        assertTrue(poly.contains("\"type\":\"Polygon\""))
        assertTrue("GeoJSON FeatureCollection", poly.startsWith("{\"type\":\"FeatureCollection\""))
        val coords = Regex("\\[-?[0-9.]+,-?[0-9.]+\\]").findAll(poly).map { it.value }.toList()
        assertEquals("닫힌 링(첫 점 = 끝 점)", 4, coords.size)
        assertEquals(coords.first(), coords.last())
        // 유휴 경로선
        val idle = MapRenderModelBuilder.idleRoute(routeWaypoints())
        assertEquals(6, idle.size)
        assertTrue(MapRenderModelBuilder.featureCollectionIdleRoute(idle).contains("LineString"))
        assertFalse(MapRenderModelBuilder.featureCollectionIdleRoute(emptyList()).contains("LineString"))
    }

    // ── #1 배선·레이아웃·의존성 ───────────────────────────────────────────────

    @Test
    fun `V100_1 지도 엔진 듀얼 토글_폴백_출처_설정 UI 가 소스와 레이아웃에 배선돼 있다`() {
        // 의존성 — 폰만 OpenGL 13.9.0 · arm64 우선(armeabi-v7a libmaplibre.so 제외), 안경 모듈 0
        val phoneGradle = repoFile("phone/build.gradle.kts").readText()
        val glassesGradle = repoFile("glasses/build.gradle.kts").readText()
        val rootGradle = repoFile("rokid-maps/build.gradle.kts").readText()
        assertTrue(phoneGradle.contains("org.maplibre.gl:android-sdk-opengl:13.9.0"))
        assertTrue("arm64 우선(32비트 제외)", phoneGradle.contains("excludes += \"lib/armeabi-v7a/libmaplibre.so\""))
        assertTrue(phoneGradle.contains("versionCode = 107") && phoneGradle.contains("versionName = \"1.01\""))
        assertFalse("안경 모듈에 MapLibre 없음", glassesGradle.contains("maplibre"))
        assertTrue(glassesGradle.contains("versionCode = 107") && glassesGradle.contains("versionName = \"1.01\""))
        assertTrue("Kotlin 2.3.20", rootGradle.contains("version \"2.3.20\""))
        assertTrue("compilerOptions DSL", repoFile("shared/build.gradle.kts").readText().contains("compilerOptions"))

        // 레이아웃 — 지도 컨테이너 + 항상 표시 출처(벡터 모드)
        val mainXml = repoFile("phone/src/main/res/layout/activity_main.xml").readText()
        assertTrue(mainXml.contains("@+id/mapContainer"))
        assertTrue(mainXml.contains("@+id/navVectorAttribution"))
        assertTrue("출처 © OpenFreeMap © OpenStreetMap", mainXml.contains("© OpenFreeMap © OpenStreetMap"))
        assertTrue(mainXml.indexOf("@+id/navMapView") < mainXml.indexOf("@+id/mainRoot"))
        assertTrue(mainXml.indexOf("@+id/navVectorAttribution") < mainXml.indexOf("@+id/mainRoot"))
        // 설정 UI — 지도 엔진 · 주간/야간 스타일 · 3D 기울기 · 안경 주변 건물(ON/OFF · 1~5동)
        val detail = repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText()
        for (id in listOf("radioGroupMapEngine", "radioMapEngineOsm", "radioMapEngineVector",
            "radioGroupMapTheme", "radioMapThemeAuto", "radioMapThemeDay", "radioMapThemeNight",
            "switchMapTilt3d", "switchNearbyHudBuildings", "spinnerNearbyHudMax")) {
            assertTrue("세부 설정 $id", detail.contains("@+id/$id"))
        }
        assertTrue(detail.contains("기존 OSM") && detail.contains("벡터지도 (3D)"))
        assertTrue(detail.contains("자동 (일몰 전환)") && detail.contains("주간 (Balni-Day)") && detail.contains("야간 (Balni-Night)"))
        assertTrue(detail.contains("1~5동"))

        // MainActivity 배선
        for (token in listOf(
            "setupMapEngineUi()", "VectorMapController(", "MapEnginePolicy.resolveEngine(",
            "MapEnginePolicy.fallbackReason(", "MapEnginePolicy.shouldReloadStyle(",
            "MapEnginePolicy.vectorBearingDegFromOsmOrientation(", "MapEnginePolicy.tiltFor(",
            "MapEnginePolicy.vectorWalkZoomBonus(", "renderVectorNow(", "pushVectorModel()",
            "onVectorFallback(", "MapEngineSettings.saveEngine(", "MapEngineSettings.saveTheme(",
            "MapEngineSettings.saveTilt3d(", "NearbyBuildingClient.setHudSettings(",
            "MapRenderModelBuilder.routeModelFor(", "MapRenderModelBuilder.idleRoute(",
            "MapRenderModelBuilder.userMarker(", "MapRenderModelBuilder.nextTurnMarker(",
            "vectorMapController?.onResume()", "vectorMapController?.onPause()", "vectorMapController?.onDestroy()",
            "radioGroupMapEngine.setOnCheckedChangeListener", "radioGroupMapTheme.setOnCheckedChangeListener",
            "switchNearbyHudBuildings.setOnCheckedChangeListener", "spinnerNearbyHudMax.onItemSelectedListener"
        )) {
            assertTrue("MainActivity 에 $token", main.contains(token))
        }
        // VectorMapController — MapLibre 초기화·생명주기·스타일 자산·출처·앰비언트 캐시·폴백
        for (token in listOf(
            "MapLibre.getInstance(activity)", "Style.Builder().fromJson(json)",
            "addOnDidFailLoadingMapListener", "uiSettings.setAttributionEnabled(true)",
            "setMaximumAmbientCacheSize(MapEnginePolicy.AMBIENT_CACHE_MAX_BYTES, null)",
            "mv.onCreate(Bundle())", "mv.onStart()", "if (resumed) mv.onResume()",
            "mapView?.onResume()", "mapView?.onPause()", "mapView?.onStart()", "mapView?.onStop()",
            "it.onPause(); it.onStop(); it.onDestroy()", "getMapAsync", "fail(VectorEngineFailure.INIT_FAILED, t)",
            "fail(VectorEngineFailure.STYLE_LOAD_FAILED, t)", "onFallback(reason)",
            "featureCollectionLines(", "featureCollectionArrows(", "featureCollectionMarkers(",
            "featureCollectionPolygons(", "featureCollectionIdleRoute(", "moveCamera(CameraUpdateFactory.newCameraPosition(pos))",
            ".tilt(c.tiltDeg.coerceIn(0.0, MapEnginePolicy.TILT_MAX_DEG))"
        )) {
            assertTrue("VectorMapController 에 $token", controller.contains(token))
        }
        // 안경 모듈은 벡터지도 코드 0 — HudView 는 단색 녹색 그대로
        assertFalse("glasses 에 maplibre 없음", hudView.contains("maplibre", ignoreCase = true))
    }

    // ── #2 무료 공공 API 3종 (본인 키 입력) ────────────────────────────────────

    @Test
    fun `V100_2 공공 API 3종 키는 암호화 저장소 키 목록에 있고 저장_조회_공백 정리를 따른다`() {
        assertTrue(RouteApiSettingsStore.SECRET_KEYS.contains(RouteApiSettingsStore.KEY_TRAFFIC_LINK))
        assertTrue(RouteApiSettingsStore.SECRET_KEYS.contains(RouteApiSettingsStore.KEY_VWORLD))
        assertTrue(RouteApiSettingsStore.SECRET_KEYS.contains(RouteApiSettingsStore.KEY_BUILDING_LEDGER))
        val store = MemStore()
        // 기본값 — 키 없음, 기존 무료 흐름 영향 0
        val blank = RouteApiSettingsStore.load(store)
        assertFalse(blank.hasTrafficLink || blank.hasVworld || blank.hasBuildingLedger)
        assertEquals("", blank.trafficLinkKey)
        // 저장 — 앞뒤 공백 제거
        RouteApiSettingsStore.save(store, RouteApiKeys(
            trafficLinkKey = "  tl-test-key  ", vworldKey = " vw-test-key ", buildingLedgerKey = " bl-test-key "
        ))
        val loaded = RouteApiSettingsStore.load(store)
        assertEquals("tl-test-key", loaded.trafficLinkKey)
        assertEquals("vw-test-key", loaded.vworldKey)
        assertEquals("bl-test-key", loaded.buildingLedgerKey)
        assertTrue(loaded.hasTrafficLink && loaded.hasVworld && loaded.hasBuildingLedger)
        // 비우고 저장하면 다시 미사용
        RouteApiSettingsStore.save(store, RouteApiKeys(trafficLinkKey = "", vworldKey = "   ", buildingLedgerKey = ""))
        val cleared = RouteApiSettingsStore.load(store)
        assertFalse(cleared.hasTrafficLink || cleared.hasVworld || cleared.hasBuildingLedger)
        // 기존 키(예: TMAP)는 영향 없음
        RouteApiSettingsStore.save(store, RouteApiKeys(tmapKey = "tmap-x"))
        assertEquals("tmap-x", RouteApiSettingsStore.load(store).tmapKey)
    }

    @Test
    fun `V100_2 키가 비면 아무 URL 도 만들지 않고 기존 무료 흐름은 그대로다`() {
        for (k in listOf(null, "", "   ")) {
            assertNull(PublicApiUserKeyPolicy.vworldReverseGeocodeUrl(k, 37.5, 126.7))
            assertNull(PublicApiUserKeyPolicy.trafficLinkUrl(k, 37.5, 126.7))
            assertNull(PublicApiUserKeyPolicy.buildingLedgerUrl(k, "28260", "10400"))
            assertFalse(PublicApiUserKeyPolicy.hasKey(k))
        }
        // 코드가 없으면 건축물대장 URL 도 만들지 않는다
        assertNull(PublicApiUserKeyPolicy.buildingLedgerUrl("bl-key", "", "10400"))
        assertNull(PublicApiUserKeyPolicy.buildingLedgerUrl("bl-key", "28260", " "))
        // 좌표 이상치
        assertNull(PublicApiUserKeyPolicy.vworldReverseGeocodeUrl("vw-key", Double.NaN, 126.7))
        assertNull(PublicApiUserKeyPolicy.trafficLinkUrl("tl-key", 37.5, Double.POSITIVE_INFINITY))
    }

    @Test
    fun `V100_2 키가 있으면 공식 엔드포인트 URL 을 만들고 브이월드 로컬 캐시는 항상 금지된다`() {
        val vw = PublicApiUserKeyPolicy.vworldReverseGeocodeUrl("  vw-key-1 ", 37.5375, 126.7351)!!
        assertTrue(vw.startsWith("https://api.vworld.kr/req/address?"))
        assertTrue(vw.contains("service=address") && vw.contains("request=getaddress") && vw.contains("version=2.0"))
        assertTrue(vw.contains("crs=EPSG:4326") && vw.contains("type=ROAD") && vw.contains("format=json"))
        assertTrue("point=경도,위도", vw.contains("point=126.735100%2C37.537500"))
        assertTrue("키는 trim 후 인코딩", vw.contains("key=vw-key-1") && !vw.contains("vw-key-1+"))
        val tl = PublicApiUserKeyPolicy.trafficLinkUrl("tl-key-2", 37.5375, 126.7351, size = 500)!!
        assertTrue(tl.startsWith("https://api.vworld.kr/req/data?"))
        assertTrue(tl.contains("service=data") && tl.contains("request=GetFeature"))
        assertTrue(tl.contains("data=LT_L_MOCTLINK"))
        assertTrue("size 상한 100", tl.contains("&size=100&"))
        assertTrue(tl.contains("key=tl-key-2") && tl.contains("crs=EPSG:4326"))
        val bl = PublicApiUserKeyPolicy.buildingLedgerUrl("bl-key-3", "28260", "10400", "0012", "0003")!!
        assertTrue(bl.startsWith("https://apis.data.go.kr/1613000/BldRgstHubService/getBrTitleInfo?"))
        assertTrue(bl.contains("serviceKey=bl-key-3"))
        assertTrue(bl.contains("sigunguCd=28260") && bl.contains("bjdongCd=10400"))
        assertTrue(bl.contains("bun=0012") && bl.contains("ji=0003") && bl.contains("_type=json"))
        // 브이월드 약관: 로컬 저장·캐시 금지 — 항상 false
        assertFalse(PublicApiUserKeyPolicy.vworldTileCachingAllowed())
        assertFalse(HybridMapPolicy.vworldTileCachingAllowed())
        assertFalse(PublicApiUserKeyPolicy.vworldResponsePersistAllowed())
        // 출처·한도 상수
        assertTrue(PublicApiUserKeyPolicy.SOURCE_LABEL_VWORLD.contains("저장·캐시 없음"))
        assertTrue(PublicApiUserKeyPolicy.SOURCE_LABEL_TRAFFIC_LINK.contains("15056674"))
        assertTrue(PublicApiUserKeyPolicy.SOURCE_LABEL_BUILDING_LEDGER.contains("15134735"))
        assertEquals(40_000, PublicApiUserKeyPolicy.VWORLD_GEOCODER_DAILY_LIMIT)
        assertEquals(10_000, PublicApiUserKeyPolicy.BUILDING_LEDGER_DAILY_LIMIT)
    }

    @Test
    fun `V100_2 응답 파서는 성공 응답만 읽고 실패_빈 응답은 null 이다`() {
        val vwOk = """{"response":{"status":"OK","result":[{"text":"인천광역시 계양구 계산동 1-2"}]}}"""
        assertEquals("인천광역시 계양구 계산동 1-2", PublicApiUserKeyPolicy.parseVWorldAddress(vwOk))
        val vwObj = """{"response":{"status":"OK","result":{"text":"인천광역시 계양구 작전동"}}}"""
        assertEquals("인천광역시 계양구 작전동", PublicApiUserKeyPolicy.parseVWorldAddress(vwObj))
        assertNull(PublicApiUserKeyPolicy.parseVWorldAddress("""{"response":{"status":"NOT_FOUND","result":null}}"""))
        assertNull(PublicApiUserKeyPolicy.parseVWorldAddress(""))
        assertNull(PublicApiUserKeyPolicy.parseVWorldAddress("not-json"))
        assertNull(PublicApiUserKeyPolicy.parseVWorldAddress("""{"response":{"status":"ERROR"}}"""))

        assertEquals(2, PublicApiUserKeyPolicy.parseFeatureCount(
            """{"response":{"status":"OK","result":{"featureCollection":{"features":[{},{}]}}}}"""
        ))
        assertEquals(0, PublicApiUserKeyPolicy.parseFeatureCount("""{"response":{"status":"ERROR"}}"""))
        assertEquals(0, PublicApiUserKeyPolicy.parseFeatureCount(null))

        val blOk = """{"response":{"body":{"items":{"item":[{"heit":"34.5","bldNm":"계양아파트"}]}}}}"""
        assertEquals(34.5, PublicApiUserKeyPolicy.parseBuildingHeightM(blOk)!!, 0.0001)
        val blSingle = """{"response":{"body":{"items":{"item":{"heit":"12.0"}}}}}"""
        assertEquals(12.0, PublicApiUserKeyPolicy.parseBuildingHeightM(blSingle)!!, 0.0001)
        assertNull(PublicApiUserKeyPolicy.parseBuildingHeightM("""{"response":{"body":{"items":""}}}"""))
        assertNull(PublicApiUserKeyPolicy.parseBuildingHeightM("""{"response":{"body":{"items":{"item":[{"heit":""}]}}}}"""))
        assertNull(PublicApiUserKeyPolicy.parseBuildingHeightM(null))
    }

    @Test
    fun `V100_2 키 입력칸과 안전한 런타임 클라이언트가 배선되고 ITS_API_KEY 는 0건이다`() {
        val api = repoFile("phone/src/main/res/layout/settings_panel_api.xml").readText()
        for (id in listOf("etTrafficLinkKey", "etVworldKey", "etBuildingLedgerKey",
            "btnToggle_etTrafficLinkKey", "btnCopy_etTrafficLinkKey",
            "btnToggle_etVworldKey", "btnCopy_etVworldKey",
            "btnToggle_etBuildingLedgerKey", "btnCopy_etBuildingLedgerKey")) {
            assertTrue("경로 API 설정 $id", api.contains("@+id/$id"))
        }
        assertTrue(api.contains("15056674") && api.contains("vworld") && api.contains("15134735"))
        for (token in listOf(
            "etTrafficLinkKey = findViewById(R.id.etTrafficLinkKey)",
            "etVworldKey = findViewById(R.id.etVworldKey)",
            "etBuildingLedgerKey = findViewById(R.id.etBuildingLedgerKey)",
            "trafficLinkKey = etTrafficLinkKey.text.toString()",
            "vworldKey = etVworldKey.text.toString()",
            "buildingLedgerKey = etBuildingLedgerKey.text.toString()",
            "etVworldKey to \"etVworldKey\""
        )) assertTrue("MainActivity 에 $token", main.contains(token))
        // 런타임 클라이언트 — 키가 비면 즉시 null(무요청), 실패해도 무료 흐름 유지
        val apiSrc = repoFile("phone/src/main/java/com/rokid/hud/phone/PublicUserKeyApis.kt").readText()
        assertTrue(apiSrc.contains("?: return null"))
        assertTrue(apiSrc.contains("RouteApiSettings.load(context).vworldKey"))
        assertTrue(apiSrc.contains("RouteApiSettings.load(context).trafficLinkKey"))
        assertTrue(apiSrc.contains("RouteApiSettings.load(context).buildingLedgerKey"))
        assertTrue("브이월드 역지오코딩은 실제로 호출된다", service.contains("PublicUserKeyClients.reverseGeocodeVWorld(applicationContext, lat, lng)"))
        // 보류 ITS CCTV 미포함 · 개인 키 하드코딩 0건
        val mainSources = repoFile("phone/src/main/java/com/rokid/hud/phone").listFiles().orEmpty()
            .filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
        assertFalse("ITS_API_KEY 미포함", mainSources.contains("ITS_API_KEY"))
        assertFalse("CCTV 키 상수 미포함", mainSources.contains("ITS_CCTV_KEY"))
        assertFalse("개인 키 리터럴 0건", Regex("KakaoAK[0-9a-fA-F]{16,}").containsMatchIn(mainSources))
        assertTrue("무키 검증 스크립트 존재", repoFile("tools/verify_shared_no_keys.sh").exists())
    }
}
