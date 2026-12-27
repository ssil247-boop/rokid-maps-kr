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
 *  5. `directionCode` 대조 — [SpeedLimitResolver.cameraDirectionMatches] (0/3 미지정, 쌍 카메라 규칙).
 *     v0.84: 원천 ITLPC 대조에서 directionCode 3(과속단속 15.1%)의 79.5%가 단방향 화살표 표기로 확인돼
 *     '양방향' 가정을 정정했다 — 3도 진행선 왼쪽(반대차로) 규칙을 적용하고, 같은 자리(≤15m)에 다른
 *     방향코드 쌍이 있으면 dcode3 도 `latSide≥0`(우리 차선)만 진행방향으로 본다.
 *  6. **방향 미기재(0/3)** 카메라는 진행선 왼쪽으로 [UNKNOWN_DIR_OPPOSITE_LATERAL_M]보다 벗어나면
 *     반대 차로 카메라로 보고 제외한다(머리 위 게이트 [UNKNOWN_DIR_CENTER_BAND_M] 안은 허용).
 *  7. v0.84: 곡선도로·램프에서는 측방 캡을 거리비례([CURVE_LATERAL_SLOPE]·최소 [FIXED_LATERAL_M])로 완화해
 *     300m 사전 경고가 곡률 때문에 누락되지 않게 한다(방위 ±30° 조건은 그대로).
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
    /** v0.84 (CAMERA-FWD-DCODE3-CURVE-01): 곡선·램프 거리비례 측방 캡 기울기(300m→36m) */
    const val CURVE_LATERAL_SLOPE = 0.12
    /** v0.84: dcode3 에 `latSide≥0` 를 적용하는 인접 쌍 거리(m) */
    const val ADJACENT_PAIR_M = 15.0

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
        // v0.84 (CAMERA-FWD-DCODE3-CURVE-01): 곡선·램프에서 측방 캡을 거리비례로 완화한다
        //   (직선 18m 그대로, 300m 앞이면 36m — 방위 ±30° 조건은 그대로라 옆 도로는 여전히 제외)
        val baseLimit = if (cam.isMobile) MOBILE_LATERAL_M else FIXED_LATERAL_M
        val lateralLimit = maxOf(baseLimit, d * CURVE_LATERAL_SLOPE)
        if (ang > HALF_ANGLE_DEG) return Verdict(false, ang, fwd, latSigned, "angle")
        if (fwd < MIN_FORWARD_M) return Verdict(false, ang, fwd, latSigned, "rear_or_side")
        if (abs(latSigned) > lateralLimit) return Verdict(false, ang, fwd, latSigned, "lateral")
        if (!SpeedLimitResolver.cameraDirectionMatches(cam, lat, lng, h, allCameras)) {
            return Verdict(false, ang, fwd, latSigned, "direction_code")
        }
        // v0.84: 방향코드 3 은 '양방향'이 아니라 노선방향 미지정 단방향이 대부분(원천 79.5%) —
        //   같은 자리(≤15m)에 다른 방향코드 쌍이 있으면 우리 차선(측방≥0) 쪽만 진행방향으로 본다.
        if (cam.directionCode == 3 && latSigned < 0.0) {
            val adjacentOpposite = allCameras.any { other ->
                other !== cam && other.directionCode != 0 && other.directionCode != 3 &&
                    other.directionCode != cam.directionCode &&
                    haversineM(cam.lat, cam.lng, other.lat, other.lng) <= ADJACENT_PAIR_M
            }
            if (adjacentOpposite) return Verdict(false, ang, fwd, latSigned, "dcode3_adjacent_opposite")
        }
        // 방향 미기재(0 = 미기재, 3 = 노선방향 미지정): 왼쪽(반대차로)으로 4m 넘게 벗어나면 반대방향 카메라로 본다.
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
