package com.rokid.hud.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.3 UI·배선 회귀 테스트 (레이아웃 XML + 소스 계약).
 *
 *  #1 승차 배너·정거장 남음 · #2 대중교통 필터/큰 시간 카드 · #3·#7·#10 장소 시트 → 도착 → 이동수단 ·
 *  #4·#5 고속도로·IC/JC·방면 음성 · #6 카카오 REST 키 · #8 자전거 · #9·#11 차량 경로 비교 카드
 */
class V53UiWiringTest {

    private fun repoFile(rel: String): java.io.File {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val mainXml by lazy { repoFile("phone/src/main/res/layout/activity_main.xml").readText() }
    private val apiXml by lazy { repoFile("phone/src/main/res/layout/settings_panel_api.xml").readText() }
    private val main by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText() }
    private val svc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val nav by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText() }
    private val routing by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/RoutingEngine.kt").readText() }
    private val osrm by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/OsrmClient.kt").readText() }

    @Test
    fun `1 승차 배너와 정거장 남음이 폰과 안경까지 배선된다`() {
        // NavigationManager: 승차 배너 계산 + 정거장 남음 문구
        assertTrue(nav.contains("fun updateTransitBoardText(lat: Double, lng: Double)"))
        assertTrue(nav.contains("V53TransitBannerPolicy.bannerFor(ride, d, waiting)"))
        assertTrue(nav.contains("까지 \${stopsLeft}정거장 남음"))
        assertTrue(nav.contains("1정거장 남음 · 다음 \${alightLabel}에서 내리세요"))
        // Service → StateMessage
        assertTrue(svc.contains("transitBoardText = nav?.transitBoardText.orEmpty()"))
        assertTrue(svc.contains("transitBoardText = navigationManager?.transitBoardText.orEmpty()"))
        assertTrue(svc.contains("fun transitBoardBannerText(): String?"))
        // 폰 상단 배너 + 진행 바
        assertTrue(main.contains("svc.transitBoardBannerText()"))
        assertTrue(main.contains("lastTransitProgressInfo.ifBlank { service?.transitBoardBannerText().orEmpty() }"))
        // 안경 HUD
        val hudState = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudState.kt").readText()
        val bt = repoFile("glasses/src/main/java/com/rokid/hud/glasses/BluetoothClient.kt").readText()
        val hudView = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(hudState.contains("val transitBoardText: String = \"\""))
        assertTrue(hudState.contains("val highwayGuide: String = \"\""))
        assertTrue(hudState.contains("val highwayGuideKind: String = \"\""))
        assertTrue(bt.contains("transitBoardText = parsed.msg.transitBoardText"))
        assertTrue(bt.contains("highwayGuide = parsed.msg.highwayGuide"))
        assertTrue(hudView.contains("HudRenderPolicy.tripleTransitBannerText(state.transitBoardText, state.transitArrivalText)"))
        assertTrue(hudView.contains("HudRenderPolicy.tripleHighwayGuideLabel(state.highwayGuide)"))
        assertTrue(hudView.contains("HudRenderPolicy.highwayGuideBadge(state.highwayGuide, state.highwayGuideKind)"))
    }

    @Test
    fun `2 대중교통 필터 칩과 큰 총 소요시간 카드가 레이아웃과 코드에 있다`() {
        assertTrue(mainXml.contains("android:id=\"@+id/transitFilterScroll\""))
        assertTrue(mainXml.contains("android:id=\"@+id/transitFilterRow\""))
        assertTrue(main.contains("private fun renderTransitFilterChips(density: Float)"))
        assertTrue(main.contains("V53TransitOptionPolicy.cards(transitOptions, transitFilter)"))
        assertTrue(main.contains("V53TransitOptionPolicy.countFor(transitOptions, f)"))
        assertTrue(main.contains("textSize = 30f"))
        assertTrue(main.contains("text = card.headline"))
        assertTrue(main.contains("text = card.scheduleLine"))
        assertTrue(main.contains("text = seg.line()"))
        assertTrue(main.contains("transitFilter = TransitFilter.ALL"))
        // 필터 5종
        val transitPolicy = repoFile("phone/src/main/java/com/rokid/hud/phone/V53TransitOptionPolicy.kt").readText()
        for (f in listOf("ALL(\"all\", \"전체\")", "FASTEST(\"fastest\", \"최단시간\")", "FEWEST_TRANSFERS(\"fewest\", \"최소환승\")", "BUS_ONLY(\"bus\", \"버스만\")", "SUBWAY_ONLY(\"subway\", \"지하철만\")")) {
            assertTrue("필터 $f", transitPolicy.contains(f))
        }
    }

    @Test
    fun `3 7 10 검색은 장소 시트를 먼저 띄우고 도착을 눌러야 목적지가 된다`() {
        assertTrue(mainXml.contains("android:id=\"@+id/v53PlaceSheet\""))
        assertTrue(mainXml.contains("android:id=\"@+id/placeSheetTitle\""))
        assertTrue(mainXml.contains("android:id=\"@+id/placeSheetSubtitle\""))
        assertTrue(mainXml.contains("android:id=\"@+id/placeSheetAddress\""))
        assertTrue(mainXml.contains("android:id=\"@+id/btnPlaceOrigin\""))
        assertTrue(mainXml.contains("android:id=\"@+id/btnPlaceDestination\""))
        assertTrue(mainXml.contains("android:id=\"@+id/btnPlaceShare\""))
        assertTrue(mainXml.contains("android:text=\"출발\""))
        assertTrue(mainXml.contains("android:text=\"도착\""))
        assertTrue(mainXml.contains("android:text=\"공유\""))
        // onItemSelected 는 showPlaceSheet 로 끝나고 selectedDest 를 직접 대입하지 않는다
        val onItem = main.substring(main.indexOf("private fun onItemSelected"), main.indexOf("private fun showPlaceSheet"))
        assertTrue(onItem.contains("showPlaceSheet(picked)"))
        assertFalse(onItem.contains("selectedDest ="))
        assertFalse(onItem.contains("loadTransitOptions()"))
        // 도착 → confirmPlaceAsDestination → onDestinationConfirmed → 이동수단 + 경로 옵션
        assertTrue(main.contains("btnPlaceDestination.setOnClickListener { confirmPendingPlaceAsDestination() }"))
        assertTrue(main.contains("btnPlaceOrigin.setOnClickListener { setPendingPlaceAsOrigin() }"))
        assertTrue(main.contains("btnPlaceShare.setOnClickListener { sharePendingPlace() }"))
        assertTrue(main.contains("btnPlaceClose.setOnClickListener { dismissPlaceSheet() }"))
        assertTrue(main.contains("V53PlaceFlowPolicy.shareText(p)"))
        assertTrue(main.contains("confirmPlaceAsDestination(p, q, rec)"))
        assertTrue(main.contains("onDestinationConfirmed(dest)"))
        assertTrue(main.contains("loadModeEstimates(dest)"))
        assertTrue(main.contains("private fun refreshModeContent()"))
        // 이동수단 4칩
        assertTrue(mainXml.contains("android:id=\"@+id/radioModeBicycle\""))
        assertTrue(mainXml.contains("android:text=\"🚲 자전거\""))
        assertTrue(main.contains("R.id.radioModeBicycle -> TravelMode.BICYCLE"))
        assertTrue(main.contains("radioModeBicycle.isChecked -> TravelMode.BICYCLE"))
        assertTrue(main.contains("TravelMode.BICYCLE -> radioModeBicycle.isChecked = true"))
    }

    @Test
    fun `4 5 고속도로 안내가 음성과 폰 배너로 배선된다`() {
        assertTrue(nav.contains("private val highwayVoice = HighwayGuideVoiceTracker()"))
        assertTrue(nav.contains("V53HighwayGuidancePolicy.guideFor("))
        assertTrue(nav.contains("stepVoice.markSpoken(index, StepVoiceRules.STAGE_ADVANCE, StepVoiceRules.STAGE_AT_TURN)"))
        assertTrue(nav.contains("highwayVoice.announce(index, guide, dist, roadClass)"))
        assertTrue(nav.contains("fun highwayGuideAt(lat: Double, lng: Double): HighwayGuide?"))
        assertTrue(nav.contains("highwayVoice.reset()"))
        assertTrue(svc.contains("val highwayGuide = if (driving && hasFix) nav?.highwayGuideAt(lat, lng) else null"))
        assertTrue(svc.contains("V53HighwayGuidancePolicy.displayText(highwayGuide, turn?.distanceM ?: -1.0)"))
        assertTrue(svc.contains("fun highwayGuideBannerText(): String?"))
        assertTrue(main.contains("svc.highwayGuideBannerText()?.let { \"🛣 \$it\" }"))
        // 진입 사전 문구 템플릿 `{고속도로명}으로 진입하세요`
        val policy = repoFile("phone/src/main/java/com/rokid/hud/phone/V53HighwayGuidancePolicy.kt").readText()
        assertTrue(policy.contains("진입하세요."))
        assertTrue(policy.contains("fun josaRo(word: String): String"))
        assertTrue(policy.contains("이어서 고속도로 입구입니다."))
        assertTrue(policy.contains("이어서 요금소가 있습니다."))
    }

    @Test
    fun `6 카카오 REST 키 칸이 보기 복사와 함께 있고 검색·경로 엔진에 연결된다`() {
        assertTrue(apiXml.contains("android:id=\"@+id/etKakaoKey\""))
        assertTrue(apiXml.contains("android:id=\"@+id/btnToggle_etKakaoKey\""))
        assertTrue(apiXml.contains("android:id=\"@+id/btnCopy_etKakaoKey\""))
        assertTrue(main.contains("etKakaoKey = findViewById(R.id.etKakaoKey)"))
        assertTrue(main.contains("etKakaoKey.setText(keys.kakaoRestKey)"))
        assertTrue(main.contains("kakaoRestKey = etKakaoKey.text.toString()"))
        assertTrue(main.contains("etKakaoKey to \"etKakaoKey\""))
        assertTrue(main.contains("KakaoLocalClient.search(query, keys.kakaoRestKey, centerLat, centerLng)"))
        assertTrue(main.contains("kakaoLocalDisabled = true"))
        assertTrue(routing.contains("KakaoDirectionsClient.getRoutes("))
        assertTrue(routing.contains("fun getDrivingOptions("))
        // 키 없으면 검색·경로가 조용히 다음 엔진으로 넘어간다
        assertTrue(routing.contains("if (keys.hasKakao)"))
        // 비공식 크롤링 없음
        assertFalse(routing.contains("place.map.kakao.com"))
        assertFalse(main.contains("place.map.kakao.com"))
    }

    @Test
    fun `8 자전거는 OSRM 라우티드 바이크로 키 없이 동작한다`() {
        assertTrue(osrm.contains("https://routing.openstreetmap.de/routed-bike/route/v1/bike"))
        assertTrue(routing.contains("TravelMode.BICYCLE -> {"))
        assertTrue(routing.contains("if (keys.hasGoogle) addGoogle()"))
        assertTrue(routing.contains("addOsrm()"))
        // TMAP 은 자전거 미지원 → 정직하게 예외
        val tmap = repoFile("phone/src/main/java/com/rokid/hud/phone/TmapClient.kt").readText()
        assertTrue(tmap.contains("TravelMode.BICYCLE -> throw RuntimeException(\"TMAP 은 자전거 경로를 지원하지 않습니다\")"))
        // Google bicycling
        val google = repoFile("phone/src/main/java/com/rokid/hud/phone/GoogleDirectionsClient.kt").readText()
        assertTrue(google.contains("TravelMode.BICYCLE -> \"bicycling\""))
        // 안경 아이콘 모드 bicycle
        val render = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText()
        assertTrue(render.contains("BICYCLE"))
        assertTrue(render.contains("\"bicycle\", \"bike\", \"cycle\" -> return TripleIconMode.BICYCLE"))
    }

    @Test
    fun `9 11 차량 경로 비교 카드가 하단 가로 스크롤로 보이고 선택 경로로 안내를 시작한다`() {
        assertTrue(mainXml.contains("android:id=\"@+id/routeOptionScroll\""))
        assertTrue(mainXml.contains("android:id=\"@+id/routeOptionList\""))
        // v0.98 (#3): 차종 감면 통행료 표시를 위해 차종을 넘긴다
        assertTrue(main.contains("V53RouteOptionsPolicy.buildCards(list, System.currentTimeMillis(), veh)"))
        assertTrue(main.contains("private fun renderDrivingOptions()"))
        assertTrue(main.contains("text = card.headline"))
        assertTrue(main.contains("text = card.detailLine"))
        assertTrue(main.contains("text = card.compareLine"))
        assertTrue(main.contains("text = card.badge"))
        assertTrue(main.contains("text = card.title"))
        assertTrue(main.contains("drawIdleRouteOnMap(card.result)"))
        assertTrue(main.contains("private fun applySelectedDrivingOption()"))
        assertTrue(main.contains("val chosenDrivingCard = if (travelMode == TravelMode.DRIVING && !frequentMode && drivingOptionsForDest == dest)"))
        assertTrue(main.contains("svc.startNavigationWithRoute(\n                    dest.lat, dest.lng, travelMode, chosenDrivingCard.result,"))
        val policy = repoFile("phone/src/main/java/com/rokid/hud/phone/V53RouteOptionsPolicy.kt").readText()
        assertTrue(policy.contains("\"실시간 추천\""))
        assertTrue(policy.contains("\"무료우선\""))
        assertTrue(policy.contains("\"큰길\""))
        assertTrue(policy.contains("\"최단시간\""))
        assertTrue(policy.contains("\"비교 \${signedDuration"))
    }

    @Test
    fun `기존 v5_2 기능 문구와 안전장치는 그대로 남아 있다`() {
        assertTrue(mainXml.contains("android:id=\"@+id/btnOverlayDemoStop\""))
        assertTrue(mainXml.contains("android:text=\"■ 모의주행 중지\""))
        assertTrue(mainXml.contains("android:text=\"🔗 ROKID 연결\""))
        assertTrue(main.contains("switchAutoGlassesUpdate"))
        assertTrue(mainXml.contains("모든 Balni 앱 공통") == false)
        assertTrue(svc.contains("onTimeout"))
    }
}
