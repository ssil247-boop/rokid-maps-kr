package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.4 단위 테스트 — **순정 내비 알림 연동 정책**([MirrorNavPolicy]), 보조 차선 캐시·쿨다운
 * ([MirrorLaneHintGate]), 카카오 보조 조회 파싱([MirrorLaneHintClient]).
 */
class MirrorNavPolicyTest {

    private val naverRight = MirrorNavState(
        source = MirrorNavSource.NAVER,
        mode = "driving",
        maneuver = "right",
        distanceM = 300,
        roadName = "만수사거리",
        etaText = "도착 19:12",
        remainText = "남은 38분 · 24.5km"
    )

    private val dbEmpty = MirrorNavPolicy.DbFallback()

    // ── 1. 소리 중복 0건 ──────────────────────────────────────────────────────

    @Test
    fun `연동 모드 ON 이면 자체 TTS·경고음을 음소거한다`() {
        assertTrue(MirrorNavPolicy.muteSelfVoiceInMirrorMode(true))
        assertFalse(MirrorNavPolicy.muteSelfVoiceInMirrorMode(false))
    }

    // ── 2. 최신성 ─────────────────────────────────────────────────────────────

    @Test
    fun `마지막 순정 알림이 90초 안이면 유효하고 지나면 만료된다`() {
        val t = 1_000_000L
        assertTrue(MirrorNavPolicy.isFresh(t, t + 1_000))
        assertTrue(MirrorNavPolicy.isFresh(t, t + MirrorNavPolicy.MIRROR_STALE_MS))
        assertFalse(MirrorNavPolicy.isFresh(t, t + MirrorNavPolicy.MIRROR_STALE_MS + 1))
        assertFalse(MirrorNavPolicy.isFresh(0L, t))
        assertFalse(MirrorNavPolicy.isFresh(t + 10, t))
    }

    // ── 3. 보조 차선 힌트 전환 (300m) · 폴백 ─────────────────────────────────

    @Test
    fun `보조 차선 힌트는 회전 방향과 300m 이내일 때만 켜진다`() {
        assertTrue(MirrorNavPolicy.needsLaneHint("right", 300, true))
        assertTrue(MirrorNavPolicy.needsLaneHint("left", 1, true))
        assertTrue(MirrorNavPolicy.needsLaneHint("uturn", 120, true))
        // 직진·거리 밖·거리 모름·설정 OFF → 가운데 완전 비움
        assertFalse(MirrorNavPolicy.needsLaneHint("straight", 100, true))
        assertFalse(MirrorNavPolicy.needsLaneHint("right", 301, true))
        assertFalse(MirrorNavPolicy.needsLaneHint("right", -1, true))
        assertFalse(MirrorNavPolicy.needsLaneHint("right", 300, false))
        assertFalse(MirrorNavPolicy.needsLaneHint("", 100, true))
    }

    @Test
    fun `키 없음·실패·불일치 폴백은 안전한 단순 방향 힌트다`() {
        // v5.7: 차선 수 미확인 폴백은 칸 코드 없이 단순 방향 힌트만
        val right = MirrorNavPolicy.fallbackLaneHint("right")
        assertEquals("", right.codes)
        assertEquals("우회전 → 우측 차선", right.label)
        assertFalse(right.fromKakao)
        val left = MirrorNavPolicy.fallbackLaneHint("left")
        assertEquals("", left.codes)
        assertEquals("좌회전 → 좌측 차선", left.label)
        val uturn = MirrorNavPolicy.fallbackLaneHint("uturn")
        assertEquals("", uturn.codes)
        assertEquals("유턴 → 좌측 차선", uturn.label)
        assertEquals("", MirrorNavPolicy.fallbackLaneHint("straight").label)
    }

