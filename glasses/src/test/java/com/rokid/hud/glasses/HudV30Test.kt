package com.rokid.hud.glasses

import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * v3.0 **하단 3분할 AR HUD** 단위 테스트 — 레퍼런스 사진 구도(상단 2/3 완전 비움 + 하단 1/3 3열).
 *
 *  - 좌표: 구역 3열(왼쪽 속도·도착 / 가운데 차선·회전·도로명 / 오른쪽 초미니 지도), 겹침 0건, 상단 2/3 비움
 *  - 왼쪽: 원형 속도 아크 게이지·원형 제한속도 표지·과속 점멸·도착 예정 시각(etaMinutes)
 *  - 가운데: 차선 화살표 열(활성 밝고 굵게 ↔ 비활성 연하고 얇게)·회전+거리·도로/진입 안내명·배지
 *  - 오른쪽: 초미니 지도(건물 없음·경로선·단속카메라 점·신호 점)
 *  - 기본 모드 = 하단 3분할, 안경 터치 순환에 기존 전체 모드 유지, 안내 종료 후 하단 모드 유지(v2.28)
 */
class HudV30Test {

    private val w = 480f
    private val h = 640f
    private val kst: TimeZone = TimeZone.getTimeZone("Asia/Seoul")

    private fun luminance(argb: Int): Double {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    // ── 1. 구도·좌표: 상단 2/3 비움 + 하단 1/3 3분할, 겹침 0건 ───────────────

    @Test
    fun `기본 표시 모드는 하단 3분할 AR HUD 다`() {
        assertEquals(MapLayoutMode.BOTTOM_TRIPLE, HudState().layoutMode)
        assertTrue(HudRenderPolicy.isBottomMode(MapLayoutMode.BOTTOM_TRIPLE))
        assertEquals(
            MapLayoutMode.BOTTOM_TRIPLE,
            HudRenderPolicy.layoutModeWhileIdle(MapLayoutMode.BOTTOM_TRIPLE)
        )
    }

    @Test
    fun `기존 전체 모드 토글은 유지된다 - 3분할에서 한 번 누르면 전체, 다시 순환`() {
        var s = HudState()
        assertEquals(MapLayoutMode.BOTTOM_TRIPLE, s.layoutMode)
        s = s.toggleLayout()
        assertEquals("3분할 → 전체", MapLayoutMode.FULL_SCREEN, s.layoutMode)
        s = s.toggleLayout()
        assertEquals(MapLayoutMode.SMALL_CORNER, s.layoutMode)
        s = s.toggleLayout()
        assertEquals(MapLayoutMode.SUMMARY, s.layoutMode)
        s = s.toggleLayout()
        assertEquals("요약 → 3분할", MapLayoutMode.BOTTOM_TRIPLE, s.layoutMode)
        // v2.28 호환: 옛 하단 모드(스트립·스플릿)는 그대로 전체로
        assertEquals(MapLayoutMode.FULL_SCREEN, HudState(layoutMode = MapLayoutMode.MINI_BOTTOM).toggleLayout().layoutMode)
        assertEquals(MapLayoutMode.FULL_SCREEN, HudState(layoutMode = MapLayoutMode.MINI_SPLIT).toggleLayout().layoutMode)
    }

    @Test
    fun `상단 2분의 1은 완전히 비운다 - 모든 요소가 하단 1분의 1 안에 있다`() {
        for ((sw, sh) in listOf(480f to 640f, 640f to 480f, 480f to 480f)) {
            val top = HudRenderPolicy.tripleBandTop(sh)
            assertEquals(sh * 2f / 3f, top, 0.01f)
            for (laneCount in listOf(0, 4, 5)) {
                assertTrue("$sw x $sh lane=$laneCount", HudRenderPolicy.tripleKeepsTopTwoThirdsEmpty(sw, sh, laneCount))
            }
            // 상태줄(1줄)도 맨 아래 16px 안
            val st = HudRenderPolicy.tripleStatusRect(sw, sh)
            assertEquals(sh, st[3], 0.01f)
            assertEquals(16f, st[3] - st[1], 0.01f)
            assertTrue(st[1] >= top)
        }
    }

    @Test
    fun `하단 3분할 요소끼리 겹침 0건이고 모두 화면 안에 들어온다`() {
        for ((sw, sh) in listOf(480f to 640f, 640f to 480f, 480f to 480f)) {
            for (laneCount in listOf(0, 1, 4, 5)) {
                assertTrue(
                    "${sw}x$sh lane=$laneCount 에 겹침",
                    HudRenderPolicy.tripleHasNoOverlap(sw, sh, laneCount)
                )
            }
        }
    }

    @Test
    fun `3열 구역은 화면 폭을 빈틈없이 나누고 서로 겹치지 않는다`() {
        val zones = HudRenderPolicy.tripleZones(w, h)
        assertEquals(3, zones.size)
        assertEquals(0f, zones[0][0], 0.01f)
        assertEquals(w, zones[2][2], 0.01f)
        for (i in zones.indices) {
            assertEquals(HudRenderPolicy.tripleBandTop(h), zones[i][1], 0.01f)
            assertEquals(HudRenderPolicy.tripleBandBottom(h), zones[i][3], 0.01f)
            assertTrue("구역 $i 폭", zones[i][2] - zones[i][0] > 100f)
            if (i > 0) assertEquals("구역 $i 은 앞 구역과 맞닿는다", zones[i - 1][2], zones[i][0], 0.01f)
        }
        // 가운데 구역이 가장 넓다(차선 화살표·회전 거리·도로명)
        assertTrue(zones[1][2] - zones[1][0] > zones[0][2] - zones[0][0])
    }

    // ── 2. 왼쪽: 속도 아크 게이지·원형 제한속도 표지·도착 예정 시각 ──────────

    @Test
    fun `속도 게이지와 제한속도 표지는 왼쪽 구역 안에 있고 서로 겹치지 않는다`() {
        val left = HudRenderPolicy.tripleLeftZone(w, h)
        val g = HudRenderPolicy.tripleGaugeRect(w, h)
        val l = HudRenderPolicy.tripleLimitRect(w, h)
        val eta = HudRenderPolicy.tripleEtaRect(w, h)
        for (r in listOf(g, l, eta)) {
            assertTrue("왼쪽 안", r[0] >= left[0] - 0.01f && r[2] <= left[2] + 0.01f)
            assertTrue("띠 안", r[1] >= left[1] - 0.01f && r[3] <= left[3] + 0.01f)
        }
        assertEquals(HudRenderPolicy.TRIPLE_GAUGE_DIAMETER, g[2] - g[0], 0.01f)
        assertEquals(HudRenderPolicy.TRIPLE_LIMIT_DIAMETER, l[2] - l[0], 0.01f)
        assertFalse(HudRenderPolicy.rectsIntersect(g, l))
        assertFalse("게이지와 도착 시각 줄", HudRenderPolicy.rectsIntersect(g, eta))
        assertTrue("도착 시각 줄은 게이지 아래", eta[1] >= g[3])
        // 제한속도 표지는 왼쪽 구역 오른쪽 위
        assertTrue(l[0] > g[2])
        assertEquals(left[2] - HudRenderPolicy.TRIPLE_LIMIT_MARGIN, l[2], 0.01f)
        assertEquals(left[1] + HudRenderPolicy.TRIPLE_LIMIT_MARGIN, l[1], 0.01f)
    }

    @Test
    fun `속도 아크는 제한속도의 125퍼센트에서 꽉 차고 과속이면 최대다`() {
        assertEquals(0f, HudRenderPolicy.tripleGaugeSweepDeg(0f, 50), 0.01f)
        // 제한 50 → 62.5km/h 에서 270°. 50km/h 면 216°
        assertEquals(216f, HudRenderPolicy.tripleGaugeSweepDeg(50f, 50), 0.01f)
        assertEquals(HudRenderPolicy.TRIPLE_GAUGE_SWEEP_MAX_DEG, HudRenderPolicy.tripleGaugeSweepDeg(68f, 50), 0.01f)
        assertEquals(HudRenderPolicy.TRIPLE_GAUGE_SWEEP_MAX_DEG, HudRenderPolicy.tripleGaugeSweepDeg(200f, 50), 0.01f)
        // 제한속도를 모르면 120km/h 기준
        assertEquals(135f, HudRenderPolicy.tripleGaugeSweepDeg(60f, -1), 0.01f)
        assertEquals(HudRenderPolicy.TRIPLE_GAUGE_SWEEP_MAX_DEG, HudRenderPolicy.tripleGaugeSweepDeg(500f, -1), 0.01f)
        assertTrue(HudRenderPolicy.TRIPLE_GAUGE_SWEEP_MAX_DEG <= 270f)
    }

    @Test
    fun `과속이면 게이지와 제한속도 표지가 진함과 보통을 번갈아 점멸한다`() {
        val period = HudRenderPolicy.SPEED_BLINK_PERIOD_MS
        // 과속이 아니면 항상 밝음
        assertTrue(HudRenderPolicy.tripleGaugeBright(false, 0L))
        assertTrue(HudRenderPolicy.tripleGaugeBright(false, period))
        // 과속이면 진함 ↔ 보통
        assertTrue(HudRenderPolicy.tripleGaugeBright(true, 0L))
        assertFalse(HudRenderPolicy.tripleGaugeBright(true, period))
        assertTrue(HudRenderPolicy.tripleGaugeBright(true, period * 2))
        // 강조 순간은 더 굵다
        assertTrue(HudRenderPolicy.TRIPLE_GAUGE_STROKE_BOLD > HudRenderPolicy.TRIPLE_GAUGE_STROKE)
        assertTrue(HudRenderPolicy.TRIPLE_LIMIT_STROKE_BOLD > HudRenderPolicy.TRIPLE_LIMIT_STROKE)
    }

    @Test
    fun `도착 예정 시각은 지금 시각 더하기 남은 분이다 - 예시 사진 20시 22분 + 34분 = 20시 56분`() {
        val cal = Calendar.getInstance(kst).apply {
            set(2026, Calendar.DECEMBER, 18, 20, 22, 0)
            set(Calendar.MILLISECOND, 0)
        }
        assertEquals("20:56", HudRenderPolicy.tripleArrivalClock(cal.timeInMillis, 34, kst))
        assertEquals("20:22", HudRenderPolicy.tripleArrivalClock(cal.timeInMillis, 0, kst))
        // 한 자리 분은 두 자리로 채운다 (20:00 + 5분 = 20:05)
        val cal2 = Calendar.getInstance(kst).apply {
            set(2026, Calendar.DECEMBER, 18, 20, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        assertEquals("20:05", HudRenderPolicy.tripleArrivalClock(cal2.timeInMillis, 5, kst))
    }

    @Test
    fun `도착 예정 시각은 자정을 넘기면 날짜가 넘어가 시각만 표시한다`() {
        val cal = Calendar.getInstance(kst).apply {
            set(2026, Calendar.DECEMBER, 18, 23, 50, 0)
            set(Calendar.MILLISECOND, 0)
        }
        assertEquals("00:10", HudRenderPolicy.tripleArrivalClock(cal.timeInMillis, 20, kst))
        assertEquals("23:59", HudRenderPolicy.tripleArrivalClock(cal.timeInMillis, 9, kst))
    }

    @Test
    fun `남은 시간을 모르면 도착 시각은 점선으로 둔다`() {
        assertEquals("--:--", HudRenderPolicy.tripleArrivalClock(1_700_000_000_000L, -1, kst))
        assertEquals("--:--", HudRenderPolicy.tripleArrivalClock(1_700_000_000_000L, -42, kst))
        assertEquals(-1, HudState().etaMinutes)
    }

    // ── 3. 가운데: 차선 화살표 열·회전+거리·도로/진입 안내명·배지 ───────────

    @Test
    fun `차선 화살표는 활성 차선이 밝고 굵고 비활성 차선은 연하고 얇다`() {
        // 활성: L·R·U·S, 비활성: `-` · 빈 값
        assertTrue(HudRenderPolicy.tripleLaneActive("L"))
        assertTrue(HudRenderPolicy.tripleLaneActive("r"))
        assertTrue(HudRenderPolicy.tripleLaneActive("U"))
        assertTrue(HudRenderPolicy.tripleLaneActive("S"))
        assertFalse(HudRenderPolicy.tripleLaneActive("-"))
        assertFalse(HudRenderPolicy.tripleLaneActive(""))
        assertFalse(HudRenderPolicy.tripleLaneActive(null))
        // 비활성 칸(`-`)에도 직진 화살표(↑)를 그린다 — 사진의 `↑ ↑ ↱`
        assertEquals("S", HudRenderPolicy.tripleLaneShape("-"))
        assertEquals("S", HudRenderPolicy.tripleLaneShape(""))
        assertEquals("L", HudRenderPolicy.tripleLaneShape("L"))
        assertEquals("R", HudRenderPolicy.tripleLaneShape("R"))
        assertEquals("U", HudRenderPolicy.tripleLaneShape("U"))
        // 명암: 활성 #00FF66 이 비활성 #2A7A45 보다 확실히 밝다(단색 OLED 에서도 구분)
        assertEquals(0xFF00FF66.toInt(), HudRenderPolicy.TRIPLE_LANE_ACTIVE_COLOR)
        assertEquals(0xFF2A7A45.toInt(), HudRenderPolicy.TRIPLE_LANE_INACTIVE_COLOR)
        val activeLum = luminance(HudRenderPolicy.TRIPLE_LANE_ACTIVE_COLOR)
        val inactiveLum = luminance(HudRenderPolicy.TRIPLE_LANE_INACTIVE_COLOR)
        assertTrue("활성 휘도 $activeLum > 비활성 $inactiveLum × 1.5", activeLum > inactiveLum * 1.5)
        assertTrue(HudRenderPolicy.TRIPLE_LANE_ACTIVE_STROKE > HudRenderPolicy.TRIPLE_LANE_INACTIVE_STROKE * 1.8f)
    }

    @Test
    fun `차선 코드 문자열을 칸 목록으로 읽고 최대 5칸으로 자른다`() {
        assertEquals(listOf("L", "L", "-", "-"), HudRenderPolicy.tripleLaneCodes("L,L,-,-"))
        assertEquals(listOf("R"), HudRenderPolicy.tripleLaneCodes(" R "))
        assertEquals(listOf("L", "L", "S", "S", "S"), HudRenderPolicy.tripleLaneCodes("L,L,S,S,S,S"))
        assertEquals(emptyList<String>(), HudRenderPolicy.tripleLaneCodes(""))
        assertEquals(emptyList<String>(), HudRenderPolicy.tripleLaneCodes(null))
        assertEquals(HudRenderPolicy.TRIPLE_LANE_MAX, HudRenderPolicy.tripleLaneCodes("S,S,S,S,S,S,S").size)
    }

    @Test
    fun `차선 화살표 열은 가운데 구역 맨 위에서 가로 가운데 정렬된다`() {
        val cz = HudRenderPolicy.tripleCenterZone(w, h)
        val cx = (cz[0] + cz[2]) / 2f
        for (n in 1..5) {
            val row = HudRenderPolicy.tripleLaneRowRect(w, h, n)
            assertEquals("${n}칸 가로 가운데", cx, (row[0] + row[2]) / 2f, 0.01f)
            assertTrue(row[0] >= cz[0] && row[2] <= cz[2])
            assertEquals(cz[1] + HudRenderPolicy.TRIPLE_LANE_TOP, row[1], 0.01f)
            assertEquals(n * HudRenderPolicy.TRIPLE_LANE_CELL_W, row[2] - row[0], 0.01f)
            // 칸들은 서로 겹치지 않는다
            for (i in 1 until n) {
                val prev = HudRenderPolicy.tripleLaneCellRect(row, i - 1)
                val cur = HudRenderPolicy.tripleLaneCellRect(row, i)
                assertEquals(prev[2], cur[0], 0.01f)
            }
        }
        // 사진의 3칸(↑ ↑ ↱)은 가운데 구역 안에 넉넉히 들어온다
        val row3 = HudRenderPolicy.tripleLaneRowRect(w, h, 3)
        assertTrue(row3[2] - row3[0] <= cz[2] - cz[0])
        assertEquals(3 * HudRenderPolicy.TRIPLE_LANE_CELL_W, row3[2] - row3[0], 0.01f)
    }

    @Test
    fun `회전과 거리 줄은 차선 줄 아래, 도로명은 그 아래, 배지는 맨 아래에 온다`() {
        val cz = HudRenderPolicy.tripleCenterZone(w, h)
        val lane = HudRenderPolicy.tripleLaneRowRect(w, h, 4)
        val man = HudRenderPolicy.tripleManeuverRect(w, h)
        val road = HudRenderPolicy.tripleRoadRect(w, h)
        val badge = HudRenderPolicy.tripleBadgeRect(w, h)
        assertTrue("차선 < 회전", lane[3] <= man[1])
        assertTrue("회전 < 도로명", man[3] <= road[1])
        assertTrue("도로명 < 배지", road[3] <= badge[1])
        for (r in listOf(lane, man, road, badge)) {
            assertTrue(r[0] >= cz[0] - 0.01f && r[2] <= cz[2] + 0.01f)
            assertTrue(r[3] <= cz[3] + 0.01f)
        }
        // 회전 아이콘과 거리 글자가 크게 들어갈 만한 높이
        assertTrue(man[3] - man[1] >= HudRenderPolicy.TRIPLE_MANEUVER_ICON)
        assertTrue(HudRenderPolicy.TRIPLE_DIST_TEXT_SIZE >= 28f)
        assertTrue(road[3] - road[1] >= HudRenderPolicy.TRIPLE_ROAD_TEXT_SIZE)
    }

    @Test
    fun `도로·진입 안내명은 지하차도·진입 배지·안내문장·도로명 순으로 고른다`() {
        // 지하차도 진입 — 이름이 있으면 `문학지하차도 진입`
        assertEquals(
            "문학지하차도 진입",
            HudRenderPolicy.tripleRoadLabel("좌회전", "인주대로", "enter", "문학지하차도", "")
        )
        // 지하차도 옆길
        assertEquals(
            "지하차도 우측 옆길",
            HudRenderPolicy.tripleRoadLabel("직진", "", "side", "", "")
        )
        // 일반도로 — 지금 안내 문장 (예: 원이시루 터널 진입)
        assertEquals(
            "원이시루 터널 진입",
            HudRenderPolicy.tripleRoadLabel("원이시루 터널 진입", "서인천로", "", "", "")
        )
        // 고속도로 진입 배지
        assertEquals(
            "고속도로 진입",
            HudRenderPolicy.tripleRoadLabel("직진", "경인고속도로", "", "", "enter")
        )
        // 안내 문장이 없으면 도로명 (예: 서인천IC)
        assertEquals(
            "서인천IC",
            HudRenderPolicy.tripleRoadLabel("  ", "서인천IC", "", "", "")
        )
        assertEquals("", HudRenderPolicy.tripleRoadLabel("", "", "", "", ""))
        assertEquals("", HudRenderPolicy.tripleRoadLabel(null, null, null, null, null))
    }

    @Test
    fun `배지는 고속도로일 때와 진입 주의일 때만 띄운다`() {
        assertEquals(
            listOf("고속도로 경부", "진입 주의"),
            HudRenderPolicy.tripleBadges("highway", "경부고속도로", "caution")
        )
        assertEquals(listOf("고속도로"), HudRenderPolicy.tripleBadges("highway", "", ""))
        assertEquals(listOf("진입 주의"), HudRenderPolicy.tripleBadges("general", "인주대로", "caution"))
        assertEquals(emptyList<String>(), HudRenderPolicy.tripleBadges("general", "인주대로", ""))
        assertEquals(emptyList<String>(), HudRenderPolicy.tripleBadges("", "", null))
    }

    @Test
    fun `배지 상자들은 배지 줄 안에 차례로 놓이고 겹치지 않는다`() {
        val row = HudRenderPolicy.tripleBadgeRect(w, h)
        // v0.73: 가운데 32% 폭(145px)에 두 개의 짧은 배지가 나란히 들어간다
        val badges = listOf("고속도로", "진입 주의")
        val rects = HudRenderPolicy.tripleBadgeRects(w, h, badges)
        assertEquals(2, rects.size)
        for (i in rects.indices) {
            val r = rects[i]
            assertTrue(r[0] >= row[0] - 0.01f && r[2] <= row[2] + 0.01f)
            assertEquals(row[1], r[1], 0.01f)
            assertEquals(row[3], r[3], 0.01f)
            if (i > 0) assertTrue(r[0] >= rects[i - 1][2] + 0.01f)
        }
        // 줄 폭을 넘는 긴 배지는 그리지 않는다(겹침 0)
        val long = "! 과속 ! 68km/h / 제한 50km/h 아주 긴 경고 문장입니다"
        assertTrue(HudRenderPolicy.tripleBadgeRects(w, h, listOf(long)).isEmpty())
        // 짧은 배지 하나는 들어간다
        assertEquals(1, HudRenderPolicy.tripleBadgeRects(w, h, listOf("진입 주의")).size)
        // 빈 배지는 건너뛴다
        assertEquals(1, HudRenderPolicy.tripleBadgeRects(w, h, listOf("", "고속도로")).size)
    }

    // ── 4. 오른쪽: 초미니 경로 지도 ───────────────────────────────────────────

    @Test
    fun `초미니 지도는 오른쪽 구역 안에 있고 충분히 크다`() {
        val rz = HudRenderPolicy.tripleRightZone(w, h)
        val m = HudRenderPolicy.tripleMapRect(w, h)
        assertTrue(m[0] >= rz[0] && m[2] <= w && m[3] <= rz[3])
        assertTrue(m[2] - m[0] >= 120f)
        assertTrue(m[3] - m[1] >= 140f)
        // 축소 배율 — 도로선이 얇게 보이도록 1 미만
        assertTrue(HudRenderPolicy.TRIPLE_MAP_SCALE < 1f && HudRenderPolicy.TRIPLE_MAP_SCALE > 0.5f)
        assertEquals(16, HudRenderPolicy.TRIPLE_MAP_ZOOM)
        assertTrue(HudRenderPolicy.TRIPLE_MAP_ROUTE_STROKE >= 5f)
    }

    @Test
    fun `경로선을 따라 앞선 거리의 점을 찾는다 - 단속카메라 점`() {
        // 북쪽으로 약 111m 씩 두 구간
        val route = listOf(Waypoint(37.5, 127.0), Waypoint(37.501, 127.0), Waypoint(37.502, 127.0))
        val p50 = HudRenderPolicy.pointAlongRoute(route, 37.5, 127.0, 50.0)!!
        assertEquals(37.5 + 50.0 / 111_320.0, p50[0], 1e-4)
        assertEquals(127.0, p50[1], 1e-6)
        // 두 번째 구간으로 넘어가는 거리 (111.32 + 38.68)
        val seg = HudRenderPolicy.distanceM(37.5, 127.0, 37.501, 127.0)
        val p150 = HudRenderPolicy.pointAlongRoute(route, 37.5, 127.0, seg + 38.68)!!
        assertEquals(37.501 + 38.68 / 111_320.0, p150[0], 5e-4)
        // 경로 끝을 넘으면 마지막 점
        val pEnd = HudRenderPolicy.pointAlongRoute(route, 37.5, 127.0, 99_999.0)!!
        assertEquals(37.502, pEnd[0], 1e-6)
        // 중간에서 시작
        val pMid = HudRenderPolicy.pointAlongRoute(route, 37.5005, 127.0, 50.0)!!
        assertEquals(37.5005 + 50.0 / 111_320.0, pMid[0], 2e-4)
        // 경로가 1점뿐이거나 거리가 음수면 null
        assertNull(HudRenderPolicy.pointAlongRoute(listOf(Waypoint(37.5, 127.0)), 37.5, 127.0, 10.0))
        assertNull(HudRenderPolicy.pointAlongRoute(route, 37.5, 127.0, -1.0))
    }

    @Test
    fun `전방 단속카메라 점은 500m 안에 있을 때만 경로 위에 찍는다`() {
        val route = listOf(Waypoint(37.5, 127.0), Waypoint(37.502, 127.0))
        assertNull(HudRenderPolicy.tripleCameraPoint(route, 37.5, 127.0, -1))
        assertNull(HudRenderPolicy.tripleCameraPoint(route, 37.5, 127.0, 0))
        assertNull(HudRenderPolicy.tripleCameraPoint(route, 37.5, 127.0, 501))
        val cam = HudRenderPolicy.tripleCameraPoint(route, 37.5, 127.0, 100)
        assertNotNull(cam)
        assertEquals(37.5 + 100.0 / 111_320.0, cam!![0], 3e-4)
        // 500m 안이면 경로 끝(약 222m)을 넘어도 마지막 점으로 찍힌다
        assertNotNull(HudRenderPolicy.tripleCameraPoint(route, 37.5, 127.0, 500))
    }

    @Test
    fun `다음 회전(신호) 점은 회전 지점을 알 때만 찍는다`() {
        assertNull(HudRenderPolicy.tripleSignalPoint(0.0, 0.0))
        val s = HudRenderPolicy.tripleSignalPoint(37.501, 127.001)!!
        assertEquals(37.501, s[0], 1e-9)
        assertEquals(127.001, s[1], 1e-9)
    }

    // ── 5. v2.28 핵심 기능 유지 확인(순수 규칙) ─────────────────────────────

    @Test
    fun `v2_28 기능은 그대로다 - 지하차도 배지·고속도로·차선·경고`() {
        assertEquals("문학지하차도 진입", HudRenderPolicy.underpassBadgeText("enter", "문학지하차도"))
        assertEquals("지하차도 우측 옆길", HudRenderPolicy.underpassBadgeText("side", ""))
        assertEquals("고속도로 진입", HudRenderPolicy.highwayEntryBadgeText("enter"))
        assertTrue(HudRenderPolicy.isHighwayCaution("caution"))
        assertEquals("고속도로 경부", HudRenderPolicy.highwayBadgeText("highway", "경부고속도로"))
        val over = HudRenderPolicy.warningBanner(
            HudRenderPolicy.WarningInput(overSpeed = true, speedKmh = 68, speedLimitKmh = 50)
        )!!
        assertEquals("! 과속 ! 68km/h / 제한 50km/h", over.text)
        assertTrue(over.blinking)
        // 안내 종료 후에도 하단 3분할 유지
        for (m in MapLayoutMode.values()) assertEquals(m, HudRenderPolicy.layoutModeWhileIdle(m))
    }
}
