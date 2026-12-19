package com.rokid.hud.glasses

import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.6 안경 HUD 단위 테스트 — 연동 모드 Heading-Up 미니맵 · 교차로/고속도로 분기 상세 박스 ·
 * 도착 후 자동 종료 배너/종료 신호 · 프로토콜 왕복 · 레이아웃 겹침 0건.
 */
class V56GlassesTest {

    private fun baseState() = StateMessage(
        latitude = 37.4563,
        longitude = 126.7052,
        bearing = 35f,
        speed = 50f / 3.6f,
        accuracy = 5f,
        speedLimitKmh = 50,
        distToNextStep = 300.0,
        travelMode = "driving",
        stateManeuver = "right",
        roadName = "만수사거리",
        mirrorMode = true,
        mirrorSource = "naver",
        mirrorEtaText = "도착 19:12",
        mirrorRemainText = "남은 38분 · 24.5km",
        mirrorLaneHint = "우회전 3·4차선 (보조 참고)",
        mirrorLaneCodes = "S,S,R,R",
        mirrorChipText = "단속 250m (50km/h)",
        mirrorChipKind = "camera_noti",
        mirrorMiniMap = true,
        mirrorBoxKind = "junction",
        mirrorBoxVariant = "right",
        mirrorBoxTitle = "만수사거리",
        mirrorBoxSubtitle = "우회전",
        mirrorBoxLaneHint = "우회전 3·4차선 (보조 참고)",
        mirrorBoxLaneCodes = "S,S,R,R",
        mirrorBoxDistM = 300
    )

    // ── 1. 프로토콜 왕복·하위 호환 ──────────────────────────────────────────

    @Test
    fun `v5_6 연동 미니맵·분기 박스·자동 종료 필드가 프로토콜을 왕복한다`() {
        val json = ProtocolCodec.encodeState(baseState().copy(
            mirrorBoxKind = "highway", mirrorBoxVariant = "highway_enter",
            mirrorBoxTitle = "경인고속도로 진입", mirrorBoxSubtitle = "서인천IC · 서울 방면",
            mirrorBoxLaneHint = "우측 진입로 합류", mirrorBoxLaneCodes = "S,S,S,R", mirrorBoxDistM = 600,
            autoExitText = "도착했습니다 — 5초 후 자동 종료 (취소 가능)", autoExitNow = false
        ))
        val s = (ProtocolCodec.decode(json) as ParsedMessage.State).msg
        assertTrue(s.mirrorMiniMap)
        assertEquals("highway", s.mirrorBoxKind)
        assertEquals("highway_enter", s.mirrorBoxVariant)
        assertEquals("경인고속도로 진입", s.mirrorBoxTitle)
        assertEquals("서인천IC · 서울 방면", s.mirrorBoxSubtitle)
        assertEquals("우측 진입로 합류", s.mirrorBoxLaneHint)
        assertEquals("S,S,S,R", s.mirrorBoxLaneCodes)
        assertEquals(600, s.mirrorBoxDistM)
        assertEquals("도착했습니다 — 5초 후 자동 종료 (취소 가능)", s.autoExitText)
        assertFalse(s.autoExitNow)
        // 미니맵 OFF 는 false 일 때만 싣는다
        val offJson = ProtocolCodec.encodeState(baseState().copy(mirrorMiniMap = false))
        assertTrue(offJson.contains("\"mmap\":false"))
        assertFalse((ProtocolCodec.decode(offJson) as ParsedMessage.State).msg.mirrorMiniMap)
        // 종료 신호
        val exitJson = ProtocolCodec.encodeState(baseState().copy(autoExitNow = true))
        assertTrue(exitJson.contains("\"axX\":true"))
        assertTrue((ProtocolCodec.decode(exitJson) as ParsedMessage.State).msg.autoExitNow)
    }

