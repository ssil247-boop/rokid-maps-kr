package com.rokid.hud.phone

import android.content.Context
import com.rokid.hud.shared.guide.EyeComfortPolicy

/**
 * v1.00 (#1 `v1.00-OPENFREEMAP-DUAL-ENGINE-01`) — **폰 지도 엔진 듀얼 토글 정책** (순수 Kotlin, JVM 테스트 대상).
 *
 * - `기존 OSM`(osmdroid 래스터, 기본값 = v0.99 와 동일) / `벡터지도 (3D)`(OpenFreeMap `liberty`/`dark` 포크 +
 *   MapLibre Native Android OpenGL `13.9.0`).
 * - 기본값은 **기존 OSM** — v1.00 첫 배포에서 기존 내비 회귀 0. 실기기에서 벡터 모드를 확인한 뒤 다음 메이저에서
 *   기본 전환 여부를 결정한다(설계 노트 `notes/balni-navi-openfreemap-maplibre-design-2027-01-02.md` Option B).
 * - 벡터 엔진은 **arm64-v8a 만** 포함한다(32비트 기기·저메모리 기기·GL 초기화 실패·스타일 로드 실패 시 세션 폴백 → OSM).
 * - 안경 모듈(`glasses`)에는 MapLibre 를 넣지 않는다 — 안경 APK 는 v0.99 와 동일하게 가볍다.
 */
enum class MapEngine(val key: String, val labelKo: String) {
    OSM("osm", "기존 OSM"),
    VECTOR("vector", "벡터지도 (3D)");

    companion object {
        fun fromKey(key: String?): MapEngine = entries.firstOrNull { it.key == key } ?: OSM
    }
}

/** v1.00: 지도 주간/야간 스타일 설정 — `자동 (일몰 전환)` 은 기존 야간 프로필([EyeComfortPolicy])의 19~07시를 재사용한다. */
enum class MapThemeMode(val key: String, val labelKo: String) {
    AUTO("auto", "자동 (일몰 전환)"),
    DAY("day", "주간"),
    NIGHT("night", "야간");

    companion object {
        fun fromKey(key: String?): MapThemeMode = entries.firstOrNull { it.key == key } ?: AUTO
    }
}

enum class MapStyleKind(val assetPath: String, val labelKo: String) {
    BALNI_DAY("maplibre/balni_day_style.json", "Balni-Day"),
    BALNI_NIGHT("maplibre/balni_night_style.json", "Balni-Night")
}

/** 벡터 엔진이 세션 중 OSM 으로 폴백하게 되는 원인 — 폴백 사유는 CrashRecorder·안내 토스트에 남긴다. */
enum class VectorEngineFailure(val code: String, val messageKo: String) {
    NOT_64BIT("not_64bit", "이 기기는 32비트라 벡터지도를 쓸 수 없어 기존 OSM 으로 표시합니다"),
    LOW_RAM("low_ram", "메모리가 부족한 기기라 기존 OSM 으로 표시합니다"),
    NO_GL("no_gl", "그래픽(GL)을 초기화하지 못해 기존 OSM 으로 표시합니다"),
    STYLE_LOAD_FAILED("style_load_failed", "벡터지도 스타일을 불러오지 못해 기존 OSM 으로 표시합니다"),
    INIT_FAILED("init_failed", "벡터지도 초기화에 실패해 기존 OSM 으로 표시합니다")
}

object MapEnginePolicy {
    const val PREF_NAME = "balni_map_engine_prefs"
    const val KEY_ENGINE = "map_engine"
    const val KEY_THEME = "map_theme"
    const val KEY_TILT = "map_tilt_3d"