    @Test
    fun `카카오 보조 힌트는 초단순 4칸과 보조 참고 문구를 만든다`() {
        val right = MirrorNavPolicy.kakaoLaneHint("right", 4)
        assertEquals("S,S,R,R", right.codes)
        assertEquals("우회전 3·4차선 (보조 참고)", right.label)
        assertTrue(right.fromKakao)
        val left = MirrorNavPolicy.kakaoLaneHint("left", 4)
        assertEquals("L,L,S,S", left.codes)
        assertEquals("좌회전 1·2차선 (보조 참고)", left.label)
        val uturn = MirrorNavPolicy.kakaoLaneHint("uturn", 4)
        assertEquals("U,S,S,S", uturn.codes)
        assertEquals("유턴 1차선 (보조 참고)", uturn.label)
        // 2차선 도로면 1칸만 강조
        val narrow = MirrorNavPolicy.kakaoLaneHint("right", 2)
        assertEquals("S,S,S,R", narrow.codes)
        assertEquals("우회전 2차선 (보조 참고)", narrow.label)
        // 회전이 아니면 빈 결과
        assertEquals("", MirrorNavPolicy.kakaoLaneHint("straight", 4).label)
    }

    // ── 4. 단속/제한속도 우선순위 ─────────────────────────────────────────────

    @Test
    fun `순정 알림에 단속 정보가 있으면 경찰청 DB 보다 1순위다`() {
        val noti = naverRight.copy(speedLimitKmh = 50, cameraText = "단속 250m (50km/h)", cameraDistM = 250)
        val db = MirrorNavPolicy.DbFallback(cameraDistM = 120, cameraLimitKmh = 30, roadAlertKind = "construction", roadAlertDistM = 80)
        val chip = MirrorNavPolicy.topChip(noti, db)
        assertNotNull(chip)
        assertEquals("단속 250m (50km/h)", chip!!.text)
        assertEquals("camera_noti", chip.kind)
    }

    @Test
    fun `알림에 단속 정보가 없을 때만 경찰청 DB·로컬 DB 로 보완한다`() {
        // 경찰청 단속카메라 DB
        val camDb = MirrorNavPolicy.topChip(naverRight, MirrorNavPolicy.DbFallback(cameraDistM = 250, cameraLimitKmh = 50))
        assertEquals("단속 250m (50km/h)", camDb!!.text)
        assertEquals("camera_db", camDb.kind)
        // 이동식(사용자 제보) 단속
        val mobile = MirrorNavPolicy.topChip(
            naverRight, MirrorNavPolicy.DbFallback(cameraDistM = 180, cameraLimitKmh = 30, cameraIsMobile = true)
        )
        assertEquals("이동식 단속 180m (30km/h)", mobile!!.text)
        assertEquals("mobile", mobile.kind)
        // 로컬 공사중 DB — 가까우면 카메라보다 우선
        val construction = MirrorNavPolicy.topChip(
            naverRight,
            MirrorNavPolicy.DbFallback(
                cameraDistM = 400, cameraLimitKmh = 50,
                roadAlertKind = "construction", roadAlertText = "공사중", roadAlertDistM = 120
            )
        )
        assertEquals("공사중 120m", construction!!.text)
        assertEquals("construction", construction.kind)
        // 더 먼 경고는 가까운 경찰청 카메라가 이긴다
        val nearest = MirrorNavPolicy.topChip(
            naverRight,
            MirrorNavPolicy.DbFallback(
                cameraDistM = 120, cameraLimitKmh = 50,
                roadAlertKind = "construction", roadAlertText = "공사중", roadAlertDistM = 450
            )
        )
        assertEquals("단속 120m (50km/h)", nearest!!.text)
        // 보호구역 안
        val school = MirrorNavPolicy.topChip(
            naverRight, MirrorNavPolicy.DbFallback(inSchoolZone = true, schoolZoneName = "만수초등학교")
        )
        assertEquals("만수초등학교", school!!.text)
        assertEquals("school", school.kind)
        // 아무 정보도 없으면 null → 상단 중앙 비움
        assertNull(MirrorNavPolicy.topChip(naverRight, MirrorNavPolicy.DbFallback()))
    }

