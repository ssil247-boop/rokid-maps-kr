package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.6 단위 테스트 — **도착 시 자동 종료 정책**([AutoExitOnArrivalPolicy] · [AutoExitSequencer]) ·
 * 설정([AutoExitOnArrivalSetting]).
 */
class AutoExitOnArrivalPolicyTest {

    private fun memStore() = object : KeyValueStore {
        private val m = HashMap<String, String>()
        override fun getString(key: String, defaultValue: String?): String? = m[key] ?: defaultValue
        override fun contains(key: String): Boolean = m.containsKey(key)
        override fun putString(key: String, value: String) { m[key] = value }
        override fun remove(key: String) { m.remove(key) }
        override fun keys(): Set<String> = m.keys.toSet()
    }

    // ── 1. 도착 문구 판정 ──────────────────────────────────────────────────

    @Test
    fun `도착·목적지 도착·안내 종료 문구는 도착으로 판정한다`() {
        for (t in listOf(
            "목적지 도착",
            "목적지에 도착했습니다",
            "도착",
            "도착했습니다",
            "도착하였습니다",
            "안내를 종료합니다",
            "안내 종료합니다",
            "안내가 종료되었습니다",
            "길안내를 마칩니다",
            "네이버지도 목적지 도착"
        )) {
            assertTrue("text=$t", AutoExitOnArrivalPolicy.isArrivalText(t))
        }
    }

    @Test
    fun `v6_6 안내종료 버튼 라벨은 도착 문구가 아니다`() {
        // v6.6: 네이버지도 차량 알림의 `안내종료` 버튼 라벨(또는 `안내 종료` 버튼)만 단독으로 오면 도착이 아니다
        for (t in listOf("안내종료", "안내 종료", "안내종료하기", "안내 종료하기", "종료")) {
            assertTrue("button=$t", AutoExitOnArrivalPolicy.isActionButtonLabel(t))
            assertFalse("button=$t", AutoExitOnArrivalPolicy.isArrivalText(t))
        }
        // 차량 안내 알림 조합에 버튼 라벨이 섞여도 도착이 아니다
        assertFalse(
            AutoExitOnArrivalPolicy.isArrivalText("69m 경인교육대학교 6.8km · 오후 3:10 · 19분 안내종료")
        )
        assertFalse(
            AutoExitOnArrivalPolicy.isArrivalText("69m 경인교육대학교 6.8km · 오후 3:10 · 19분 안내 종료")
        )
        // 실제 종료·도착 문장은 그대로 도착으로 판정한다
        for (t in listOf("안내를 종료합니다", "안내 종료합니다", "안내 종료되었습니다", "목적지 도착", "도착했습니다")) {
            assertTrue("arrival=$t", AutoExitOnArrivalPolicy.isArrivalText(t))
        }
    }

    @Test
    fun `도착 예정 시각·남은 거리 문구는 도착이 아니다`() {
        for (t in listOf(
            "도착 19:12",
            "도착 19:12 · 38분 · 24.5km",
            "도착 예정 19:12 · 38분",
            "오후 7:12 도착",
            "19:12 도착 예정",
            "도착까지 300m",
            "만수사거리 · 우회전 · 300m",
            "단속 250m (50km/h)",
            "",
            null
        )) {
            assertFalse("text=$t", AutoExitOnArrivalPolicy.isArrivalText(t))
        }
    }

    // ── 2. 카운트다운·타이머 ────────────────────────────────────────────────

    @Test
    fun `유예 카운트다운은 5초이고 남은 초 문구가 맞다`() {
        assertEquals(5000L, AutoExitOnArrivalPolicy.AUTO_EXIT_DELAY_MS)
        val c = AutoExitOnArrivalPolicy.startCountdown(AutoExitOnArrivalPolicy.REASON_SELF_NAV, 1_000L)
        assertTrue(c.active)
        assertEquals(6_000L, c.triggerAtMs)
        assertEquals(5, AutoExitOnArrivalPolicy.remainingSeconds(c.triggerAtMs, 1_000L))
        assertEquals("도착했습니다 — 5초 후 자동 종료 (취소 가능)", AutoExitOnArrivalPolicy.countdownBannerText(c, 1_000L))
        assertEquals(AutoExitOnArrivalPolicy.COUNTDOWN_MESSAGE, AutoExitOnArrivalPolicy.bannerText(5))
        assertEquals("도착했습니다 — 3초 후 자동 종료 (취소 가능)", AutoExitOnArrivalPolicy.bannerText(3))
        assertEquals(0, AutoExitOnArrivalPolicy.remainingSeconds(c.triggerAtMs, 9_999L))
        assertFalse(AutoExitOnArrivalPolicy.shouldFire(c, true, 5_999L))
        assertTrue(AutoExitOnArrivalPolicy.shouldFire(c, true, 6_000L))
        assertFalse(AutoExitOnArrivalPolicy.shouldFire(c, false, 6_000L))
    }

