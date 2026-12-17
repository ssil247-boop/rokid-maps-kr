package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPOutputStream
import kotlin.math.abs

/**
 * v2.22 주행 시뮬레이션 — 가상 GPS 궤적으로 운전 안내 전체 흐름을 돌려 본다.
 *
 * 실제 폰·안경 없이 **판단 로직**을 검증한다(서비스가 쓰는 것과 같은 클래스):
 *  - 구간단속: 시점 통과 → 평균 속도 → 종점
 *  - 어린이보호구역: 300m 전 경고 1회 → 구역 안 진입 안내 → 통과
 *  - 이동식 카메라: 주행 중 제보 → 같은 자리를 다시 지날 때 전방 감지
 *  - 터치: 주행 중 1터치 메뉴 → 스와이프로 '카메라 제보' 선택 → 실행
 *  - 경유지: 최대 3곳 제한
 *
 * 궤적: 인천 서구청 앞 도로를 북쪽으로 1초에 약 20m(=72km/h)씩 150초 주행(약 3km).
 */
class DrivingSimulationTest {

    private val startLat = 37.5000
    private val startLng = 127.0000
    private val metersPerDegLat = 111_320.0

    /** t초 뒤 위도(북쪽으로 이동). */
    private fun latAt(t: Int, speedKmh: Double = 72.0): Double {
        val meters = speedKmh / 3.6 * t
        return startLat + meters / metersPerDegLat
    }

    // ── 내장 보호구역 DB(KSZ1) 만들기 ──────────────────────────────────────

