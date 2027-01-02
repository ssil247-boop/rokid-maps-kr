package com.rokid.hud.phone

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.util.Locale

enum class RoutingProvider(val key: String, val labelKo: String) {
    AUTO("auto", "자동 (입력한 키 우선)"),
    NAVER("naver", "네이버 지도 (한국 차량·주소·지도 타일)"),
    KAKAO("kakao", "카카오모빌리티 (한국 차량 경로·통행료)"),
    OSRM("osrm", "무료 OSRM (차량·도보·자전거)"),
    TMAP("tmap", "TMAP (한국 차량·도보·대중교통)"),
    ODSAY("odsay", "ODsay (한국 대중교통)"),
    GOOGLE("google", "Google Directions (전체 모드)");

    companion object {
        fun fromKey(key: String?): RoutingProvider = entries.firstOrNull { it.key == key } ?: AUTO
    }
}

data class RouteApiKeys(
    val provider: RoutingProvider = RoutingProvider.AUTO,
    val tmapKey: String = "",
    val odsayKey: String = "",
    val googleKey: String = "",
    /** NAVER Cloud Platform Maps Application Client ID (x-ncp-apigw-api-key-id) */
    val naverClientId: String = "",
    /** NAVER Cloud Platform Maps Application Client Secret (x-ncp-apigw-api-key) */
    val naverClientSecret: String = "",
    /** 공공데이터포털(data.go.kr) 인증키 — 국토교통부 TAGO 버스 도착 정보 */
    val dataGoKrKey: String = "",
    /** 서울 열린데이터광장 실시간 지하철 도착 정보 인증키 (본인이 발급받은 키만 사용) */
    val seoulSubwayKey: String = "",
    /** v5.0: 서울 T Data(서울교통빅데이터) 신호제어기 신호정보·잔여시간 Open API 인증키 */
    val seoulTDataKey: String = "",
    /** v5.0: 경찰청 신호 개방 데이터(공공데이터포털) 인증키 — 인천 교차로 TOD 계획 */
    val policeSignalKey: String = "",
    /** v5.0: 서울 T Data 신호 조회용 교차로 ID(itstId, 5자리, 선택 — 사용자가 아는 경우만) */
    val seoulSignalItstId: String = "",
    /** v5.3: 카카오디벨로퍼스 REST API 키 — 카카오모빌리티 길찾기(차량) · 카카오 로컬 장소 검색(카카오맵 설정 시) */
    val kakaoRestKey: String = "",
    /** v6.0 S4-08: 오피넷(한국석유공사) 주유소 가격 인증키 — 평문 prefs 에서 암호화 저장소로 이전 */
    val opinetKey: String = "",
    /** v1.00 (#2 `v1.00-USER-KEY-PUBLIC-APIS-01`): 교통링크 OpenAPI(15056674) 본인 키 */
    val trafficLinkKey: String = "",
    /** v1.00 (#2): 브이월드(vworld) 오픈API 본인 키 — 역지오코딩(일 4만 건), 저장·캐시 금지 */
    val vworldKey: String = "",
    /** v1.00 (#2): 건축물대장(15134735) 본인 키 — 건축HUB 표제부 높이 보강(일 1만 건) */
    val buildingLedgerKey: String = ""
) {
    val hasTmap: Boolean get() = tmapKey.isNotBlank()
    val hasOdsay: Boolean get() = odsayKey.isNotBlank()
    val hasGoogle: Boolean get() = googleKey.isNotBlank()
    val hasNaver: Boolean get() = naverClientId.isNotBlank() && naverClientSecret.isNotBlank()
    val hasDataGoKr: Boolean get() = dataGoKrKey.isNotBlank()
    val hasSeoulSubway: Boolean get() = seoulSubwayKey.isNotBlank()
    /** v5.0: 서울 T Data 신호등 API 사용 가능 여부 */
    val hasSeoulTData: Boolean get() = seoulTDataKey.isNotBlank()
    /** v5.0: 경찰청 신호 개방 데이터 키 사용 가능 여부 */
    val hasPoliceSignal: Boolean get() = policeSignalKey.isNotBlank()
    /** v5.3: 카카오 REST API 키 사용 가능 여부(카카오모빌리티 길찾기·카카오 로컬 검색) */
    val hasKakao: Boolean get() = kakaoRestKey.isNotBlank()
    /** v1.00: 공공 API 3종(교통링크·브이월드·건축물대장) — 비어 있으면 각 클라이언트가 아무 요청도 하지 않는다 */
    val hasTrafficLink: Boolean get() = trafficLinkKey.isNotBlank()
    val hasVworld: Boolean get() = vworldKey.isNotBlank()
    val hasBuildingLedger: Boolean get() = buildingLedgerKey.isNotBlank()

    /** True when at least one source can give real-time transit arrivals. */
    val hasTransitRealtime: Boolean get() = hasDataGoKr || hasSeoulSubway

    /** v0.95 (#6): 경로 API 키가 하나라도 입력돼 있는가 — 개인 API 키 필수 안내 배너 판정용 */
    val hasAnyRouteKey: Boolean get() = hasTmap || hasOdsay || hasGoogle || hasNaver || hasKakao

    /**
     * 실제로 시도할 경로 엔진. Google을 골랐는데 Google 키가 없고 TMAP 키가 있으면
     * 실패하는 Google 대신 TMAP을 기본으로 쓴다.
     */
    val effectiveProvider: RoutingProvider
        get() = if (provider == RoutingProvider.GOOGLE && !hasGoogle && hasTmap) RoutingProvider.TMAP else provider
}

