package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.2 (#17) **실시간 신호등(서울 T Data + 인천 경찰청) 실제 연동 점검·보완** 단위 테스트.
 *
 *  - 서울 T Data: 최신 `trsmUtcTime` 행 선택 · 오래된 데이터(>15초) 폐기 · 지연 시간만큼 잔여 초 보정
 *  - 서울 T Data 교차로 Map 정보(data_id=10121): itstId 자동 매칭 파서
 *  - 인천 UTIC: 공식 명세서에서 확인한 주소만 사용 · 교차로 근접 매칭 · TOD 운영계획 시간대 선택 · 현시 구간 추정
 *  - 인천 데이터는 실시간이 아니므로 `estimated=true`, `state="tod"` 로 솔직히 구분
 */
class V52SignalTest {

    private val sentAt = 1_790_571_447_594L

    private fun seoulBody(trsmUtcTime: Double = 1.790571447594E12, greenRemainCs: Double = 354.0) = """
        [{
          "dataId":"SPAT-CIB1132038600-1790554725-86949",
          "itstId":"20386",
          "trsmUtcTime":$trsmUtcTime,
          "nwStsgRmdrCs":$greenRemainCs,
          "nwStsgStatNm":"protected-Movement-Allowed",
          "etStsgRmdrCs":120.0,
          "etStsgStatNm":"stop-And-Remain"
        }]
    """.trimIndent()

    @Test
    fun `서울 T Data - 신선한 데이터는 그대로 읽고 15초 넘게 오래되면 버린다`() {
        val fresh = SeoulSignalApi.parse(seoulBody(), 315f, "straight", sentAt + 2_000)
        assertNotNull(fresh)
        assertEquals("green", fresh!!.state)
        assertEquals(false, fresh.estimated)
        assertEquals("seoul", fresh.source)
        // 2초 지연 → 잔여 35초에서 2초 깎인 33초
        assertEquals(33, fresh.remainSec)

        // 15초 초과 → 표시하지 않는다(죽은 신호를 진행으로 오인하지 않게)
        assertNull(SeoulSignalApi.parse(seoulBody(), 315f, "straight", sentAt + 15_001))
        // 정확히 경계(15초) 이내는 살린다
        assertNotNull(SeoulSignalApi.parse(seoulBody(), 315f, "straight", sentAt + 15_000))
    }

    @Test
    fun `서울 T Data - 여러 행이면 가장 최신 전송 시각의 행을 쓴다`() {
        val body = """
            [
              {"itstId":"20386","trsmUtcTime":1.790571400000E12,"etStsgRmdrCs":900.0,"etStsgStatNm":"stop-And-Remain"},
              {"itstId":"20386","trsmUtcTime":1.790571447594E12,"etStsgRmdrCs":354.0,"etStsgStatNm":"protected-Movement-Allowed"}
            ]
        """.trimIndent()
        val r = SeoulSignalApi.parse(body, 90f, "straight", sentAt + 500)!!
        assertEquals("green", r.state)
        assertEquals(35, r.remainSec)
        // trsmUtcTime 지수 표기 파싱
        assertEquals(sentAt, SeoulSignalApi.trsmUtcTimeMs(org.json.JSONObject("""{"trsmUtcTime":1.790571447594E12}""")))
    }

    @Test
    fun `서울 교차로 Map 정보 - 가까운 교차로의 itstId 를 자동 매칭한다`() {
        val body = """
            [
              {"itstId":"20386","itstNm":"강남역","mapCtptIntLat":37.4979,"mapCtptIntLot":127.0276},
              {"itstId":"20111","itstNm":"인천시청","mapCtptIntLat":37.4563,"mapCtptIntLot":126.7052}
            ]
        """.trimIndent()
        val list = SeoulCrossroadMapApi.parse(body)
        assertEquals(2, list.size)
        // 37.4568,126.7053 → 인천시청(itstId 20111) 이 가장 가까움
        val near = SeoulCrossroadMapApi.nearest(body, 37.4568, 126.7053)
        assertNotNull(near)
        assertEquals("20111", near!!.itstId)
        // 200m 밖이면 null
        assertNull(SeoulCrossroadMapApi.nearest(body, 37.4700, 126.7053, maxDistM = 200.0))
        // 요청 주소: 교차로 Map 정보 + apiKey, 키는 호출자 키 그대로
        val url = SeoulCrossroadMapApi.buildUrl("USER_KEY", pageNo = 1, numOfRows = 500)
        assertTrue(url.startsWith("https://t-data.seoul.go.kr/apig/apiman-gateway/tapi/v2xCrossroadMapInformation/1.0?"))
        assertTrue(url.contains("apiKey=USER_KEY"))
        assertTrue(url.contains("type=json"))
    }

    @Test
    fun `인천 UTIC - 공식 명세서에서 확인한 주소만 쓴다`() {
        val cross = IncheonSignalApi.crossInfoUrl("KEY123")
        assertTrue(cross.startsWith("http://tsihub.utic.go.kr/tsi/api/CrossRoadInfoService/download/crossInfo?"))
        assertTrue(cross.contains("serviceKey=KEY123"))
        val tod = IncheonSignalApi.todPlanUrl("KEY123", "11", "인천시청앞", 1, 40)
        assertTrue(tod.startsWith("http://tsihub.utic.go.kr/tsi/api/PlanCrossRoadInfoService/getPlanCROPInfo?"))
        assertTrue(tod.contains("type=json"))
        assertTrue(tod.contains("srchCTId=11"))
        assertTrue(tod.contains("srchCRNm="))
        assertTrue(tod.contains("pageNo=1") && tod.contains("numOfRows=40"))
        assertTrue(IncheonSignalApi.isIncheonArea(37.4563, 126.7052))
        assertFalse(IncheonSignalApi.isIncheonArea(37.5665, 126.9780))
        // UTIC 평문 HTTP 만 가능 — network_security_config 가 이 도메인 한 곳만 추가로 허용한다
        val nsc = repoFile("phone/src/main/res/xml/network_security_config.xml").readText()
        assertTrue(nsc.contains("tsihub.utic.go.kr"))
    }

    @Test
    fun `인천 교차로 매칭 - 현재 위치 KATEC 좌표에서 가장 가까운 교차로를 고른다`() {
        val me = KatecConverter.toKatec(37.4563, 126.7052)!!
        val near = IncheonIntersection("11", "001", "인천시청앞", xCoord = me.x + 40, yCoord = me.y - 30)
        val far = IncheonIntersection("11", "002", "먼교차로", xCoord = me.x + 5000, yCoord = me.y + 5000)
        val hit = IncheonSignalApi.nearestIntersection(listOf(far, near), 37.4563, 126.7052)
        assertNotNull(hit)
        assertEquals("인천시청앞", hit!!.name)
        // 150m 밖이면 null
        assertNull(IncheonSignalApi.nearestIntersection(listOf(far), 37.4563, 126.7052))
    }

    @Test
    fun `인천 TOD - 시간대에 맞는 운영계획을 고르고 현시 구간과 남은 초를 추정한다`() {
        val morning = IncheonTodPlan("11", "001", "인천시청앞", hour = 7, minute = 0, cycleSec = 70, offsetSec = 0,
            aRing = listOf(30, 10, 30, 0, 0, 0, 0, 0))
        val normal = IncheonTodPlan("11", "001", "인천시청앞", hour = 9, minute = 0, cycleSec = 70, offsetSec = 0,
            aRing = listOf(30, 10, 30, 0, 0, 0, 0, 0))
        assertEquals(7, IncheonSignalApi.selectPlanForTime(listOf(morning, normal), 8, 30)!!.hour)
        assertEquals(9, IncheonSignalApi.selectPlanForTime(listOf(morning, normal), 10, 0)!!.hour)
        assertEquals(9, IncheonSignalApi.selectPlanForTime(listOf(morning, normal), 23, 59)!!.hour)

        // 00:00:00 (secOfDay=0) → 1현시(30초) 시작, 남은 30초
        assertEquals(1 to 30, IncheonSignalApi.estimatePhaseWindow(normal, 0L))
        // 00:00:31 → 2현시(10초) 9초 남음
        assertEquals(2 to 9, IncheonSignalApi.estimatePhaseWindow(normal, 31_000L))
        // 00:00:41 → 3현시(30초) 29초 남음
        assertEquals(3 to 29, IncheonSignalApi.estimatePhaseWindow(normal, 41_000L))
        // 00:01:09 → 주기 끝, 3현시 1초 남음
        assertEquals(3 to 1, IncheonSignalApi.estimatePhaseWindow(normal, 69_000L))
        // 주기·현시가 없으면 추정 불가
        assertNull(IncheonSignalApi.estimatePhaseWindow(normal.copy(cycleSec = 0), 0L))
    }

    @Test
    fun `인천 TOD - 표시는 색을 단정하지 않고 추정으로 솔직히 구분한다`() {
        val plan = IncheonTodPlan("11", "001", "인천시청앞", hour = 0, minute = 0, cycleSec = 70,
            aRing = listOf(30, 10, 30, 0, 0, 0, 0, 0))
        val r = IncheonSignalApi.readingFromPlan(plan, 31_000L)!!
        assertEquals("tod", r.state)
        assertEquals(9, r.remainSec)
        assertEquals("2현시", r.label)
        assertTrue(r.estimated)
        assertEquals("incheon_tod", r.source)
        val badge = r.badgeText()
        assertTrue(badge.contains("추정"))
        assertFalse("색을 단정하지 않는다", badge.contains("진행") || badge.contains("정지"))
        // 서울 실시간과 출처 라벨이 다르다
        assertTrue(r.sourceLabel().contains("추정"))
        assertEquals("서울 T Data 실시간", SignalReading("green", 10, "직진", estimated = false, source = "seoul").sourceLabel())
    }

    @Test
    fun `서비스 - 신호 출처와 추정 여부가 안경·폰 배너까지 전달된다`() {
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("signalEstimated = reading.estimated"))
        assertTrue(svc.contains("signalSource = reading.source"))
        assertTrue(svc.contains("signalEstimated = v5.signalEstimated"))
        assertTrue(svc.contains("signalSource = v5.signalSource"))
        assertTrue(svc.contains("badgeText(signalState, signalRemainSec, signalEstimated)"))
        assertTrue(svc.contains("sourceLabel(signalSource, signalEstimated)"))
        // 서울 키만 있으면 교차로 Map 정보로 itstId 자동 매칭
        assertTrue(svc.contains("TrafficSignalClient.refresh(applicationContext, lat, lng, headingDeg, step?.maneuver)"))
        val client = repoFile("phone/src/main/java/com/rokid/hud/phone/TrafficSignalClient.kt").readText()
        assertTrue(client.contains("SeoulCrossroadMapApi.buildUrl(apiKey)"))
        assertTrue(client.contains("IncheonSignalApi.crossInfoUrl(serviceKey)"))
        assertTrue(client.contains("IncheonSignalApi.todPlanUrl(key, nearest.regionCd"))
        assertTrue(client.contains("IncheonSignalApi.readingFromPlan"))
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
