package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.24 제한속도 우선순위 — [SpeedLimitResolver] 단위 테스트.
 *
 * 사용자 피드백: *"제한속도 틀리잖아. 제한속도 지도정보 다시확인하고"*
 */
class SpeedLimitResolverTest {

    private val resolver = SpeedLimitResolver()

    @Test
    fun `어린이보호구역이 가장 세다`() {
        val c = resolver.resolve(
            SpeedLimitInputs(
                inSchoolZone = true,
                sectionActive = true, sectionLimitKmh = 60,
                cameraAheadLimitKmh = 70,
                osmLimitKmh = 50, tmapLimitKmh = 80, tmapRoadCategory = 2
            )
        )
        assertEquals(30, c.limitKmh)
        assertEquals(SpeedLimitSource.SCHOOL_ZONE, c.source)
    }

    @Test
    fun `구간단속 중에는 구간 제한속도를 쓴다`() {
        val c = resolver.resolve(
            SpeedLimitInputs(
                sectionActive = true, sectionLimitKmh = 80,
                cameraAheadLimitKmh = 60,
                osmLimitKmh = 50, tmapLimitKmh = 50, tmapRoadCategory = 2
            )
        )
        assertEquals(80, c.limitKmh)
        assertEquals(SpeedLimitSource.SECTION, c.source)
    }

    @Test
    fun `전방 300m 단속카메라 제한속도가 도로값보다 우선한다`() {
        val c = resolver.resolve(
            SpeedLimitInputs(
                cameraAheadLimitKmh = 50,
                osmLimitKmh = 60, tmapLimitKmh = 60, tmapRoadCategory = 2
            )
        )
        assertEquals(50, c.limitKmh)
        assertEquals(SpeedLimitSource.CAMERA_AHEAD, c.source)
    }

    @Test
    fun `OSM 값이 있으면 TMAP 보다 우선한다`() {
        val c = resolver.resolve(
            SpeedLimitInputs(osmLimitKmh = 50, tmapLimitKmh = 60, tmapRoadCategory = 2)
        )
        assertEquals(50, c.limitKmh)
        assertEquals(SpeedLimitSource.OSM, c.source)
    }

    @Test
    fun `TMAP 이 OSM 과 20 이상 어긋나도 OSM 을 쓴다`() {
        // 옆 골목 30 이 TMAP 에 잡힌 상황 — OSM 50(간선도로) 채택
        val c = resolver.resolve(
            SpeedLimitInputs(osmLimitKmh = 50, tmapLimitKmh = 30, tmapRoadCategory = 5)
        )
        assertEquals(50, c.limitKmh)
        assertEquals(SpeedLimitSource.OSM, c.source)
    }

    @Test
    fun `OSM 이 없으면 TMAP 값을 쓴다`() {
        val c = resolver.resolve(
            SpeedLimitInputs(osmLimitKmh = -1, tmapLimitKmh = 60, tmapRoadCategory = 2)
        )
        assertEquals(60, c.limitKmh)
        assertEquals(SpeedLimitSource.TMAP, c.source)
    }

    @Test
    fun `TMAP 이상치는 버리고 도로 등급 표준값을 쓴다`() {
        // 고속국도(0)인데 50 — 소통속도나 램프 링크가 잘못 잡힌 값
        val highway = resolver.resolve(
            SpeedLimitInputs(tmapLimitKmh = 50, tmapRoadCategory = 0)
        )
        assertEquals(100, highway.limitKmh)
        assertEquals(SpeedLimitSource.ROAD_CATEGORY_STANDARD, highway.source)

        // 주요도로(5)인데 30 — 이면도로 값이 잡힌 경우
        val main = resolver.resolve(SpeedLimitInputs(tmapLimitKmh = 30, tmapRoadCategory = 5))
        assertEquals(50, main.limitKmh)
        assertEquals(SpeedLimitSource.ROAD_CATEGORY_STANDARD, main.source)

        // 도시고속화도로(1)인데 60 이하
        val urban = resolver.resolve(SpeedLimitInputs(tmapLimitKmh = 60, tmapRoadCategory = 1))
        assertEquals(80, urban.limitKmh)
        assertEquals(SpeedLimitSource.ROAD_CATEGORY_STANDARD, urban.source)
    }

    @Test
    fun `OSM 도로 등급에 맞지 않는 값은 버린다`() {
        // 고속국도인데 OSM 30 — 등급 표준(100)으로
        val c = resolver.resolve(SpeedLimitInputs(osmLimitKmh = 30, tmapRoadCategory = 0))
        assertEquals(100, c.limitKmh)
        assertEquals(SpeedLimitSource.ROAD_CATEGORY_STANDARD, c.source)
    }

