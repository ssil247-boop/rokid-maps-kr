package com.rokid.hud.phone

import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max

/**
 * v3.4 **도보 방위 안정화** — 걷는 동안(저속) 화살표·지도가 튀지 않게 방위를 부드럽게 따라간다.
 *
 * 사용자 요청(2026-12-18): *"도보시에도 이용하니, gps 최대한 정확히 위치하는법도 찾아보구"*
 *
 *  - [HeadingSensorMath] : 회전벡터 센서(`Sensor.TYPE_ROTATION_VECTOR`)의 회전 행렬에서 기기가 향한 방위를 구한다.
 *    평평하게 들면 기기 위쪽(Y축), 세워 들면 뒷면 카메라(-Z축)가 향하는 방향을 쓴다.
 *  - [WalkHeadingFilter] : 경로 접선·GPS 이동 방위에 센서 방위를 조금 섞고, 한 번에 [maxStepDeg] 이상
 *    꺾이지 않도록 제한해 저속에서 화살표가 제자리에서 빙빙 돌지 않게 한다.
 *
 * 안드로이드에 의존하지 않는 순수 계산이라 JVM 단위 테스트(`WalkHeadingFilterTest`)로 검증한다.
 */
object HeadingSensorMath {

    /**
     * 안드로이드 회전 행렬(3×3, `SensorManager.getRotationMatrixFromVector` 결과)에서
     * 기기가 향한 방위(도, 0=북, 90=동)를 구한다. 기울기가 너무 커서 방향을 알 수 없으면 null.
     */
    fun azimuthFromRotationMatrix(r: FloatArray): Double? {
        if (r.size < 9) return null
        // 세계 좌표(동·북·상)에서 본 기기 축: Y(위쪽) = (r[1], r[4]), -Z(뒷면 카메라) = (-r[2], -r[5])
        val yEast = r[1].toDouble()
        val yNorth = r[4].toDouble()
        val zEast = -r[2].toDouble()
        val zNorth = -r[5].toDouble()
        val yLen = hypot(yEast, yNorth)
        val zLen = hypot(zEast, zNorth)
        if (max(yLen, zLen) < 0.15) return null
        return if (zLen > yLen) {
            normalizeDeg(Math.toDegrees(atan2(zEast, zNorth)))
        } else {
            normalizeDeg(Math.toDegrees(atan2(yEast, yNorth)))
        }
    }

    /**
     * v0.90 (W-09 IMU-FORWARD-PROJECTION-01): 가속도 센서 (ax, ay) 에서 **차량 전방 성분**을 뽑는다.
     * 주행 중에는 회전벡터 리스너를 해지해 `deviceAzimuthDeg` 가 NaN 이 되는데, 예전에는 그때 기기 y축(세로)을
     * 그대로 전방으로 써서 거치 방향(가로/세로·각도)에 따라 전방·횡·수직 가속이 섞였다.
     * 기기 방위가 유효하면 그 방위로, 아니면 **차량 진행 방위**([headingDeg], 0 이상 유효)로 투영한다.
     * 둘 다 모르면 기존처럼 ay.
     */
    fun forwardAccelMps2(ax: Float, ay: Float, deviceAzimuthDeg: Float, headingDeg: Float): Float {
        val az = when {
            deviceAzimuthDeg.isFinite() -> deviceAzimuthDeg.toDouble()
            headingDeg.isFinite() && headingDeg >= 0f -> headingDeg.toDouble()
            else -> return ay
        }
        val a = Math.toRadians(az)
        return (ax * kotlin.math.sin(a) + ay * kotlin.math.cos(a)).toFloat()
    }
}

/**
 * 방위 평활기 — 목표 방위(경로 접선/GPS 이동 방위)와 센서 방위를 섞어 부드럽게 따라간다.
 *
 * @param sensorWeight 센서 방위를 섞는 정도(0~1). 0.4면 목표 방위를 60% 믿는다.
 * @param smoothAlpha 한 갱신마다 목표 쪽으로 움직이는 비율
 * @param maxStepDeg 한 갱신에서 꺾을 수 있는 최대 각도(도) — 순간적인 튐을 막는다
 */
class WalkHeadingFilter(
    private val sensorWeight: Double = 0.4,
    private val smoothAlpha: Double = 0.5,
    private val maxStepDeg: Double = 20.0
) {
    /** 지금까지 다듬은 방위(도). 아직 없으면 NaN. */
    var headingDeg: Double = Double.NaN
        private set

    fun reset() {
        headingDeg = Double.NaN
    }

    /**
     * @param targetDeg 경로 접선·GPS 이동 방위(모르면 NaN)
     * @param sensorAzimuthDeg 회전벡터 센서 방위(없거나 오래됐으면 null)
     * @return 다듬은 방위(도). 입력이 모두 없으면 직전 값을 그대로(처음이면 NaN) 돌려준다.
     */
    fun update(targetDeg: Double, sensorAzimuthDeg: Double?): Double {
        val target = if (targetDeg.isFinite()) normalizeDeg(targetDeg) else Double.NaN
        val sensor = sensorAzimuthDeg?.takeIf { it.isFinite() }?.let { normalizeDeg(it) }
        val base: Double = when {
            !target.isNaN() && sensor != null -> smoothAngle(target, sensor, sensorWeight)
            !target.isNaN() -> target
            sensor != null -> sensor
            else -> return headingDeg
        }
        if (!headingDeg.isFinite()) {
            headingDeg = base
            return headingDeg
        }
        val desired = smoothAngle(headingDeg, base, smoothAlpha)
        val delta = angleDeltaDeg(headingDeg, desired).coerceIn(-maxStepDeg, maxStepDeg)
        headingDeg = normalizeDeg(headingDeg + delta)
        return headingDeg
    }
}
