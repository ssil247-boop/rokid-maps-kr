package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.4 단위 테스트 — **`ExternalNavNotificationParser`** (순수 Kotlin 알림 파서).
 *
 * 네이버지도·티맵·카카오내비·카카오맵의 진행 중 알림 문구(차량·대중교통·도보·자전거)를
 * 공개 예시 지명(`만수로`, `만수사거리`, `인천광역시청`)만으로 검증한다.
 */
class ExternalNavNotificationParserTest {

    // ── 패키지 매핑 ─────────────────────────────────────────────────────────

    @Test
    fun `지원 패키지 네 가지만 순정 내비 출처로 매핑한다`() {
        assertEquals(MirrorNavSource.NAVER, MirrorNavSource.fromPackage("com.nhn.android.nmap"))
        assertEquals(MirrorNavSource.TMAP, MirrorNavSource.fromPackage("com.skt.tmap.ku"))
        assertEquals(MirrorNavSource.KAKAO, MirrorNavSource.fromPackage("com.locnall.KimGiSa"))
        assertEquals(MirrorNavSource.KAKAO, MirrorNavSource.fromPackage("net.daum.android.map"))
        // 대소문자·공백 무시
        assertEquals(MirrorNavSource.KAKAO, MirrorNavSource.fromPackage(" COM.locnall.KIMGISa "))
        // 지원 외 패키지
        assertNull(MirrorNavSource.fromPackage("com.kakao.talk"))
        assertNull(MirrorNavSource.fromPackage(""))
        assertNull(MirrorNavSource.fromPackage(null))
        assertTrue(ExternalNavNotificationParser.isSupportedPackage("com.nhn.android.nmap"))
        assertFalse(ExternalNavNotificationParser.isSupportedPackage("com.google.android.apps.maps"))
        assertEquals(4, MirrorNavSource.ALL_PACKAGES.size)
        assertEquals("naver", MirrorNavSource.NAVER.key)
        assertEquals("tmap", MirrorNavSource.TMAP.key)
        assertEquals("kakao", MirrorNavSource.KAKAO.key)
    }

    // ── 차량 (네이버지도) ────────────────────────────────────────────────────

    @Test
    fun `네이버지도 차량 알림에서 회전 방향·거리·교차로·도착시각·남은시간거리를 뽑는다`() {
        val s = ExternalNavNotificationParser.parse(
            packageName = "com.nhn.android.nmap",
            title = "네이버지도 길안내 알림",
            text = "300m 앞 우회전 · 만수사거리",
            bigText = "300m 앞 우회전 · 만수사거리\n도착 19:12 · 38분 · 24.5km"
        )
        assertNotNull(s)
        s!!
        assertEquals(MirrorNavSource.NAVER, s.source)
        assertEquals("driving", s.mode)
        assertEquals("right", s.maneuver)
        assertEquals(300, s.distanceM)
        assertEquals("만수사거리", s.roadName)
        assertEquals("도착 19:12", s.etaText)
        assertEquals("남은 38분 · 24.5km", s.remainText)
        assertEquals(-1, s.speedLimitKmh)
        assertEquals("", s.cameraText)
        // 남은 거리(24.5km)가 다음 회전 거리(300m)를 덮지 않는다
        assertTrue(s.distanceM != 24500)
    }

    @Test
    fun `네이버지도 직진 알림은 직진으로 파싱하고 교차로명이 없으면 비워 둔다`() {
        val s = ExternalNavNotificationParser.parse(
            "com.nhn.android.nmap",
            "네이버지도",
            "400m 앞 직진",
            null,
            "400m 앞 직진\n도착 19:12 · 38분 · 24.4km"
        )!!
        assertEquals("straight", s.maneuver)
        assertEquals(400, s.distanceM)
        assertEquals("", s.roadName)
        assertEquals("도착 19:12", s.etaText)
        assertEquals("남은 38분 · 24.4km", s.remainText)
    }

