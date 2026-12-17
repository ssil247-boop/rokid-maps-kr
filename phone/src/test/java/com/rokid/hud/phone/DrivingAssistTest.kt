package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.22 운전 안내 순수 로직 단위 테스트.
 *
 * 폰 서비스(HudStreamingService)는 안드로이드 Service 라 JVM 테스트가 어려우므로,
 * 서비스가 쓰는 판단 로직을 모두 별도 클래스로 빼 두고 여기서 검증한다.
 */
class DrivingAssistTest {

    // ── 구간단속 평균 속도 ────────────────────────────────────────────────

    @Test
    fun `구간단속 평균 속도는 이동거리 나누기 경과시간이다`() {
        val tracker = SectionSpeedTracker()
        val startMs = 1_000_000L
        // 1km 구간 시점 (인천 서구청 앞)
        tracker.start(37.5450, 126.6760, lengthM = 1000, limitKmh = 80, nowMs = startMs)
        assertTrue(tracker.isActive)

        // 30초 뒤 500m 이동했다고 보고(위도 0.0045도 ≈ 500m) 평균 60km/h
        val p = tracker.update(37.5495, 126.6760, startMs + 30_000L)
        assertNotNull(p)
        assertTrue(p!!.avgKmh > 55f && p.avgKmh < 65f)
        assertEquals(500.0, p.remainingM.toDouble(), 30.0)
    }

    @Test
    fun `구간단속 평균 속도는 이동 30m 미만이면 계산하지 않는다`() {
        val tracker = SectionSpeedTracker()
        tracker.start(37.5, 127.0, lengthM = 800, limitKmh = 60, nowMs = 0L)
        val p = tracker.update(37.50001, 127.0, 10_000L)
        assertNotNull(p)
        assertEquals(-1f, p!!.avgKmh, 0.01f)
    }

    @Test
    fun `구간단속 종점을 250m 넘게 지나면 추적을 끝낸다`() {
        val tracker = SectionSpeedTracker()
        tracker.start(37.5, 127.0, lengthM = 500, limitKmh = 60, nowMs = 0L)
        assertNull(tracker.update(37.52, 127.0, 60_000L)) // 약 2.2km 진행
        assertFalse(tracker.isActive)
    }

    @Test
    fun `구간 길이가 없으면 추적하지 않는다`() {
        val tracker = SectionSpeedTracker()
        tracker.start(37.5, 127.0, lengthM = 0, limitKmh = 60, nowMs = 0L)
        assertFalse(tracker.isActive)
        assertNull(tracker.update(37.5, 127.0, 1000L))
    }

    // ── 어린이보호구역 경고 ───────────────────────────────────────────────

    private fun zone(lat: Double, lng: Double, name: String = "효제초등학교") =
        SchoolZone(lat, lng, name, SchoolZone.KIND_ELEMENTARY, 150)

    @Test
    fun `어린이보호구역은 300m 앞에서 한 번만 경고한다`() {
        val tracker = SchoolZoneTracker(warnDistM = 300)
        val z = zone(37.5, 127.0)
        // 400m 남쪽에서 북쪽으로 주행 중 (방위 0도)
        assertNull(tracker.update(37.4964, 127.0, 0f, listOf(z)))
        // 280m 앞 → 첫 경고
        val first = tracker.update(37.4975, 127.0, 0f, listOf(z))
        assertNotNull(first)
        assertTrue(first!!.firstWarn)
        assertFalse(first.inZone)
        assertEquals(280.0, first.distanceM.toDouble(), 15.0)
        // 250m 앞 → 같은 구역이므로 다시 경고하지 않는다
        val second = tracker.update(37.4978, 127.0, 0f, listOf(z))
        assertNotNull(second)
        assertFalse(second!!.firstWarn)
    }

    @Test
    fun `구역 안으로 들어서면 justEntered 와 inZone 이 켜진다`() {
        val tracker = SchoolZoneTracker(warnDistM = 300)
        val z = zone(37.5, 127.0)
        tracker.update(37.4975, 127.0, 0f, listOf(z))
        val inside = tracker.update(37.5, 127.0, 0f, listOf(z))
        assertNotNull(inside)
        assertTrue(inside!!.inZone)
        assertTrue(inside.justEntered)
        // 구역 안에 머무는 동안에는 justEntered 가 다시 켜지지 않는다
        val still = tracker.update(37.5001, 127.0, 0f, listOf(z))
        assertTrue(still!!.inZone)
        assertFalse(still.justEntered)
    }

