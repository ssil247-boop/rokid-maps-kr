package com.rokid.hud.glasses

import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.4 안경 HUD 단위 테스트 — 순정 내비 알림 연동(mirror) HUD 정책·프로토콜 왕복·하위 호환.
 */
class V54GlassesTest {

    private fun baseState(mirror: Boolean = true) = StateMessage(
        latitude = 37.4563,
        longitude = 126.7052,
        bearing = 0f,
        speed = 56f / 3.6f,
        accuracy = 5f,
        speedLimitKmh = 50,
        distToNextStep = 300.0,
        overSpeed = true,
        travelMode = "driving",
        stateManeuver = "right",
        roadName = "만수사거리",
        mirrorMode = mirror,
        mirrorSource = "naver",
        mirrorEtaText = "도착 19:12",
        mirrorRemainText = "남은 38분 · 24.5km",
        mirrorLaneHint = "우회전 3·4차선 (보조 참고)",
        mirrorLaneCodes = "S,S,R,R",
        mirrorChipText = "단속 250m (50km/h)",
        mirrorChipKind = "camera_noti"
    )

    @Test
    fun `v5_4 연동 필드가 프로토콜을 왕복한다`() {
        val encoded = ProtocolCodec.encodeState(baseState())
        val decoded = ProtocolCodec.decode(encoded)
        assertTrue(decoded is ParsedMessage.State)
        val s = (decoded as ParsedMessage.State).msg
        assertTrue(s.mirrorMode)
        assertEquals("naver", s.mirrorSource)
        assertEquals("도착 19:12", s.mirrorEtaText)
        assertEquals("남은 38분 · 24.5km", s.mirrorRemainText)
        assertEquals("우회전 3·4차선 (보조 참고)", s.mirrorLaneHint)
        assertEquals("S,S,R,R", s.mirrorLaneCodes)
        assertEquals("단속 250m (50km/h)", s.mirrorChipText)
        assertEquals("camera_noti", s.mirrorChipKind)
        // 기존 필드도 그대로
        assertEquals(50, s.speedLimitKmh)
        assertEquals("right", s.stateManeuver)
        assertTrue(s.overSpeed)
    }

    @Test
    fun `연동 모드 OFF 와 구버전 JSON 은 하위 호환 기본값으로 해석한다`() {
        // v5.4 폰이 OFF 일 때 — 연동 필드를 싣지 않는다
        val offJson = ProtocolCodec.encodeState(baseState(mirror = false).copy(
            mirrorSource = "", mirrorEtaText = "", mirrorRemainText = "",
            mirrorLaneHint = "", mirrorLaneCodes = "", mirrorChipText = "", mirrorChipKind = ""
        ))
        assertFalse(offJson.contains("mirrorMode"))
        assertFalse(offJson.contains("mirrorSource"))
        val offState = ProtocolCodec.decode(offJson) as ParsedMessage.State
        assertFalse(offState.msg.mirrorMode)
        assertEquals("", offState.msg.mirrorSource)
        assertEquals("", offState.msg.mirrorLaneHint)
        // v5.3 이하 구버전 폰의 State JSON (v5.4 필드 없음)
        val oldJson = """{"t":"state","lat":37.4563,"lng":126.7052,"bearing":0.0,"speed":10.0,"accuracy":5.0,"spdLim":50}"""
        val old = ProtocolCodec.decode(oldJson) as ParsedMessage.State
        assertFalse(old.msg.mirrorMode)
        assertEquals("", old.msg.mirrorSource)
        assertEquals("", old.msg.mirrorEtaText)
        assertEquals("", old.msg.mirrorRemainText)
        assertEquals("", old.msg.mirrorLaneHint)
        assertEquals("", old.msg.mirrorLaneCodes)
        assertEquals("", old.msg.mirrorChipText)
        assertEquals("", old.msg.mirrorChipKind)
    }

    @Test
    fun `연동 HUD 상태 기본값은 꺼짐이고 copy 로 연동 필드를 채운다`() {
        val base = HudState()
        assertFalse(base.mirrorMode)
        assertEquals("", base.mirrorSource)
        val mirror = base.copy(
            mirrorMode = true, mirrorSource = "tmap", mirrorEtaText = "도착 19:12",
            mirrorRemainText = "남은 38분 · 24.5km", mirrorLaneHint = "우회전 → 우측 차선",
            mirrorLaneCodes = "S,S,S,R", mirrorChipText = "공사중 120m", mirrorChipKind = "construction"
        )
        assertTrue(mirror.mirrorMode)
        assertEquals("tmap", mirror.mirrorSource)
        assertEquals("공사중 120m", mirror.mirrorChipText)
        // 연동 HUD 는 하단 3분할 자리에 그려진다
        assertEquals(MapLayoutMode.BOTTOM_TRIPLE, mirror.layoutMode)
    }

