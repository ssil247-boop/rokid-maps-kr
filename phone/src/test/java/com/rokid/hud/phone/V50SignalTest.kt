package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.0 **서울 T Data 신호등 API · 경찰청 신호 개방 데이터(인천 TOD) 어댑터** 단위 테스트.
 *
 *  - 서울 T Data `v2xSignalPhaseTimingFusionCurrentInfo` 요청 주소(키 하드코딩 없음, 호출자 키만)
 *  - 진행 방위 → 8방향 접두어, 회전 방향 → 직진/좌회전/유턴 신호 종류
 *  - 샘플 응답 파싱: `protected-Movement-Allowed`(진행) / `stop-And-Remain`(정지), 잔여 센티초 → 초
 *  - 인천 신호 개방 데이터: 교차로·운영계획(TOD) 파싱과 주기 기반 현시 추정(계획표 오차 주의)
 *  - 설정 저장소: 서울 T Data 키·경찰청 신호 키·itstId 가 암호화 저장소 정책에 포함
 */
class V50SignalTest {

    private class FakeStore(initial: Map<String, String> = emptyMap()) : KeyValueStore {
        private val map = LinkedHashMap<String, String>(initial)
        override fun getString(key: String, defaultValue: String?): String? = map[key] ?: defaultValue
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun keys(): Set<String> = map.keys.toSet()
    }

    /** v5.2 (#17): 샘플 trsmUtcTime(1.790571447594E12)에서 0.5초 지난 시각 — 신선도 검사 통과 */
    private val sampleNowMs = 1_790_571_447_594L + 500L

    private val sampleSeoul = """
        [{
          "dataId":"SPAT-CIB1132038600-1790554725-86949",
          "itstId":"20386",
          "eqmnId":"CIB1132038600",
          "trsmUtcTime":1.790571447594E12,
          "nwStsgRmdrCs":354.0,
          "nwStsgStatNm":"protected-Movement-Allowed",
          "nwLtsgRmdrCs":null,
          "nwLtsgStatNm":null,
          "seStsgRmdrCs":354.0,
          "seStsgStatNm":"protected-Movement-Allowed",
          "seStsgRmdrCs2":null,
          "etStsgRmdrCs":120.0,
          "etStsgStatNm":"stop-And-Remain",
          "stLtsgRmdrCs":80.0,
          "stLtsgStatNm":"stop-And-Remain",
          "ntStsgRmdrCs":60.0,
          "ntStsgStatNm":"yellow-clearance"
        }]
    """.trimIndent()

    // ── 1. 요청 주소·방향 매핑 ──────────────────────────────────────────

    @Test
    fun `서울 T Data 요청 주소에 itstId와 사용자 키를 싣는다`() {
        val url = SeoulSignalApi.buildUrl("USER_KEY_123", "20386", sggCd = "11040")
        assertTrue(url.startsWith("https://t-data.seoul.go.kr/apig/apiman-gateway/tapi/v2xSignalPhaseTimingFusionCurrentInfo/1.0?"))
        assertTrue(url.contains("itstId=20386"))
        assertTrue(url.contains("sggCd=11040"))
        assertTrue(url.contains("type=json"))
        assertTrue(url.contains("apikey=USER_KEY_123"))
        // 샘플 키·하드코딩 키 없음 — 키 인자가 없으면 apikey 는 빈 값
        assertTrue(SeoulSignalApi.buildUrl("", "20386").contains("apikey="))
        assertFalse(SeoulSignalApi.BASE_URL.contains("key", ignoreCase = true))
    }

    @Test
    fun `진행 방위를 8방향 접두어로 바꾼다`() {
        assertEquals("nt", SeoulSignalApi.directionPrefix(0f))
        assertEquals("ne", SeoulSignalApi.directionPrefix(45f))
        assertEquals("et", SeoulSignalApi.directionPrefix(90f))
        assertEquals("se", SeoulSignalApi.directionPrefix(135f))
        assertEquals("st", SeoulSignalApi.directionPrefix(180f))
        assertEquals("sw", SeoulSignalApi.directionPrefix(225f))
        assertEquals("wt", SeoulSignalApi.directionPrefix(270f))
        assertEquals("nw", SeoulSignalApi.directionPrefix(315f))
        assertEquals("nw", SeoulSignalApi.directionPrefix(320f))
        assertEquals("nt", SeoulSignalApi.directionPrefix(350f))
        assertEquals("nt", SeoulSignalApi.directionPrefix(10f))
    }