    @Test
    fun `뒤쪽에 있는 보호구역은 전방 경고로 잡지않는다`() {
        val tracker = SchoolZoneTracker(warnDistM = 300)
        val z = zone(37.4960, 127.0) // 내 뒤쪽
        val st = tracker.update(37.4975, 127.0, 0f, listOf(z))
        assertNull(st)
    }

    @Test
    fun `어린이보호구역 음성 문구`() {
        val tracker = SchoolZoneTracker()
        val st = SchoolZoneTracker.State(zone(37.5, 127.0), 280, false, false, true)
        assertTrue(tracker.speechText(st).contains("서행"))
        val inside = st.copy(inZone = true, distanceM = 0)
        assertTrue(tracker.speechText(inside).contains("30킬로미터"))
    }

    // ── 전방 판정 ─────────────────────────────────────────────────────────

    @Test
    fun `전방 판정은 진행 방향 안의 대상만 참이다`() {
        val lat = 37.5
        val lng = 127.0
        // 100m 앞(북쪽)
        val aheadLat = 37.5009
        assertTrue(AheadGeometry.isAhead(lat, lng, 0f, aheadLat, lng))
        // 100m 뒤(남쪽)
        assertFalse(AheadGeometry.isAhead(lat, lng, 0f, 37.4991, lng))
        // 옆 100m
        assertFalse(AheadGeometry.isAhead(lat, lng, 0f, lat, 127.00113))
    }

    @Test
    fun `방위를 모르면 전방 판정하지 않는다`() {
        assertFalse(AheadGeometry.isAhead(37.5, 127.0, null, 37.5009, 127.0))
    }

    @Test
    fun `이동 방위는 3m 이상 움직였을 때만 갱신한다`() {
        assertNull(AheadGeometry.headingFromMove(37.5, 127.0, 37.500005, 127.0))
        val h = AheadGeometry.headingFromMove(37.5, 127.0, 37.5010, 127.0)
        assertNotNull(h)
        assertTrue(h!! < 1f || h > 359f) // 거의 정북
    }

    // ── 이동식 카메라 제보 저장소 ─────────────────────────────────────────