    /** OpenFreeMap 공개 인스턴스 — 무료·키 없음·요청 제한 없음. 약관상 고유 UA 를 쓴다. */
    const val OPENFREEMAP_TILEJSON_URL = "https://tiles.openfreemap.org/planet"
    const val VECTOR_USER_AGENT = "BalniNavi/1.00 (Android; com.rokid.hud.phone)"
    /** 항상 표시할 출처 — OpenFreeMap 약관 필수 표기. */
    const val ATTRIBUTION_TEXT = "© OpenFreeMap © OpenStreetMap"
    const val ATTRIBUTION_FULL = "OpenFreeMap © OpenMapTiles Data from OpenStreetMap"
    /** MapLibre 13.x OpenGL 아티팩트 · arm64-v8a 만(armeabi-v7a libmaplibre.so 제외). */
    const val MAPLIBRE_ARTIFACT = "org.maplibre.gl:android-sdk-opengl:13.9.0"
    /** MapLibre 기본 앰비언트 타일 캐시 상한(일반 지도 열람 캐시 — 대량 수집 아님). */
    const val AMBIENT_CACHE_MAX_BYTES = 150L * 1024L * 1024L

    /** 기본 엔진은 기존 OSM(v0.99 동작 그대로). */
    fun defaultEngine(): MapEngine = MapEngine.OSM
    fun defaultTheme(): MapThemeMode = MapThemeMode.AUTO
    fun defaultTilt(): Boolean = true

    /** 벡터 엔진을 쓸 수 있는 기기인가 — 64비트 ABI + 저메모리 아님. */
    fun vectorSupported(is64Bit: Boolean, lowRam: Boolean): Boolean = is64Bit && !lowRam

    /**
     * 이번 세션에서 실제로 그릴 엔진 — 요청이 벡터여도 지원 불가·세션 폴백이면 OSM.
     * 실패 원인을 돌려주므로 호출부가 CrashRecorder 에 남기고 토스트를 띄운다.
     */
    fun resolveEngine(
        requested: MapEngine,
        is64Bit: Boolean,
        lowRam: Boolean,
        sessionFallback: Boolean
    ): MapEngine {
        if (requested != MapEngine.VECTOR) return MapEngine.OSM
        if (sessionFallback) return MapEngine.OSM
        return if (vectorSupported(is64Bit, lowRam)) MapEngine.VECTOR else MapEngine.OSM
    }

    /** 벡터 요청이 OSM 으로 떨어질 때의 사유(폴백이 아니면 null). */
    fun fallbackReason(requested: MapEngine, is64Bit: Boolean, lowRam: Boolean): VectorEngineFailure? {
        if (requested != MapEngine.VECTOR) return null
        if (!is64Bit) return VectorEngineFailure.NOT_64BIT
        if (lowRam) return VectorEngineFailure.LOW_RAM
        return null
    }

    /** 벡터지도 출처 표기가 항상 켜져 있어야 한다(약관 필수). */
    fun attributionEnabled(engine: MapEngine): Boolean = engine == MapEngine.VECTOR

    /** MapLibre 렌더러가 요청한 스타일을 다시 불러야 하는가(같은 스타일이면 재로딩 생략). */
    fun shouldReloadStyle(current: MapStyleKind?, wanted: MapStyleKind): Boolean = current != wanted

    /** 도보 2배 확대(osmdroid scaleX 2.0)는 벡터에서 카메라 줌 +1.0(log2 2)으로 대체한다. */
    fun vectorWalkZoomBonus(walking: Boolean): Double = if (walking) 1.0 else 0.0

    /** 주행 안내 중 3D 기울기 — 유휴·도보·정차에서는 0°(평면)로 부드럽게. 상한 55°. */
    fun tiltFor(drivingGuidance: Boolean, speedKmh: Double, tilt3dEnabled: Boolean): Double {
        if (!tilt3dEnabled || !drivingGuidance) return 0.0
        return if (speedKmh >= 5.0) TILT_DRIVING_DEG else 0.0
    }

    const val TILT_DRIVING_DEG = 45.0
    const val TILT_MAX_DEG = 55.0

    /** 방위 정규화 0..360. */
    fun normalizeBearing(deg: Double): Double {
        if (!deg.isFinite()) return 0.0
        var d = deg % 360.0
        if (d < 0.0) d += 360.0
        return d
    }