    @Test
    fun `값이 하나도 없으면 미조회`() {
        val c = resolver.resolve(SpeedLimitInputs())
        assertEquals(-1, c.limitKmh)
        assertEquals(SpeedLimitSource.NONE, c.source)
    }

    @Test
    fun `도로 등급별 상식 범위`() {
        assertTrue(RoadCategory.isPlausible(100, 0))
        assertTrue(RoadCategory.isPlausible(120, 0))
        assertFalse(RoadCategory.isPlausible(60, 0))
        assertFalse(RoadCategory.isPlausible(130, 0))
        assertFalse(RoadCategory.isPlausible(60, 1))
        assertTrue(RoadCategory.isPlausible(80, 1))
        assertTrue(RoadCategory.isPlausible(60, 2))
        assertTrue(RoadCategory.isPlausible(50, 4))
        assertFalse(RoadCategory.isPlausible(30, 5))
        assertTrue(RoadCategory.isPlausible(50, 5))
        assertTrue(RoadCategory.isPlausible(30, 9))
        assertFalse(RoadCategory.isPlausible(70, 9))
        // 등급을 모르면 값 범위만 본다
        assertTrue(RoadCategory.isPlausible(30, -1))
        assertFalse(RoadCategory.isPlausible(0, -1))
        assertFalse(RoadCategory.isPlausible(200, -1))

        assertEquals(100, RoadCategory.standardKmh(0))
        assertEquals(80, RoadCategory.standardKmh(1))
        assertEquals(60, RoadCategory.standardKmh(2))
        assertEquals(50, RoadCategory.standardKmh(5))
        assertEquals(30, RoadCategory.standardKmh(9))
        assertEquals(20, RoadCategory.standardKmh(11))
        assertEquals(-1, RoadCategory.standardKmh(10))
        assertEquals(-1, RoadCategory.standardKmh(-1))
    }

    // ── 전방 300m 카메라 (진행 방위) ────────────────────────────────────────

    private val lat0 = 37.5000
    private val lng0 = 127.0000
    private val mPerDegLat = 111_320.0

    /** (lat0,lng0) 에서 북쪽 [northM]·동쪽 [eastM] 지점. */
    private fun point(northM: Double, eastM: Double): Pair<Double, Double> =
        Pair(lat0 + northM / mPerDegLat, lng0 + eastM / (mPerDegLat * kotlin.math.cos(Math.toRadians(lat0))))

    @Test
    fun `전방 300m 카메라만 제한속도로 인정한다`() {
        val ahead = point(200.0, 0.0).let { SpeedCamera(it.first, it.second, 50) }
        val behind = point(-200.0, 0.0).let { SpeedCamera(it.first, it.second, 80) }
        val far = point(900.0, 0.0).let { SpeedCamera(it.first, it.second, 30) }
        val noLimit = point(120.0, 0.0).let { SpeedCamera(it.first, it.second, 0) }
        val cameras = listOf(ahead, behind, far, noLimit)

        // 북쪽(0°) 진행 → 전방 200m 카메라 50
        assertEquals(50, resolver.cameraAheadLimit(cameras, lat0, lng0, 0f))
        // 남쪽(180°) 진행 → 뒤에 있던 80 카메라가 전방이 된다
        assertEquals(80, resolver.cameraAheadLimit(cameras, lat0, lng0, 180f))
        // 동쪽(90°) 진행 → 정면 90° 차이의 카메라는 전방이 아니다
        assertEquals(-1, resolver.cameraAheadLimit(cameras, lat0, lng0, 90f))
        // 방위를 모르면 가장 가까운 카메라
        assertEquals(50, resolver.cameraAheadLimit(cameras, lat0, lng0, null))
    }

    @Test
    fun `옆 도로 카메라는 전방으로 보지 않는다`() {
        // 북쪽 150m 전방에서 동쪽으로 80m 떨어진 카메라(옆 도로)
        val side = point(150.0, 80.0).let { SpeedCamera(it.first, it.second, 30) }
        assertEquals(-1, resolver.cameraAheadLimit(listOf(side), lat0, lng0, 0f))
        // 같은 자리지만 도로가 훨씬 가까운 정면 카메라는 인정
        val front = point(150.0, 4.0).let { SpeedCamera(it.first, it.second, 60) }
        assertEquals(60, resolver.cameraAheadLimit(listOf(front), lat0, lng0, 0f))
    }
}