    @Test
    fun `구버전 JSON 은 v5_6 기본값(미니맵 ON·박스 없음·자동 종료 없음)으로 해석한다`() {
        val old = ProtocolCodec.decode(
            """{"t":"state","lat":37.4563,"lng":126.7052,"bearing":0.0,"speed":10.0,"accuracy":5.0,"mirrorMode":true}"""
        ) as ParsedMessage.State
        assertTrue(old.msg.mirrorMiniMap)
        assertEquals("", old.msg.mirrorBoxKind)
        assertEquals("", old.msg.mirrorBoxVariant)
        assertEquals("", old.msg.mirrorBoxTitle)
        assertEquals("", old.msg.mirrorBoxSubtitle)
        assertEquals("", old.msg.mirrorBoxLaneHint)
        assertEquals("", old.msg.mirrorBoxLaneCodes)
        assertEquals(-1, old.msg.mirrorBoxDistM)
        assertEquals("", old.msg.autoExitText)
        assertFalse(old.msg.autoExitNow)
    }

    @Test
    fun `HudState 기본값과 copy`() {
        val base = HudState()
        assertTrue(base.mirrorMiniMap)
        assertEquals("", base.mirrorBoxKind)
        assertEquals(-1, base.mirrorBoxDistM)
        assertEquals("", base.autoExitText)
        assertFalse(base.autoExitNow)
        val s = base.copy(mirrorMode = true, mirrorBoxKind = "highway", mirrorBoxDistM = 600,
            autoExitText = "도착했습니다 — 5초 후 자동 종료 (취소 가능)")
        assertTrue(s.mirrorMiniMap)
        assertEquals("highway", s.mirrorBoxKind)
        assertEquals(600, s.mirrorBoxDistM)
        assertTrue(s.autoExitText.startsWith("도착했습니다"))
    }

    // ── 2. 정책 함수 ────────────────────────────────────────────────────────

    @Test
    fun `미니맵은 연동 ON 과 미니맵 스위치 ON 일 때만 오른쪽에 그린다`() {
        assertTrue(HudRenderPolicy.mirrorMiniMapVisible(true, true))
        assertFalse(HudRenderPolicy.mirrorMiniMapVisible(true, false))
        assertFalse(HudRenderPolicy.mirrorMiniMapVisible(false, true))
        assertFalse(HudRenderPolicy.mirrorMiniMapVisible(false, false))
    }

    @Test
    fun `가운데 작은 줄은 도착 시각과 남은 시간을 도착 19시 12분 38분 형식으로 합친다`() {
        assertEquals("도착 19:12 · 38분",
            HudRenderPolicy.mirrorCenterEtaLine("도착 19:12", "남은 38분 · 24.5km"))
        assertEquals("도착 19:12 · 1시간 20분",
            HudRenderPolicy.mirrorCenterEtaLine("도착 19:12", "남은 1시간 20분 · 88km"))
        assertEquals("도착 19:12", HudRenderPolicy.mirrorCenterEtaLine("도착 19:12", ""))
        assertEquals("38분", HudRenderPolicy.mirrorCenterEtaLine("", "남은 38분 · 24.5km"))
        assertEquals("", HudRenderPolicy.mirrorCenterEtaLine("", ""))
        assertEquals("", HudRenderPolicy.mirrorCenterEtaLine(null, null))
    }

    @Test
    fun `분기 박스는 교차로 300m 이내 고속도로 1km 이내에서만 보인다`() {
        assertTrue(HudRenderPolicy.mirrorJunctionBoxVisible(true, "junction", 300))
        assertTrue(HudRenderPolicy.mirrorJunctionBoxVisible(true, "junction", 0))
        assertFalse(HudRenderPolicy.mirrorJunctionBoxVisible(true, "junction", 301))
        assertTrue(HudRenderPolicy.mirrorJunctionBoxVisible(true, "highway", 1000))
        assertFalse(HudRenderPolicy.mirrorJunctionBoxVisible(true, "highway", 1001))
        assertFalse(HudRenderPolicy.mirrorJunctionBoxVisible(true, "", 100))
        assertFalse(HudRenderPolicy.mirrorJunctionBoxVisible(true, null, 100))
        assertFalse(HudRenderPolicy.mirrorJunctionBoxVisible(true, "junction", -1))
        // 연동 OFF 면 항상 숨김
        assertFalse(HudRenderPolicy.mirrorJunctionBoxVisible(false, "junction", 100))
        assertFalse(HudRenderPolicy.mirrorJunctionBoxVisible(false, "highway", 500))
    }

