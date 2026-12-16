package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.16: 안경 지도에 표시할 주요 지점(관공서·역·주요 교차로·유명 지점) 선별 규칙 검증.
 * "건물을 전부 표시하지 말고 주요 지점만" 요구를 지키는지 본다.
 */
class MajorLandmarkRankerTest {

    private fun candidate(name: String, kind: String, distanceM: Double, lat: Double = 37.45, lng: Double = 126.70) =
        LandmarkCandidate(name = name, lat = lat, lng = lng, kind = kind, distanceM = distanceM)

    @Test
    fun picksOnlyFiveAndKeepsGovernmentFirst() {
        val candidates = listOf(
            candidate("성심당본점", "famous", 40.0),
            candidate("인천서부경찰서", "police", 350.0),
            candidate("인천광역시 서구청", "townhall", 300.0),
            candidate("인천소방서", "fire", 500.0),
            candidate("인천역", "station", 200.0),
            candidate("롯데백화점", "mall", 150.0),
            candidate("모래내시장", "famous", 600.0)
        )
        val ranked = MajorLandmarkRanker.rank(candidates)
        assertEquals(5, ranked.size)
        // 관공서(경찰서·구청·소방서)·역이 유명 지점·백화점보다 먼저 나온다.
        assertEquals("인천서부경찰서", ranked[0].name)
        assertEquals("서구청", ranked[1].name)
        assertEquals("인천소방서", ranked[2].name)
        assertEquals("인천역", ranked[3].name)
        assertEquals("성심당본점", ranked[4].name)
    }

    @Test
    fun duplicatePlaceNamesAreCollapsed() {
        val candidates = listOf(
            candidate("성심당", "famous", 30.0, 37.4500, 126.7000),
            candidate("성심당 본점", "famous", 35.0, 37.4501, 126.7001),
            candidate("성심당", "famous", 1200.0, 37.4600, 126.7100)
        )
        val ranked = MajorLandmarkRanker.rank(candidates)
        assertEquals(2, ranked.size)
    }

    @Test
    fun shortNameFitsHudLine() {
        assertEquals("서구청", MajorLandmarkRanker.shortName("인천광역시 서구청"))
        assertEquals("인천광역시청", MajorLandmarkRanker.shortName("인천광역시청"))
        assertEquals("성심당", MajorLandmarkRanker.shortName("성심당(본점)"))
        assertEquals("서해구청역", MajorLandmarkRanker.shortName("서해구청역[인천2호선]"))
        assertEquals("인천서부경찰서", MajorLandmarkRanker.shortName("인천서부경찰서"))
        assertTrue(MajorLandmarkRanker.shortName("아주아주아주긴이름의관광지").length <= 12)
    }

    @Test
    fun distancePenaltyKeepsTheNearerOfTwoEqualKinds() {
        val near = candidate("인천역", "station", 100.0)
        val far = candidate("부평역", "station", 700.0)
        assertTrue(MajorLandmarkRanker.score(near) > MajorLandmarkRanker.score(far))
        assertEquals("인천역", MajorLandmarkRanker.rank(listOf(far, near)).first().name)
    }

    @Test
    fun emptyAndBlankCandidatesAreIgnored() {
        assertTrue(MajorLandmarkRanker.rank(emptyList()).isEmpty())
        assertTrue(MajorLandmarkRanker.rank(listOf(candidate("   ", "police", 10.0))).isEmpty())
        assertFalse(MajorLandmarkRanker.rank(listOf(candidate("인천역", "station", 10.0))).isEmpty())
    }
}