    // ── 5. 통합 오버레이 ─────────────────────────────────────────────────────

    @Test
    fun `우회전 300m 연동 오버레이는 카카오 힌트와 과속 여부를 담는다`() {
        val over = MirrorNavPolicy.overlay(
            noti = naverRight,
            db = MirrorNavPolicy.DbFallback(speedLimitKmh = 50),
            laneHintEnabled = true,
            laneHint = MirrorNavPolicy.kakaoLaneHint("right", 4),
            speedMps = 56f / 3.6f,
            toleranceKmh = 3
        )
        assertEquals("naver", over.mirrorSource)
        assertEquals("도착 19:12", over.mirrorEtaText)
        assertEquals("남은 38분 · 24.5km", over.mirrorRemainText)
        assertEquals("우회전 3·4차선 (보조 참고)", over.mirrorLaneHint)
        assertEquals("S,S,R,R", over.mirrorLaneCodes)
        assertEquals(50, over.speedLimitKmh)
        assertTrue(over.overSpeed)
        assertEquals("right", over.maneuver)
        assertEquals(300, over.distanceM)
        assertEquals("만수사거리", over.roadName)
        assertEquals("driving", over.travelMode)
        assertEquals("driving", over.iconMode)
    }

    @Test
    fun `카카오 결과가 없으면 폴백 힌트를 쓰고 직진이면 가운데를 비운다`() {
        val fallback = MirrorNavPolicy.overlay(naverRight, dbEmpty, laneHintEnabled = true, laneHint = null)
        assertEquals("우회전 → 우측 차선", fallback.mirrorLaneHint)
        // v5.7: 차선 수 미확인 폴백은 4칸을 지어내지 않는다
        assertEquals("", fallback.mirrorLaneCodes)
        val hidden = MirrorNavPolicy.overlay(naverRight.copy(maneuver = "straight"), dbEmpty, laneHintEnabled = true)
        assertEquals("", hidden.mirrorLaneHint)
        assertEquals("", hidden.mirrorLaneCodes)
        val off = MirrorNavPolicy.overlay(naverRight, dbEmpty, laneHintEnabled = false)
        assertEquals("", off.mirrorLaneHint)
    }

    @Test
    fun `순정 알림 제한속도가 도로 제한속도보다 먼저다`() {
        val noti = naverRight.copy(speedLimitKmh = 50)
        val over = MirrorNavPolicy.overlay(
            noti, MirrorNavPolicy.DbFallback(speedLimitKmh = 30), laneHintEnabled = true,
            speedMps = 48f / 3.6f, toleranceKmh = 3
        )
        assertEquals(50, over.speedLimitKmh)
        assertFalse(over.overSpeed)
    }

    @Test
    fun `대중교통·도보·자전거 알림은 각 아이콘 모드로 매핑된다`() {
        val bus = MirrorNavState(
            source = MirrorNavSource.NAVER, mode = "transit", transitLine = "72번",
            transitStop = "시청앞 정류장", transitStopsLeft = 3, transitAction = "하차",
            transitText = "72번 · 시청앞 정류장 · 3정거장 후 하차"
        )
        val busOver = MirrorNavPolicy.overlay(bus, dbEmpty, laneHintEnabled = true)
        assertEquals("transit", busOver.travelMode)
        assertEquals("bus", busOver.iconMode)
        assertEquals("72번 · 시청앞 정류장 · 3정거장 후 하차", busOver.transitText)
        assertEquals("", busOver.mirrorLaneHint)

        val subway = bus.copy(transitLine = "1호선")
        assertEquals("subway", MirrorNavPolicy.overlay(subway, dbEmpty, laneHintEnabled = true).iconMode)
        val walk = MirrorNavState(source = MirrorNavSource.TMAP, mode = "walking", maneuver = "right", distanceM = 240, walkText = "도보 240m · 우회전")
        val walkOver = MirrorNavPolicy.overlay(walk, dbEmpty, laneHintEnabled = true)
        assertEquals("walking", walkOver.travelMode)
        assertEquals("walking", walkOver.iconMode)
        val bike = MirrorNavState(source = MirrorNavSource.KAKAO, mode = "bicycle", maneuver = "straight", distanceM = 500, walkText = "자전거 500m · 직진")
        val bikeOver = MirrorNavPolicy.overlay(bike, dbEmpty, laneHintEnabled = true)
        assertEquals("bicycle", bikeOver.travelMode)
        assertEquals("bicycle", bikeOver.iconMode)
        assertEquals("", bikeOver.mirrorLaneHint)
    }

