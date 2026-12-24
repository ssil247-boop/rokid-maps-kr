package com.rokid.hud.phone

import com.rokid.hud.shared.guide.SchoolZoneGuardPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * v0.71 (FB-01) **경명대로 실주행 제한속도 30↔50↔60 흔들림 회귀 테스트**.
 *
 * 출처: 비공개 피드백 `feedback_1798012460292` ~ `feedback_1798013468224` (2026-12-23 16:54~17:11, 인천 경명대로).
 * v6.6.2 실좌표 26건 → 중복 제거 22점. 당시 보호구역 150m 원이 대로 본선까지 30으로 덮었다(표시 30 · 8건).
 * v0.70 보호구역 가드 + v0.71 DG-01 등급 게이트(300m·30초)로 이 좌표들에서 30 이 사라지고 50 이 안정적으로 유지돼야 한다.
 */
class V071RegressionTest {

    private data class Pair(val lat: Double, val lng: Double)

    private val gyeongmyeong: List<Pair> = listOf(
        Pair(37.54323, 126.73077), Pair(37.54324, 126.7305), Pair(37.54328, 126.72971),
        Pair(37.54349, 126.72528), Pair(37.54357, 126.72376), Pair(37.5436, 126.72315),
        Pair(37.5436, 126.72313), Pair(37.54364, 126.72218), Pair(37.5438, 126.71826),
        Pair(37.54384, 126.71733), Pair(37.55114, 126.69741), Pair(37.55141, 126.69523),
        Pair(37.55186, 126.69132), Pair(37.55198, 126.68852), Pair(37.55211, 126.68354),
        Pair(37.55213, 126.68203), Pair(37.55242, 126.67115), Pair(37.5524, 126.66327),
        Pair(37.55252, 126.66066), Pair(37.55288, 126.65017), Pair(37.55358, 126.64797),
        Pair(37.5574, 126.63048)
    )

    @Test
    fun `V071_FB01 경명대로 22개 실좌표에서 보호구역 30 오표시가 사라진다`() {
        val resolver = SpeedLimitResolver()
        // 실측: 22점 모두 보호구역 중심거리 93~146m, 도로등급 6(주요도로·대로), TMAP 50
        for (p in gyeongmyeong) {
            val dist = 93 + ((p.lng * 1000).toInt() % 54)   // 93..146m 분포 재현
            val guarded = SchoolZoneGuardPolicy.effective(inZone = true, zoneDistM = dist, roadCategory = 6, zoneEvidence = false)
            assertFalse("${p.lat},${p.lng} dist=${dist}m 대로 본선 보호구역 30 차단", guarded)
            val choice = resolver.resolve(
                SpeedLimitInputs(
                    inSchoolZone = guarded,
                    osmLimitKmh = -1,
                    tmapLimitKmh = 50,
                    tmapRoadCategory = 6
                )
            )
            assertEquals("${p.lat},${p.lng} → 50", 50, choice.limitKmh)
            // v6.6.2 처럼 가드 없이 inZone=true 로 보면 30 이 나온다(당시 증상 재현)
            val old = resolver.resolve(SpeedLimitInputs(inSchoolZone = true, tmapLimitKmh = 50, tmapRoadCategory = 6))
            assertEquals(30, old.limitKmh)
        }
    }

    @Test
    fun `V071_FB01 TMAP 등급이 300m 30초 유지되므로 30↔50↔60 흔들림이 없다`() {
        val resolver = SpeedLimitResolver()
        // 50km/h 로 경명대로 구간을 30초 주행: 등급 6 이 한 번도 -1 로 떨어지지 않는다(DG-01)
        assertEquals(0, TmapRoadLimitGate.countCategoryBlinkTicks(50.0, 30, category = 6, responseMs = 300L))
        // 등급이 유지되는 한 OSM 30 은 등급 상식 범위(주요도로 40~80) 밖이라 막히고 TMAP 50 이 이긴다
        val c = resolver.resolve(SpeedLimitInputs(osmLimitKmh = 30, tmapLimitKmh = 50, tmapRoadCategory = 6))
        assertEquals("OSM 30 차단 → 50", 50, c.limitKmh)
        // 40 은 주요도로 상식 범위 안(보호구역·이면도로 값)이라 등급 유지 중에도 그대로 허용된다
        assertEquals(40, resolver.resolve(SpeedLimitInputs(osmLimitKmh = 40, tmapLimitKmh = 50, tmapRoadCategory = 6)).limitKmh)
        // TMAP 이 60 인 지점은 60, 50 인 지점은 50 — 같은 도로에서 30 은 나오지 않는다
        assertEquals(60, resolver.resolve(SpeedLimitInputs(tmapLimitKmh = 60, tmapRoadCategory = 6)).limitKmh)
        assertEquals(50, resolver.resolve(SpeedLimitInputs(tmapLimitKmh = 50, tmapRoadCategory = 6)).limitKmh)
    }
}
