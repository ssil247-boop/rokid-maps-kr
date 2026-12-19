package com.rokid.hud.glasses

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Size
import java.util.concurrent.atomic.AtomicBoolean

/**
 * v4.3: **안경 카메라 차선 추적 정책** (순수 계산, JVM 단위 테스트 가능).
 *
 * 안경 자체 전방 카메라로 1.8초 간격 저주기 스냅샷을 찍어 실제 차선에 사다리꼴 레일을 맞춘다.
 * 배터리·발열을 아끼기 위해 **카메라 보조 AR 스위치 ON + 차량 주행 중(실내 아님)** 일 때만 동작하고,
 * 주행을 벗어나면 [RELEASE_HOLD_MS] 뒤 카메라를 닫는다.
 */
object GlassesLaneCameraPolicy {
    /** 저주기 스냅샷 간격(ms) — 1.5~2.0초 범위 */
    const val SNAPSHOT_INTERVAL_MS = 1800L
    /** 마지막 추정값을 유효하게 쓰는 시간(ms) — 그 뒤에는 기존 폰 보정/기본 레일로 폴백 */
    const val RESULT_STALE_MS = 6000L
    /** 주행을 벗어난 뒤 카메라를 바로 닫지 않고 유지하는 시간(ms) */
    const val RELEASE_HOLD_MS = 8000L
    /** 카메라 열기·캡처 실패 뒤 재시도까지 기다리는 시간(ms) */
    const val RETRY_AFTER_FAILURE_MS = 30_000L
    /** v4.4: 좌·우회전·유턴 완료 직후 부스트 지속 시간(ms) — 이 동안만 0.6초 간격으로 자주 찍는다 */
    const val TURN_EXIT_BOOST_WINDOW_MS = 5000L
    /** v4.4: 회전 직후 부스트 스냅샷 간격(ms) — 1.8초 → 0.6초 */
    const val TURN_EXIT_SNAPSHOT_INTERVAL_MS = 600L
    /** v4.4: 큰 방위각 변화 감지 기준(도) — 1초 틱 사이 진행 방위가 이만큼 꺾이면 회전 완료로 본다 */
    const val TURN_DETECT_HEADING_DELTA_DEG = 40f
    /** v4.4: 방위각 변화 감지 최소 속도(m/s) — 정지·서행 중 나침반 흔들림으로 오탐하지 않는다 */
    const val TURN_DETECT_MIN_SPEED_MPS = 2.0f

    /** v4.4: 지금 스냅샷 간격 — 회전 직후 부스트(5초) 동안 0.6초, 평상시 1.8초. */
    fun snapshotIntervalMs(turnExitBoost: Boolean): Long =
        if (turnExitBoost) TURN_EXIT_SNAPSHOT_INTERVAL_MS else SNAPSHOT_INTERVAL_MS

    /** v4.4: 회전 종료 시각([turnExitAtMs])로부터 [TURN_EXIT_BOOST_WINDOW_MS] 5초 안인가. */
    fun boostActive(turnExitAtMs: Long, nowMs: Long): Boolean {
        if (turnExitAtMs <= 0L) return false
        if (nowMs < turnExitAtMs) return false
        return nowMs - turnExitAtMs < TURN_EXIT_BOOST_WINDOW_MS
    }

    /** v4.4: 방향 표기가 좌·우회전·유턴인가(직진·출발·도착·차선유지는 아니다). */
    fun isTurnManeuver(maneuver: String?): Boolean {
        val m = maneuver?.trim()?.lowercase()?.replace('_', ' ')?.replace('-', ' ') ?: return false
        if (m.isEmpty()) return false
        if (m.contains("straight") || m.contains("depart") || m.contains("arrive") ||
            m.contains("start") || m.contains("continue") || m.contains("merge") || m.contains("keep")
        ) return false
        return m.contains("left") || m.contains("right") || m.contains("uturn") || m.contains("u turn") || m.contains("sharp")
    }