    @Test
    fun `회전 방향으로 신호 종류를 고른다 - 우회전은 직진 신호`() {
        assertEquals("Stsg", SeoulSignalApi.movementKey("straight"))
        assertEquals("Stsg", SeoulSignalApi.movementKey("right"))
        assertEquals("Stsg", SeoulSignalApi.movementKey(null))
        assertEquals("Ltsg", SeoulSignalApi.movementKey("left"))
        assertEquals("Ltsg", SeoulSignalApi.movementKey("slight_left"))
        assertEquals("Utsg", SeoulSignalApi.movementKey("uturn"))
        assertEquals("직진", SeoulSignalApi.movementLabel("Stsg"))
        assertEquals("좌회전", SeoulSignalApi.movementLabel("Ltsg"))
        assertEquals("유턴", SeoulSignalApi.movementLabel("Utsg"))
    }

    // ── 2. 응답 파싱 ────────────────────────────────────────────────────

    @Test
    fun `진행 신호는 진행 상태와 남은 초를 읽는다`() {
        val r = SeoulSignalApi.parse(sampleSeoul, 315f, "straight", sampleNowMs)!!
        assertEquals("green", r.state)
        assertEquals(35, r.remainSec) // 354 센티초 = 35.4초 → 반올림 35
        assertEquals("직진", r.label)
        assertFalse(r.estimated)
        assertEquals("seoul", r.source)
        assertEquals("[▲ 진행 35s]", r.badgeText())
    }

    @Test
    fun `정지 신호와 황색 신호를 읽는다`() {
        val red = SeoulSignalApi.parse(sampleSeoul, 90f, "straight", sampleNowMs)!!
        assertEquals("red", red.state)
        assertEquals(12, red.remainSec)
        assertEquals("[■ 정지 12s]", red.badgeText())

        val left = SeoulSignalApi.parse(sampleSeoul, 180f, "left", sampleNowMs)!!
        assertEquals("red", left.state)
        assertEquals(8, left.remainSec)
        assertEquals("좌회전", left.label)

        val yellow = SeoulSignalApi.parse(sampleSeoul, 0f, "straight", sampleNowMs)!!
        assertEquals("yellow", yellow.state)
        assertEquals("[● 황색]", yellow.badgeText())
    }

    @Test
    fun `좌회전 신호가 없으면 직진 신호로 대체하고 상태를 모르면 null 이다`() {
        // 90°(et) 좌회전은 null → 직진 신호(stop-And-Remain) 로 대체
        val fallback = SeoulSignalApi.parse(sampleSeoul, 90f, "left", sampleNowMs)!!
        assertEquals("Stsg", if (fallback.label == "직진") "Stsg" else "")
        assertEquals("red", fallback.state)
        // 상태 이름이 전혀 없는 응답
        assertNull(SeoulSignalApi.parse("[{\"itstId\":\"20386\",\"etStsgStatNm\":null}]", 90f, "straight"))
        assertNull(SeoulSignalApi.parse("not json", 90f, "straight"))
        assertNull(SeoulSignalApi.parse("[]", 90f, "straight"))
    }

    @Test
    fun `잔여 시간이 없어도 상태가 있으면 남은 초 -1 로 읽는다`() {
        val body = "[{\"itstId\":\"20386\",\"etStsgStatNm\":\"protected-Movement-Allowed\"}]"
        val r = SeoulSignalApi.parse(body, 90f, "straight")!!
        assertEquals("green", r.state)
        assertEquals(-1, r.remainSec)
        assertEquals("[▲ 진행]", r.badgeText())
    }

    // ── 3. 인천 신호 개방 데이터 어댑터 ──────────────────────────────────

    @Test
    fun `인천 교차로 정적 정보를 파싱한다`() {
        val body = """
            [{"totCount":"1","resultCode":"0","resultMsg":"NORMAL_SERVICE"},
             {"REGION_CD":"L29","INT_NO":"245","INT_NM":"인천시청","X_COORD":"126705200","Y_COORD":"37456300","NODE_ID":"101"}]
        """.trimIndent()
        val list = IncheonSignalAdapter.parseIntersections(body)
        assertEquals(1, list.size)
        assertEquals("L29", list[0].regionCd)
        assertEquals("245", list[0].intNo)
        assertEquals("인천시청", list[0].name)
        assertEquals(126705200.0, list[0].xCoord, 0.001)
    }