/**
 * v3.3: 키-값 저장소 추상화.
 *
 * 실제 폰에서는 [SecurePrefsFactory] 가 만든 `EncryptedSharedPreferences`(AES256-GCM)를 감싸고,
 * JVM 단위 테스트에서는 메모리 기반 가짜 저장소를 넣어 마이그레이션·저장 정책을 그대로 검증한다.
 */
interface KeyValueStore {
    fun getString(key: String, defaultValue: String?): String?
    fun contains(key: String): Boolean
    /** 동기(commit) 저장 — 마이그레이션 중 값이 사라지지 않게 한다. */
    fun putString(key: String, value: String)
    fun remove(key: String)
    fun keys(): Set<String>
}

class SharedPreferencesKeyValueStore(private val prefs: SharedPreferences) : KeyValueStore {
    override fun getString(key: String, defaultValue: String?): String? = try {
        prefs.getString(key, defaultValue)
    } catch (_: ClassCastException) {
        defaultValue
    }

    override fun contains(key: String): Boolean = prefs.contains(key)

    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).commit()
    }

    override fun remove(key: String) {
        prefs.edit().remove(key).commit()
    }

    override fun keys(): Set<String> = prefs.all.keys.toSet()
}

/**
 * v3.3 암호화 저장소 정책 상수.
 * - 파일 이름: `rokid_route_api_prefs_secure` (기존 평문 `rokid_route_api_prefs` 와 분리)
 * - 마스터 키: Android Keystore alias `rokid_route_api_master_key` (AES256_GCM)
 * - 키 이름 암호화: AES256_SIV / 값 암호화: AES256_GCM (AndroidX Security)
 */
object SecurePrefsSpec {
    const val SECURE_PREFS_NAME = "rokid_route_api_prefs_secure"
    const val LEGACY_PREFS_NAME = "rokid_route_api_prefs"
    const val MASTER_KEY_ALIAS = "rokid_route_api_master_key"
    val KEY_ENCRYPTION_SCHEME = EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV
    val VALUE_ENCRYPTION_SCHEME = EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    val MASTER_KEY_SCHEME = MasterKey.KeyScheme.AES256_GCM
}

/**
 * `EncryptedSharedPreferences` 생성기.
 * Keystore 를 쓸 수 없는 환경(에뮬레이터·테스트 등)에서는 비공개 SharedPreferences 로 대체해 앱이 죽지 않게 한다.
 */
object SecurePrefsFactory {
    private const val TAG = "SecurePrefs"

    @Volatile
    private var cachedStore: KeyValueStore? = null