    /**
     * v4.4: 회전 완료(직후) 감지 — 다음 중 하나면 true.
     *  ① 직전 스텝이 좌·우회전·유턴이었는데 스텝이 바뀌거나 방향이 회전이 아니게 됨(교차로 통과)
     *  ② 주행 중(≥2m/s) 진행 방위가 1초 틱 사이 40° 이상 꺾임(큰 회전)
     */
    fun turnExitDetected(
        prevManeuver: String?,
        prevStepIndex: Int,
        prevBearingDeg: Float,
        maneuver: String?,
        stepIndex: Int,
        bearingDeg: Float,
        speedMps: Float
    ): Boolean {
        val prevTurn = isTurnManeuver(prevManeuver)
        if (prevTurn) {
            if (stepIndex != prevStepIndex) return true
            if (!isTurnManeuver(maneuver)) return true
        }
        if (speedMps.isFinite() && speedMps >= TURN_DETECT_MIN_SPEED_MPS &&
            prevBearingDeg.isFinite() && bearingDeg.isFinite()
        ) {
            val delta = kotlin.math.abs(ArMotionSmoother.wrapDeg(bearingDeg - prevBearingDeg))
            if (delta >= TURN_DETECT_HEADING_DELTA_DEG) return true
        }
        return false
    }

    /** 안경 카메라 차선 추적이 필요한가 — 카메라 보조 AR ON · 차량 주행 중 · 실내 아님 · 권한·카메라 있음. */
    fun shouldScan(
        cameraAssistOn: Boolean,
        driving: Boolean,
        indoorParking: Boolean,
        hasCameraPermission: Boolean,
        hasCamera: Boolean
    ): Boolean = cameraAssistOn && driving && !indoorParking && hasCameraPermission && hasCamera

    /** 이번에 스냅샷을 찍을 차례인가 — 첫 요청이거나 [intervalMs] 가 지났을 때. */
    fun dueForSnapshot(lastSnapshotMs: Long, nowMs: Long, intervalMs: Long = SNAPSHOT_INTERVAL_MS): Boolean {
        if (lastSnapshotMs <= 0L) return true
        if (nowMs < lastSnapshotMs) return true
        return nowMs - lastSnapshotMs >= intervalMs
    }

    /** 마지막 추정값이 너무 오래됐는가(그러면 폴백). */
    fun isStale(lastResultMs: Long, nowMs: Long, staleMs: Long = RESULT_STALE_MS): Boolean {
        if (lastResultMs <= 0L) return true
        if (nowMs < lastResultMs) return true
        return nowMs - lastResultMs > staleMs
    }

    /** 추적을 멈춘 카메라를 닫아도 되는가. */
    fun shouldRelease(lastScanMs: Long, nowMs: Long, holdMs: Long = RELEASE_HOLD_MS): Boolean {
        if (lastScanMs <= 0L) return false
        if (nowMs < lastScanMs) return false
        return nowMs - lastScanMs >= holdMs
    }

    /** 지원 크기 목록에서 분석용으로 가장 작은 저해상도(YUV) 크기의 인덱스를 고른다. */
    fun pickSmallestIndex(widths: List<Int>, heights: List<Int>): Int {
        if (widths.isEmpty() || widths.size != heights.size) return -1
        var best = -1
        var bestArea = Long.MAX_VALUE
        var bestUsable = false
        for (i in widths.indices) {
            val w = widths[i]
            val h = heights[i]
            if (w <= 0 || h <= 0) continue
            val usable = w in 96..640 && h in 96..480
            val area = w.toLong() * h.toLong()
            if (best < 0 || (usable && !bestUsable) || (usable == bestUsable && area < bestArea)) {
                best = i
                bestArea = area
                bestUsable = usable
            }
        }
        return best
    }
}

/**
 * v4.3: **안경 자체 전방 카메라 차선 추적기** — Camera2 저주기(1.8초) 스냅샷으로 실제 차선을 읽는다.
 *
 * - Camera2 프레임워크 API 만 쓴다(별도 라이브러리 없음).
 * - 카메라 보조 AR OFF · 차량 주행 아님 · 권한 없음 · 카메라 미지원이면 조용히 null 을 돌려주고
 *   HUD 는 기존 폰 보정(laneWidthScale/laneCenterOffset) 또는 기본 사다리꼴 레일로 안전 폴백한다.
 * - 프레임 한 장(Y 평면)을 [GlassesLaneDetector.SAMPLE_W]×[SAMPLE_H] 로 줄여
 *   [GlassesLaneDetector.detect] 로 [LaneFitResult] 를 구하고, [RESULT_STALE_MS] 동안만 유효하게 쓴다.
 * - 주행을 벗어나면 [RELEASE_HOLD_MS] 뒤 카메라를 닫아 발열·배터리를 아낀다.
 */