    @Test
    fun `연동 출처·칩·방향 라벨을 한글로 바꾼다`() {
        assertEquals("네이버내비 알림", HudRenderPolicy.mirrorSourceLabel("naver"))
        assertEquals("티맵 알림", HudRenderPolicy.mirrorSourceLabel("tmap"))
        assertEquals("카카오내비 알림", HudRenderPolicy.mirrorSourceLabel("kakao"))
        assertEquals("순정 내비 알림", HudRenderPolicy.mirrorSourceLabel(""))
        assertEquals("순정 내비 알림 1순위", HudRenderPolicy.mirrorChipSourceLabel("camera_noti"))
        assertEquals("경찰청 단속 DB 보완", HudRenderPolicy.mirrorChipSourceLabel("camera_db"))
        assertEquals("도로 위험 알림", HudRenderPolicy.mirrorChipSourceLabel("construction"))
        assertTrue(HudRenderPolicy.mirrorChipShowsCameraIcon("camera_noti"))
        assertTrue(HudRenderPolicy.mirrorChipShowsCameraIcon("camera_db"))
        assertTrue(HudRenderPolicy.mirrorChipShowsCameraIcon("mobile"))
        assertFalse(HudRenderPolicy.mirrorChipShowsCameraIcon("construction"))
        assertTrue(HudRenderPolicy.mirrorChipShowsConstructionIcon("construction"))
        assertFalse(HudRenderPolicy.mirrorChipShowsConstructionIcon("camera_db"))
        assertEquals("우회전", HudRenderPolicy.mirrorManeuverLabel("right"))
        assertEquals("좌회전", HudRenderPolicy.mirrorManeuverLabel("left"))
        assertEquals("유턴", HudRenderPolicy.mirrorManeuverLabel("uturn"))
        assertEquals("직진", HudRenderPolicy.mirrorManeuverLabel("straight"))
        assertEquals("고속도로 진입", HudRenderPolicy.mirrorManeuverLabel("highway_enter"))
        assertEquals("IC 출구", HudRenderPolicy.mirrorManeuverLabel("ic_exit"))
        assertEquals("300m", HudRenderPolicy.mirrorDistanceText(300))
        assertEquals("1.2km", HudRenderPolicy.mirrorDistanceText(1200))
        assertEquals("", HudRenderPolicy.mirrorDistanceText(-1))
    }

    @Test
    fun `가운데 60퍼센트는 직진 중 완전 비움이고 회전 300m 이내에만 보조 차선을 띄운다`() {
        // 직진 — 힌트가 와도 그리지 않는다
        assertFalse(HudRenderPolicy.mirrorCenterLaneVisible(true, "straight", 120, "우회전 3·4차선 (보조 참고)"))
        assertTrue(HudRenderPolicy.mirrorCenterBlank(true, "straight", 120, "우회전 3·4차선 (보조 참고)"))
        // 우회전 300m 이내 — 표시
        assertTrue(HudRenderPolicy.mirrorCenterLaneVisible(true, "right", 300, "우회전 3·4차선 (보조 참고)"))
        assertTrue(HudRenderPolicy.mirrorCenterLaneVisible(true, "left", 150, "좌회전 → 좌측 차선"))
        assertTrue(HudRenderPolicy.mirrorCenterLaneVisible(true, "uturn", 80, "유턴 1차선 (보조 참고)"))
        assertFalse(HudRenderPolicy.mirrorCenterBlank(true, "right", 300, "우회전 3·4차선 (보조 참고)"))
        // 300m 밖 — 숨김
        assertFalse(HudRenderPolicy.mirrorCenterLaneVisible(true, "right", 301, "우회전 3·4차선 (보조 참고)"))
        // 힌트 없음(키 없음·실패·OFF) — 숨김
        assertFalse(HudRenderPolicy.mirrorCenterLaneVisible(true, "right", 200, ""))
        assertFalse(HudRenderPolicy.mirrorCenterLaneVisible(true, "right", 200, null))
        // 연동 모드 OFF — 기존 화면이므로 해당 없음
        assertFalse(HudRenderPolicy.mirrorCenterLaneVisible(false, "right", 200, "우회전 3·4차선 (보조 참고)"))
    }

