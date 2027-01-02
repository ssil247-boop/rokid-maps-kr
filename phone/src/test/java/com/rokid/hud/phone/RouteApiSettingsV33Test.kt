package com.rokid.hud.phone

import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.3 **API 키 암호화 저장 + 평문 마이그레이션** 단위 테스트.
 *
 * - 저장소/마이그레이션 로직은 [KeyValueStore] 추상화로 분리되어 JVM 에서 그대로 돈다.
 * - 기존 v3.2 이하 평문 `rokid_route_api_prefs` 의 키가 암호화 저장소로 1회 이전되고
 *   평문 키가 삭제되는지, 이미 암호화 저장소에 있는 값은 덮어쓰지 않는지 검증한다.
 */
class RouteApiSettingsV33Test {

    private class FakeStore(initial: Map<String, String> = emptyMap()) : KeyValueStore {
        private val map = LinkedHashMap<String, String>(initial)
        var putCount = 0
        val removedKeys = mutableListOf<String>()

        override fun getString(key: String, defaultValue: String?): String? = map[key] ?: defaultValue
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun putString(key: String, value: String) {
            map[key] = value
            putCount++
        }
        override fun remove(key: String) {
            map.remove(key)
            removedKeys.add(key)
        }
        override fun keys(): Set<String> = map.keys.toSet()
        fun snapshot(): Map<String, String> = map.toMap()
    }

    private val sampleKeys = RouteApiKeys(
        provider = RoutingProvider.NAVER,
        tmapKey = "tmap-key-123",
        odsayKey = "odsay-key-456",
        googleKey = "google-key-789",
        naverClientId = "naver-id",
        naverClientSecret = "naver-secret",
        dataGoKrKey = "datagokr-key",
        seoulSubwayKey = "seoul-key"
    )

    // ── 1. 암호화 저장 정책 ──────────────────────────────────────────────

    @Test
    fun `암호화 저장 정책 - AES256 키 이름과 AES256_GCM 값, MasterKey AES256_GCM`() {
        assertEquals(
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            SecurePrefsSpec.KEY_ENCRYPTION_SCHEME
        )
        assertEquals(
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            SecurePrefsSpec.VALUE_ENCRYPTION_SCHEME
        )
        assertEquals(MasterKey.KeyScheme.AES256_GCM, SecurePrefsSpec.MASTER_KEY_SCHEME)
        assertEquals("rokid_route_api_master_key", SecurePrefsSpec.MASTER_KEY_ALIAS)
    }

    @Test
    fun `암호화 저장 파일은 기존 평문 파일과 다른 이름을 쓴다`() {
        assertEquals("rokid_route_api_prefs", SecurePrefsSpec.LEGACY_PREFS_NAME)
        assertEquals("rokid_route_api_prefs_secure", SecurePrefsSpec.SECURE_PREFS_NAME)
        assertNotEquals(SecurePrefsSpec.LEGACY_PREFS_NAME, SecurePrefsSpec.SECURE_PREFS_NAME)
    }

    // ── 2. 저장·조회 왕복 ────────────────────────────────────────────────

    @Test
    fun `API 키 7종과 제공자 선택을 저장하고 그대로 읽는다`() {
        val store = FakeStore()
        RouteApiSettingsStore.save(store, sampleKeys)
        val loaded = RouteApiSettingsStore.load(store)
        assertEquals(sampleKeys, loaded)
    }

    @Test
    fun `저장 시 앞뒤 공백을 제거한다`() {
        val store = FakeStore()
        RouteApiSettingsStore.save(
            store,
            RouteApiKeys(provider = RoutingProvider.TMAP, tmapKey = "  key  ", odsayKey = " o ")
        )
        val loaded = RouteApiSettingsStore.load(store)
        assertEquals("key", loaded.tmapKey)
        assertEquals("o", loaded.odsayKey)
        assertEquals("", loaded.googleKey)
    }

    @Test
    fun `제공자 기본값 - 제공자를 고른 적이 없고 TMAP 키만 있으면 TMAP을 고른다`() {
        // v3.2 이전 저장소처럼 provider 키 없이 TMAP 키만 있는 경우
        val store = FakeStore(mapOf(RouteApiSettingsStore.KEY_TMAP to "t"))
        assertEquals(RoutingProvider.TMAP, RouteApiSettingsStore.load(store).provider)

        // 사용자가 명시적으로 '자동'을 저장한 경우는 그대로 자동으로 남는다(기존 동작 유지)
        RouteApiSettingsStore.save(store, RouteApiKeys(provider = RoutingProvider.AUTO, tmapKey = "t"))
        assertEquals(RoutingProvider.AUTO, RouteApiSettingsStore.load(store).provider)
    }