    // ── 6. 카카오 보조 조회 — 캐시·쿨다운·파싱 ────────────────────────────────

    @Test
    fun `보조 차선 조회는 캐시 60초와 쿨다운 20초로 과도한 호출을 막는다`() {
        val gate = MirrorLaneHintGate(minIntervalMs = 20_000L, cacheTtlMs = 60_000L)
        val lat = 37.4563
        val lng = 126.7052
        val key = gate.keyFor(lat, lng, "right")
        assertTrue(key != gate.keyFor(lat, lng, "left"))
        assertTrue(gate.shouldQuery(key, lat, lng, 1_000L))
        gate.markQuery(1_000L)
        gate.put(key, lat, lng, 1_000L, MirrorNavPolicy.kakaoLaneHint("right", 4))
        // 같은 키 — 60초 동안은 캐시 히트로 재조회 금지
        assertTrue(gate.isHit(key, 30_000L))
        assertFalse(gate.shouldQuery(key, lat, lng, 30_000L))
        assertEquals("S,S,R,R", gate.cachedResult(key, 30_000L)!!.codes)
        // 다른 회전 방향이라도 쿨다운 20초 안에는 조회 금지
        val otherKey = gate.keyFor(lat, lng, "left")
        assertFalse(gate.shouldQuery(otherKey, lat, lng, 10_000L))
        // 쿨다운이 지나면 새 키는 조회 허용
        assertTrue(gate.shouldQuery(otherKey, lat, lng, 30_000L))
        // 캐시 만료(60초) 뒤에는 같은 키도 다시 조회 가능
        assertTrue(gate.shouldQuery(key, lat, lng, 61_001L))
        // 실패·불일치(null)도 캐시해 60초 동안 재조회하지 않는다
        gate.markQuery(61_001L)
        gate.put(otherKey, lat, lng, 61_001L, null)
        assertTrue(gate.isHit(otherKey, 70_000L))
        assertNull(gate.cachedResult(otherKey, 70_000L))
        assertFalse(gate.shouldQuery(otherKey, lat, lng, 70_000L))
        gate.clear()
        assertTrue(gate.shouldQuery(otherKey, lat, lng, 70_000L))
    }