    @Test
    fun `보조 차선 4칸 코드를 폰 코드·힌트 문구·방향 순으로 만든다`() {
        // 폰이 보낸 4칸 코드를 그대로 쓴다
        assertEquals(listOf("S", "S", "R", "R"),
            HudRenderPolicy.mirrorLaneCells("right", "S,S,R,R", "우회전 3·4차선 (보조 참고)"))
        // 코드가 없으면 힌트 문구의 차선 번호로 그린다
        assertEquals(listOf("S", "S", "R", "R"),
            HudRenderPolicy.mirrorLaneCells("right", "", "우회전 3·4차선 (보조 참고)"))
        assertEquals(listOf("L", "L", "S", "S"),
            HudRenderPolicy.mirrorLaneCells("left", "", "좌회전 1·2차선 (보조 참고)"))
        // 폴백 문구(`우회전 → 우측 차선`)는 기본 배치 — 우측 끝 1칸
        assertEquals(listOf("S", "S", "S", "R"),
            HudRenderPolicy.mirrorLaneCells("right", "", "우회전 → 우측 차선"))
        assertEquals(listOf("L", "S", "S", "S"),
            HudRenderPolicy.mirrorLaneCells("left", "", "좌회전 → 좌측 차선"))
        assertEquals(listOf("U", "S", "S", "S"),
            HudRenderPolicy.mirrorLaneCells("uturn", "", "유턴 → 좌측 차선"))
        // 항상 4칸
        for (m in listOf("left", "right", "uturn", "straight")) {
            assertEquals(4, HudRenderPolicy.mirrorLaneCells(m, "", "").size)
        }
    }

    @Test
    fun `연동 HUD 배치는 상단 2_3 를 가리지 않고 가운데 보조 차선은 하단 3분할 위에 들어간다`() {
        val w = 480f
        val h = 640f
        // 상단 칩·배터리는 상단 2/3 빈 영역 안
        val chip = HudRenderPolicy.mirrorChipRect(w, h)
        val bat = HudRenderPolicy.mirrorBatteryRect(w, h)
        assertTrue(chip[3] < h * 2f / 3f)
        assertTrue(bat[3] < h * 2f / 3f)
        assertTrue(bat[0] > w * 0.75f) // 상단 우측
        // 칩과 배터리는 좌우로 겹치지 않는다 (480 폭: 칩 90..390, 배터리 392..472)
        assertTrue(chip[2] <= bat[0] + 0.5f)
        // 보조 차선 영역은 칩 아래 ~ 하단 3분할 위
        val lane = HudRenderPolicy.mirrorLaneHintRect(w, h)
        assertTrue(lane[1] > chip[3])
        assertTrue(lane[3] < HudRenderPolicy.tripleBandTop(h))
        // 4칸은 영역 안에 다 들어온다
        val rects = (0 until 4).map { HudRenderPolicy.mirrorLaneCellRect(w, h, it) }
        for (r in rects) {
            assertTrue(r[0] >= lane[0] && r[2] <= lane[2])
            assertTrue(r[1] >= lane[1] && r[3] <= lane[3])
        }
        // 칸끼리 겹치지 않고 왼쪽 → 오른쪽 순서
        for (i in 0 until 3) assertTrue(rects[i][2] < rects[i + 1][0])
        // 하단 3분할 왼쪽·가운데·오른쪽 구역이 안 겹친다
        val zones = HudRenderPolicy.tripleZones(w, h)
        assertTrue(zones[0][2] <= zones[1][0] + 0.5f)
        assertTrue(zones[1][2] <= zones[2][0] + 0.5f)
        // 왼쪽 온라인 줄·제한속도 표지는 왼쪽 구역 안
        val zl = HudRenderPolicy.tripleLeftZone(w, h)
        val online = HudRenderPolicy.mirrorOnlineRect(w, h)
        val limit = HudRenderPolicy.mirrorLimitRect(w, h)
        assertTrue(online[0] >= zl[0] && online[2] <= zl[2] && online[3] <= zl[3])
        assertTrue(limit[0] >= zl[0] && limit[2] <= zl[2])
        // 오른쪽 도착 시각·남은 거리·나침반은 오른쪽 구역 안
        val zr = HudRenderPolicy.tripleRightZone(w, h)
        val eta = HudRenderPolicy.mirrorEtaRect(w, h)
        val remain = HudRenderPolicy.mirrorRemainRect(w, h)
        val compass = HudRenderPolicy.mirrorCompassCenter(w, h)
        assertTrue(eta[0] >= zr[0] && eta[2] <= zr[2] && eta[3] <= zr[3])
        assertTrue(remain[1] >= eta[3] && remain[3] <= zr[3])
        assertTrue(compass[1] + compass[2] * 2 < zr[3] + 20f)
        // 가운데 출처 줄은 가운데 구역 안
        val zc = HudRenderPolicy.tripleCenterZone(w, h)
        val src = HudRenderPolicy.mirrorSourceRect(w, h)
        assertTrue(src[0] >= zc[0] && src[2] <= zc[2] && src[3] <= zc[3])
    }
}
