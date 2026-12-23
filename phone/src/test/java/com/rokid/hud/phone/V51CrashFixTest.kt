package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v5.1 **길안내 시작 즉시 종료(크래시) 수정 · edge-to-edge 인셋 · 지도 기본 중심** 단위 테스트.
 *
 * 사용자 신고(2026-12-19): "왜 폰앱 길안내시 다운되지?" → "바로 꺼져. 맵이 안뜨는거아냐?"
 *
 * 1) **진짜 원인** — v3.6 에서 `NavigationManager.laneTurnsAt()` 이
 *    `currentStepIndex.coerceIn(0, steps.size - 1)` 을 먼저 부르게 바뀌었다.
 *    `길안내 시작` 직후 경로 계산 중에는 `isNavigating=true` 인데 `steps` 가 아직 비어 있어
 *    `coerceIn(0, -1)` → IllegalArgumentException 으로 첫 GPS fix 에서 앱이 즉사했다.
 *    (v3.0~v3.5 는 `currentGuidanceTurn()` 이 `steps.isEmpty()` 를 걸러 안전했다.)
 * 2) **edge-to-edge** — Android 15/16(targetSdk 36)에서 헤더가 상태바에 반쯤 가려지던 문제.
 * 3) **지도 파란 바다** — 위치 수신 전 osmdroid 기본 중심 (0,0) 에 지도가 놓이던 문제.
 */
