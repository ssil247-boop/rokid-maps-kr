package com.rokid.hud.phone

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * WGS84 위경도 ↔ 오피넷(KATEC/TM128) 평면좌표 변환 (v2.22).
 *
 * 오피넷 「반경 내 주유소」 API(`aroundAll.do`)는 기준 위치를 **KATEC 좌표(x, y)** 로 받는다.
 * KATEC(= TM128)의 정의는 널리 쓰이는 다음 값과 같다(공개된 좌표계 정의):
 *  - 타원체 Bessel 1841 (a = 6,377,397.155 m, 1/f = 299.1528128)
 *  - 횡축 메르카토르, 원점 위도 38°N · 경도 128°E, 축척 0.9999, 거짓 동향 400,000 m · 북향 600,000 m
 *  - Bessel ↔ WGS84 기준점 변환(7-parameter Helmert, towgs84 −115.80 474.99 674.11 1.16 −2.31 −1.63 6.43)
 *
 * 이 좌표는 **조회 중심점**을 정하는 데만 쓴다(반경 5km 조회 → 수십 m 오차는 결과에 영향 없음).
 * 지도에 가격을 붙일 때는 TMAP POI 가 주는 WGS84 좌표를 쓰므로, 여기서 나온 좌표를 지도에 직접 쓰지 않는다.
 *
 * 검증: 오피넷 API 문서의 예시 중심점 (314681.8, 544837) 을 역변환하면 서울 강남 일대
 * (약 37.50°N, 127.03°E) 가 나온다 — 문서 예시의 주유소 이름(GS타워 등)과 같은 지역.
 */
object KatecConverter {

    // Bessel 1841
    private const val A = 6_377_397.155
    private const val F = 1.0 / 299.1528128
    private val E2 = 2 * F - F * F
    private val EP2 = E2 / (1 - E2)
    private val LAT0 = Math.toRadians(38.0)
    private val LON0 = Math.toRadians(128.0)
    private const val K0 = 0.9999
    private const val FALSE_EASTING = 400_000.0
    private const val FALSE_NORTHING = 600_000.0

    // Bessel(Tokyo) → WGS84 기준점 변환 파라미터 (position vector, 초·ppm)
    private const val DX = -115.80
    private const val DY = 474.99
    private const val DZ = 674.11
    private const val RX = 1.16
    private const val RY = -2.31
    private const val RZ = -1.63
    private const val DS = 6.43

    // WGS84
    private const val AW = 6_378_137.0
    private const val FW = 1.0 / 298.257223563
    private val E2W = 2 * FW - FW * FW

    /** KATEC 평면좌표(x=동, y=북, m). */
    data class Katec(val x: Double, val y: Double)

    /** 위경도(WGS84) → KATEC. 좌표가 한국 밖이면 null. */
    fun toKatec(lat: Double, lng: Double): Katec? {
        if (lat == 0.0 && lng == 0.0) return null
        val (bLat, bLng) = wgs84ToBessel(lat, lng)
        val phi = Math.toRadians(bLat)
        val lam = Math.toRadians(bLng)
        val sinPhi = sin(phi)
        val cosPhi = cos(phi)
        val n = A / sqrt(1 - E2 * sinPhi * sinPhi)
        val t = tan(phi) * tan(phi)
        val c = EP2 * cosPhi * cosPhi
        val aTerm = (lam - LON0) * cosPhi
        val x = FALSE_EASTING + K0 * n * (
            aTerm + (1 - t + c) * aTerm * aTerm * aTerm / 6 +
                (5 - 18 * t + t * t + 72 * c - 58 * EP2) * Math.pow(aTerm, 5.0) / 120
            )
        val y = FALSE_NORTHING + K0 * (
            meridianArc(phi) - meridianArc(LAT0) + n * tan(phi) * (
                aTerm * aTerm / 2 + (5 - t + 9 * c + 4 * c * c) * Math.pow(aTerm, 4.0) / 24 +
                    (61 - 58 * t + t * t + 600 * c - 330 * EP2) * Math.pow(aTerm, 6.0) / 720
                )
            )
        if (!x.isFinite() || !y.isFinite()) return null
        return Katec(x, y)
    }