    @Test
    fun `제공자 기본값 - Google을 골랐는데 Google 키가 없고 TMAP 키가 있으면 TMAP`() {
        val store = FakeStore()
        RouteApiSettingsStore.save(
            store,
            RouteApiKeys(provider = RoutingProvider.GOOGLE, tmapKey = "t", googleKey = "")
        )
        assertEquals(RoutingProvider.TMAP, RouteApiSettingsStore.load(store).provider)

        RouteApiSettingsStore.save(
            store,
            RouteApiKeys(provider = RoutingProvider.GOOGLE, tmapKey = "t", googleKey = "g")
        )
        assertEquals(RoutingProvider.GOOGLE, RouteApiSettingsStore.load(store).provider)
    }

    @Test
    fun `빈 저장소는 모두 빈 키와 기본값을 돌려준다`() {
        val loaded = RouteApiSettingsStore.load(FakeStore())
        assertEquals(RoutingProvider.AUTO, loaded.provider)
        assertEquals("", loaded.tmapKey)
        assertEquals("", loaded.odsayKey)
        assertEquals("", loaded.googleKey)
        assertEquals("", loaded.naverClientId)
        assertEquals("", loaded.naverClientSecret)
        assertEquals("", loaded.dataGoKrKey)
        assertEquals("", loaded.seoulSubwayKey)
        assertFalse(loaded.hasTransitRealtime)
    }

    // ── 3. 평문 → 암호화 저장소 마이그레이션 ─────────────────────────────

    @Test
    fun `v3_2 평문 키 전부를 암호화 저장소로 옮기고 평문 키를 삭제한다`() {
        val legacy = FakeStore()
        // v3.2 까지의 저장 방식 그대로 기록
        RouteApiSettingsStore.save(legacy, sampleKeys)
        RouteApiSettingsStore.saveSponsorUrl(legacy, "https://example.com/sponsor")
        val legacyBefore = legacy.snapshot()
        // v6.0: API 키 11(서울 T Data·경찰청 신호 키 + 카카오 REST 키 + 오피넷 키) + provider + sponsor_url + 교차로 ID = 14
        // v1.00 (#2): 공공 API 3종(교통링크·브이월드·건축물대장) 키 추가 → 17
        assertEquals(17, legacyBefore.size)
        assertTrue(legacyBefore.keys.containsAll(RouteApiSettingsStore.SECRET_KEYS))

        val secure = FakeStore()
        val migrated = RouteApiSettingsStore.migrateLegacy(secure, legacy)

        assertTrue(migrated)
        // 값이 하나도 빠짐없이 암호화 저장소로 복사됐다
        assertEquals(legacyBefore, secure.snapshot())
        // 평문 저장소는 비었고 삭제 이력이 남는다
        assertTrue(legacy.keys().isEmpty())
        assertEquals(legacyBefore.keys, legacy.removedKeys.toSet())
        // 마이그레이션 후 조회는 암호화 저장소에서 그대로 읽힌다
        assertEquals(sampleKeys, RouteApiSettingsStore.load(secure))
        assertEquals("https://example.com/sponsor", RouteApiSettingsStore.loadSponsorUrl(secure))
    }

    @Test
    fun `평문 키 7종만 있는 최소 경우에도 시크릿 키가 모두 옮겨진다`() {
        val legacy = FakeStore(
            mapOf(
                RouteApiSettingsStore.KEY_TMAP to "t",
                RouteApiSettingsStore.KEY_ODSAY to "o",
                RouteApiSettingsStore.KEY_GOOGLE to "g",
                RouteApiSettingsStore.KEY_NAVER_ID to "nid",
                RouteApiSettingsStore.KEY_NAVER_SECRET to "nsec",
                RouteApiSettingsStore.KEY_DATA_GO_KR to "d",
                RouteApiSettingsStore.KEY_SEOUL_SUBWAY to "s"
            )
        )
        val secure = FakeStore()
        assertTrue(RouteApiSettingsStore.migrateLegacy(secure, legacy))
        assertEquals("t", secure.getString(RouteApiSettingsStore.KEY_TMAP, null))
        assertEquals("o", secure.getString(RouteApiSettingsStore.KEY_ODSAY, null))
        assertEquals("g", secure.getString(RouteApiSettingsStore.KEY_GOOGLE, null))
        assertEquals("nid", secure.getString(RouteApiSettingsStore.KEY_NAVER_ID, null))
        assertEquals("nsec", secure.getString(RouteApiSettingsStore.KEY_NAVER_SECRET, null))
        assertEquals("d", secure.getString(RouteApiSettingsStore.KEY_DATA_GO_KR, null))
        assertEquals("s", secure.getString(RouteApiSettingsStore.KEY_SEOUL_SUBWAY, null))
        assertTrue(legacy.keys().isEmpty())
    }

