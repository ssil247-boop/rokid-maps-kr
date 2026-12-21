package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.6 제한속도 제보 오버라이드 — [SpeedLimitOverrideStore] · [SpeedLimitResolver] 단위 테스트.
 *
 * 사용자 요청(2026-12-18): *"제한속도 다를 경우 -제보버튼 -몇km입력받구 반영되도록"*
 */
class SpeedLimitOverrideV36Test {

    private class MemoryStore : KeyValueStore {
        val data = HashMap<String, String>()
        override fun getString(key: String, defaultValue: String?): String? = data[key] ?: defaultValue
        override fun contains(key: String): Boolean = data.containsKey(key)
        override fun putString(key: String, value: String) { data[key] = value }
        override fun remove(key: String) { data.remove(key) }
        override fun keys(): Set<String> = data.keys.toSet()
    }

    private val baseLat = 37.4560
    private val baseLng = 126.7050

    @Test
    fun `제보한 제한속도는 같은 위치 반경 150m 안에서 찾는다`() {
        val store = SpeedLimitOverrideStore(MemoryStore()) { 1_000L }
        val saved = store.add(baseLat, baseLng, 60, roadName = "인주대로")
        assertNotNull(saved)
        assertEquals(1, store.all().size)

        // 같은 자리
        assertEquals(60, store.find(baseLat, baseLng)?.limitKmh)
        // 약 100m 북쪽(반경 150m 안) — 도로명을 모르면 반경으로 채택
        assertEquals(60, store.find(baseLat + 0.0009, baseLng)?.limitKmh)
        // 약 300m 북쪽 — 반경 밖이면 적용하지 않는다
        assertNull(store.find(baseLat + 0.0027, baseLng))
    }

    @Test
    fun `같은 제보를 다시 하면 쌓지 않고 값을 바꾼다`() {
        val store = SpeedLimitOverrideStore(MemoryStore())
        store.add(baseLat, baseLng, 50)
        store.add(baseLat + 0.0001, baseLng, 70) // 약 11m — 같은 자리
        assertEquals(1, store.all().size)
        assertEquals(70, store.find(baseLat, baseLng)?.limitKmh)
    }

    @Test
    fun `도로명이 다르면 옆 도로로 보고 적용하지 않는다`() {
        val store = SpeedLimitOverrideStore(MemoryStore())
        store.add(baseLat, baseLng, 50, roadName = "인주대로")
        assertEquals(50, store.find(baseLat, baseLng, "인주대로")?.limitKmh)
        assertEquals(50, store.find(baseLat, baseLng, " 인주대로 ")?.limitKmh)
        assertNull("다른 도로명", store.find(baseLat, baseLng, "남동대로"))
        // 도로명을 모르면(빈 값) 반경 안이면 채택
        assertEquals(50, store.find(baseLat, baseLng, "")?.limitKmh)
    }

    @Test
    fun `카메라 ID 가 같으면 최우선이고 새 제보는 값을 바꾼다`() {
        val store = SpeedLimitOverrideStore(MemoryStore())
        store.add(baseLat, baseLng, 60, cameraKey = "cam-100")
        // 같은 카메라 ID — 위치가 조금 달라도 값만 바꾼다
        store.add(baseLat + 0.0002, baseLng, 80, cameraKey = "cam-100")
        assertEquals(1, store.all().size)
        assertEquals(80, store.find(baseLat, baseLng, "", "cam-100")?.limitKmh)
        // 반경 밖이면 카메라 ID 가 같아도 적용하지 않는다
        assertNull(store.find(baseLat + 0.01, baseLng, "", "cam-100"))
    }

    @Test
    fun `범위를 벗어난 제한속도는 저장하지 않는다`() {
        val store = SpeedLimitOverrideStore(MemoryStore())
        assertNull(store.add(baseLat, baseLng, 5))
        assertNull(store.add(baseLat, baseLng, 200))
        assertNull(store.add(0.0, 0.0, 60))
        assertTrue(store.all().isEmpty())
        assertTrue(SpeedLimitOverrideStore.isValidKmh(30))
        assertTrue(SpeedLimitOverrideStore.isValidKmh(110))
    }

    @Test
    fun `저장 후 다시 읽어도 유지된다 - 영구 저장`() {
        val memory = MemoryStore()
        val first = SpeedLimitOverrideStore(memory) { 123L }
        first.add(baseLat, baseLng, 90, roadName = "경인로")
        // 같은 저장소를 새 인스턴스로 다시 연다(앱 재시작)
        val second = SpeedLimitOverrideStore(memory)
        val found = second.find(baseLat, baseLng, "경인로")
        assertEquals(90, found?.limitKmh)
        assertEquals("경인로", found?.roadName)
        assertEquals(123L, found?.createdAtMs)
    }

    @Test
    fun `v6_2 제보 제한속도는 일반 도로에선 최우선이지만 학교보호구역보다는 낮다`() {
        val resolver = SpeedLimitResolver()
        // v6.2 P1-C2: 학교보호구역 안에서는 사용자·공용 제보가 30 상한을 덮지 못한다
        val choice = resolver.resolve(
            SpeedLimitInputs(
                inSchoolZone = true,
                sectionActive = true,
                sectionLimitKmh = 50,
                cameraAheadLimitKmh = 60,
                osmLimitKmh = 50,
                tmapLimitKmh = 70,
                userOverrideKmh = 80
            )
        )
        assertEquals(30, choice.limitKmh)
        assertEquals(SpeedLimitSource.SCHOOL_ZONE, choice.source)
        // 학교구역이 아니면 제보가 최우선(카메라 60보다 위)
        val normalOverride = resolver.resolve(
            SpeedLimitInputs(cameraAheadLimitKmh = 60, osmLimitKmh = 50, userOverrideKmh = 80)
        )
        assertEquals(80, normalOverride.limitKmh)
        assertEquals(SpeedLimitSource.USER_OVERRIDE, normalOverride.source)

        // 제보가 없으면 기존 규칙(학교구역 30) 그대로
        val normal = resolver.resolve(SpeedLimitInputs(inSchoolZone = true, osmLimitKmh = 50))
        assertEquals(30, normal.limitKmh)
        assertEquals(SpeedLimitSource.SCHOOL_ZONE, normal.source)
    }
}