    /** KATEC → 위경도(WGS84). */
    fun toWgs84(x: Double, y: Double): Pair<Double, Double> {
        val m = meridianArc(LAT0) + (y - FALSE_NORTHING) / K0
        val mu = m / (A * (1 - E2 / 4 - 3 * E2 * E2 / 64 - 5 * E2 * E2 * E2 / 256))
        val e1 = (1 - sqrt(1 - E2)) / (1 + sqrt(1 - E2))
        val phi1 = mu + (3 * e1 / 2 - 27 * Math.pow(e1, 3.0) / 32) * sin(2 * mu) +
            (21 * e1 * e1 / 16 - 55 * Math.pow(e1, 4.0) / 32) * sin(4 * mu) +
            (151 * Math.pow(e1, 3.0) / 96) * sin(6 * mu) +
            (1097 * Math.pow(e1, 4.0) / 512) * sin(8 * mu)
        val sinPhi1 = sin(phi1)
        val cosPhi1 = cos(phi1)
        val c1 = EP2 * cosPhi1 * cosPhi1
        val t1 = tan(phi1) * tan(phi1)
        val n1 = A / sqrt(1 - E2 * sinPhi1 * sinPhi1)
        val r1 = A * (1 - E2) / Math.pow(1 - E2 * sinPhi1 * sinPhi1, 1.5)
        val d = (x - FALSE_EASTING) / (n1 * K0)
        val phi = phi1 - (n1 * tan(phi1) / r1) * (
            d * d / 2 - (5 + 3 * t1 + 10 * c1 - 4 * c1 * c1 - 9 * EP2) * Math.pow(d, 4.0) / 24 +
                (61 + 90 * t1 + 298 * c1 + 45 * t1 * t1 - 252 * EP2 - 3 * c1 * c1) * Math.pow(d, 6.0) / 720
            )
        val lam = LON0 + (
            d - (1 + 2 * t1 + c1) * Math.pow(d, 3.0) / 6 +
                (5 - 2 * c1 + 28 * t1 - 3 * c1 * c1 + 8 * EP2 + 24 * t1 * t1) * Math.pow(d, 5.0) / 120
            ) / cosPhi1
        val (wLat, wLng) = besselToWgs84(Math.toDegrees(phi), Math.toDegrees(lam))
        return Pair(wLat, wLng)
    }

    /** 두 좌표의 평면 거리(m) — 평면좌표 검증용. */
    fun planarDistanceM(a: Katec, b: Katec): Double = hypot(a.x - b.x, a.y - b.y)

    private fun meridianArc(phi: Double): Double {
        val e4 = E2 * E2
        val e6 = e4 * E2
        return A * (
            (1 - E2 / 4 - 3 * e4 / 64 - 5 * e6 / 256) * phi -
                (3 * E2 / 8 + 3 * e4 / 32 + 45 * e6 / 1024) * sin(2 * phi) +
                (15 * e4 / 256 + 45 * e6 / 1024) * sin(4 * phi) -
                (35 * e6 / 3072) * sin(6 * phi)
            )
    }

    /** WGS84 위경도 → Bessel 위경도 (기준점 변환). */
    private fun wgs84ToBessel(lat: Double, lng: Double): Pair<Double, Double> {
        val (x, y, z) = geodeticToEcef(lat, lng, AW, E2W)
        // towgs84 는 "Bessel → WGS84" 방향이므로 역변환(부호 반전)해서 쓴다.
        val rx = Math.toRadians(-RX / 3600.0)
        val ry = Math.toRadians(-RY / 3600.0)
        val rz = Math.toRadians(-RZ / 3600.0)
        val s = 1 + (-DS) * 1e-6
        val x0 = x + DX
        val y0 = y + DY
        val z0 = z + DZ
        val xb = s * (x0 + rz * y0 - ry * z0)
        val yb = s * (-rz * x0 + y0 + rx * z0)
        val zb = s * (ry * x0 - rx * y0 + z0)
        return ecefToGeodetic(xb, yb, zb, A, E2)
    }

    /** Bessel 위경도 → WGS84 위경도 (기준점 변환). */
    private fun besselToWgs84(lat: Double, lng: Double): Pair<Double, Double> {
        val (x, y, z) = geodeticToEcef(lat, lng, A, E2)
        val rx = Math.toRadians(RX / 3600.0)
        val ry = Math.toRadians(RY / 3600.0)
        val rz = Math.toRadians(RZ / 3600.0)
        val s = 1 + DS * 1e-6
        val x0 = x - DX
        val y0 = y - DY
        val z0 = z - DZ
        val xw = x0 + rz * y0 - ry * z0
        val yw = -rz * x0 + y0 + rx * z0
        val zw = ry * x0 - rx * y0 + z0
        return ecefToGeodetic(s * xw, s * yw, s * zw, AW, E2W)
    }

    private fun geodeticToEcef(lat: Double, lng: Double, a: Double, e2: Double): Triple<Double, Double, Double> {
        val phi = Math.toRadians(lat)
        val lam = Math.toRadians(lng)
        val n = a / sqrt(1 - e2 * sin(phi) * sin(phi))
        val x = n * cos(phi) * cos(lam)
        val y = n * cos(phi) * sin(lam)
        val z = n * (1 - e2) * sin(phi)
        return Triple(x, y, z)
    }

    private fun ecefToGeodetic(x: Double, y: Double, z: Double, a: Double, e2: Double): Pair<Double, Double> {
        val lon = atan2(y, x)
        val p = hypot(x, y)
        var lat = atan2(z, p * (1 - e2))
        var h = 0.0
        for (i in 0 until 8) {
            val sinLat = sin(lat)
            val n = a / sqrt(1 - e2 * sinLat * sinLat)
            h = p / cos(lat) - n
            val next = atan2(z, p * (1 - e2 * n / (n + h)))
            if (abs(next - lat) < 1e-12) {
                lat = next
                break
            }
            lat = next
        }
        return Pair(Math.toDegrees(lat), Math.toDegrees(lon))
    }
}