    @Test
    fun `카카오 길찾기 응답에서 같은 방향·같은 거리의 회전만 보조 힌트로 인정한다`() {
        // 2026-12-19 실제 카카오모빌리티 길찾기 응답 구조(공개 좌표 인천광역시청 주변)를 그대로 따른다.
        val body = """
        {
          "trans_id": "test",
          "routes": [{
            "result_code": 0,
            "result_msg": "길찾기 성공",
            "summary": {"distance": 1200, "duration": 180, "fare": {"toll": 0}},
            "sections": [{
              "roads": [
                {"name": "", "distance": 102, "duration": 23},
                {"name": "만수로", "distance": 299, "duration": 50},
                {"name": "만수로", "distance": 400, "duration": 60}
              ],
              "guides": [
                {"name": "출발지", "x": 126.7052, "y": 37.4563, "distance": 0, "duration": 0, "type": 100, "guidance": "출발지", "road_index": 0},
                {"name": "", "x": 126.7041, "y": 37.4567, "distance": 102, "duration": 23, "type": 2, "guidance": "우회전", "road_index": 1},
                {"name": "만수사거리", "x": 126.7086, "y": 37.4569, "distance": 401, "duration": 73, "type": 1, "guidance": "만수사거리 방면으로 좌회전", "road_index": 2},
                {"name": "만수사거리", "x": 126.7084, "y": 37.4604, "distance": 389, "duration": 57, "type": 2, "guidance": "우회전", "road_index": 2},
                {"name": "목적지", "x": 126.7100, "y": 37.4700, "distance": 0, "duration": 0, "type": 101, "guidance": "목적지", "road_index": -1}
              ]
            }]
          }]
        }
        """.trimIndent()
        // 우회전 120m → 102m 우회전과 일치 (오차 18m ≤ 150m). v5.7: 응답에 차선 수가 없으면 숫자 4칸 없이 단순 힌트만.
        val right = MirrorLaneHintClient.parseHint(body, "right", 120)
        assertNotNull(right)
        assertEquals("", right!!.codes)
        assertEquals("우회전 → 우측 차선", right.label)
        assertFalse(right.fromKakao)
        // 좌회전 450m → 401m 좌회전과 일치 (오차 49m ≤ 225m)
        val left = MirrorLaneHintClient.parseHint(body, "left", 450)
        assertNotNull(left)
        assertEquals("", left!!.codes)
        assertEquals("좌회전 → 좌측 차선", left.label)
        // 우회전 900m → 맞는 회전 없음 → null (호출부가 단순 방향 힌트로 폴백)
        assertNull(MirrorLaneHintClient.parseHint(body, "right", 900))
        // 유턴은 응답에 없음 → null
        assertNull(MirrorLaneHintClient.parseHint(body, "uturn", 100))
        // 잘못된 응답·빈 값 → null
        assertNull(MirrorLaneHintClient.parseHint("not json", "right", 120))
        assertNull(MirrorLaneHintClient.parseHint(body, "right", -1))
        assertNull(MirrorLaneHintClient.parseHint(body, "straight", 120))
    }

    @Test
    fun `보조 조회 목적지는 회전 방향 반대쪽이 아니라 회전쪽으로 꺾어 회전 너머에 찍는다`() {
        val lat = 37.4563
        val lng = 126.7052
        val right = MirrorLaneHintClient.queryPoint(lat, lng, 0f, 300, "right")
        val left = MirrorLaneHintClient.queryPoint(lat, lng, 0f, 300, "left")
        val dRight = MirrorLaneHintClient.distanceM(lat, lng, right[0], right[1])
        assertTrue("목적지 거리 ${dRight}", dRight in 440.0..460.0) // 300 + 150
        assertTrue("우회전 목적지는 오른쪽(경도 +)", right[1] > lng)
        assertTrue("좌회전 목적지는 왼쪽(경도 -)", left[1] < lng)
        // 너무 먼 회전은 900m 로 제한
        val far = MirrorLaneHintClient.queryPoint(lat, lng, 0f, 5000, "right")
        val dFar = MirrorLaneHintClient.distanceM(lat, lng, far[0], far[1])
        assertTrue(dFar in 890.0..910.0)
    }

    @Test
    fun `카카오 키가 없으면 조회하지 않고 공식 https 엔드포인트만 쓴다`() {
        assertNull(
            MirrorLaneHintClient.fetchHint("", 37.4563, 126.7052, 0f, "right", 300)
        )
        assertEquals("https://apis-navi.kakaomobility.com/v1/directions", MirrorLaneHintClient.BASE_URL)
        val src = repoFile("phone/src/main/java/com/rokid/hud/phone/MirrorLaneHintClient.kt").readText()
        assertFalse(src.contains("http://"))
        assertFalse(src.contains("place.map.kakao.com"))
        // 실제 키처럼 보이는 32자리 영숫자 문자열이 없다
        assertFalse(Regex("[0-9a-f]{32}").containsMatchIn(src))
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