class V51CrashFixTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative (cwd=${File("").absolutePath})")
    }

    // ── 1. 길안내 시작 직후 크래시 (스텝 0개 + isNavigating) ────────────────

    @Test
    fun `옛 coerceIn 은 빈 스텝 목록에서 IllegalArgumentException 으로 앱을 죽였다`() {
        // 회귀 재현 — v3.6 부터 v5.0 까지의 `currentStepIndex.coerceIn(0, steps.size - 1)`.
        val crash = runCatching { 0.coerceIn(0, 0 - 1) }
        assertTrue("빈 스텝 목록이면 옛 코드는 IllegalArgumentException 을 던졌다", crash.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun `StepIndexGuard 는 빈 스텝 목록에서 null 을 돌려주고 절대 예외를 내지 않는다`() {
        // 경로 계산 중: isNavigating=true, steps 비어 있음 → 안전하게 null
        assertNull(StepIndexGuard.indexOrNull(0, 0))
        assertNull(StepIndexGuard.indexOrNull(3, 0))
        assertNull(StepIndexGuard.indexOrNull(-1, 0))
        assertNull(StepIndexGuard.nextIndexOrNull(0, 0))
        // 스텝이 있으면 0..size-1 로 가둔다
        assertEquals(0, StepIndexGuard.indexOrNull(0, 3))
        assertEquals(2, StepIndexGuard.indexOrNull(9, 3))
        assertEquals(1, StepIndexGuard.nextIndexOrNull(0, 3))
        assertEquals(2, StepIndexGuard.nextIndexOrNull(2, 3))
        assertNull(StepIndexGuard.nextIndexOrNull(0, -2))
    }

    @Test
    fun `laneTurnsAt 은 스텝이 비어 있을 때 조기 반환하고 nextIndex 도 안전 가드를 쓴다`() {
        val nav = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText()
        // v0.70: laneTurnsAt 은 laneTurnsInternal 로 위임 — 본문은 laneTurnsInternal 에서 검사한다
        val laneStart = nav.indexOf("private fun laneTurnsInternal(")
        assertTrue(laneStart >= 0)
        val laneBody = nav.substring(laneStart, minOf(nav.length, laneStart + 1800))
        assertTrue("laneTurnsAt 이 StepIndexGuard 를 쓴다", laneBody.contains("StepIndexGuard.indexOrNull(currentStepIndex, stepList.size) ?: return \"\""))
        assertFalse(
            "laneTurnsAt 에 옛 coerceIn(0, steps.size - 1) 이 남으면 안 된다",
            laneBody.contains("currentStepIndex.coerceIn(0, steps.size - 1)")
        )
        assertTrue("getDistanceToNextStep 도 다음 인덱스를 가드한다", nav.contains("StepIndexGuard.nextIndexOrNull(currentStepIndex, stepList.size)"))
        assertFalse("전체 파일에 coerceIn(0, steps.size - 1) 이 남으면 안 된다", nav.contains("coerceIn(0, steps.size - 1)"))
    }

    @Test
    fun `위치 콜백은 예외로 앱을 죽이지 않고 CrashRecorder 에 남긴다`() {
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("private fun onLocationUpdate(loc: Location)"))
        assertTrue(svc.contains("private fun onLocationUpdateInternal(loc: Location)"))
        assertTrue(svc.contains("CrashRecorder.append(applicationContext, \"HudStreamingService.onLocationUpdate\", e)"))
        assertTrue("위치 콜백은 try/catch 로 감싼다", svc.contains("onLocationUpdateInternal(loc)"))
    }

    // ── 2. 메인 스레드 설정 읽기 캐시 (ANR 예방) ────────────────────────────

    @Test
    fun `설정 캐시는 TTL 안에서는 신선하고 지나거나 시계가 거꾸로 가면 다시 읽는다`() {
        val now = 1_000_000L
        assertTrue(SettingCachePolicy.isFresh(now - 100, now))
        assertTrue(SettingCachePolicy.isFresh(now - 1_499, now))
        assertFalse(SettingCachePolicy.isFresh(now - 1_500, now))
        assertFalse(SettingCachePolicy.isFresh(now + 10, now))   // 시계 역행 → 다시 읽기
        assertFalse(SettingCachePolicy.isFresh(0L, now))         // 캐시 없음
        assertEquals(1_500L, SettingCachePolicy.CACHE_TTL_MS)
    }

    @Test
    fun `서비스와 신호 클라이언트는 메인 스레드에서 EncryptedSharedPreferences 를 읽지 않는다`() {
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("SignalDisplaySetting.loadCached(applicationContext)"))
        assertTrue(svc.contains("V5ExtrasSetting.loadCached(applicationContext)"))
        assertFalse(svc.contains("SignalDisplaySetting.load(applicationContext)"))
        assertFalse(svc.contains("V5ExtrasSetting.load(applicationContext)"))

        val signal = repoFile("phone/src/main/java/com/rokid/hud/phone/TrafficSignalClient.kt").readText()
        val refreshStart = signal.indexOf("fun refresh(")
        val refreshBody = signal.substring(refreshStart, minOf(signal.length, refreshStart + 2500))
        val execAt = refreshBody.indexOf("executor.execute")
        val loadAt = refreshBody.indexOf("RouteApiSettings.load(appContext)")
        assertTrue("executor.execute 안에서 설정을 읽는다", execAt >= 0 && loadAt > execAt)

        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(main.contains("CrashRecorder.append(applicationContext, \"MainActivity.onRouteCalculated\", e)"))
    }

    // ── 3. edge-to-edge 시스템 바 인셋 ─────────────────────────────────────

    @Test
    fun `edge-to-edge 인셋 패딩은 상태바·내비바·컷아웃·키보드 중 큰 값을 쓰고 음수를 막는다`() {
        val p = EdgeToEdgePolicy.padding(statusBarsTop = 84, navigationBarsBottom = 48)
        assertEquals(0, p.left)
        assertEquals(84, p.top)
        assertEquals(0, p.right)
        assertEquals(48, p.bottom)

        val cut = EdgeToEdgePolicy.padding(statusBarsTop = 60, navigationBarsBottom = 30, cutoutTop = 90, cutoutBottom = 10)
        assertEquals(90, cut.top)
        assertEquals(30, cut.bottom)

        val ime = EdgeToEdgePolicy.padding(statusBarsTop = 60, navigationBarsBottom = 30, imeBottom = 800)
        assertEquals(800, ime.bottom)

        val neg = EdgeToEdgePolicy.padding(statusBarsTop = -1, navigationBarsBottom = -1, left = -5, right = -5, cutoutTop = -3)
        assertEquals(EdgeToEdgePolicy.Padding(0, 0, 0, 0), neg)
    }

    @Test
    fun `MainActivity 는 시스템 바 인셋을 헤더·설정·길안내 오버레이에 적용한다`() {
        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(main.contains("private fun applyEdgeToEdge()"))
        assertTrue(main.contains("WindowCompat.setDecorFitsSystemWindows(window, false)"))
        assertTrue(main.contains("ViewCompat.setOnApplyWindowInsetsListener(root)"))
        assertTrue(main.contains("WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()"))
        assertTrue(main.contains("WindowInsetsCompat.Type.ime()"))
        assertTrue(main.contains("EdgeToEdgePolicy.padding("))
        assertTrue(main.contains("mainRoot.setPadding(p.left, p.top, p.right, p.bottom)"))
        assertTrue(main.contains("settingsOverlay.setPadding(p.left, p.top, p.right, p.bottom)"))
        assertTrue(main.contains("navOverlay.setPadding(p.left, p.top, p.right, p.bottom)"))
        assertTrue(main.contains("applyEdgeToEdge()"))

        val layout = repoFile("phone/src/main/res/layout/activity_main.xml").readText()
        assertTrue(layout.contains("android:id=\"@+id/rootLayout\""))
    }

    // ── 4. 지도 파란 바다 (0,0) 문제 ───────────────────────────────────────

    @Test
    fun `기본 지도 중심은 유효한 후보를 고르고 없으면 인천시청 공개 좌표를 쓴다`() {
        assertFalse(MapDefaultCenterPolicy.isValid(0.0, 0.0))
        assertFalse(MapDefaultCenterPolicy.isValid(0.0, 126.7))
        assertFalse(MapDefaultCenterPolicy.isValid(Double.NaN, 126.7))
        assertFalse(MapDefaultCenterPolicy.isValid(91.0, 126.7))
        assertTrue(MapDefaultCenterPolicy.isValid(37.45, 126.70))

        assertEquals(37.4563, MapDefaultCenterPolicy.FALLBACK_LAT, 1e-9)
        assertEquals(126.7052, MapDefaultCenterPolicy.FALLBACK_LNG, 1e-9)

        val fallback = MapDefaultCenterPolicy.pick(null, 0.0 to 0.0, Double.NaN to 1.0)
        assertEquals(MapDefaultCenterPolicy.FALLBACK_LAT to MapDefaultCenterPolicy.FALLBACK_LNG, fallback)

        val saved = 37.50 to 126.80
        val home = 37.51 to 126.81
        assertEquals(saved, MapDefaultCenterPolicy.pick(saved, home))
        assertEquals(home, MapDefaultCenterPolicy.pick(null, home))
        assertEquals(saved, MapDefaultCenterPolicy.pick(0.0 to 0.0, saved))
    }

    @Test
    fun `MainActivity 는 위치 수신 전 (0,0) 바다 대신 기본 중심을 잡고 마커를 숨긴다`() {
        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(main.contains("private fun defaultMapCenter(): Pair<Double, Double>"))
        assertTrue(main.contains("val startCenter = defaultMapCenter()"))
        assertTrue(main.contains("navMapView.controller.setCenter(GeoPoint(startCenter.first, startCenter.second))"))
        assertTrue(main.contains("setVisible(false)"))
        assertTrue(main.contains("MapDefaultCenterPolicy.isValid(lat, lng)"))
        assertTrue(main.contains("rememberLastKnownLocation(lat, lng)"))
        assertTrue(main.contains("private fun rememberLastKnownLocation(lat: Double, lng: Double)"))
        // (0,0) 일 때 지도를 바다로 옮기지 않는다
        assertFalse(main.contains("if (lat == 0.0 && lng == 0.0) return\n        val target = GeoPoint(lat, lng)"))
    }

    @Test
    fun `OSM 타일 User-Agent 를 앱 패키지 이름으로 설정한다`() {
        val app = repoFile("phone/src/main/java/com/rokid/hud/phone/HudApplication.kt").readText()
        assertTrue(app.contains("Configuration.getInstance().userAgentValue = packageName"))
    }
}