    fun getOrCreate(context: Context): KeyValueStore {
        cachedStore?.let { return it }
        synchronized(this) {
            cachedStore?.let { return it }
            val app = context.applicationContext ?: context
            val store = try {
                openEncrypted(app)
            } catch (e: Exception) {
                Log.w(TAG, "EncryptedSharedPreferences unavailable (${e.javaClass.simpleName}: ${e.message}) — using private fallback")
                SharedPreferencesKeyValueStore(
                    app.getSharedPreferences(SecurePrefsSpec.SECURE_PREFS_NAME, Context.MODE_PRIVATE)
                )
            }
            cachedStore = store
            return store
        }
    }

    /** 실제 EncryptedSharedPreferences(AES256_SIV 키 이름 / AES256_GCM 값)를 연다. */
    fun openEncrypted(context: Context): KeyValueStore {
        val masterKey = MasterKey.Builder(context, SecurePrefsSpec.MASTER_KEY_ALIAS)
            .setKeyScheme(SecurePrefsSpec.MASTER_KEY_SCHEME)
            .build()
        val prefs = EncryptedSharedPreferences.create(
            context,
            SecurePrefsSpec.SECURE_PREFS_NAME,
            masterKey,
            SecurePrefsSpec.KEY_ENCRYPTION_SCHEME,
            SecurePrefsSpec.VALUE_ENCRYPTION_SCHEME
        )
        return SharedPreferencesKeyValueStore(prefs)
    }

    /** 테스트에서 캐시를 비운다. */
    fun resetForTests() {
        cachedStore = null
    }
}

/**
 * v3.3: API 키 저장·조회·평문 마이그레이션의 **순수 로직**.
 * 안드로이드 API 에 의존하지 않으므로 JVM 단위 테스트에서 그대로 검증한다.
 */
object RouteApiSettingsStore {
    const val KEY_PROVIDER = "provider"
    const val KEY_TMAP = "tmap_app_key"
    const val KEY_ODSAY = "odsay_api_key"
    const val KEY_GOOGLE = "google_api_key"
    const val KEY_NAVER_ID = "naver_client_id"
    const val KEY_NAVER_SECRET = "naver_client_secret"
    const val KEY_DATA_GO_KR = "data_go_kr_key"
    const val KEY_SEOUL_SUBWAY = "seoul_subway_key"
    const val KEY_SPONSOR_URL = "sponsor_url"
    /** v5.0: 서울 T Data / 경찰청 신호 개방 데이터 / 서울 교차로 ID */
    const val KEY_SEOUL_TDATA = "seoul_tdata_key"
    const val KEY_POLICE_SIGNAL = "police_signal_key"
    const val KEY_SEOUL_ITST = "seoul_signal_itst_id"
    /** v5.3: 카카오디벨로퍼스 REST API 키(카카오모빌리티 길찾기 · 카카오 로컬) */
    const val KEY_KAKAO_REST = "kakao_rest_api_key"
    /** v6.0 S4-08: 오피넷 인증키 */
    const val KEY_OPINET = "opinet_key"
    /** v1.00 (#2): 공공 API 3종 본인 키 */
    const val KEY_TRAFFIC_LINK = "traffic_link_key"
    const val KEY_VWORLD = "vworld_key"
    const val KEY_BUILDING_LEDGER = "building_ledger_key"

    /** v3.2 이하 평문 저장소에 있던 API 키·비밀값 키 목록. */
    val SECRET_KEYS = listOf(
        KEY_TMAP, KEY_ODSAY, KEY_GOOGLE, KEY_NAVER_ID, KEY_NAVER_SECRET,
        KEY_DATA_GO_KR, KEY_SEOUL_SUBWAY, KEY_SEOUL_TDATA, KEY_POLICE_SIGNAL, KEY_KAKAO_REST, KEY_OPINET,
        KEY_TRAFFIC_LINK, KEY_VWORLD, KEY_BUILDING_LEDGER
    )

    /** 기본 후원 링크 — 성실님 카카오페이 송금 QR 링크 */
    const val DEFAULT_SPONSOR_URL = "https://qr.kakaopay.com/281006011000037244641399"

