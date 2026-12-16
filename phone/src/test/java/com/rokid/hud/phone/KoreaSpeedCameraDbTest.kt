package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileInputStream

/**
 * 내장 경찰청 단속카메라 DB(assets/kr_speed_cameras.bin.gz) 파싱·조회·정규화 단위 테스트(v2.15).
 * 로컬 JVM 테스트라 Android 의존성 없이 실행된다.
 */
class KoreaSpeedCameraDbTest {

    private fun loadBundled(): KoreaSpeedCameraDb {
        val candidates = listOf(
            File("src/main/assets/kr_speed_cameras.bin.gz"),
            File("phone/src/main/assets/kr_speed_cameras.bin.gz")
        )
        val f = candidates.firstOrNull { it.exists() }
            ?: throw AssertionError("내장 DB asset 을 찾지 못했습니다: ${candidates.map { it.absolutePath }}")
        return FileInputStream(f).use { KoreaSpeedCameraDb.parse(it) }
    }

    @Test
    fun bundledDbParsesExpectedCountAndFields() {
        val db = loadBundled()
        assertEquals("경찰청 주행 관련 단속카메라(중복 좌표 병합 후)", 31073, db.count)
        assertTrue(db.count > 30_000)
    }

    @Test
    fun incheonAndSeoulPointsHaveCamerasWithLimits() {
        val db = loadBundled()

        // 인천시청 반경 1km
        val incheonCityHall = db.getCamerasNear(37.4563, 126.7052, 1000.0)
        assertTrue("인천시청 주변 카메라", incheonCityHall.size >= 20)
        assertTrue("인천시청 주변 제한속도 30/50 포함", incheonCityHall.any { it.maxspeedKmh == 50 })
        assertTrue(incheonCityHall.all { it.lat in 37.35..37.55 && it.lng in 126.55..126.82 })

        // 인천 송도
        val songdo = db.getCamerasNear(37.3895, 126.6390, 1000.0)
        assertTrue("송도 주변 카메라", songdo.size >= 10)

        // 서울시청
        val seoulCityHall = db.getCamerasNear(37.5665, 126.9780, 1000.0)
        assertTrue(seoulCityHall.size >= 10)
        assertTrue(seoulCityHall.any { it.maxspeedKmh == 50 })

        // 서울 강남역
        val gangnam = db.getCamerasNear(37.4979, 127.0276, 1000.0)
        assertTrue(gangnam.size >= 20)
        assertTrue(gangnam.any { it.maxspeedKmh > 0 })
    }

    @Test
    fun knownOfficialCamerasAreLookedUpExactly() {
        val db = loadBundled()

        // 경기도 수원시 권선구 곡정초교 건너편 — 단속구분 2(신호), 제한속도 30
        val gyojung = db.getCamerasNear(37.2401041, 127.0257842, 25.0)
        val cam = gyojung.firstOrNull { it.lat == 37.2401041 && it.lng == 127.0257842 }
        assertNotNull("J6076 카메라", cam)
        assertEquals(30, cam!!.maxspeedKmh)
        assertEquals(SpeedCamera.TYPE_SIGNAL, cam.typeMask)
        assertFalse(cam.isSection)

        // 인계사거리 (인계동 1097) — 제한속도 50
        val ingye = db.getCamerasNear(37.2682311, 127.0274786, 25.0)
        assertTrue(ingye.any { it.maxspeedKmh == 50 })
    }

    @Test
    fun sectionCamerasExposeStartEndAndLength() {
        val db = loadBundled()

        // 영동고속도로 40.2km 시점 5차로: 단속구분 99(구간단속), 제한 100, 시점, 7.97km
        val start = db.getCamerasNear(37.2915351, 127.0863225, 40.0)
            .firstOrNull { it.sectionPos == SpeedCamera.SECTION_START }
        assertNotNull("영동고속 시점 카메라", start)
        assertEquals(100, start!!.maxspeedKmh)
        assertEquals(7970, start.sectionLenM)
        assertTrue(start.isSection)

        // 영동고속도로 32.3km 종점 3,4차로: 종점
        val end = db.getCamerasNear(37.3121911, 127.0051869, 40.0)
            .firstOrNull { it.sectionPos == SpeedCamera.SECTION_END }
        assertNotNull("영동고속 종점 카메라", end)
        assertEquals(100, end!!.maxspeedKmh)
        assertEquals(7970, end.sectionLenM)

        // 인천/서울 전역에서 구간 시점·종점이 존재한다
        val incheonSection = db.getCamerasNear(37.45, 126.70, 25000.0).count { it.isSection }
        assertTrue("인천권 구간단속 카메라", incheonSection > 0)
    }

