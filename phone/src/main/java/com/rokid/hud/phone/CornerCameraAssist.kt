package com.rokid.hud.phone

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
 * v4.0: **카메라 보조 AR (코너 보정·실험)** 설정 — `EncryptedSharedPreferences`(v3.3 [SecurePrefsFactory]).
 * 기본값은 **OFF**. 사용자가 켜고 카메라 권한을 허용했을 때만, 회전/코너 50m 전방에서만 동작한다.
 */
object CameraAssistSetting {
    const val KEY_CAMERA_AR_ASSIST = "camera_ar_assist"
    const val DEFAULT_ON = false

    fun load(store: KeyValueStore): Boolean {
        val raw = store.getString(KEY_CAMERA_AR_ASSIST, null)?.trim()?.lowercase()
        return when (raw) {
            "true", "1", "on", "yes" -> true
            else -> false
        }
    }

    fun save(store: KeyValueStore, on: Boolean) {
        store.putString(KEY_CAMERA_AR_ASSIST, if (on) "true" else "false")
    }

    fun load(context: Context): Boolean = load(SecurePrefsFactory.getOrCreate(context))

    fun save(context: Context, on: Boolean) = save(SecurePrefsFactory.getOrCreate(context), on)
}

/**
 * v4.0: 코너 카메라 보조 AR 의 순수 정책 — 언제 보조할지, 언제 스냅샷을 찍을지, 언제 카메라를 닫을지.
 * 발열·배터리 절약을 위해 평상시 직진 중이거나 권한이 없으면 나침반+GPS 만 쓴다.
 */
object CornerCameraAssistPolicy {
    /** 이 거리(m) 안의 회전/코너에서만 카메라 보조 */
    const val ASSIST_RANGE_M = 50.0
    /** 저주기 스냅샷 간격(ms) — 2~3초 범위 */
    const val SNAPSHOT_INTERVAL_MS = 2500L
    /** 마지막 추정값을 보정에 쓰는 유효 시간(ms) */
    const val OFFSET_STALE_MS = 6000L
    /** 보조 구간을 벗어난 뒤 카메라를 바로 닫지 않고 유지하는 시간(ms) */
    const val RELEASE_HOLD_MS = 8000L
    /** 카메라 열기·캡처 실패 뒤 재시도까지 기다리는 시간(ms) */
    const val RETRY_AFTER_FAILURE_MS = 30000L
    /** v4.1: 교차로(직진·좌회전·우회전) 통과 직후 차선폭·중심 재보정 창(ms) — 통과 후 10초 이내 */
    const val POST_CORNER_WINDOW_MS = 10_000L
    /** v4.1: 교차로 통과 후 보정에 쓰는 카메라 스냅샷 최대 횟수 — 1~2회 */
    const val POST_CORNER_MAX_SNAPSHOTS = 2
    /** v4.1: 교차로 통과 후 스냅샷 간격(ms) */
    const val POST_CORNER_SNAPSHOT_INTERVAL_MS = 2500L

    /** 카메라 보조가 필요한가 — 스위치 ON · 안내 중 · 실내 아님 · 위치 있음 · 권한 있음 · 코너 50m 안. */
    fun shouldAssist(
        switchOn: Boolean,
        navigating: Boolean,
        indoorParking: Boolean,
        hasFix: Boolean,
        hasCameraPermission: Boolean,
        cornerDistanceM: Double
    ): Boolean {
        if (!switchOn || !navigating || indoorParking || !hasFix || !hasCameraPermission) return false
        if (!cornerDistanceM.isFinite()) return false
        return cornerDistanceM in 0.0..ASSIST_RANGE_M
    }

    /**
     * v4.1: 교차로 통과 직후 차선폭·중심 보정(재보정 창 10초)이 필요한가 —
     * 스위치 ON · 안내 중 · 실내 아님 · 위치 있음 · 카메라 권한 있음 · 통과 후 0~10초.
     */
    fun shouldRecalibrateAfterCorner(
        switchOn: Boolean,
        navigating: Boolean,
        indoorParking: Boolean,
        hasFix: Boolean,
        hasCameraPermission: Boolean,
        msSinceCornerPass: Long
    ): Boolean {
        if (!switchOn || !navigating || indoorParking || !hasFix || !hasCameraPermission) return false
        if (msSinceCornerPass < 0L) return false
        return msSinceCornerPass <= POST_CORNER_WINDOW_MS
    }