class GlassesLaneCameraTracker(private val context: Context) {

    companion object {
        private const val TAG = "GlassesLaneCamera"
    }

    private val lock = Any()
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var manager: CameraManager? = null
    private var camera: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null

    private val opening = AtomicBoolean(false)
    private var lastSnapshotMs = 0L
    private var lastScanAtMs = 0L
    private var lastFitAtMs = 0L
    private var lastFailureAtMs = 0L
    private var failed = false
    @Volatile private var lastFit: LaneFitResult? = null

    /** 카메라 권한이 있는가. */
    fun hasPermission(): Boolean = try {
        context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    } catch (_: Exception) {
        false
    }

    /** 이 기기에 카메라가 있는가(미지원 글래스는 안전 폴백). */
    fun hasCamera(): Boolean = try {
        val mgr = manager ?: (context.getSystemService(Context.CAMERA_SERVICE) as CameraManager).also { manager = it }
        mgr.cameraIdList.isNotEmpty()
    } catch (_: Exception) {
        false
    }

    /** 마지막으로 계산한 차선 정렬값(진단·테스트용). */
    fun lastResult(): LaneFitResult? = lastFit

    /**
     * HUD 상태 갱신(1초 주기)마다 호출한다.
     *
     * @param nowMs 현재 시각(ms)
     * @param shouldScan 이번 틱에서 차선 추적이 필요한가(카메라 보조 AR ON · 차량 주행 중 · 권한·카메라 있음)
     * @return 지금 적용할 유효한 [LaneFitResult] — 없으면 null(폴백).
     */
    fun update(nowMs: Long, shouldScan: Boolean, turnExitAtMs: Long = 0L): LaneFitResult? {
        synchronized(lock) {
            if (!shouldScan) {
                if (GlassesLaneCameraPolicy.shouldRelease(lastScanAtMs, nowMs)) {
                    closeCameraLocked()
                    lastScanAtMs = 0L
                    lastSnapshotMs = 0L
                }
                return currentLocked(nowMs)
            }
            lastScanAtMs = nowMs
            if (!hasPermission()) return currentLocked(nowMs)
            if (failed && nowMs - lastFailureAtMs < GlassesLaneCameraPolicy.RETRY_AFTER_FAILURE_MS) {
                return currentLocked(nowMs)
            }
            if (failed) failed = false
            ensureOpenLocked()
            // v4.4: 좌·우회전·유턴 직후 5초 동안은 0.6초 간격으로 부스트(평소 1.8초)
            val boost = GlassesLaneCameraPolicy.boostActive(turnExitAtMs, nowMs)
            val interval = GlassesLaneCameraPolicy.snapshotIntervalMs(boost)
            if (GlassesLaneCameraPolicy.dueForSnapshot(lastSnapshotMs, nowMs, interval)) {
                lastSnapshotMs = nowMs
                requestCaptureLocked()
            }
            return currentLocked(nowMs)
        }
    }

    /** 화면 회전·종료 때 카메라를 닫는다. */
    fun release() {
        synchronized(lock) {
            closeCameraLocked()
            thread?.quitSafely()
            thread = null
            handler = null
            lastScanAtMs = 0L
            lastSnapshotMs = 0L
        }
    }

    private fun currentLocked(nowMs: Long): LaneFitResult? {
        if (GlassesLaneCameraPolicy.isStale(lastFitAtMs, nowMs)) return null
        val f = lastFit ?: return null
        if (!GlassesLaneDetector.isUsable(f)) return null
        return GlassesLaneDetector.sanitize(f)
    }

