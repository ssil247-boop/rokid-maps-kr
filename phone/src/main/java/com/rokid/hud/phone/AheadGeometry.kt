package com.rokid.hud.phone

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 전방 판정 공통 기하 계산 (v2.22).
 *
 * 과속 단속 카메라·어린이보호구역·이동식 카메라 제보처럼 **"지금 진행 방향 앞에 있는가"** 를
 * 같은 규칙으로 판단해야 하는 곳이 늘어나, 기존 `HudStreamingService` 안에 있던 식을 그대로 옮겨
 * 한 곳에서 쓴다(단위 테스트 대상).
 */
object AheadGeometry {

    /** (lat1,lng1) → (lat2,lng2) 방위각(도, 0=북, 시계 방향). */
    fun bearingDeg(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLng = Math.toRadians(lng2 - lng1)
        val y = sin(dLng) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLng)
        return (Math.toDegrees(kotlin.math.atan2(y, x)) + 360.0) % 360.0
    }

    /** 두 방위의 최단 각도 차이(도, 0~180). */
    fun angleDelta(a: Float, b: Float): Float {
        val d = ((a - b) % 360f + 540f) % 360f - 180f
        return abs(d)
    }

    /** 두 좌표의 거리(m). */
    fun haversineM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
        return r * 2 * kotlin.math.asin(sqrt(a))
    }

    /** 진행 방향 기준 전방 거리(도로 진행축 성분, m). */
    fun forwardM(lat: Double, lng: Double, headingDeg: Float, targetLat: Double, targetLng: Double): Double {
        val d = haversineM(lat, lng, targetLat, targetLng)
        val angle = angleDelta(bearingDeg(lat, lng, targetLat, targetLng).toFloat(), headingDeg)
        return d * cos(Math.toRadians(angle.toDouble()))
    }

    /** 진행 방향 기준 좌우 거리(m). */
    fun lateralM(lat: Double, lng: Double, headingDeg: Float, targetLat: Double, targetLng: Double): Double {
        val d = haversineM(lat, lng, targetLat, targetLng)
        val angle = angleDelta(bearingDeg(lat, lng, targetLat, targetLng).toFloat(), headingDeg)
        return d * sin(Math.toRadians(angle.toDouble()))
    }

    /**
     * 대상이 진행 방향 앞에 있는지 판정한다.
     *
     * - [halfAngleDeg] 안(기본 60°)이면 전방으로 본다.
     * - 좌우 허용 폭은 [lateralBaseM] + 전방거리 × [lateralSlope] — 가까운 대상은 좁게,
     *   먼 대상은 도로가 휘는 만큼 넓게 본다(옆 도로·반대 차선 오탐 방지).
     * - [headingDeg] 가 null 이면 방위를 모르는 상태이므로 판정하지 않는다(false).
     */
    fun isAhead(
        lat: Double,
        lng: Double,
        headingDeg: Float?,
        targetLat: Double,
        targetLng: Double,
        halfAngleDeg: Double = 60.0,
        lateralBaseM: Double = 18.0,
        lateralSlope: Double = 0.28
    ): Boolean {
        if (headingDeg == null) return false
        val camBearing = bearingDeg(lat, lng, targetLat, targetLng).toFloat()
        val angle = angleDelta(camBearing, headingDeg)
        if (angle > halfAngleDeg) return false
        val forward = forwardM(lat, lng, headingDeg, targetLat, targetLng)
        val lateral = lateralM(lat, lng, headingDeg, targetLat, targetLng)
        return forward > 0.0 && lateral <= lateralBaseM + forward * lateralSlope
    }

    /** 직전 fix 대비 이동이 [minMoveM] 이상이면 그 방위를 새 진행 방위로 삼는다(정지 중 흔들림 무시). */
    fun headingFromMove(
        prevLat: Double,
        prevLng: Double,
        lat: Double,
        lng: Double,
        minMoveM: Double = 3.0
    ): Float? {
        if (prevLat == 0.0 && prevLng == 0.0) return null
        if (haversineM(prevLat, prevLng, lat, lng) < minMoveM) return null
        return bearingDeg(prevLat, prevLng, lat, lng).toFloat()
    }
}
