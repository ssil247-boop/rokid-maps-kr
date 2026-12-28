package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos

/**
 * v0.86.1 긴급 핫픽스 회귀 테스트.
 *
 * 1. `v0.86.1-VOICE-SCHOOLZONE-CMD-CLASSIFY-01` — 실주행에서 `command="SetSchoolZone", applied=true` 로 오분류된 3문장.
 *    - `"고속도로 내 어린이 보호구역 안내"` → Unknown(recorded_only)
 *    - `"고속도로 어린이 보호구역 오류"` → Unknown(recorded_only)
 *    - `"방금 입력한 어린이 보호구역 삭제"` → SetSchoolZone(false) 삭제·억제 경로 + 실제로 인근 사용자 제보 보호구역 제거
 * 2. `v0.87-HIGHWAY-SCHOOLZONE-SUPPRESS-01` 선반영 — 고속도로·도시고속도로·자동차전용도로 주행 중 스쿨존 완전 차단
 *    (공식 DB·POI·사용자/음성 제보 모두, 실주행·모의주행 공통).
 */
class V0861HotfixTest {

    // ── 1. 음성 보호구역 명령 분류 ────────────────────────────────────────────

    @Test
    fun `고속도로 내 어린이 보호구역 안내는 추가가 아니라 Unknown 이다`() {
        val cmd = VoiceFieldReportParser.parse("고속도로 내 어린이 보호구역 안내")
        assertTrue("cmd=$cmd", cmd is FieldReportCommand.Unknown)
    }

    @Test
    fun `고속도로 어린이 보호구역 오류는 추가가 아니라 Unknown 이다`() {
        val cmd = VoiceFieldReportParser.parse("고속도로 어린이 보호구역 오류")
        assertTrue("cmd=$cmd", cmd is FieldReportCommand.Unknown)
    }

    @Test
    fun `방금 입력한 어린이 보호구역 삭제는 추가가 아니라 삭제 경로다`() {
        assertEquals(
            FieldReportCommand.SetSchoolZone(false),
            VoiceFieldReportParser.parse("방금 입력한 어린이 보호구역 삭제")
        )
        assertEquals(FieldReportCommand.SetSchoolZone(false), VoiceFieldReportParser.parse("어린이보호구역 제거"))
        assertEquals(FieldReportCommand.SetSchoolZone(false), VoiceFieldReportParser.parse("스쿨존 지워"))
        assertEquals(FieldReportCommand.SetSchoolZone(false), VoiceFieldReportParser.parse("어린이보호구역 취소"))
    }

    @Test
    fun `오류 신고와 부재 표현은 추가로 실행되지 않는다`() {
        for (t in listOf(
            "어린이보호구역 잘못", "어린이보호구역 제보", "어린이보호구역 신고",
            "어린이보호구역 아님", "어린이보호구역 없음"
        )) {
            val cmd = VoiceFieldReportParser.parse(t)
            assertTrue("$t → $cmd", cmd is FieldReportCommand.Unknown)
        }
        // 기존 해제·부정 표현은 유지
        assertEquals(FieldReportCommand.SetSchoolZone(false), VoiceFieldReportParser.parse("여기 어린이보호구역 아냐"))
        assertEquals(FieldReportCommand.SetSchoolZone(false), VoiceFieldReportParser.parse("어린이보호구역 아니야"))
        assertEquals(FieldReportCommand.SetSchoolZone(false), VoiceFieldReportParser.parse("어린이보호구역 해제"))
    }

    @Test
    fun `일반 어린이보호구역 추가 표현은 기존처럼 등록이다`() {
        assertEquals(FieldReportCommand.SetSchoolZone(true), VoiceFieldReportParser.parse("어린이 보호구역"))
        assertEquals(FieldReportCommand.SetSchoolZone(true), VoiceFieldReportParser.parse("스쿨존"))
        assertEquals(FieldReportCommand.SetSchoolZone(true), VoiceFieldReportParser.parse("어린이보호구역 등록"))
        assertEquals(FieldReportCommand.SetSchoolZone(true), VoiceFieldReportParser.parse("여기 어린이보호구역이야"))
        assertEquals(FieldReportCommand.SetSchoolZone(true), VoiceFieldReportParser.parse("스쿨존이야"))
    }

    // ── 2. 삭제 명령 — 실제로 방금 추가한/인근 사용자 제보 보호구역 제거 ─────────

    private class MemoryStore : KeyValueStore {
        val map = HashMap<String, String>()
        override fun getString(key: String, defaultValue: String?): String? = map[key] ?: defaultValue
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun keys(): Set<String> = map.keys.toSet()
    }