    @Test
    fun officialFieldNormalizationRules() {
        // 단속구분: 주행 관련(1 속도, 2 신호, 99 기타)만 채택; 3 통행위반·4 불법주정차 제외
        assertEquals(SpeedCamera.TYPE_SPEED, KoreaSpeedCameraDb.typeMaskFromRegltSe("1"))
        assertEquals(SpeedCamera.TYPE_SPEED, KoreaSpeedCameraDb.typeMaskFromRegltSe("01"))
        assertEquals(SpeedCamera.TYPE_SIGNAL, KoreaSpeedCameraDb.typeMaskFromRegltSe("2"))
        assertEquals(SpeedCamera.TYPE_SIGNAL, KoreaSpeedCameraDb.typeMaskFromRegltSe("02"))
        assertEquals(
            SpeedCamera.TYPE_SPEED or SpeedCamera.TYPE_SIGNAL,
            KoreaSpeedCameraDb.typeMaskFromRegltSe("01+02")
        )
        assertEquals(SpeedCamera.TYPE_OTHER, KoreaSpeedCameraDb.typeMaskFromRegltSe("99"))
        assertEquals("불법주정차(4) 제외", 0, KoreaSpeedCameraDb.typeMaskFromRegltSe("4"))
        assertEquals("불법주정차(04) 제외", 0, KoreaSpeedCameraDb.typeMaskFromRegltSe("04"))
        assertEquals("통행위반(3) 제외", 0, KoreaSpeedCameraDb.typeMaskFromRegltSe("3"))
        assertEquals("빈 값 제외", 0, KoreaSpeedCameraDb.typeMaskFromRegltSe(""))

        // 단속구간위치구분: 1 시점, 2 종점
        assertEquals(SpeedCamera.SECTION_START, KoreaSpeedCameraDb.sectionPosFromCode("1"))
        assertEquals(SpeedCamera.SECTION_START, KoreaSpeedCameraDb.sectionPosFromCode("01"))
        assertEquals(SpeedCamera.SECTION_END, KoreaSpeedCameraDb.sectionPosFromCode("2"))
        assertEquals(SpeedCamera.SECTION_END, KoreaSpeedCameraDb.sectionPosFromCode("02"))
        assertEquals(SpeedCamera.SECTION_NONE, KoreaSpeedCameraDb.sectionPosFromCode(""))

        // 과속단속구간길이: km(7.97, 1) 와 m(5322) 혼재 정규화
        assertEquals(7970, KoreaSpeedCameraDb.sectionLengthMeters("7.97"))
        assertEquals(1000, KoreaSpeedCameraDb.sectionLengthMeters("1"))
        assertEquals(5322, KoreaSpeedCameraDb.sectionLengthMeters("5322"))
        assertEquals(0, KoreaSpeedCameraDb.sectionLengthMeters(""))

        // 도로명 해시: 공백 무시, 다른 이름은 다름
        assertEquals(
            KoreaSpeedCameraDb.roadNameHash("경수대로"),
            KoreaSpeedCameraDb.roadNameHash(" 경수 대로 ")
        )
        assertTrue(KoreaSpeedCameraDb.roadNameHash("경수대로") != KoreaSpeedCameraDb.roadNameHash("인계로"))
        assertEquals(0, KoreaSpeedCameraDb.roadNameHash(""))
    }

    @Test
    fun apiMergeAddsNewCameraAndKeepsEmbeddedDb() {
        val db = loadBundled()
        val before = db.count
        val newCam = SpeedCamera(
            lat = 37.5001234, lng = 127.0004321, maxspeedKmh = 60,
            typeMask = SpeedCamera.TYPE_SPEED, sectionPos = SpeedCamera.SECTION_NONE,
            roadNameHash = KoreaSpeedCameraDb.roadNameHash("테스트로")
        )
        val changed = db.mergeFromApi(listOf(newCam))
        assertEquals(1, changed)
        assertEquals(before + 1, db.count)
        val found = db.getCamerasNear(37.5001234, 127.0004321, 50.0)
        assertTrue(found.any { it.maxspeedKmh == 60 && it.lat == 37.5001234 })
        // 기존 내장 카메라도 그대로 남아 있다
        assertTrue(db.getCamerasNear(37.2401041, 127.0257842, 25.0).isNotEmpty())
    }
}