    /**
     * v4.1: 교차로 통과 후 이번에 스냅샷을 찍을 차례인가 —
     * 최대 [POST_CORNER_MAX_SNAPSHOTS]회 안에서 첫 요청은 즉시, 이후 간격마다.
     */
    fun dueForPostCornerSnapshot(
        takenCount: Int,
        lastSnapshotMs: Long,
        nowMs: Long,
        intervalMs: Long = POST_CORNER_SNAPSHOT_INTERVAL_MS
    ): Boolean {
        if (takenCount >= POST_CORNER_MAX_SNAPSHOTS) return false
        if (takenCount <= 0 || lastSnapshotMs <= 0L) return true
        if (nowMs < lastSnapshotMs) return true
        return nowMs - lastSnapshotMs >= intervalMs
    }

    /** 스냅샷을 찍을 때가 됐는가 — 첫 요청(0 이하)이거나 간격이 지났을 때. */
    fun dueForSnapshot(lastSnapshotMs: Long, nowMs: Long, intervalMs: Long = SNAPSHOT_INTERVAL_MS): Boolean {
        if (lastSnapshotMs <= 0L) return true
        if (nowMs < lastSnapshotMs) return true
        return nowMs - lastSnapshotMs >= intervalMs
    }

    /** 마지막 추정값이 너무 오래됐는가(그러면 보정 0). */
    fun isOffsetStale(lastEstimateMs: Long, nowMs: Long, staleMs: Long = OFFSET_STALE_MS): Boolean {
        if (lastEstimateMs <= 0L) return true
        if (nowMs < lastEstimateMs) return true
        return nowMs - lastEstimateMs > staleMs
    }

    /** 보조 구간을 벗어난 카메라를 닫아도 되는가. */
    fun shouldRelease(lastAssistMs: Long, nowMs: Long, holdMs: Long = RELEASE_HOLD_MS): Boolean {
        if (lastAssistMs <= 0L) return false
        if (nowMs < lastAssistMs) return false
        return nowMs - lastAssistMs >= holdMs
    }

    /** 지원 크기 목록에서 분석용으로 가장 작은 4:3~16:9 저해상도(YUV) 크기를 고른다. */
    fun pickSmallestSize(sizes: List<Size>): Size? {
        if (sizes.isEmpty()) return null
        val idx = pickSmallestIndex(sizes.map { it.width }, sizes.map { it.height })
        return if (idx in sizes.indices) sizes[idx] else null
    }

    /** 순수 정수 목록에서 가장 작은 저해상도 크기의 인덱스를 고른다(단위 테스트용). */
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
 * v4.0: 회전/코너 50m 전방에서 2~3초 간격으로 전방 카메라 프레임 한 장을 받아
 * [RoadVanishingEstimator] 로 소실점·기울기 보정 각도(±12°)를 계산한다.
 *
 * - Camera2 프레임워크 API 만 쓴다(별도 라이브러리 없음).
 * - 카메라 권한이 없거나, 열기·캡처가 실패하거나, 안내 중이 아니면 조용히 0 을 돌려준다(나침반+GPS 폴백).
 * - 보조 구간을 벗어나면 [CornerCameraAssistPolicy.RELEASE_HOLD_MS] 뒤 카메라를 닫아 발열·배터리를 아낀다.
 */
class CornerCameraAssist(private val context: Context) {

    companion object {
        private const val TAG = "CornerCameraAssist"
    }

    private val lock = Any()
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var manager: CameraManager? = null
    private var camera: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null