    private fun ensureOpenLocked() {
        if (camera != null || opening.get()) return
        try {
            val mgr = manager ?: (context.getSystemService(Context.CAMERA_SERVICE) as CameraManager).also { manager = it }
            val id = chooseCameraId(mgr) ?: return markFailureLocked()
            val chars = mgr.getCameraCharacteristics(id)
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val sizes = map?.getOutputSizes(ImageFormat.YUV_420_888)?.toList().orEmpty()
            val size = pickSmallestSize(sizes) ?: Size(160, 120)
            val bgThread = thread ?: HandlerThread("glasses-lane-camera").also {
                it.start()
                thread = it
                handler = Handler(it.looper)
            }
            val h = handler ?: return markFailureLocked()
            val imgReader = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 2)
            imgReader.setOnImageAvailableListener({ r -> onImageAvailable(r) }, h)
            reader = imgReader
            opening.set(true)
            mgr.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(cam: CameraDevice) {
                    synchronized(lock) {
                        opening.set(false)
                        if (reader == null) {
                            cam.close()
                            return
                        }
                        camera = cam
                        createSessionLocked(cam)
                    }
                }

                override fun onDisconnected(cam: CameraDevice) {
                    cam.close()
                    synchronized(lock) {
                        opening.set(false)
                        closeCameraLocked()
                    }
                }

                override fun onError(cam: CameraDevice, error: Int) {
                    Log.w(TAG, "카메라 오류($error) — 기존 폰 보정/기본 레일로 폴백")
                    cam.close()
                    synchronized(lock) {
                        opening.set(false)
                        markFailureLocked()
                    }
                }
            }, h)
        } catch (e: Exception) {
            Log.w(TAG, "카메라 열기 실패: ${e.javaClass.simpleName} ${e.message}")
            markFailureLocked()
        }
    }

    private fun createSessionLocked(cam: CameraDevice) {
        try {
            val surface = reader?.surface ?: return markFailureLocked()
            cam.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    synchronized(lock) {
                        if (camera !== cam) {
                            s.close()
                            return
                        }
                        session = s
                    }
                }

                override fun onConfigureFailed(s: CameraCaptureSession) {
                    Log.w(TAG, "카메라 세션 구성 실패 — 폴백")
                    synchronized(lock) { markFailureLocked() }
                }
            }, handler)
        } catch (e: Exception) {
            markFailureLocked()
        }
    }

    private fun requestCaptureLocked() {
        val cam = camera ?: return
        val s = session ?: return
        val surface = reader?.surface ?: return
        try {
            val req = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            req.addTarget(surface)
            req.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
            s.capture(req.build(), null, handler)
        } catch (e: Exception) {
            Log.w(TAG, "카메라 캡처 실패: ${e.message}")
            markFailureLocked()
        }
    }

    private fun onImageAvailable(r: ImageReader) {
        val image = try { r.acquireLatestImage() } catch (_: Exception) { null } ?: return
        try {
            val plane = image.planes[0]
            val w = image.width
            val h = image.height
            val buf = plane.buffer
            val lum = IntArray(w * h)
            buf.rewind()
            if (plane.pixelStride == 1 && plane.rowStride == w) {
                for (i in 0 until w * h) lum[i] = buf.get(i).toInt() and 0xFF
            } else {
                val limit = buf.limit()
                for (y in 0 until h) {
                    val rowStart = y * plane.rowStride
                    for (x in 0 until w) {
                        val idx = rowStart + x * plane.pixelStride
                        if (idx in 0 until limit) lum[y * w + x] = buf.get(idx).toInt() and 0xFF
                    }
                }
            }
            val sw = GlassesLaneDetector.SAMPLE_W
            val sh = GlassesLaneDetector.SAMPLE_H
            val small = GlassesLaneDetector.downsample(lum, w, h, sw, sh)
            val fit = GlassesLaneDetector.detect(small, sw, sh)
            synchronized(lock) {
                lastFit = fit
                lastFitAtMs = System.currentTimeMillis()
            }
        } catch (e: Exception) {
            Log.w(TAG, "카메라 프레임 분석 실패: ${e.message}")
        } finally {
            try { image.close() } catch (_: Exception) {}
        }
    }

    private fun pickSmallestSize(sizes: List<Size>): Size? {
        val idx = GlassesLaneCameraPolicy.pickSmallestIndex(sizes.map { it.width }, sizes.map { it.height })
        return if (idx in sizes.indices) sizes[idx] else null
    }

    private fun chooseCameraId(mgr: CameraManager): String? {
        return try {
            val ids = mgr.cameraIdList
            if (ids.isEmpty()) return null
            ids.firstOrNull { id ->
                mgr.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: ids.first()
        } catch (_: Exception) {
            null
        }
    }

    private fun markFailureLocked() {
        failed = true
        lastFailureAtMs = System.currentTimeMillis()
        closeCameraLocked()
    }

    private fun closeCameraLocked() {
        opening.set(false)
        try { session?.close() } catch (_: Exception) {}
        session = null
        try { camera?.close() } catch (_: Exception) {}
        camera = null
        try { reader?.close() } catch (_: Exception) {}
        reader = null
        lastFit = null
        lastFitAtMs = 0L
    }
}