    @Test
    fun `인천 TOD 운영계획을 파싱하고 주기로 현시를 추정한다`() {
        val body = """
            [{"REGION_CD":"L29","INT_NO":"245","INT_NM":"인천시청","PLAN_NO":"1","IDX_NO":"2",
              "OPR_HH":"8","OPR_MI":"30","CYCLE_VAL":"100","OFFSET_VAL":"0",
              "A_RING_1":"30","A_RING_2":"20","A_RING_3":"50","A_RING_4":"0","A_RING_5":"0","A_RING_6":"0","A_RING_7":"0","A_RING_8":"0",
              "B_RING_1":"0","B_RING_2":"0","B_RING_3":"0","B_RING_4":"0","B_RING_5":"0","B_RING_6":"0","B_RING_7":"0","B_RING_8":"0"}]
        """.trimIndent()
        val plans = IncheonSignalAdapter.parseTodPlans(body)
        assertEquals(1, plans.size)
        val p = plans[0]
        assertEquals(100, p.cycleSec)
        assertEquals(30, p.aRing[0])
        assertEquals(20, p.aRing[1])
        assertEquals(50, p.aRing[2])

        // 하루 시작(0초) 기준: pos=0 → 1현시(30초), 남은 30초
        val pred = { i: Int -> if (i == 0) "green" else "red" }
        val at0 = IncheonSignalAdapter.estimateTodPhase(p, 0L, pred)!!
        assertEquals("green", at0.state)
        assertEquals(30, at0.remainSec)
        assertTrue("TOD 추정은 estimated=true", at0.estimated)
        assertEquals("incheon_tod", at0.source)
        // 35초 지점: pos=35 → 2현시(20초) 안, 남은 15초
        val at35 = IncheonSignalAdapter.estimateTodPhase(p, 35_000L, pred)!!
        assertEquals("red", at35.state)
        assertEquals(15, at35.remainSec)
        // 60초 지점: pos=60 → 3현시(50초) 안, 남은 40초
        val at60 = IncheonSignalAdapter.estimateTodPhase(p, 60_000L, pred)!!
        assertEquals(40, at60.remainSec)
        // 주기·현시 값이 없으면 null
        assertNull(IncheonSignalAdapter.estimateTodPhase(p.copy(cycleSec = 0), 0L, pred))
        assertNull(IncheonSignalAdapter.estimateTodPhase(p.copy(aRing = emptyList()), 0L, pred))
        // 계획표 기반 추정 주의 문구 존재
        assertTrue(IncheonSignalAdapter.ESTIMATE_CAUTION.contains("추정"))
        assertTrue(IncheonSignalAdapter.ESTIMATE_CAUTION.contains("실제 신호"))
    }

    // ── 4. 설정 저장소 ──────────────────────────────────────────────────

    @Test
    fun `신호등 API 키 세 개가 암호화 저장소에 저장·복원된다`() {
        val store = FakeStore()
        val keys = RouteApiKeys(
            seoulTDataKey = "seoul-tdata-key",
            policeSignalKey = "police-signal-key",
            seoulSignalItstId = "20386"
        )
        RouteApiSettingsStore.save(store, keys)
        val loaded = RouteApiSettingsStore.load(store)
        assertEquals("seoul-tdata-key", loaded.seoulTDataKey)
        assertEquals("police-signal-key", loaded.policeSignalKey)
        assertEquals("20386", loaded.seoulSignalItstId)
        assertTrue(loaded.hasSeoulTData)
        assertTrue(loaded.hasPoliceSignal)
        assertTrue(RouteApiSettingsStore.SECRET_KEYS.contains(RouteApiSettingsStore.KEY_SEOUL_TDATA))
        assertTrue(RouteApiSettingsStore.SECRET_KEYS.contains(RouteApiSettingsStore.KEY_POLICE_SIGNAL))
        // 키가 없으면 조용히 숨김(has=false)
        val empty = RouteApiSettingsStore.load(FakeStore())
        assertFalse(empty.hasSeoulTData)
        assertFalse(empty.hasPoliceSignal)
    }

    @Test
    fun `신호등 정보 표시 설정은 기본 ON 이고 저장값을 따른다`() {
        val store = FakeStore()
        assertTrue(SignalDisplaySetting.DEFAULT_ON)
        assertTrue(SignalDisplaySetting.load(store))
        SignalDisplaySetting.save(store, false)
        assertFalse(SignalDisplaySetting.load(store))
        SignalDisplaySetting.save(store, true)
        assertTrue(SignalDisplaySetting.load(store))
        // 신호 캐시는 초기화하면 비어 있다(지어낸 신호 없음)
        TrafficSignalClient.clearForTests()
        assertNull(TrafficSignalClient.latest())
    }
}