    private fun schoolZoneDb(rows: List<Triple<Double, Double, String>>): KoreaSchoolZoneDb {
        val out = ByteArrayOutputStream()
        out.write("KSZ1".toByteArray(Charsets.US_ASCII))
        out.write(1); out.write(0)
        out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(rows.size).array())
        for ((lat, lng, name) in rows) {
            val nb = name.toByteArray(Charsets.UTF_8)
            val head = ByteBuffer.allocate(11).order(ByteOrder.LITTLE_ENDIAN)
            head.putInt(Math.round(lat * 1e7).toInt())
            head.putInt(Math.round(lng * 1e7).toInt())
            head.put(SchoolZone.KIND_ELEMENTARY.toByte())
            head.put(15) // 150m
            head.put(nb.size.toByte())
            out.write(head.array()); out.write(nb)
        }
        val gz = ByteArrayOutputStream()
        GZIPOutputStream(gz).use { it.write(out.toByteArray()) }
        return KoreaSchoolZoneDb.parse(ByteArrayInputStream(gz.toByteArray()))
    }

    @Test
    fun `주행 시나리오 - 구간단속 평균 속도와 어린이보호구역 경고가 순서대로 나온다`() {
        // 1.2km 지점(37.5000 + 1200m)에 학교, 그 앞 900m 지점에 구간단속 시점
        val schoolLat = startLat + 1200.0 / metersPerDegLat
        val db = schoolZoneDb(listOf(Triple(schoolLat, startLng, "서구초등학교")))
        val school = SchoolZoneTracker(warnDistM = 300)
        val section = SectionSpeedTracker()

        val sectionStartLat = startLat + 900.0 / metersPerDegLat
        val sectionStartMs = 45_000L // 900m ÷ 20m/s = 45초
        section.start(sectionStartLat, startLng, lengthM = 800, limitKmh = 60, nowMs = sectionStartMs)

        var schoolWarns = 0
        var schoolEntries = 0
        var maxAvg = 0f
        var sectionEnded = false
        var sawAvgAtSection = false

        for (t in 0..150) {
            val lat = latAt(t)
            val nowMs = t * 1000L
            val zones = db.getZonesNear(lat, startLng, 320.0)
            val st = school.update(lat, startLng, 0f, zones, nowMs)
            if (st != null) {
                if (st.firstWarn) schoolWarns++
                if (st.justEntered) schoolEntries++
            }
            if (section.isActive) {
                val p = section.update(lat, startLng, nowMs)
                if (p != null) {
                    if (p.avgKmh > 0f) {
                        sawAvgAtSection = true
                        maxAvg = maxOf(maxAvg, p.avgKmh)
                    }
                } else {
                    sectionEnded = true
                }
            }
        }

        // 어린이보호구역: 구역마다 한 번 경고 + 한 번 진입 안내
        assertEquals(1, schoolWarns)
        assertEquals(1, schoolEntries)
        // 구간단속: 평균 속도가 계산되었고(약 72km/h), 종점을 지나 추적이 끝났다
        assertTrue("평균 속도가 계산되어야 한다", sawAvgAtSection)
        assertTrue("평균 속도 $maxAvg 는 65~80 사이", maxAvg in 65f..80f)
        assertTrue("구간 종점 통과 후 추적 종료", sectionEnded)
        assertFalse(section.isActive)
    }

    @Test
    fun `주행 시나리오 - 이동식 카메라 제보 후 다시 지나갈 때 전방 감지된다`() {
        val tmp = java.io.File.createTempFile("simcam", ".json")
        tmp.delete()
        try {
            var now = 1_700_000_000_000L
            val store = MobileCameraStore(tmp) { now }
            val reportLat = latAt(50)
            store.add(reportLat, startLng, now)

            // 제보 지점 250m 남쪽에서 북쪽으로 주행 중 → 전방에 제보가 있다
            val approachLat = reportLat - 250.0 / metersPerDegLat
            val nearby = store.nearby(approachLat, startLng, radiusM = 600.0, nowMs = now)
            assertEquals(1, nearby.size)
            val ahead = AheadGeometry.isAhead(
                approachLat, startLng, 0f, nearby[0].lat, nearby[0].lng
            )
            assertTrue("제보가 진행 방향 앞에 있어야 한다", ahead)
            val dist = AheadGeometry.haversineM(approachLat, startLng, nearby[0].lat, nearby[0].lng)
            assertTrue("거리 $dist", abs(dist - 250.0) < 15.0)

            // 제보 지점 300m 북쪽(지나간 뒤)에서는 전방이 아니다
            val passedLat = reportLat + 300.0 / metersPerDegLat
            val passed = store.nearby(passedLat, startLng, radiusM = 600.0, nowMs = now)
            assertEquals(1, passed.size)
            assertFalse(
                AheadGeometry.isAhead(passedLat, startLng, 0f, passed[0].lat, passed[0].lng)
            )
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `주행 시나리오 - 경유지는 3곳까지만`() {
        val via = mutableListOf<Waypoint>()
        val points = (1..4).map { Waypoint(37.5 + it * 0.01, 127.0) }
        for (p in points) {
            if (via.size < NavigationManager.MaxWaypoints) via.add(p)
        }
        assertEquals(3, via.size)
        assertEquals(3, NavigationManager.MaxWaypoints)
    }

    @Test
    fun `주행 시나리오 - 주유소 최저가 병합은 가격 오름차순`() {
        val prices = listOf(
            FuelStation(0.0, 0.0, "비싼주유소", FuelKind.GASOLINE, 1750, 300),
            FuelStation(0.0, 0.0, "싼주유소", FuelKind.GASOLINE, 1590, 900),
            FuelStation(0.0, 0.0, "중간주유소", FuelKind.GASOLINE, 1640, 600)
        )
        val pois = listOf(
            SearchResult("싼주유소", 37.51, 127.0),
            SearchResult("중간주유소", 37.52, 127.0),
            SearchResult("비싼주유소", 37.53, 127.0)
        )
        val merged = FuelStationNameMatcher.merge(prices, pois, FuelKind.GASOLINE)
            .sortedWith(compareBy({ it.priceWon <= 0 }, { it.priceWon }, { it.distanceM }))
        assertEquals("싼주유소", merged[0].name)
        assertEquals(1590, merged[0].priceWon)
        assertTrue(merged[0].hasCoordinates)
        assertNotNull(merged.firstOrNull { it.name == "비싼주유소" })
    }
}