    private val opening = AtomicBoolean(false)
    private var lastCaptureRequestMs = 0L
    private var lastAssistAtMs = 0L
    private var lastEstimateAtMs = 0L
    @Volatile private var lastEstimate: RoadVanishing? = null
    private var lastFailureAtMs = 0L
    private var failed = false
    /** v4.1: 교차로 통과 후 차선폭·중심 보정 — 마지막 추정과 시각·스냅샷 횟수 */
    @Volatile private var lastLane: LaneGeometry? = null
    private var lastLaneAtMs = 0L
    private var postCornerSnapshots = 0
    private var lastPostCornerSnapshotMs = 0L
    private var postCornerWindowActive = false

    /** 카메라 권한이 있는가. */
    fun hasPermission(): Boolean = try {
        context.checkSelfPermission(android.Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    } catch (_: Exception) {
        false
    }

    /** 마지막으로 계산한 소실점 추정(테스트·진단용). */
    fun lastEstimate(): RoadVanishing? = lastEstimate

    /** v4.1: 마지막으로 계산한 차선폭·중심 추정(테스트·진단용). */
    fun lastLaneGeometry(): LaneGeometry? = lastLane

    /**
     * v4.1: 교차로(직진·좌회전·우회전) 통과 직후의 저주기 차선폭·중심 보정.
     * 통과 후 [CornerCameraAssistPolicy.POST_CORNER_WINDOW_MS] 10초 안에 스냅샷을 최대 2회까지 읽어
     * [RoadVanishingEstimator.estimateLane] 으로 차선폭 비율(0.75~1.25)·차로 중심 오프셋(-1..1)을 구한다.
     * 스위치 OFF·권한 없음·실패·신뢰도 낮음·창 밖이면 [LaneGeometry.IDENTITY](1.0/0.0) 폴백.
     */
    fun updatePostCorner(nowMs: Long, shouldCalibrate: Boolean): LaneGeometry {
        synchronized(lock) {
            if (!shouldCalibrate) {
                postCornerWindowActive = false
                postCornerSnapshots = 0
                lastPostCornerSnapshotMs = 0L
                if (CornerCameraAssistPolicy.shouldRelease(lastAssistAtMs, nowMs)) {
                    closeCameraLocked()
                    lastAssistAtMs = 0L
                }
                return LaneGeometry.IDENTITY
            }
            lastAssistAtMs = nowMs
            if (!postCornerWindowActive) {
                postCornerWindowActive = true
                postCornerSnapshots = 0
                lastPostCornerSnapshotMs = 0L
                lastLane = null
                lastLaneAtMs = 0L
            }
            if (!hasPermission()) return LaneGeometry.IDENTITY
            if (failed && nowMs - lastFailureAtMs < CornerCameraAssistPolicy.RETRY_AFTER_FAILURE_MS) {
                return currentLaneLocked(nowMs)
            }
            if (failed) failed = false
            ensureOpenLocked()
            if (CornerCameraAssistPolicy.dueForPostCornerSnapshot(postCornerSnapshots, lastPostCornerSnapshotMs, nowMs)) {
                postCornerSnapshots += 1
                lastPostCornerSnapshotMs = nowMs
                lastCaptureRequestMs = nowMs
                requestCaptureLocked()
            }
            return currentLaneLocked(nowMs)
        }
    }

    private fun currentLaneLocked(nowMs: Long): LaneGeometry {
        if (lastLaneAtMs <= 0L) return LaneGeometry.IDENTITY
        if (CornerCameraAssistPolicy.isOffsetStale(lastLaneAtMs, nowMs, CornerCameraAssistPolicy.POST_CORNER_WINDOW_MS)) {
            return LaneGeometry.IDENTITY
        }
        val g = lastLane ?: return LaneGeometry.IDENTITY
        return RoadVanishingEstimator.sanitizeLane(g)
    }

    /**
     * 서비스의 위치 갱신마다 호출한다.
     *
     * @param nowMs 현재 시각(ms)
     * @param shouldAssist 이번 프레임에서 카메라 보조가 필요한가(코너 50m 안·권한·스위치 등)
     * @return 지금 AR 상대 각도에 더할 보정 각도(도, ±12). 보조하지 않거나 실패하면 0.
     */
    fun update(nowMs: Long, shouldAssist: Boolean): Float {
        synchronized(lock) {
            if (!shouldAssist) {
                if (CornerCameraAssistPolicy.shouldRelease(lastAssistAtMs, nowMs)) {
                    closeCameraLocked()
                    lastAssistAtMs = 0L
                }
                return 0f
            }
            lastAssistAtMs = nowMs
            if (!hasPermission()) return 0f
            if (failed && nowMs - lastFailureAtMs < CornerCameraAssistPolicy.RETRY_AFTER_FAILURE_MS) {
                return currentCorrectionLocked(nowMs)
            }
            if (failed) {
                failed = false // 재시도 시간이 지났다
            }
            ensureOpenLocked()
            if (CornerCameraAssistPolicy.dueForSnapshot(lastCaptureRequestMs, nowMs)) {
                lastCaptureRequestMs = nowMs
                requestCaptureLocked()
            }
            return currentCorrectionLocked(nowMs)
        }
    }

    /** 서비스 종료·일시정지 때 카메라를 닫는다. */
    fun release() {
        synchronized(lock) {
            closeCameraLocked()
            thread?.quitSafely()
            thread = null
            handler = null
            lastAssistAtMs = 0L
            lastCaptureRequestMs = 0L
        }
    }

    private fun currentCorrectionLocked(nowMs: Long): Float {
        if (CornerCameraAssistPolicy.isOffsetStale(lastEstimateAtMs, nowMs)) return 0f
        val est = lastEstimate ?: return 0f
        return RoadVanishingEstimator.correctionDeg(est)
    }

    private fun ensureOpenLocked() {
        if (camera != null || opening.get()) return
        try {
            val mgr = manager ?: (context.getSystemService(Context.CAMERA_SERVICE) as CameraManager).also { manager = it }
            val id = chooseCameraId(mgr) ?: return markFailureLocked()
            val chars = mgr.getCameraCharacteristics(id)
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val sizes = map?.getOutputSizes(ImageFormat.YUV_420_888)?.toList().orEmpty()
            val size = CornerCameraAssistPolicy.pickSmallestSize(sizes) ?: Size(160, 120)
            val bgThread = thread ?: HandlerThread("corner-camera-assist").also {
                it.start(); thread = it; handler = Handler(it.looper)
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
                        if (reader == null) { cam.close(); return }
                        camera = cam
                        createSessionLocked(cam)
                    }
                }
                override fun onDisconnected(cam: CameraDevice) {
                    cam.close()
                    synchronized(lock) { opening.set(false); closeCameraLocked() }
                }
                override fun onError(cam: CameraDevice, error: Int) {
                    Log.w(TAG, "카메라 오류($error) — 나침반+GPS로 폴백")
                    cam.close()
                    synchronized(lock) { opening.set(false); markFailureLocked() }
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
                        if (camera !== cam) { s.close(); return }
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
            val sw = RoadVanishingEstimator.SAMPLE_W
            val sh = RoadVanishingEstimator.SAMPLE_H
            val small = RoadVanishingEstimator.downsample(lum, w, h, sw, sh)
            val est = RoadVanishingEstimator.estimate(small, sw, sh)
            // v4.1: 같은 프레임에서 차선폭 비율·차로 중심 오프셋도 추정한다
            val lane = RoadVanishingEstimator.estimateLane(small, sw, sh)
            synchronized(lock) {
                lastEstimate = est
                lastEstimateAtMs = System.currentTimeMillis()
                lastLane = lane
                lastLaneAtMs = System.currentTimeMillis()
            }
        } catch (e: Exception) {
            Log.w(TAG, "카메라 프레임 분석 실패: ${e.message}")
        } finally {
            try { image.close() } catch (_: Exception) {}
        }
    }

    private fun chooseCameraId(mgr: CameraManager): String? {
        return try {
            val ids = mgr.cameraIdList
            if (ids.isEmpty()) return null
            ids.firstOrNull { id ->
                mgr.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: ids.first()
        } catch (_: Exception) { null }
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
        lastEstimate = null
        lastEstimateAtMs = 0L
        lastLane = null
        lastLaneAtMs = 0L
    }
}