    @Test
    fun `설정은 기본 ON 이고 저장값을 읽는다`() {
        val s = memStore()
        assertTrue(AutoExitOnArrivalSetting.load(s))
        assertTrue(AutoExitOnArrivalSetting.DEFAULT_ON)
        AutoExitOnArrivalSetting.save(s, false)
        assertFalse(AutoExitOnArrivalSetting.load(s))
        AutoExitOnArrivalSetting.save(s, true)
        assertTrue(AutoExitOnArrivalSetting.load(s))
        assertEquals("auto_exit_on_arrival_enabled", AutoExitOnArrivalSetting.KEY_AUTO_EXIT_ON_ARRIVAL)
        AutoExitOnArrivalSetting.invalidateCache()
    }

    // ── 3. 순서기(1회만 · OFF 0건 · 취소) ────────────────────────────────────

    @Test
    fun `기본 ON — 도착 후 5초가 지나면 정확히 한 번만 발동한다`() {
        val seq = AutoExitSequencer()
        val t0 = 10_000L
        assertTrue(seq.onArrival(AutoExitOnArrivalPolicy.REASON_SELF_NAV, t0, settingOn = true))
        assertTrue(seq.isCountingDown)
        // 5초 전에는 발동하지 않는다
        assertFalse(seq.tick(t0 + 4_999L, settingOn = true))
        assertEquals(0, seq.fireCount)
        // 같은 도착으로 중복 예약 0건
        assertFalse(seq.onArrival(AutoExitOnArrivalPolicy.REASON_SELF_NAV, t0 + 1_000L, settingOn = true))
        // 5초 경과 — 1회 발동
        assertTrue(seq.tick(t0 + 5_000L, settingOn = true))
        assertEquals(1, seq.fireCount)
        // 두 번·세 번 불러도 다시 발동하지 않는다 (1회만!)
        assertFalse(seq.tick(t0 + 6_000L, settingOn = true))
        assertFalse(seq.tick(t0 + 60_000L, settingOn = true))
        assertEquals(1, seq.fireCount)
        // 종료된 뒤 같은 세션에서 다시 예약되지 않는다
        assertFalse(seq.onArrival(AutoExitOnArrivalPolicy.REASON_SELF_NAV, t0 + 70_000L, settingOn = true))
        // 새 안내 시작(reset) 뒤에는 다시 동작
        seq.reset()
        assertTrue(seq.onArrival(AutoExitOnArrivalPolicy.REASON_SELF_NAV, t0 + 100_000L, settingOn = true))
    }

    @Test
    fun `설정 OFF — 도착 이벤트가 와도 종료 0건`() {
        val seq = AutoExitSequencer()
        assertFalse(seq.onArrival(AutoExitOnArrivalPolicy.REASON_SELF_NAV, 1_000L, settingOn = false))
        assertFalse(seq.isCountingDown)
        assertFalse(seq.tick(1_000L + 5_000L, settingOn = false))
        assertFalse(seq.tick(1_000L + 10_000L, settingOn = false))
        assertEquals(0, seq.fireCount)
        // 카운트다운 중 설정을 끄면 발동하지 않는다
        val seq2 = AutoExitSequencer()
        assertTrue(seq2.onArrival(AutoExitOnArrivalPolicy.REASON_MIRROR_ARRIVAL_TEXT, 1_000L, settingOn = true))
        assertFalse(seq2.tick(1_000L + 5_000L, settingOn = false))
        assertEquals(0, seq2.fireCount)
    }

    @Test
    fun `카운트다운 중 취소하면 종료하지 않고 같은 도착으로 다시 발동하지 않는다`() {
        val seq = AutoExitSequencer()
        assertTrue(seq.onArrival(AutoExitOnArrivalPolicy.REASON_SELF_NAV, 5_000L, settingOn = true))
        assertTrue(seq.cancel())
        assertFalse(seq.isCountingDown)
        assertFalse(seq.tick(5_000L + 5_000L, settingOn = true))
        assertFalse(seq.tick(5_000L + 9_000L, settingOn = true))
        assertEquals(0, seq.fireCount)
        // 취소한 뒤 같은 도착에 대한 지연 트리거(알림 제거 등)도 무시된다
        assertFalse(seq.onArrival(AutoExitOnArrivalPolicy.REASON_MIRROR_NOTI_REMOVED, 6_000L, settingOn = true))
        // 취소할 게 없으면 false
        assertFalse(seq.cancel())
    }

    @Test
    fun `도착 문구 뒤 알림이 사라졌을 때만 제거 트리거가 참이다`() {
        assertTrue(AutoExitOnArrivalPolicy.mirrorRemovedAfterArrival(true))
        assertFalse(AutoExitOnArrivalPolicy.mirrorRemovedAfterArrival(false))
    }
}