    @Test
    fun `암호화 저장소에 이미 있는 값은 평문 값으로 덮어쓰지 않는다`() {
        val secure = FakeStore(mapOf(RouteApiSettingsStore.KEY_TMAP to "new-key"))
        val legacy = FakeStore(
            mapOf(
                RouteApiSettingsStore.KEY_TMAP to "old-key",
                RouteApiSettingsStore.KEY_ODSAY to "legacy-odsay"
            )
        )
        assertTrue(RouteApiSettingsStore.migrateLegacy(secure, legacy))
        assertEquals("new-key", secure.getString(RouteApiSettingsStore.KEY_TMAP, null))
        assertEquals("legacy-odsay", secure.getString(RouteApiSettingsStore.KEY_ODSAY, null))
        assertTrue("평문 키는 삭제", legacy.keys().isEmpty())
    }

    @Test
    fun `마이그레이션은 한 번만 하고 두 번째에는 아무것도 쓰지 않는다`() {
        val legacy = FakeStore(mapOf(RouteApiSettingsStore.KEY_TMAP to "t"))
        val secure = FakeStore()
        assertTrue(RouteApiSettingsStore.migrateLegacy(secure, legacy))
        val putsAfterFirst = secure.putCount
        assertFalse(RouteApiSettingsStore.migrateLegacy(secure, legacy))
        assertEquals(putsAfterFirst, secure.putCount)
        assertEquals("t", secure.getString(RouteApiSettingsStore.KEY_TMAP, null))
    }

    @Test
    fun `평문 저장소가 비어 있으면 마이그레이션은 아무 일도 하지 않는다`() {
        val legacy = FakeStore()
        val secure = FakeStore(mapOf(RouteApiSettingsStore.KEY_TMAP to "existing"))
        assertFalse(RouteApiSettingsStore.migrateLegacy(secure, legacy))
        assertEquals(0, secure.putCount)
        assertTrue(legacy.removedKeys.isEmpty())
        assertEquals("existing", secure.getString(RouteApiSettingsStore.KEY_TMAP, null))
    }

    // ── 4. 후원 링크 ─────────────────────────────────────────────────────

    @Test
    fun `후원 링크는 저장 전이면 기본 카카오페이 링크를 돌려준다`() {
        assertEquals(
            RouteApiSettingsStore.DEFAULT_SPONSOR_URL,
            RouteApiSettingsStore.loadSponsorUrl(FakeStore())
        )
        assertEquals("https://qr.kakaopay.com/281006011000037244641399", RouteApiSettings.DEFAULT_SPONSOR_URL)
    }

    @Test
    fun `후원 링크 정규화 - 도메인만 넣으면 https를 붙이고 빈 값은 빈 문자열`() {
        assertEquals("https://example.com/x", RouteApiSettingsStore.normalizeSponsorUrl(" example.com/x "))
        assertEquals("http://example.com", RouteApiSettingsStore.normalizeSponsorUrl("http://example.com"))
        assertEquals("", RouteApiSettingsStore.normalizeSponsorUrl("   "))

        val store = FakeStore()
        RouteApiSettingsStore.saveSponsorUrl(store, "example.com/pay")
        assertEquals("https://example.com/pay", RouteApiSettingsStore.loadSponsorUrl(store))

        RouteApiSettingsStore.saveSponsorUrl(store, "")
        // v6.0 R7-09: 빈 값은 기본 후원 링크로 복구된다
        assertEquals(RouteApiSettingsStore.DEFAULT_SPONSOR_URL, RouteApiSettingsStore.loadSponsorUrl(store))
    }
}
