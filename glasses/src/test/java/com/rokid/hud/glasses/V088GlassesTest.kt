package com.rokid.hud.glasses

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import androidx.core.content.ContextCompat
import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import org.robolectric.shadows.ShadowLooper

/**
 * v0.88 안경 회귀 테스트.
 *
 * 1. `(v0.88-STRUCTURE-COMPARE-SOLID-C-01)` — 고가·지하차도 비교 도식까지 `C · 솔리드 실루엣` 통일
 *    (순수 #000000 바탕 + 고대비 녹색 면 채움 + 검정 컷아웃 화살표, 강조 쪽 밝게·비진행 쪽 흐리게)
 * 2. `(v0.88-GLASSES-FRESH-INSTALL-RV301-FIX-01)` — 권한 0개·RV301 신규 설치 무반응 방지
 *    (권한 전 `BtStandbyService.start()` 금지, 타입 없는 `startForeground` 폴백 제거 + `stopSelf()`,
 *     부가 초기화 첫 프레임 이후 `post` 지연, `requestPermissions` 보호, HUD 초록 상태/오류 문구)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V088GlassesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative (cwd=${File("").absolutePath})")
    }

    private val hudView by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText() }
    private val hudActivity by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText() }
    private val standby by lazy { repoFile("glasses/src/main/java/com/rokid/hud/glasses/BtStandbyService.kt").readText() }

    // ── 1. STRUCTURE-COMPARE-SOLID-C-01 ─────────────────────────────────────

    @Test
    fun `V088_1 지하차도 비교 도식은 C 솔리드 실루엣이다`() {
        val start = hudView.indexOf("private fun drawTripleUnderpassCompare(")
        assertTrue(start >= 0)
        val body = hudView.substring(start, hudView.indexOf("private fun drawTripleOverpassCompare(", start))
        // 순수 #000000 바탕
        assertTrue(body.contains("canvas.drawRect(r[0], r[1], r[2], r[3], solidBlack())"))
        // 고대비 녹색 면 채움 + 검정 컷아웃 화살표, 강조 쪽 밝게·비진행 쪽 흐리게
        assertTrue(body.contains("solidDimGreen()"))
        // v0.99 (#11): 지하차도 몸통 안 직진 컷아웃 화살표 제거 · 옆길은 중앙→옆길 곡선 화살표
        assertFalse(body.contains("drawSolidCutoutArrow("))
        assertTrue(body.contains("drawSolidCutoutX("))
        assertTrue(body.contains("solidGreen()"))
        assertTrue(body.contains("UnderpassSideArrowPolicy.sample("))
        assertFalse("구형 선화 잔존", body.contains("forkStroke("))
        assertFalse("구형 아치 선화 잔존", body.contains("arcTo("))
    }

    @Test
    fun `V088_1 고가 비교 도식은 C 솔리드 실루엣이다`() {
        val start = hudView.indexOf("private fun drawTripleOverpassCompare(")
        assertTrue(start >= 0)
        val body = hudView.substring(start, hudView.indexOf("private fun drawTripleYForkGraphic(", start))
        assertTrue(body.contains("canvas.drawRect(r[0], r[1], r[2], r[3], solidBlack())"))
        assertTrue(body.contains("val deckPaint = if (highlightTop) solidGreen() else solidDimGreen()"))
        assertTrue(body.contains("drawSolidCutoutArrow("))
        assertTrue(body.contains("drawSolidGreenArrow("))
        assertTrue(body.contains("drawSolidDimGreenArrow("))
        assertFalse("구형 선화 잔존", body.contains("forkStroke("))
        assertFalse("구형 화살촉 잔존", body.contains("forkArrowHead("))
    }

    @Test
    fun `V088_1 실주행·기본 모의주행·fromRoute 모의주행이 같은 구조물 상태 필드를 쓴다`() {
        // 비교 도식은 state.underpass / state.structureKind 만으로 그린다 — 3경로가 같은 필드를 채운다
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("structureKind = frame.structureKind, underpass = frame.underpass"))
        assertTrue(svc.contains("underpass = if (demoDriving) demoUnderpass else \"\""))
        assertTrue(svc.contains("underpass = if (liveSection.active && liveSection.kind == \"underpass\") \"enter\" else entry?.underpass?.key.orEmpty()"))
        // 모의주행 DemoSegment 생성부(fromRoute 포함)에 underpass/structureKind 가 모두 실린다
        // v0.95 (#10): fromRoute 도 실주행과 같은 DemoStructureParityPolicy(SSOT)로 구조물·지하차도 필드를 채운다
        val demo = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationDemoPlayer.kt").readText()
        val routeSeg = demo.substringAfter("private fun routeSegments(").substringBefore("private fun demoLaneWindow(")
        assertTrue(routeSeg.contains("DemoStructureParityPolicy.fields(leg.next, landingBearing, landingFeature)"))
        assertTrue(routeSeg.contains("structureKind = demoStructure.structureKind,"))
        assertTrue(routeSeg.contains("underpass = demoStructure.underpass,"))
        assertEquals("UNDERPASS_SPLIT", HudRenderPolicy.tripleJunctionCompareKind("side", "", "straight", "우측 지상 옆길"))
        assertEquals("OVERPASS_SPLIT", HudRenderPolicy.tripleJunctionCompareKind("", "overpass", "straight", "고가도로 진입"))
    }

    private fun baseState(now: Long): HudState {
        val lat = 37.5256
        val lng = 126.7224
        return HudState(
            latitude = lat, longitude = lng, bearing = 35f, speed = 13.9f, accuracy = 4f,
            waypoints = listOf(Waypoint(lat, lng), Waypoint(lat + 0.0012, lng + 0.0009)),
            instruction = "직진 — 서울 방면", distToNextStep = 80.0, etaMinutes = 12,
            maneuver = "straight", stateManeuver = "straight", rawManeuver = "straight",
            laneTurns = "", lanePublic = false, headingUpMap = true, speedLimitKmh = 100,
            batteryLevel = 84, batteryUpdatedAtMs = now, phoneBatteryPct = 76, phoneBatteryUpdatedAtMs = now,
            roadClass = "general", roadName = "부평대로", roadRef = "",
            nextTurnManeuver = "", nextTurnDistM = -1, eyeMode = 0
        )
    }

    private fun render(w: Int, h: Int, state: HudState): Bitmap {
        val view = HudView(RuntimeEnvironment.getApplication())
        view.state = state
        view.textAlpha = 1f
        view.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.BLACK)
        view.draw(canvas)
        return bmp
    }

    private fun brightGreenPixels(bmp: Bitmap, r: FloatArray, minGreen: Int = 200): Int {
        val l = r[0].toInt().coerceAtLeast(0)
        val t = r[1].toInt().coerceAtLeast(0)
        val rr = r[2].toInt().coerceAtMost(bmp.width - 1)
        val b = r[3].toInt().coerceAtMost(bmp.height - 1)
        var n = 0
        for (y in t..b) for (x in l..rr) {
            val p = bmp.getPixel(x, y)
            if (Color.green(p) >= minGreen && Color.red(p) < 120) n++
        }
        return n
    }

    private fun greenPixels(bmp: Bitmap, r: FloatArray): Int {
        val l = r[0].toInt().coerceAtLeast(0)
        val t = r[1].toInt().coerceAtLeast(0)
        val rr = r[2].toInt().coerceAtMost(bmp.width - 1)
        val b = r[3].toInt().coerceAtMost(bmp.height - 1)
        var n = 0
        for (y in t..b) for (x in l..rr) {
            val p = bmp.getPixel(x, y)
            if (Color.green(p) > 60 && Color.green(p) > Color.red(p) + 20) n++
        }
        return n
    }

    @Test
    fun `V088_1 고가 비교 렌더 - 강조 쪽이 바뀌면 밝은 픽셀 분포가 바뀐다`() {
        val now = System.currentTimeMillis()
        // v0.93 (#1): 고가 진입·옆길은 TMAP식 굵은 도식(고가/아래길 배지)으로 그린다 — 3분할 고정 모드로 검증
        val top = baseState(now).copy(
            instruction = "고가도로 진입 — 부평 방면", structureKind = "overpass", structureName = "부평고가교",
            perspectiveLaneAuto = false,
            // v1.01 (#4): 중앙 확장 거리 밖 — 중앙 확장 대신 하단 3분할 고가 도식을 그대로 검증한다
            distToNextStep = 1500.0
        )
        val ground = baseState(now).copy(
            instruction = "고가 옆길(지상) — 부평 방면", structureKind = "overpass_side", structureName = "부평고가교",
            perspectiveLaneAuto = false, distToNextStep = 1500.0
        )
        val bmpTop = render(480, 640, top)
        val bmpGround = render(480, 640, ground)
        val row = HudRenderPolicy.tripleManeuverRect(480f, 640f)
        val icon = floatArrayOf(row[0], row[1], row[0] + 62f, row[3])
        assertTrue("고가 진입 도식 픽셀", greenPixels(bmpTop, icon) > 120)
        assertTrue("고가 옆길 도식 픽셀", greenPixels(bmpGround, icon) > 120)
        // 상판이 있는 위쪽 띠 — 고가 진입(밝은 상판+램프)이 고가 옆길(흐린 상판)보다 훨씬 밝다
        val deckBand = floatArrayOf(icon[0], icon[1], icon[2], icon[1] + (icon[3] - icon[1]) * 0.45f)
        assertTrue(
            "상판 밝기 차이 ${brightGreenPixels(bmpTop, deckBand)} vs ${brightGreenPixels(bmpGround, deckBand)}",
            brightGreenPixels(bmpTop, deckBand) > brightGreenPixels(bmpGround, deckBand) + 80
        )
        // 480×380 가로형도 같은 도식이 들어간다
        val land = render(480, 380, top)
        val landRow = HudRenderPolicy.tripleManeuverRect(480f, 380f)
        val landIcon = floatArrayOf(landRow[0], landRow[1], landRow[0] + 62f, landRow[3])
        assertTrue("가로형 고가 도식 픽셀", greenPixels(land, landIcon) > 60)
        assertTrue(HudRenderPolicy.tripleJunctionCompareNoOverlap(480f, 380f))
    }

    @Test
    fun `V088_1 지하차도 옆길 렌더 - v0_95 옆길 POV 는 아치를 흐리게, 옆길 화살표만 밝고 좌우가 동기한다`() {
        val now = System.currentTimeMillis()
        // v0.95 (#4·#9): 지하차도 옆길은 우측 칸 전용 POV(KIND_UNDERPASS_SIDE) — 아치·진입 화살표는 흐리고 옆길 화살표만 밝다
        val right = baseState(now).copy(
            instruction = "우측 지상 옆길 — 문학지하차도", underpass = "side", underpassName = "문학지하차도",
            highwayGuideSide = "right", perspectiveLaneAuto = false,
            // v1.01 (#4): 중앙 확장 거리 밖에서 우측 칸 POV 도식을 검증(중앙 확장 중에는 2줄 요약 카드)
            distToNextStep = 1500.0
        )
        val left = baseState(now).copy(
            instruction = "좌측 지상 옆길 — 문학지하차도", underpass = "side_left", underpassName = "문학지하차도",
            highwayGuideSide = "left", perspectiveLaneAuto = false, distToNextStep = 1500.0
        )
        val pR = com.rokid.hud.shared.guide.RightPovPolicy.resolve(
            underpass = "side", underpassName = "문학지하차도", distToNextStep = 80.0
        )!!
        assertEquals(com.rokid.hud.shared.guide.RightPovPolicy.KIND_UNDERPASS_SIDE, pR.kind)
        assertEquals(1, pR.side)
        val pL = com.rokid.hud.shared.guide.RightPovPolicy.resolve(
            underpass = "side_left", underpassName = "문학지하차도", distToNextStep = 80.0
        )!!
        assertEquals(com.rokid.hud.shared.guide.RightPovPolicy.KIND_UNDERPASS_SIDE, pL.kind)
        assertEquals(-1, pL.side)
        val bmpR = render(480, 640, right)
        val bmpL = render(480, 640, left)
        val rect = HudRenderPolicy.povDiagramRect(480f, 640f, false, false)
        val icon = floatArrayOf(rect[0], rect[1], rect[2], rect[3])
        val mid = (icon[0] + icon[2]) / 2f
        val leftHalf = floatArrayOf(icon[0], icon[1], mid, icon[3])
        val rightHalf = floatArrayOf(mid, icon[1], icon[2], icon[3])
        assertTrue("지하차도 옆길 POV 도식 픽셀", greenPixels(bmpR, icon) > 100)
        // 우측 옆길: 오른쪽 절반이 밝다 / 좌측 옆길: 왼쪽 절반이 밝다(옆길 화살표 = 밝은 초록)
        assertTrue(
            "우측 옆길 밝기 ${brightGreenPixels(bmpR, rightHalf)} vs ${brightGreenPixels(bmpR, leftHalf)}",
            brightGreenPixels(bmpR, rightHalf) > brightGreenPixels(bmpR, leftHalf)
        )
        assertTrue(
            "좌측 옆길 밝기 ${brightGreenPixels(bmpL, leftHalf)} vs ${brightGreenPixels(bmpL, rightHalf)}",
            brightGreenPixels(bmpL, leftHalf) > brightGreenPixels(bmpL, rightHalf)
        )
    }

    @Test
    fun `V088_전 해상도 겹침 0px - 비교 도식 타임라인 문형`() {
        val sizes = listOf(480f to 640f, 480f to 380f, 480f to 480f, 320f to 480f, 640f to 480f)
        for ((w, h) in sizes) {
            for (mapOnRight in listOf(false, true)) {
                assertTrue("기본 ${w}x$h", HudRenderPolicy.tripleHasNoOverlap(w, h, 4, mapOnRight))
                assertTrue("비교 도식 ${w}x$h mapOnRight=$mapOnRight", HudRenderPolicy.tripleJunctionCompareNoOverlap(w, h, mapOnRight))
                assertTrue("타임라인 ${w}x$h", HudRenderPolicy.tripleHasNoOverlap(w, h, 4, mapOnRight, batteryBottom = false, transitTimeline = true))
                assertTrue("문형 ${w}x$h", HudRenderPolicy.tripleHasNoOverlap(w, h, 4, mapOnRight, batteryBottom = false, gantry = true))
            }
        }
    }

    // ── 2. GLASSES-FRESH-INSTALL-RV301-FIX-01 ───────────────────────────────

    @Test
    fun `V088_2 onCreate 는 권한 허용 전 상시 대기 전경 서비스를 시작하지 않는다`() {
        // 대기 서비스 시작은 지연 초기화(runDeferredInit) 안에서, BLUETOOTH_CONNECT 허용 확인(standbyStartAllowed) 뒤에만
        assertTrue(hudActivity.contains("private fun standbyStartAllowed(): Boolean"))
        assertTrue(hudActivity.contains("ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED"))
        assertTrue(hudActivity.contains("StandbySetting.isEnabled(this) && !BtStandbyService.isRunning() && standbyStartAllowed()"))
        val deferred = hudActivity.substringAfter("private fun runDeferredInit()")
        val gateIdx = deferred.indexOf("standbyStartAllowed()")
        val startIdx = deferred.indexOf("BtStandbyService.start(this)", gateIdx)
        assertTrue("권한 확인 뒤에만 시작", gateIdx >= 0 && startIdx > gateIdx)
        // 권한 허용 결과 콜백에서도 확인 뒤에만 시작한다
        val result = hudActivity.substringAfter("override fun onRequestPermissionsResult(")
        assertTrue(result.contains("if (rc == RC_BT && standbyStartAllowed())"))
        assertTrue(result.contains("BtStandbyService.start(this)"))
    }

    @Test
    fun `V088_2 부가 초기화는 첫 프레임 이후 post 로 미루고 requestPermissions 를 보호한다`() {
        // onCreate 핵심 초기화는 setupHud — 예외는 onCreate 가 받아 상태 문구로 알린다
        assertTrue(hudActivity.contains("try {\n            setupHud()\n        } catch (e: Exception) {"))
        assertTrue(hudActivity.contains("private fun setupHud()"))
        assertTrue(hudActivity.contains("private fun showStartupError(message: String)"))
        assertTrue(hudActivity.contains("hudView.startupNotice = message"))
        // 부가 초기화(TTS·밝기 옵저버·주변광 센서·배터리 수신기)는 첫 프레임 이후로 지연
        val setup = hudActivity.substringAfter("private fun setupHud()").substringBefore("private fun runDeferredInit()")
        assertTrue(setup.contains("window.decorView.post { runDeferredInit() }"))
        assertFalse("TTS 는 onCreate 에서 만들지 않는다", setup.contains("tts = TextToSpeech("))
        assertFalse("밝기 옵저버는 onCreate 에서 시작하지 않는다", setup.contains("startBaseBrightnessSync()"))
        assertFalse("주변광 센서는 onCreate 에서 시작하지 않는다", setup.contains("startLightSensor()"))
        assertFalse("배터리 수신기는 onCreate 에서 등록하지 않는다", setup.contains("registerReceiver(batteryReceiver"))
        val deferred = hudActivity.substringAfter("private fun runDeferredInit()").substringBefore("private fun standbyStartAllowed()")
        assertTrue(deferred.contains("tts = TextToSpeech(this, this)"))
        assertTrue(deferred.contains("startBaseBrightnessSync()"))
        assertTrue(deferred.contains("startLightSensor()"))
        assertTrue(deferred.contains("registerReceiver(batteryReceiver"))
        // 권한 요청 대화상자는 미지원/가려짐 환경에서도 예외로 BT 시작을 막지 않는다
        val req = hudActivity.substringAfter("private fun requestPermissionsAndStartBt()").substringBefore("override fun onRequestPermissionsResult(")
        assertTrue(req.contains("try {\n                ActivityCompat.requestPermissions(this, needed.toTypedArray(), RC_BT)\n            } catch (e: Exception) {"))
        assertTrue(req.contains("try {\n            btClient.start()"))
        assertTrue(req.contains("showStartupError("))
        // 방송 수신기·권한 요청·BT 시작이 지연 초기화보다 먼저 실행된다
        assertTrue(setup.indexOf("requestPermissionsAndStartBt()") < setup.indexOf("window.decorView.post { runDeferredInit() }"))
    }

    @Test
    fun `V088_2 startForeground 실패는 타입 없는 폴백 없이 stopSelf 로 안전 종료한다`() {
        assertTrue(standby.contains("private fun startInForeground(): Boolean"))
        assertFalse(
            "Android 14+ 타입 없는 startForeground 예외 폴백 제거",
            standby.contains("try { startForeground(StandbyPolicy.NOTIFICATION_ID, notification) } catch (_: Exception) {}")
        )
        val fn = standby.substringAfter("private fun startInForeground(): Boolean").substringBefore("private fun createChannel()")
        assertTrue(fn.contains("ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE"))
        assertTrue(fn.contains("stopSelf()"))
        assertTrue(fn.contains("false"))
        assertTrue(standby.contains("if (!startInForeground()) {"))
        assertTrue(standby.contains("return START_NOT_STICKY"))
        // 전경 승격이 실패하면 대기 소켓을 열지 않는다
        val cmd = standby.substringAfter("override fun onStartCommand(").substringBefore("private fun startInForeground()")
        assertTrue(cmd.indexOf("if (!startInForeground())") < cmd.indexOf("startListener()"))
    }

    @Test
    fun `V088_2 초기화 오류는 블랙아웃 대신 HUD 에 짧은 녹색 상태 문구를 띄운다`() {
        assertTrue(hudView.contains("var startupNotice: String = \"\""))
        assertTrue(hudView.contains("drawStartupNotice(canvas, w, h)"))
        val view = HudView(RuntimeEnvironment.getApplication())
        view.state = HudState()
        view.startupNotice = "초기화 오류 — 앱을 다시 열어 주세요"
        view.measure(
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, 480, 640)
        val bmp = Bitmap.createBitmap(480, 640, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.BLACK)
        view.draw(canvas)
        val band = floatArrayOf(0f, 320f - 16f, 480f, 320f + 16f)
        assertTrue("상태 문구 녹색 픽셀 ${greenPixels(bmp, band)}", greenPixels(bmp, band) > 100)
    }

    @Test
    fun `V088_2 RV301 신규 설치 시뮬레이션 - 권한 0개 onCreate 후에도 HUD 초기 화면이 그려진다`() {
        val app = RuntimeEnvironment.getApplication()
        // 신규 설치: BLUETOOTH_CONNECT 등 아무 권한도 허용되지 않음
        assertEquals(
            PackageManager.PERMISSION_DENIED,
            ContextCompat.checkSelfPermission(app, Manifest.permission.BLUETOOTH_CONNECT)
        )
        val controller = Robolectric.buildActivity(HudActivity::class.java)
        val activity = controller.create().start().resume().visible().get()
        ShadowLooper.idleMainLooper()
        val hud = activity.findViewById<HudView>(R.id.hudView)
        assertNotNull("HUD 뷰가 만들어져야 한다", hud)
        assertTrue("HUD 크기 ${hud.width}x${hud.height}", hud.width > 0 && hud.height > 0)
        // 초기 대기 화면이 #000000 무반응이 아니라 실제로 그려진다
        val bmp = Bitmap.createBitmap(hud.width, hud.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.BLACK)
        hud.draw(canvas)
        val band = floatArrayOf(0f, 0f, bmp.width.toFloat(), bmp.height.toFloat())
        assertTrue("대기 화면 그린 픽셀 ${greenPixels(bmp, band)}", greenPixels(bmp, band) > 100)
        // 권한 0개 상태에서는 상시 대기 전경 서비스(connectedDevice)를 시작하지 않는다
        val started = shadowOf(app).nextStartedService
        assertFalse(
            "권한 0개에서 BtStandbyService 시작 금지: ${started?.component}",
            started?.component?.className?.contains("BtStandbyService") == true
        )
        controller.pause().stop().destroy()
    }
}