    @Test
    fun `모식도 종류 정규화와 4칸 코드`() {
        for (v in listOf("left", "right", "uturn", "highway_enter", "ic_exit", "jc", "fork", "toll")) {
            assertEquals(v, HudRenderPolicy.mirrorJunctionBoxVariant(v))
        }
        assertEquals("right", HudRenderPolicy.mirrorJunctionBoxVariant(" RIGHT "))
        assertEquals("straight", HudRenderPolicy.mirrorJunctionBoxVariant("bogus"))
        assertEquals("straight", HudRenderPolicy.mirrorJunctionBoxVariant(null))
        assertEquals(listOf("S", "S", "R", "R"), HudRenderPolicy.mirrorBoxLaneCells("S,S,R,R"))
        assertEquals(listOf("L", "L", "S", "S"), HudRenderPolicy.mirrorBoxLaneCells("L,L"))
        assertEquals(listOf("S", "S", "S", "S"), HudRenderPolicy.mirrorBoxLaneCells(""))
        assertEquals(listOf("S", "S", "S", "S"), HudRenderPolicy.mirrorBoxLaneCells(null))
        assertEquals(4, HudRenderPolicy.mirrorBoxLaneCells("S,S,R,R,R").size)
    }

    // ── 3. 레이아웃·겹침 0건 ────────────────────────────────────────────────

    private fun inside(inner: FloatArray, outer: FloatArray): Boolean =
        inner[0] >= outer[0] - 0.01f && inner[1] >= outer[1] - 0.01f &&
            inner[2] <= outer[2] + 0.01f && inner[3] <= outer[3] + 0.01f

    private fun overlaps(a: FloatArray, b: FloatArray): Boolean =
        a[0] < b[2] && a[2] > b[0] && a[1] < b[3] && a[3] > b[1]

    @Test
    fun `분기 박스는 가운데 60퍼센트 안의 작은 카드이고 내부 요소가 겹치지 않는다`() {
        val w = 480f; val h = 640f
        val box = HudRenderPolicy.mirrorJunctionBoxRect(w, h)
        // 화면 안 + 상단 2/3(하단 3분할 위) + 상단 칩·배터리보다 아래
        assertTrue(box[0] >= 0f && box[2] <= w)
        assertTrue(box[1] > 60f)
        assertTrue(box[3] <= HudRenderPolicy.tripleBandTop(h) - 10f)
        assertTrue("작은 카드", box[2] - box[0] <= 370f && box[3] - box[1] <= 220f)
        val chip = HudRenderPolicy.mirrorChipRect(w, h)
        val bat = HudRenderPolicy.mirrorBatteryRect(w, h)
        assertFalse(overlaps(box, chip))
        assertFalse(overlaps(box, bat))
        // 내부 요소 전부 박스 안
        val title = HudRenderPolicy.mirrorBoxTitleRect(w, h)
        val dist = HudRenderPolicy.mirrorBoxDistRect(w, h)
        val sub = HudRenderPolicy.mirrorBoxSubtitleRect(w, h)
        val diagram = HudRenderPolicy.mirrorBoxDiagramRect(w, h)
        val laneArea = HudRenderPolicy.mirrorBoxLaneAreaRect(w, h)
        val laneLabel = HudRenderPolicy.mirrorBoxLaneLabelRect(w, h)
        for (r in listOf(title, dist, sub, diagram, laneArea, laneLabel)) assertTrue(inside(r, box))
        // 제목·거리 배지·보조 줄은 서로 겹치지 않는다
        assertFalse(overlaps(title, dist))
        assertFalse(overlaps(title, sub))
        assertFalse(overlaps(dist, sub))
        // 모식도(왼쪽)와 차선 4칸 영역(오른쪽) 분리
        assertTrue(diagram[2] <= laneArea[0])
        // 4칸은 차선 영역 안에서 겹치지 않고 왼→오 순서
        val cells = (0 until HudRenderPolicy.MIRROR_BOX_LANE_CELLS).map { HudRenderPolicy.mirrorBoxLaneCellRect(w, h, it) }
        for (c in cells) assertTrue(inside(c, laneArea))
        for (i in 0 until cells.size - 1) assertTrue(cells[i][2] < cells[i + 1][0])
        // 차선 안내 문구 줄은 모식도·4칸 아래
        assertTrue(laneLabel[1] >= diagram[3] && laneLabel[1] >= laneArea[3])
        // 보조 줄·제목은 모식도 위
        assertTrue(sub[3] <= diagram[1])
    }