    @Test
    fun `방금 추가한 보호구역을 800m 떨어진 곳에서 삭제 명령하면 실제로 지운다`() {
        val store = UserSchoolZoneOverrideStore(MemoryStore()) { 1000L }
        // 실주행 제보 좌표 — ① 경인고속도로에서 추가된 사용자 보호구역, ③ 계양대로에서 삭제 명령
        val addLat = 37.52363711468271
        val addLng = 126.71256392796856
        val delLat = 37.523326938064606
        val delLng = 126.72172109621656
        store.add(addLat, addLng, add = true, nowMs = 1000L)
        assertEquals(1, store.effectiveNearby(addLat, addLng, emptyList()).size)

        // 예전에는 현재 위치 40m 안만 교체해 800m 떨어진 방금 추가한 보호구역이 그대로 남았다
        val removed = store.removeAddedAndSuppress(delLat, delLng, nowMs = 2000L)
        assertNotNull(removed)
        assertEquals(addLat, removed!!.lat, 1e-9)
        assertEquals(addLng, removed.lng, 1e-9)
        assertTrue(store.all().none { it.add })
        assertTrue(store.effectiveNearby(addLat, addLng, emptyList()).isEmpty())
        // 현재 위치에는 해제(억제) 오버라이드가 남는다
        assertFalse(store.find(delLat, delLng)!!.add)
    }

    @Test
    fun `삭제 명령은 현재 위치 내장 DB 보호구역도 억제한다`() {
        val store = UserSchoolZoneOverrideStore(MemoryStore()) { 1000L }
        val lat = 37.5
        val lng = 127.0
        val dbZone = SchoolZone(lat, lng, "효제초등학교", SchoolZone.KIND_ELEMENTARY, 150)
        assertEquals(1, store.effectiveNearby(lat, lng, listOf(dbZone)).size)
        store.removeAddedAndSuppress(lat, lng)
        assertTrue(store.effectiveNearby(lat, lng, listOf(dbZone)).isEmpty())
    }

    @Test
    fun `삭제할 사용자 제보가 없으면 저장소는 그대로이고 억제만 남긴다`() {
        val store = UserSchoolZoneOverrideStore(MemoryStore()) { 1000L }
        val lat = 37.5
        val lng = 127.0
        val removed = store.removeAddedAndSuppress(lat, lng)
        assertEquals(null, removed)
        assertEquals(1, store.all().size)
        assertFalse(store.all()[0].add)
    }

    // ── 3. 고속도로 스쿨존 차단 정책 (4케이스) ────────────────────────────────

    @Test
    fun `고속도로에서는 인접 스쿨존 99m 를 차단한다`() {
        // 경인 고속도로·제한 100·64km/h 실주행 제보 조건
        assertTrue(SchoolZoneHighwayGuard.suppress("highway", "경인 고속도로", 0, 100))
        assertTrue(SchoolZoneHighwayGuard.suppress("highway", "경인 고속도로", -1, 100))
        assertTrue(SchoolZoneHighwayGuard.suppress("", "경인 고속도로", -1, -1))
        assertTrue(SchoolZoneHighwayGuard.suppress("motorway", "", -1, -1))
        assertTrue(SchoolZoneHighwayGuard.suppress("trunk", "", -1, -1))
        assertTrue(SchoolZoneHighwayGuard.suppress("general", "경인 고속도로", 5, 100))
        assertTrue(SchoolZoneHighwayGuard.suppress("highway", "올림픽대로", -1, 80))
        // 도로 등급만 고속국도·도시고속(0·1)이어도 차단
        assertTrue(SchoolZoneHighwayGuard.suppress("", "서해안로", 0, -1))
        assertTrue(SchoolZoneHighwayGuard.suppress("", "", 1, -1))
    }

    @Test
    fun `고속도로에서는 음성제보로 등록된 스쿨존도 차단한다`() {
        val store = UserSchoolZoneOverrideStore(MemoryStore()) { 1000L }
        val lat = 37.52363711468271
        val lng = 126.71256392796856
        // 음성 제보로 사용자 보호구역이 등록되어 있다
        store.add(lat, lng, add = true)
        assertEquals(1, store.effectiveNearby(lat, lng, emptyList()).size)
        // 같은 자리가 경인 고속도로(고속도로)면 출처와 무관하게 스쿨존 안내를 차단한다
        assertTrue(SchoolZoneHighwayGuard.suppress("highway", "경인 고속도로", 0, 100))
    }

    @Test
    fun `일반도로에서는 스쿨존을 정상 표시한다`() {
        assertFalse(SchoolZoneHighwayGuard.suppress("general", "계양대로", 5, 50))
        assertFalse(SchoolZoneHighwayGuard.suppress("", "계양대로", 5, 50))
        assertFalse(SchoolZoneHighwayGuard.suppress("general", "만수로", -1, 50))
        assertFalse(SchoolZoneHighwayGuard.suppress("", "인천대로", -1, 50)) // 옛 경인고속 일반도로 전환 구간
        assertFalse(SchoolZoneHighwayGuard.suppress("general", "남동대로", 6, 60))
        assertFalse(SchoolZoneHighwayGuard.suppress("", "대학로", -1, 50))
    }