    fun load(store: KeyValueStore): RouteApiKeys {
        val tmap = store.getString(KEY_TMAP, "") ?: ""
        val odsay = store.getString(KEY_ODSAY, "") ?: ""
        val google = store.getString(KEY_GOOGLE, "") ?: ""
        val naverId = store.getString(KEY_NAVER_ID, "") ?: ""
        val naverSecret = store.getString(KEY_NAVER_SECRET, "") ?: ""
        val dataGoKr = store.getString(KEY_DATA_GO_KR, "") ?: ""
        val seoulSubway = store.getString(KEY_SEOUL_SUBWAY, "") ?: ""
        val seoulTData = store.getString(KEY_SEOUL_TDATA, "") ?: ""
        val policeSignal = store.getString(KEY_POLICE_SIGNAL, "") ?: ""
        val seoulItst = store.getString(KEY_SEOUL_ITST, "") ?: ""
        val kakaoRest = store.getString(KEY_KAKAO_REST, "") ?: ""
        val opinet = store.getString(KEY_OPINET, "") ?: ""
        val trafficLink = store.getString(KEY_TRAFFIC_LINK, "") ?: ""
        val vworld = store.getString(KEY_VWORLD, "") ?: ""
        val buildingLedger = store.getString(KEY_BUILDING_LEDGER, "") ?: ""
        val savedProvider = store.getString(KEY_PROVIDER, null)
        val storedProvider = if (savedProvider.isNullOrBlank()) RoutingProvider.AUTO else RoutingProvider.fromKey(savedProvider)
        val hasTmap = tmap.isNotBlank()
        val hasGoogle = google.isNotBlank()
        // 기본 경로 엔진: 엔진을 고른 적이 없거나, Google을 골랐는데 Google 키가 없고 TMAP 키가 있으면 TMAP을 기본으로 쓴다.
        val provider = when {
            storedProvider == RoutingProvider.GOOGLE && !hasGoogle && hasTmap -> RoutingProvider.TMAP
            savedProvider.isNullOrBlank() && hasTmap && !hasGoogle -> RoutingProvider.TMAP
            else -> storedProvider
        }
        return RouteApiKeys(
            provider = provider,
            tmapKey = tmap,
            odsayKey = odsay,
            googleKey = google,
            naverClientId = naverId,
            naverClientSecret = naverSecret,
            dataGoKrKey = dataGoKr,
            seoulSubwayKey = seoulSubway,
            seoulTDataKey = seoulTData,
            policeSignalKey = policeSignal,
            seoulSignalItstId = seoulItst,
            kakaoRestKey = kakaoRest,
            opinetKey = opinet,
            trafficLinkKey = trafficLink,
            vworldKey = vworld,
            buildingLedgerKey = buildingLedger
        )
    }

    fun save(store: KeyValueStore, keys: RouteApiKeys) {
        store.putString(KEY_PROVIDER, keys.provider.key)
        store.putString(KEY_TMAP, keys.tmapKey.trim())
        store.putString(KEY_ODSAY, keys.odsayKey.trim())
        store.putString(KEY_GOOGLE, keys.googleKey.trim())
        store.putString(KEY_NAVER_ID, keys.naverClientId.trim())
        store.putString(KEY_NAVER_SECRET, keys.naverClientSecret.trim())
        store.putString(KEY_DATA_GO_KR, keys.dataGoKrKey.trim())
        store.putString(KEY_SEOUL_SUBWAY, keys.seoulSubwayKey.trim())
        store.putString(KEY_SEOUL_TDATA, keys.seoulTDataKey.trim())
        store.putString(KEY_POLICE_SIGNAL, keys.policeSignalKey.trim())
        store.putString(KEY_SEOUL_ITST, keys.seoulSignalItstId.trim())
        store.putString(KEY_KAKAO_REST, keys.kakaoRestKey.trim())
        store.putString(KEY_OPINET, keys.opinetKey.trim())
        store.putString(KEY_TRAFFIC_LINK, keys.trafficLinkKey.trim())
        store.putString(KEY_VWORLD, keys.vworldKey.trim())
        store.putString(KEY_BUILDING_LEDGER, keys.buildingLedgerKey.trim())
    }