    @Test
    fun `연동 HUD 오른쪽 Heading-Up 미니맵은 오른쪽 구역 안에 들어간다`() {
        val w = 480f; val h = 640f
        val r = HudRenderPolicy.mirrorMiniMapRect(w, h)
        val zr = HudRenderPolicy.tripleRightZone(w, h)
        assertTrue(inside(r, zr))
        // v3.0 초미니 지도와 같은 사각형·데이터 파이프라인
        val tripleMap = HudRenderPolicy.tripleMapRect(w, h)
        assertEquals(tripleMap[0], r[0], 0.01f)
        assertEquals(tripleMap[1], r[1], 0.01f)
        assertEquals(tripleMap[2], r[2], 0.01f)
        assertEquals(tripleMap[3], r[3], 0.01f)
        // 나침반 N 은 지도 오른쪽 위 모서리 안
        val cc = HudRenderPolicy.mirrorMiniMapCompassCenter(w, h)
        val radius = cc[2]
        assertTrue(cc[0] - radius >= r[0] && cc[0] + radius <= r[2])
        assertTrue(cc[1] - radius >= r[1] && cc[1] + radius <= r[3])
        // 지도는 오른쪽 구역의 대부분을 차지(작아지지 않음)
        assertTrue(r[2] - r[0] > 120f && r[3] - r[1] > 150f)
    }

    @Test
    fun `가운데 도착·남은 시간 줄과 출처 줄은 가운데 구역 안에서 겹치지 않는다`() {
        val w = 480f; val h = 640f
        val zc = HudRenderPolicy.tripleCenterZone(w, h)
        val road = HudRenderPolicy.tripleRoadRect(w, h)
        val eta = HudRenderPolicy.mirrorCenterEtaRect(w, h)
        val src = HudRenderPolicy.mirrorSourceRect(w, h)
        assertTrue(inside(eta, zc))
        assertTrue(inside(src, zc))
        assertTrue(eta[1] >= road[3])
        assertTrue(src[1] >= eta[3])
        assertTrue(src[3] <= HudRenderPolicy.tripleBandBottom(h))
        // v5.4 오른쪽 도착 시각·나침반 자리는 그대로 (미니맵 OFF 폴백)
        val zr = HudRenderPolicy.tripleRightZone(w, h)
        assertTrue(inside(HudRenderPolicy.mirrorEtaRect(w, h), zr))
        assertTrue(inside(HudRenderPolicy.mirrorRemainRect(w, h), zr))
        assertEquals(15f, HudRenderPolicy.mirrorCompassCenter(w, h)[2], 0.01f)
    }

    @Test
    fun `자동 종료 배너는 상단 칩 아래·분기 박스 위에 자리한다`() {
        val w = 480f; val h = 640f
        val banner = HudRenderPolicy.autoExitBannerRect(w, h)
        val box = HudRenderPolicy.mirrorJunctionBoxRect(w, h)
        val chip = HudRenderPolicy.mirrorChipRect(w, h)
        assertTrue(banner[0] >= 0f && banner[2] <= w)
        assertTrue(banner[3] <= HudRenderPolicy.tripleBandTop(h))
        // 칩·보조 라벨(약 y=60) 아래, 분기 박스 위 — 겹침 0
        assertTrue(banner[1] > 70f)
        assertFalse(overlaps(banner, chip))
        assertFalse(overlaps(banner, box))
        assertTrue(banner[2] - banner[0] >= 300f)
    }
}
