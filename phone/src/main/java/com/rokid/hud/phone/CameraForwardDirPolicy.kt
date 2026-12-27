package com.rokid.hud.phone

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * v0.83 (CAMERA-FORWARD-DIR-ONLY-01): **진행방면 단속카메라만 안내** — 실주행·모의주행 공통.
 *
 * 사용자 요청(2026-12-27 17:40): *"진행방면 단속카메라만 안내"* — 반대 차로·측방(옆 도로)·후방/비진행 방향
 * 카메라는 경고·배지·차임에서 모두 제외한다.
 *
 * 판정 기준(모두 통과해야 '진행방면'):
 *  1. 진행 방위([headingDeg])를 안다 — 모르면 false(경고하지 않는다).
 *  2. 진행 방향 기준 각도 [HALF_ANGLE_DEG] 이내.
 *  3. 진행축 전방 거리 ≥ [MIN_FORWARD_M] (뒤·측면 제외).
 *  4. 측방 거리 |lat| ≤ [FIXED_LATERAL_M] (이동식 [MOBILE_LATERAL_M]) — 옆 도로 제외.
 *  5. `directionCode` 대조 — [SpeedLimitResolver.cameraDirectionMatches] (0/3 미기재·양방향, 쌍 카메라 규칙).
 *  6. **방향 미기재(0/3)** 카메라는 진행선 왼쪽으로 [UNKNOWN_DIR_OPPOSITE_LATERAL_M]보다 벗어나면
 *     반대 차로 카메라로 보고 제외한다(머리 위 게이트 [UNKNOWN_DIR_CENTER_BAND_M] 안은 허용).
 *
 * 안드로이드에 의존하지 않는 순수 계산이라 JVM 단위 테스트로 검증한다.
 */
object CameraForwardDirPolicy {

    /** 진행 방향 전방 허용 반각(도) — 기존 실주행 기준(30°)과 같다. */
    const val HALF_ANGLE_DEG = 30.0
    /** 고정식 카메라 측방 허용(m) */
    const val FIXED_LATERAL_M = 18.0
    /** 이동식(사용자 제보) 카메라 측방 허용(m) */
    const val MOBILE_LATERAL_M = 22.0
    /** 전방으로 보는 최소 진행축 거리(m) — 이보다 뒤/측면이면 제외 */
    const val MIN_FORWARD_M = 2.0
    /** 방향 미기재 카메라를 반대차로로 보는 왼쪽 측방 한계(m) */
    const val UNKNOWN_DIR_OPPOSITE_LATERAL_M = -4.0
    /** 진행선 중앙(머리 위 게이트) 허용 폭(m) */
    const val UNKNOWN_DIR_CENTER_BAND_M = 4.0

    /** 판정 결과 — [forward] 가 true 일 때만 경고·배지·차임 대상이다. */
    data class Verdict(
        val forward: Boolean,
        val angleDeg: Double,
        val forwardM: Double,
        val lateralM: Double,
        val reason: String
    )

    /** 진행 방향 기준 부호 있는 측방 거리(m, + 오른쪽 / − 왼쪽). */
    fun signedLateralM(lat: Double, lng: Double, headingDeg: Float, targetLat: Double, targetLng: Double): Double {
        val d = haversineM(lat, lng, targetLat, targetLng)
        val b = bearingDeg(lat, lng, targetLat, targetLng).toFloat()
        val delta = ((b - headingDeg) % 360f + 540f) % 360f - 180f
        return d * sin(Math.toRadians(delta.toDouble()))
    }

    /** 카메라가 진행방면인지 판정한다(이유 포함). */
    fun evaluate(
        cam: SpeedCamera,
        lat: Double,
        lng: Double,
        headingDeg: Float?,
        allCameras: List<SpeedCamera>
    ): Verdict {
        if (headingDeg == null || !headingDeg.isFinite()) {
            return Verdict(false, 180.0, 0.0, 0.0, "no_heading")
        }
        val h = ((headingDeg % 360f) + 360f) % 360f
        val d = haversineM(lat, lng, cam.lat, cam.lng)
        if (d < 0.01) return Verdict(true, 0.0, 0.0, 0.0, "at_camera")
        val b = bearingDeg(lat, lng, cam.lat, cam.lng).toFloat()
        val ang = angleDelta(b, h).toDouble()
        val fwd = d * cos(Math.toRadians(ang))
        val latSigned = signedLateralM(lat, lng, h, cam.lat, cam.lng)
        val lateralLimit = if (cam.isMobile) MOBILE_LATERAL_M else FIXED_LATERAL_M
        if (ang > HALF_ANGLE_DEG) return Verdict(false, ang, fwd, latSigned, "angle")
        if (fwd < MIN_FORWARD_M) return Verdict(false, ang, fwd, latSigned, "rear_or_side")
        if (abs(latSigned) > lateralLimit) return Verdict(false, ang, fwd, latSigned, "lateral")
        if (!SpeedLimitResolver.cameraDirectionMatches(cam, lat, lng, h, allCameras)) {
            return Verdict(false, ang, fwd, latSigned, "direction_code")
        }
        // 방향 미기재(0 = 미기재, 3 = 양방향): 왼쪽(반대차로)으로 4m 넘게 벗어나면 반대방향 카메라로 본다.
        if ((cam.directionCode == 0 || cam.directionCode == 3) &&
            latSigned < UNKNOWN_DIR_OPPOSITE_LATERAL_M && abs(latSigned) > UNKNOWN_DIR_CENTER_BAND_M
        ) {
            return Verdict(false, ang, fwd, latSigned, "unknown_dir_opposite_lane")
        }
        return Verdict(true, ang, fwd, latSigned, "forward")
    }

    /** 진행방면 카메라인가(간단 판정). */
    fun isForward(
        cam: SpeedCamera,
        lat: Double,
        lng: Double,
        headingDeg: Float?,
        allCameras: List<SpeedCamera>
    ): Boolean = evaluate(cam, lat, lng, headingDeg, allCameras).forward
}