    /**
     * v1.00: osmdroid 캔버스 회전각(`setMapOrientation(deg)` = −진행방위) → MapLibre 카메라 `bearing`(진행 방위).
     * 실기기에서 좌·우회전 시 좌표로 방향을 확인하는 항목(설계 노트 §6.3·§7).
     */
    fun vectorBearingDegFromOsmOrientation(osmOrientationDeg: Double): Double = normalizeBearing(-osmOrientationDeg)

    /** 벡터지도에서 내 위치를 화면 32% 아래에 두기 위한 CameraPosition 위쪽 패딩(px). */
    fun vectorPaddingTopPx(userOffsetPx: Int): Int = (userOffsetPx.coerceAtLeast(0) * 2)
}

/** v1.00: 주간/야간 스타일 결정 — `자동` 은 기존 [EyeComfortPolicy] 야간 기준(19시~07시)과 터널 진입을 재사용한다. */
object MapThemeSchedulePolicy {
    const val NIGHT_START_HOUR = EyeComfortPolicy.NIGHT_START_HOUR
    const val NIGHT_END_HOUR = EyeComfortPolicy.NIGHT_END_HOUR

    fun isNight(hourOfDay: Int, inTunnel: Boolean = false): Boolean {
        if (inTunnel) return true
        val h = ((hourOfDay % 24) + 24) % 24
        return h >= NIGHT_START_HOUR || h < NIGHT_END_HOUR
    }

    fun styleFor(mode: MapThemeMode, hourOfDay: Int, inTunnel: Boolean = false): MapStyleKind = when (mode) {
        MapThemeMode.DAY -> MapStyleKind.BALNI_DAY
        MapThemeMode.NIGHT -> MapStyleKind.BALNI_NIGHT
        MapThemeMode.AUTO -> if (isNight(hourOfDay, inTunnel)) MapStyleKind.BALNI_NIGHT else MapStyleKind.BALNI_DAY
    }
}

/** v1.00: 지도 엔진·테마·3D 기울기 설정 저장(SharedPreferences) — 값이 깨져도 기본값으로 안전 복구. */
object MapEngineSettings {
    fun loadEngine(context: Context): MapEngine = try {
        MapEngine.fromKey(context.getSharedPreferences(MapEnginePolicy.PREF_NAME, Context.MODE_PRIVATE)
            .getString(MapEnginePolicy.KEY_ENGINE, MapEnginePolicy.defaultEngine().key))
    } catch (_: Exception) { MapEnginePolicy.defaultEngine() }

    fun saveEngine(context: Context, engine: MapEngine) {
        try {
            context.getSharedPreferences(MapEnginePolicy.PREF_NAME, Context.MODE_PRIVATE).edit()
                .putString(MapEnginePolicy.KEY_ENGINE, engine.key).apply()
        } catch (_: Exception) {}
    }

    fun loadTheme(context: Context): MapThemeMode = try {
        MapThemeMode.fromKey(context.getSharedPreferences(MapEnginePolicy.PREF_NAME, Context.MODE_PRIVATE)
            .getString(MapEnginePolicy.KEY_THEME, MapEnginePolicy.defaultTheme().key))
    } catch (_: Exception) { MapEnginePolicy.defaultTheme() }

    fun saveTheme(context: Context, mode: MapThemeMode) {
        try {
            context.getSharedPreferences(MapEnginePolicy.PREF_NAME, Context.MODE_PRIVATE).edit()
                .putString(MapEnginePolicy.KEY_THEME, mode.key).apply()
        } catch (_: Exception) {}
    }

    fun loadTilt3d(context: Context): Boolean = try {
        context.getSharedPreferences(MapEnginePolicy.PREF_NAME, Context.MODE_PRIVATE)
            .getBoolean(MapEnginePolicy.KEY_TILT, MapEnginePolicy.defaultTilt())
    } catch (_: Exception) { MapEnginePolicy.defaultTilt() }

    fun saveTilt3d(context: Context, enabled: Boolean) {
        try {
            context.getSharedPreferences(MapEnginePolicy.PREF_NAME, Context.MODE_PRIVATE).edit()
                .putBoolean(MapEnginePolicy.KEY_TILT, enabled).apply()
        } catch (_: Exception) {}
    }
}
