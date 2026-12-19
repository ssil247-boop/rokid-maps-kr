package com.rokid.hud.phone

import com.rokid.hud.shared.guide.LaneGuidePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.2 (#13) **안경 원터치 음성 교정·제보 전 카테고리 확장 + 공사중 알림 로컬 DB** 단위 테스트.
 *
 *  - 차선·회전 방향(여러 차선 패턴 포함) / 제한속도 / 이동식·고정 단속 카메라 / 어린이·노인보호구역 /
 *    공사중 / 사고 / 정체 / 위험물 / 차단 — 등록·수정·해제
 *  - RoadAlertStore: 좌표 기준 로컬 저장 · 40m 중복 수정 · 120m 해제 · 만료 · ahead 우선순위
 *  - UserLaneOverrideStore.addPattern: 1·2·3차선 직진 한 번에 교정
 */
class V52VoiceReportTest {

    // ── 파서: 전 카테고리 ──────────────────────────────────────────────────

    @Test
    fun `차선 방향 교정 - 여러 차선을 한 번에 직진으로 교정한다`() {
        val cmd = VoiceFieldReportParser.parse("현재 직진안내야 차선방향도 1,2,3차선 직진이 맞아")
        assertTrue(cmd is FieldReportCommand.CorrectLanePattern)
        val p = cmd as FieldReportCommand.CorrectLanePattern
        assertEquals("straight", p.maneuver)
        assertEquals(listOf(1, 2, 3), p.laneNumbers)
        assertEquals("S", p.code)

        // 좌회전 안내에서 1·2차선 좌회전
        val left = VoiceFieldReportParser.parse("현재 좌회전안내야 1,2차선 좌회전이 맞아") as FieldReportCommand.CorrectLanePattern
        assertEquals("left", left.maneuver)
        assertEquals(listOf(1, 2), left.laneNumbers)
        assertEquals("L", left.code)

        // 차선 번호 없이 방향만 — 1~3차선 전체
        val noNum = VoiceFieldReportParser.parse("현재 직진안내야 차선방향도 직진이 맞아") as FieldReportCommand.CorrectLanePattern
        assertEquals(listOf(1, 2, 3), noNum.laneNumbers)
        assertEquals("S", noNum.code)
    }

    @Test
    fun `차선 방향 교정 - 기존 한 차선 보정 구문도 그대로 동작한다`() {
        val cmd = VoiceFieldReportParser.parse("4차선 마지막 차선 직좌 표시로 변경해")
        assertTrue(cmd is FieldReportCommand.CorrectLane)
        val c = cmd as FieldReportCommand.CorrectLane
        assertEquals(4, c.laneNumber)
        assertEquals("SL", c.code)
        // "마지막 차선" 표현은 기존 테스트(3차선/끝차선)와 같이 해석된다
        assertTrue(VoiceFieldReportParser.parse("3차선 직진 우회전으로 바꿔") is FieldReportCommand.CorrectLane)
    }

    @Test
    fun `제한속도 - 수정과 질의를 구분한다`() {
        assertEquals(FieldReportCommand.SetSpeedLimit(50), VoiceFieldReportParser.parse("현 지점 제한속도 50킬로로 수정"))
        assertEquals(FieldReportCommand.QuerySpeedLimit, VoiceFieldReportParser.parse("제한속도 얼마야"))
    }

    @Test
    fun `단속 카메라 - 이동식과 고정식 등록 해제를 구분한다`() {
        assertEquals(FieldReportCommand.ReportMobileCamera, VoiceFieldReportParser.parse("이동식 카메라 있어"))
        assertEquals(FieldReportCommand.ReportMobileCamera, VoiceFieldReportParser.parse("이동식 단속 카메라"))
        assertEquals(FieldReportCommand.ReportFixedCamera(true), VoiceFieldReportParser.parse("고정식 카메라 있어"))
        assertEquals(FieldReportCommand.ReportFixedCamera(true), VoiceFieldReportParser.parse("고정 단속 카메라"))
        assertEquals(FieldReportCommand.ReportFixedCamera(false), VoiceFieldReportParser.parse("고정 카메라 없어졌어"))
        assertEquals(FieldReportCommand.SetRoadAlert("mobile_camera", false), VoiceFieldReportParser.parse("이동식 카메라 해제"))
    }

    @Test
    fun `보호구역 - 어린이와 노인을 구분해 등록 해제한다`() {
        assertEquals(FieldReportCommand.SetSchoolZone(true), VoiceFieldReportParser.parse("여기 어린이보호구역이야"))
        assertEquals(FieldReportCommand.SetSchoolZone(false), VoiceFieldReportParser.parse("여기 어린이보호구역 아냐"))
        assertEquals(FieldReportCommand.SetElderlyZone(true), VoiceFieldReportParser.parse("여기 노인보호구역이야"))
        assertEquals(FieldReportCommand.SetElderlyZone(false), VoiceFieldReportParser.parse("노인보호구역 해제"))
    }

    @Test
    fun `도로 알림 - 공사중 사고 정체 위험물 차단을 등록 해제한다`() {
        assertEquals(FieldReportCommand.SetRoadAlert("construction", true), VoiceFieldReportParser.parse("여기 공사중이야"))
        assertEquals(FieldReportCommand.SetRoadAlert("construction", false), VoiceFieldReportParser.parse("공사중 해제"))
        assertEquals(FieldReportCommand.SetRoadAlert("accident", true), VoiceFieldReportParser.parse("앞에 사고 있어"))
        assertEquals(FieldReportCommand.SetRoadAlert("congestion", true), VoiceFieldReportParser.parse("여기 정체야"))
        assertEquals(FieldReportCommand.SetRoadAlert("hazard", true), VoiceFieldReportParser.parse("위험물 있어"))
        assertEquals(FieldReportCommand.SetRoadAlert("closure", true), VoiceFieldReportParser.parse("여기 차단이야"))
        assertEquals(FieldReportCommand.SetRoadAlert("closure", false), VoiceFieldReportParser.parse("차단 해제"))
        // 공사중 수정(덮어쓰기)은 등록과 같은 명령으로 처리
        assertEquals(FieldReportCommand.SetRoadAlert("construction", true), VoiceFieldReportParser.parse("공사중으로 수정해"))
    }

    // ── RoadAlertStore ────────────────────────────────────────────────────

    @Test
    fun `도로 알림 저장소 - 등록 수정 해제와 재방문 자동 적용`() {
        val storage = MemoryRoadAlertStorage()
        var now = 1_000_000L
        val store = RoadAlertStore(storage) { now }

        val c = store.add("construction", 37.4563, 126.7052, nowMs = now)
        assertNotNull(c)
        assertEquals("construction", c!!.kind)
        assertEquals(1, store.active(now).size)

        // 40m 안 같은 종류 = 수정(중복 쌓지 않음)
        store.add("construction", 37.45635, 126.70525, text = "교차로 공사", nowMs = now + 1000)
        assertEquals(1, store.active(now + 1000).size)
        assertEquals("교차로 공사", store.active(now + 1000)[0].text)

        // 다른 종류는 따로 쌓인다
        store.add("accident", 37.4563, 126.7052, nowMs = now + 2000)
        assertEquals(2, store.active(now + 2000).size)

        // 재방문(같은 위치) → 가장 가까운 알림 1개 (공사중 우선순위)
        val ahead = store.ahead(37.4564, 126.7053, now + 3000)
        assertNotNull(ahead)
        assertEquals("construction", ahead!!.first.kind)
        assertTrue(ahead.second >= 0)

        // 120m 밖에서 조회하면 없다
        assertNull(store.ahead(37.50, 126.80, now + 3000))

        // 해제
        assertEquals(1, store.removeNear("construction", 37.4563, 126.7052))
        assertEquals(1, store.active(now + 4000).size)
        assertEquals("accident", store.active(now + 4000)[0].kind)

        // 30일 뒤 만료
        val expired = store.active(now + RoadAlertStore.DEFAULT_TTL_MS + 10_000)
        assertTrue(expired.isEmpty())
    }

    @Test
    fun `도로 알림 저장소 - 바뀐 저장소에서 다시 읽어도 유지된다(로컬 DB)`() {
        val storage = MemoryRoadAlertStorage()
        val first = RoadAlertStore(storage) { 5_000_000L }
        first.add("construction", 37.4563, 126.7052, text = "도로 공사중", nowMs = 5_000_000L)
        // 앱 재시작처럼 새 인스턴스로 같은 저장소를 읽는다
        val second = RoadAlertStore(storage) { 5_100_000L }
        val ahead = second.ahead(37.4563, 126.7052, 5_100_000L)
        assertNotNull(ahead)
        assertEquals("construction", ahead!!.first.kind)
        assertEquals("도로 공사중", ahead.first.text)
    }

    @Test
    fun `도로 알림 종류 정규화 - 여러 표현을 표준 키로 모은다`() {
        assertEquals("construction", RoadAlertStore.normalizeKind("공사중"))
        assertEquals("construction", RoadAlertStore.normalizeKind("roadwork"))
        assertEquals("elderly_zone", RoadAlertStore.normalizeKind("노인보호구역"))
        assertEquals("school_zone", RoadAlertStore.normalizeKind("어린이보호구역"))
        assertEquals("hazard", RoadAlertStore.normalizeKind("장애물"))
        assertEquals("closure", RoadAlertStore.normalizeKind("통제"))
        assertEquals("", RoadAlertStore.normalizeKind("없는종류"))
    }

    // ── UserLaneOverrideStore.addPattern ───────────────────────────────────

    private class FakeStore(initial: Map<String, String> = emptyMap()) : KeyValueStore {
        private val map = LinkedHashMap<String, String>(initial)
        override fun getString(key: String, defaultValue: String?): String? = map[key] ?: defaultValue
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun keys(): Set<String> = map.keys.toSet()
    }

    @Test
    fun `차선 패턴 보정 - 1·2·3차선 직진을 저장하면 laneTurns 계산에 즉시 적용된다`() {
        val store = UserLaneOverrideStore(FakeStore()) { 1000L }
        val saved = store.addPattern(37.4563, 126.7052, listOf(1, 2, 3), "S")
        assertNotNull(saved)
        assertEquals(3, saved!!.size)

        val active = store.find(37.4563, 126.7052)
        assertEquals(3, active.size)
        // 기존 차선 코드(SR 이 섞여 있던 4차선)에 덮어썼을 때 1~3차선은 S, 4차선은 기존 SR 유지
        val merged = UserLaneOverrideStore.apply(listOf("R", "R", "R", "SR"), 4, active)
        assertEquals(listOf("S", "S", "S", "SR"), merged)
        // 직진 안내 강조로 보면 4차선 SR → S (v5.2 #12)
        assertEquals(listOf("S", "S", "S", "S"), LaneGuidePolicy.emphasizeCells(merged, "straight"))
    }
}