    @Test
    fun `이동식 카메라 제보는 40m 안 중복을 합치고 30일 뒤 만료된다`() {
        val tmp = java.io.File.createTempFile("cam", ".json")
        tmp.delete()
        try {
            var now = 1_700_000_000_000L
            val store = MobileCameraStore(tmp) { now }
            store.add(37.5, 127.0, now)
            now += 1_000
            store.add(37.50001, 127.0, now) // 약 1m 떨어진 같은 자리
            assertEquals(1, store.active(now).size)

            now += 2_000
            store.add(37.6, 127.0, now) // 다른 자리
            assertEquals(2, store.active(now).size)

            // 29일 뒤에는 둘 다 살아 있고, 31일 뒤에는 만료된다.
            val d29 = now + 29L * 24 * 60 * 60 * 1000
            assertEquals(2, store.active(d29).size)
            val d31 = now + 31L * 24 * 60 * 60 * 1000
            assertEquals(0, store.active(d31).size)
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `가까운 제보만 반경 안에서 돌려준다`() {
        val tmp = java.io.File.createTempFile("cam2", ".json")
        tmp.delete()
        try {
            val now = 1_700_000_000_000L
            val store = MobileCameraStore(tmp) { now }
            store.add(37.5, 127.0, now)
            store.add(37.55, 127.0, now) // 약 5.5km
            assertEquals(1, store.nearby(37.5001, 127.0, radiusM = 600.0, nowMs = now).size)
            assertEquals(2, store.nearby(37.5, 127.0, radiusM = 8000.0, nowMs = now).size)
        } finally {
            tmp.delete()
        }
    }

    // ── 2시간 휴식 ───────────────────────────────────────────────────────

    @Test
    fun `휴식 알림은 2시간 뒤 한 번, 이후 1시간마다`() {
        val start = 1_000_000L
        val hour = 60L * 60 * 1000
        assertFalse(RestReminderPolicy.isDue(start, 0L, start + hour))
        assertFalse(RestReminderPolicy.isDue(start, 0L, start + 2 * hour - 1))
        assertTrue(RestReminderPolicy.isDue(start, 0L, start + 2 * hour))
        val reminded = start + 2 * hour
        assertFalse(RestReminderPolicy.isDue(start, reminded, reminded + hour - 1))
        assertTrue(RestReminderPolicy.isDue(start, reminded, reminded + hour))
        assertTrue(RestReminderPolicy.message(2 * hour).contains("2시간"))
    }

    @Test
    fun `경로선에서 10~30km 앞 지점을 고른다`() {
        // 위도 0.01도 ≈ 1.11km 씩 이어지는 남→북 경로
        val wps = (0..40).map { i ->
            com.rokid.hud.shared.protocol.Waypoint(37.50 + i * 0.01, 127.0)
        }
        val anchor = RestStopFinder.anchorAhead(wps, 37.50, 127.0, 10_000.0, 30_000.0)
        assertNotNull(anchor)
        val d = AheadGeometry.haversineM(37.50, 127.0, anchor!!.latitude, anchor.longitude)
        assertTrue("anchor distance=$d", d in 9_000.0..31_000.0)
    }

    // ── 도착 전 주차장 ───────────────────────────────────────────────────

    @Test
    fun `주차장 조회는 목적지 500m 안에서 한 번만`() {
        assertFalse(ArrivalParkingPlanner.shouldSearch(600.0, true, false))
        assertTrue(ArrivalParkingPlanner.shouldSearch(400.0, true, false))
        assertFalse(ArrivalParkingPlanner.shouldSearch(400.0, true, true))
        assertFalse(ArrivalParkingPlanner.shouldSearch(400.0, false, false))
        assertFalse(ArrivalParkingPlanner.shouldSearch(400.0, true, false, "인천시청 공영주차장"))
    }

    @Test
    fun `주차장은 목적지 400m 안에서 가장 가까운 곳을 고른다`() {
        val dest = SearchResult("인천시청", 37.5, 127.0)
        val near = SearchResult("가까운주차장", 37.5005, 127.0) // 약 55m
        val mid = SearchResult("조금먼주차장", 37.5025, 127.0) // 약 280m
        val far = SearchResult("먼주차장", 37.52, 127.0) // 약 2.2km
        val picked = ArrivalParkingPlanner.pickNearest(listOf(far, mid, near), dest.lat, dest.lng)
        assertEquals("가까운주차장", picked?.displayName)
        assertNull(ArrivalParkingPlanner.pickNearest(listOf(far), dest.lat, dest.lng))
        assertTrue(ArrivalParkingPlanner.speechText(near, dest.lat, dest.lng).contains("주차장"))
    }

    // ── 음성 검색 결과 10곳 · 스와이프 ────────────────────────────────────

    @Test
    fun `음성 후보는 10곳까지 담고 끝에서 순환한다`() {
        val list = (1..12).map { SearchResult("장소$it", 37.5 + it * 0.001, 127.0) }
        val candidates = VoiceCandidateList(10)
        candidates.set(list)
        assertEquals(10, candidates.size)
        assertEquals("1 / 10", candidates.positionLabel())
        assertEquals("장소1", candidates.current()?.displayName)
        candidates.next()
        assertEquals("2 / 10", candidates.positionLabel())
        repeat(9) { candidates.next() }
        assertEquals("1 / 10", candidates.positionLabel()) // 10 → 다시 1
        candidates.previous()
        assertEquals("10 / 10", candidates.positionLabel())
    }

    // ── 주유소 이름 매칭 ─────────────────────────────────────────────────

    @Test
    fun `오피넷 상호와 TMAP 이름을 같은 주유소로 묶는다`() {
        assertTrue(
            FuelStationNameMatcher.similarity("지에스칼텍스㈜에너지플러스허브GS타워", "GS칼텍스 에너지플러스허브 GS타워") >=
                FuelStationNameMatcher.MIN_MATCH
        )
        assertTrue(
            FuelStationNameMatcher.similarity("SK서광주유소", "SK에너지 서광주유소") >=
                FuelStationNameMatcher.MIN_MATCH
        )
        assertTrue(
            FuelStationNameMatcher.similarity("에쓰오일 인천서구점", "S-OIL 인천서구점") >=
                FuelStationNameMatcher.MIN_MATCH
        )
        assertTrue(
            FuelStationNameMatcher.similarity("행복주유소", "태양LPG충전소") <
                FuelStationNameMatcher.MIN_MATCH
        )
    }

    @Test
    fun `오피넷 가격 병합은 이름이 같은 곳에만 좌표를 붙인다`() {
        val prices = listOf(
            FuelStation(0.0, 0.0, "SK서광주유소", FuelKind.GASOLINE, priceWon = 1640, distanceM = 850),
            FuelStation(0.0, 0.0, "이름없는주유소", FuelKind.GASOLINE, priceWon = 1590, distanceM = 900)
        )
        val pois = listOf(SearchResult("SK에너지 서광주유소", 37.501, 127.001))
        val merged = FuelStationNameMatcher.merge(prices, pois, FuelKind.GASOLINE)
        val matched = merged.first { it.name == "SK서광주유소" }
        assertTrue(matched.hasCoordinates)
        assertEquals(37.501, matched.lat, 1e-9)
        val unmatched = merged.first { it.name == "이름없는주유소" }
        assertFalse(unmatched.hasCoordinates)
    }

    @Test
    fun `오피넷 응답 JSON 을 파싱한다`() {
        val body = """
            {"RESULT":{"OIL":[
              {"UNI_ID":"A0009907","POLL_DIV_CD":"GSC","OS_NM":"에너지플러스허브 삼방주유소","PRICE":"1725","DISTANCE":"885.4","GIS_X_COOR":"313828.8","GIS_Y_COOR":"545078.9"},
              {"UNI_ID":"A0010269","POLL_DIV_CD":"SOL","OS_NM":"극동유화 개나리주유소","PRICE":"1745","DISTANCE":"912.7"}
            ]}}
        """.trimIndent()
        val list = FuelStationClient.parseOpinetPrices(body, FuelKind.GASOLINE)
        assertEquals(2, list.size)
        assertEquals(1725, list[0].priceWon)
        assertEquals("에너지플러스허브 삼방주유소", list[0].name)
        assertEquals(885, list[0].distanceM)
        assertFalse(list[0].hasCoordinates)
    }

    @Test
    fun `오피넷 응답이 비어 있어도 예외 없이 빈 목록`() {
        assertEquals(0, FuelStationClient.parseOpinetPrices("""{"RESULT":{}}""", FuelKind.GASOLINE).size)
        assertEquals(0, FuelStationClient.parseOpinetPrices("{}", FuelKind.GASOLINE).size)
    }

    @Test
    fun `전기차는 가격 조회 대상이 아니다`() {
        assertFalse(FuelKind.EV.hasPrice)
        assertTrue(FuelKind.GASOLINE.hasPrice)
        assertTrue(FuelKind.LPG.hasPrice)
        assertEquals("B027", FuelKind.GASOLINE.opinetProdCd)
        assertEquals("D047", FuelKind.DIESEL.opinetProdCd)
        assertEquals("K015", FuelKind.LPG.opinetProdCd)
    }

    // ── KATEC 좌표 변환 (오피넷 aroundAll 입력) ───────────────────────────

    @Test
    fun `위경도를 KATEC 으로 바꾸고 되돌리면 같은 자리`() {
        val lat = 37.5665
        val lng = 126.9780
        val katec = KatecConverter.toKatec(lat, lng)
        assertNotNull(katec)
        val (backLat, backLng) = KatecConverter.toWgs84(katec!!.x, katec.y)
        assertTrue(
            "왕복 오차 lat=${backLat - lat} lng=${backLng - lng}",
            Math.abs(backLat - lat) < 1e-5 && Math.abs(backLng - lng) < 1e-5
        )
    }

    @Test
    fun `오피넷 문서 예시 중심점은 서울 강남 일대다`() {
        // 오피넷 API 문서의 예시 요청 x=314681.8, y=544837 (KATEC)
        val (lat, lng) = KatecConverter.toWgs84(314681.8, 544837.0)
        assertTrue("lat=$lat", lat in 37.3..37.7)
        assertTrue("lng=$lng", lng in 126.8..127.2)
    }

    @Test
    fun `좌표가 없으면 변환하지 않는다`() {
        assertNull(KatecConverter.toKatec(0.0, 0.0))
    }
}