    @Test
    fun `고속도로에서 일반도로로 복귀하면 즉시 차단이 풀린다`() {
        // 고속도로 본선
        assertTrue(SchoolZoneHighwayGuard.suppress("highway", "경인 고속도로", 0, 100))
        // IC 진출 후 계양대로 — 도로 구분이 일반도로면 제한속도 잔류값(100)·TMAP 등급 캐시(0)가 남아 있어도 차단하지 않는다
        assertFalse(SchoolZoneHighwayGuard.suppress("general", "계양대로", 5, 100))
        assertFalse(SchoolZoneHighwayGuard.suppress("general", "계양대로", 5, 50))
        assertFalse(SchoolZoneHighwayGuard.suppress("general", "계양대로", 0, 100))
    }

    // ── 4. 모의주행에도 동일 적용 ────────────────────────────────────────────

    private fun wp(lat0: Double, lng0: Double, northM: Double, eastM: Double): Waypoint =
        Waypoint(
            lat0 + northM / 110_540.0,
            lng0 + eastM / (111_320.0 * cos(Math.toRadians(lat0)))
        )

    private fun highwayToGeneralRoute(lat0: Double, lng0: Double): RouteResult {
        val p0 = wp(lat0, lng0, 0.0, 0.0)
        val p1 = wp(lat0, lng0, 600.0, 0.0)
        val p2 = wp(lat0, lng0, 1200.0, 0.0)
        val p3 = wp(lat0, lng0, 1400.0, 0.0)
        return RouteResult(
            waypoints = listOf(p0, p1, p2, p3),
            steps = listOf(
                NavigationStep(
                    "경인고속도로 진입", "depart", 600.0, 0.0, p0.latitude, p0.longitude,
                    roadName = "경인 고속도로", roadClass = "highway"
                ),
                NavigationStep(
                    "계양대로 진출", "straight", 600.0, 0.0, p1.latitude, p1.longitude,
                    roadName = "계양대로", roadClass = "general"
                ),
                NavigationStep(
                    "목적지 도착", "arrive", 0.0, 0.0, p2.latitude, p2.longitude,
                    roadName = "계양대로", roadClass = "general"
                ),
                NavigationStep(
                    "목적지 도착", "arrive", 0.0, 0.0, p3.latitude, p3.longitude,
                    roadName = "계양대로", roadClass = "general"
                )
            ),
            totalDistance = 1400.0, totalDuration = 240.0, mode = "driving"
        )
    }

    @Test
    fun `모의주행 고속도로 구간은 스쿨존 30kmh 와 이름·거리를 표시하지 않는다`() {
        val lat0 = 37.5230
        val lng0 = 126.7100
        val hazards = listOf(
            RouteHazard(RouteHazard.KIND_SCHOOL_ZONE, 300.0, "고속 옆 초등학교", 30, 100), // 고속도로 구간 안
            RouteHazard(RouteHazard.KIND_SCHOOL_ZONE, 1050.0, "계양초등학교", 30, 100)      // 일반도로 구간 안
        )
        val demo = NavigationDemoPlayer.fromRoute(
            highwayToGeneralRoute(lat0, lng0), TravelMode.DRIVING, lat0, lng0, "목적지", hazards
        )
        val highwaySeg = demo.segments.first { it.roadName == "경인 고속도로" }
        assertFalse("고속도로 구간 스쿨존", highwaySeg.inSchoolZone)
        assertEquals(-1, highwaySeg.schoolZoneDistStartM)
        assertEquals(-1, highwaySeg.schoolZoneDistEndM)
        assertEquals("", highwaySeg.schoolZoneName)
        assertEquals(100, highwaySeg.speedLimitKmh) // 30 이 아니라 고속도로 기본 100

        // 일반도로 구간은 스쿨존이 정상 표시된다(복원)
        val generalSeg = demo.segments.first { it.roadName == "계양대로" && it.inSchoolZone }
        assertEquals("계양초등학교", generalSeg.schoolZoneName)
        assertEquals(30, generalSeg.speedLimitKmh)

        // 프레임 단위로도 고속도로 구간 어디서나 스쿨존 필드가 비어 있다
        var sawHighwayFrame = false
        for (t in 0 until demo.finishMs step 250) {
            val f = demo.frameAt(t)
            if (f.roadName == "경인 고속도로") {
                sawHighwayFrame = true
                assertFalse("t=$t 고속도로 스쿨존", f.inSchoolZone)
                assertTrue("t=$t zoneDist=${f.schoolZoneDistM}", f.schoolZoneDistM < 0)
                assertEquals("", f.schoolZoneName)
            }
        }
        assertTrue(sawHighwayFrame)
    }
}