    /** 후원 버튼(`커피 한 잔 후원하기`)에 연결할 링크 — 기본값은 카카오페이 송금 링크. */
    fun loadSponsorUrl(store: KeyValueStore): String {
        // v6.0 R7-09: 빈 값으로 저장돼도 후원 버튼이 죽지 않게 기본 링크로 복구한다
        val stored = store.getString(KEY_SPONSOR_URL, "")?.trim().orEmpty()
        return stored.ifBlank { DEFAULT_SPONSOR_URL }
    }

    fun saveSponsorUrl(store: KeyValueStore, url: String) {
        store.putString(KEY_SPONSOR_URL, normalizeSponsorUrl(url))
    }

    fun normalizeSponsorUrl(url: String): String {
        val trimmed = url.trim()
        return when {
            trimmed.isBlank() -> ""
            trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> trimmed
            trimmed.contains(".") && !trimmed.contains(" ") -> "https://$trimmed"
            else -> trimmed
        }
    }

    /**
     * v3.2 이하 평문 `rokid_route_api_prefs` 의 값을 암호화 저장소로 **한 번만** 옮기고
     * 평문 저장소의 키를 모두 삭제한다.
     *
     * - 암호화 저장소에 이미 있는 키는 덮어쓰지 않는다(새 값 우선).
     * - 평문에 남은 키는 값 이전 성공 여부와 관계없이 삭제해 평문 비밀값을 남기지 않는다.
     * - 옮기거나 지운 키가 있었으면 true, 이미 비어 있으면 false.
     */
    @Synchronized
    fun migrateLegacy(secure: KeyValueStore, legacy: KeyValueStore): Boolean {
        val legacyKeys = legacy.keys().toList()
        if (legacyKeys.isEmpty()) return false

        for (k in legacyKeys) {
            val value = legacy.getString(k, null)
            if (value != null && !secure.contains(k)) {
                secure.putString(k, value)
            }
        }
        // 평문 저장소에는 키를 남기지 않는다.
        for (k in legacyKeys) {
            legacy.remove(k)
        }
        return true
    }
}

/**
 * Stores routing / map API keys entered by the user on this phone only.
 * Keys are never compiled into the APK and never shared with the glasses.
 *
 * v3.3: 저장소를 AndroidX Security `EncryptedSharedPreferences`(AES256_GCM / MasterKey)로 전환.
 * 기존(v3.2 이하) 평문 `rokid_route_api_prefs` 값은 최초 접근 시 암호화 저장소로 자동 이전하고
 * 평문 키를 삭제한다.
 */
object RouteApiSettings {
    const val DEFAULT_SPONSOR_URL = RouteApiSettingsStore.DEFAULT_SPONSOR_URL

    private fun store(context: Context): KeyValueStore {
        val app = context.applicationContext ?: context
        val secure = SecurePrefsFactory.getOrCreate(app)
        val legacy = SharedPreferencesKeyValueStore(
            app.getSharedPreferences(SecurePrefsSpec.LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
        )
        RouteApiSettingsStore.migrateLegacy(secure, legacy)
        return secure
    }

    fun load(context: Context): RouteApiKeys = RouteApiSettingsStore.load(store(context))

    /** 후원 버튼(`커피 한 잔 후원하기`)에 연결할 링크 — 기본값은 카카오페이 송금 링크. */
    fun loadSponsorUrl(context: Context): String = RouteApiSettingsStore.loadSponsorUrl(store(context))

    fun saveSponsorUrl(context: Context, url: String) {
        RouteApiSettingsStore.saveSponsorUrl(store(context), url)
    }

    fun save(context: Context, keys: RouteApiKeys) {
        RouteApiSettingsStore.save(store(context), keys)
    }
}

/** Thrown when the chosen mode needs an API key that the user has not entered yet. */
class RouteApiKeyRequiredException(message: String) : RuntimeException(message)
