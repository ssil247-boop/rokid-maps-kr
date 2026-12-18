package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v4.0 **코너 카메라 보조 AR (실험 스위치)** — 스위치 기본 OFF·암호화 저장소·언제 보조할지·저주기 스냅샷 정책 테스트.
 */
class CameraCornerAssistV40Test {

    private class MemoryStore : KeyValueStore {
        val map = HashMap<String, String>()
        override fun getString(key: String, defaultValue: String?): String? = map[key] ?: defaultValue
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun keys(): Set<String> = map.toMap().keys
    }

    @Test
    fun `카메라 보조 AR 스위치는 기본 OFF 이고 EncryptedSharedPreferences 저장소에 저장된다`() {
        val kv = MemoryStore()
        assertFalse("기본 OFF", CameraAssistSetting.DEFAULT_ON)
        assertFalse(CameraAssistSetting.load(kv))
        CameraAssistSetting.save(kv, true)
        assertTrue(CameraAssistSetting.load(kv))
        assertTrue(kv.keys().contains(CameraAssistSetting.KEY_CAMERA_AR_ASSIST))
        CameraAssistSetting.save(kv, false)
        assertFalse(CameraAssistSetting.load(kv))
        // 알 수 없는 값은 OFF
        kv.putString(CameraAssistSetting.KEY_CAMERA_AR_ASSIST, "maybe")
        assertFalse(CameraAssistSetting.load(kv))
    }

    @Test
    fun `카메라 보조는 스위치 ON · 안내 중 · 실내 아님 · 위치 있음 · 권한 있음 · 코너 50m 안에서만 켜진다`() {
        fun ok(
            switchOn: Boolean = true, navigating: Boolean = true, indoor: Boolean = false,
            hasFix: Boolean = true, perm: Boolean = true, dist: Double = 25.0
        ) = CornerCameraAssistPolicy.shouldAssist(switchOn, navigating, indoor, hasFix, perm, dist)

        assertEquals(50.0, CornerCameraAssistPolicy.ASSIST_RANGE_M, 1e-9)
        assertTrue(ok())
        assertTrue("경계 50m 포함", ok(dist = 50.0))
        assertFalse("50m 밖", ok(dist = 50.01))
        assertFalse("거리 모름", ok(dist = -1.0))
        assertFalse("NaN", ok(dist = Double.NaN))
        assertFalse("스위치 OFF", ok(switchOn = false))
        assertFalse("안내 아님", ok(navigating = false))
        assertFalse("주차장·건물 내", ok(indoor = true))
        assertFalse("위치 없음", ok(hasFix = false))
        assertFalse("권한 없음 → 나침반+GPS만", ok(perm = false))
    }

    @Test
    fun `스냅샷은 2_5초 간격으로 저주기 요청하고 오래된 보정은 버린다`() {
        val interval = CornerCameraAssistPolicy.SNAPSHOT_INTERVAL_MS
        assertTrue("2~3초 간격", interval in 2000L..3000L)
        assertTrue("첫 요청은 즉시", CornerCameraAssistPolicy.dueForSnapshot(0L, 1000L))
        assertFalse(CornerCameraAssistPolicy.dueForSnapshot(1000L, 1000L + interval - 1))
        assertTrue(CornerCameraAssistPolicy.dueForSnapshot(1000L, 1000L + interval))
        assertTrue("시각이 뒤로 가도 요청", CornerCameraAssistPolicy.dueForSnapshot(5000L, 1000L))

        val stale = CornerCameraAssistPolicy.OFFSET_STALE_MS
        assertTrue(CornerCameraAssistPolicy.isOffsetStale(0L, 5000L))
        assertFalse(CornerCameraAssistPolicy.isOffsetStale(1000L, 1000L + stale))
        assertTrue(CornerCameraAssistPolicy.isOffsetStale(1000L, 1000L + stale + 1))
    }

    @Test
    fun `보조 구간을 벗어나면 잠시 뒤 카메라를 닫아 발열과 배터리를 아낀다`() {
        val hold = CornerCameraAssistPolicy.RELEASE_HOLD_MS
        assertFalse("한 번도 보조 안 했으면 닫을 것도 없다", CornerCameraAssistPolicy.shouldRelease(0L, 100_000L))
        assertFalse(CornerCameraAssistPolicy.shouldRelease(1000L, 1000L + hold - 1))
        assertTrue(CornerCameraAssistPolicy.shouldRelease(1000L, 1000L + hold))
    }

    @Test
    fun `지원 크기 중 가장 작은 YUV 크기를 고른다`() {
        val ws = listOf(640, 160, 320)
        val hs = listOf(480, 120, 240)
        assertEquals(1, CornerCameraAssistPolicy.pickSmallestIndex(ws, hs))
        assertEquals(-1, CornerCameraAssistPolicy.pickSmallestIndex(emptyList(), emptyList()))
        assertEquals(-1, CornerCameraAssistPolicy.pickSmallestIndex(listOf(1, 2), listOf(1)))
    }
}