    @Test
    fun `순정 알림의 단속·제한속도를 1순위 정보로 뽑는다`() {
        val s = ExternalNavNotificationParser.parse(
            "com.nhn.android.nmap",
            "네이버지도",
            "250m 앞 단속카메라 · 50km 단속",
            null,
            "250m 앞 단속카메라 · 50km 단속"
        )!!
        assertEquals(50, s.speedLimitKmh)
        assertEquals("단속 250m (50km/h)", s.cameraText)
        assertEquals(250, s.cameraDistM)
        assertEquals("right", ExternalNavNotificationParser.parse(
            "com.nhn.android.nmap", "네이버지도", "300m 앞 우회전", null, "300m 앞 우회전 · 만수로"
        )!!.maneuver)
    }

    @Test
    fun `제한속도만 있는 알림도 단속 칩 문구를 만든다`() {
        val s = ExternalNavNotificationParser.parse(
            "com.nhn.android.nmap", "네이버지도", "잠시 후 50km 단속 구간입니다", null, null
        )!!
        assertEquals(50, s.speedLimitKmh)
        assertTrue(s.cameraText.contains("50km"))
        assertTrue(s.cameraText.contains("단속"))
    }

    // ── 차량 (티맵·카카오) ────────────────────────────────────────────────────

    @Test
    fun `티맵 알림에서 1_2km 좌회전과 한시간 넘는 남은 시간을 파싱한다`() {
        val s = ExternalNavNotificationParser.parse(
            "com.skt.tmap.ku",
            "T map",
            "1.2km 앞 좌회전",
            "만수로",
            "1.2km 앞 좌회전\n만수로\n도착 19:12 · 1시간 5분 · 24.5km"
        )!!
        assertEquals(MirrorNavSource.TMAP, s.source)
        assertEquals("left", s.maneuver)
        assertEquals(1200, s.distanceM)
        assertEquals("만수로", s.roadName)
        assertEquals("도착 19:12", s.etaText)
        assertEquals("남은 1시간 5분 · 24.5km", s.remainText)
    }

    @Test
    fun `카카오내비·카카오맵 알림에서 유턴·고속도로 진입·IC 출구를 파싱한다`() {
        val uturn = ExternalNavNotificationParser.parse(
            "com.locnall.KimGiSa", "카카오내비", "100m 앞 유턴", null, "100m 앞 유턴 · 만수사거리"
        )!!
        assertEquals(MirrorNavSource.KAKAO, uturn.source)
        assertEquals("uturn", uturn.maneuver)
        assertEquals(100, uturn.distanceM)
        assertEquals("만수사거리", uturn.roadName)

        val highway = ExternalNavNotificationParser.parse(
            "com.locnall.KimGiSa", "카카오내비", "800m 앞 고속도로 진입", null, "800m 앞 고속도로 진입 · 만수IC"
        )!!
        assertEquals("highway_enter", highway.maneuver)
        assertEquals(800, highway.distanceM)

        val exit = ExternalNavNotificationParser.parse(
            "net.daum.android.map", "카카오맵", "300m 앞 IC 출구", null, "300m 앞 IC 출구 · 만수IC"
        )!!
        assertEquals(MirrorNavSource.KAKAO, exit.source)
        assertEquals("ic_exit", exit.maneuver)
        assertEquals(300, exit.distanceM)
    }

    @Test
    fun `도착 시각이 시각 뒤에 오는 문구도 도착 HH_MM 으로 정규화한다`() {
        val s = ExternalNavNotificationParser.parse(
            "com.skt.tmap.ku", "T map", "300m 앞 우회전", null, "300m 앞 우회전 · 오후 7:12 도착 · 38분 · 24.5km"
        )!!
        assertEquals("도착 오후 7:12", s.etaText)
        assertEquals("남은 38분 · 24.5km", s.remainText)
    }

    // ── 대중교통 ─────────────────────────────────────────────────────────────

    @Test
    fun `버스 알림에서 노선·정류장·남은 정거장·하차를 파싱한다`() {
        val s = ExternalNavNotificationParser.parse(
            "com.nhn.android.nmap",
            "네이버지도",
            "72번 버스 · 시청앞 정류장 · 3정거장 후 하차",
            null,
            "72번 버스 · 시청앞 정류장 · 3정거장 후 하차"
        )!!
        assertEquals("transit", s.mode)
        assertEquals("72번", s.transitLine)
        assertEquals("시청앞 정류장", s.transitStop)
        assertEquals(3, s.transitStopsLeft)
        assertEquals("하차", s.transitAction)
        assertEquals("시청앞 정류장", s.roadName)
        assertTrue(s.transitText.contains("72번"))
        assertTrue(s.transitText.contains("시청앞 정류장"))
        assertTrue(s.transitText.contains("3정거장 후 하차"))
    }

    @Test
    fun `지하철 알림에서 호선·역·남은 정거장·환승을 파싱한다`() {
        val s = ExternalNavNotificationParser.parse(
            "com.skt.tmap.ku",
            "T map",
            "1호선 인천역 · 2정거장 남음 · 환승",
            null,
            "1호선 인천역 · 2정거장 남음 · 환승"
        )!!
        assertEquals("transit", s.mode)
        assertEquals("1호선", s.transitLine)
        assertEquals("인천역", s.transitStop)
        assertEquals(2, s.transitStopsLeft)
        assertEquals("환승", s.transitAction)
    }

    // ── 도보·자전거 ──────────────────────────────────────────────────────────

    @Test
    fun `도보 알림에서 거리·방향을 파싱한다`() {
        val s = ExternalNavNotificationParser.parse(
            "com.nhn.android.nmap",
            "네이버지도",
            "도보 240m · 우회전",
            null,
            "도보 240m · 우회전 · 인천광역시청까지"
        )!!
        assertEquals("walking", s.mode)
        assertEquals(240, s.distanceM)
        assertEquals("right", s.maneuver)
        assertEquals("인천광역시청", s.roadName)
        assertEquals("도보 240m · 우회전", s.walkText)
    }

    @Test
    fun `자전거 알림에서 거리·방향을 파싱한다`() {
        val s = ExternalNavNotificationParser.parse(
            "net.daum.android.map",
            "카카오맵",
            "자전거 500m · 직진",
            null,
            null
        )!!
        assertEquals("bicycle", s.mode)
        assertEquals(500, s.distanceM)
        assertEquals("straight", s.maneuver)
        assertEquals("자전거 500m · 직진", s.walkText)
    }

    // ── 내비 무관 알림은 null (기존 알림 미러링 경로 보존) ────────────────────

    @Test
    fun `내비게이션과 무관한 알림은 null 이라 기존 미러링 경로로 흘러간다`() {
        assertNull(
            ExternalNavNotificationParser.parse(
                "com.nhn.android.nmap", "네이버지도", "네이버지도 업데이트 안내", null, "새로운 기능을 만나 보세요"
            )
        )
        assertNull(ExternalNavNotificationParser.parse("com.nhn.android.nmap", "네이버지도", "", null, null))
        assertNull(ExternalNavNotificationParser.parse("com.kakao.talk", "카카오톡", "300m 앞 우회전", null, null))
        assertNull(ExternalNavNotificationParser.parse(null, "네이버지도", "300m 앞 우회전", null, null))
    }

    @Test
    fun `bigText 가 없으면 text 와 subText 만으로도 파싱한다`() {
        val s = ExternalNavNotificationParser.parse(
            packageName = "com.nhn.android.nmap",
            title = "네이버지도",
            text = "300m 앞 우회전",
            subText = "만수사거리",
            bigText = null
        )!!
        assertEquals("right", s.maneuver)
        assertEquals(300, s.distanceM)
        assertEquals("만수사거리", s.roadName)
    }
}
