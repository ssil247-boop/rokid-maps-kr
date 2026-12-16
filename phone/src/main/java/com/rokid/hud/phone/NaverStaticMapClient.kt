package com.rokid.hud.phone

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.tan

/**
 * 네이버 지도 타일 → NAVER Maps Static Map 이미지.
 *
 * 안경 HUD는 Web Mercator XYZ 타일(256×256, z/x/y)을 요청한다. 네이버 Static Map API는
 * `center(경도,위도)` + `level(0~20)` + `w`/`h`(픽셀)로 이미지를 주므로, 타일의 중심 좌표와
 * 같은 축척의 줌 레벨을 계산해 1장의 이미지를 타일 크기로 잘라 쓰는 방식으로 맞춘다.
 *
 *  - 타일 중심: lon = (x + 0.5) / 2^z * 360 - 180
 *              lat = atan(sinh(π (1 - 2 (y + 0.5) / 2^z)))  (Web Mercator 역변환)
 *  - level: 네이버 지도 줌 레벨은 Web Mercator 타일 줌과 같은 눈금(16 = 거리, 19~20 = 건물)이므로
 *           level = z (0~20 범위로 제한)
 *  - scale=2: 요청한 w/h 영역을 2배 픽셀로 반환 → 기존 @2x 타일(512px)과 같은 화질
 */
object NaverStaticMapClient {

    private const val TILE_PX = 256
    private const val MAX_LEVEL = 20

    /** 타일 z/x/y 중심의 경도·위도 (Web Mercator 역변환). */
    fun tileCenter(z: Int, x: Int, y: Int): Pair<Double, Double> {
        val n = 1L shl z
        val lon = (x + 0.5) / n.toDouble() * 360.0 - 180.0
        val latRad = atan(sinh(PI * (1.0 - 2.0 * (y + 0.5) / n.toDouble())))
        return Pair(Math.toDegrees(latRad), lon)
    }

    fun levelForZoom(z: Int): Int = z.coerceIn(0, MAX_LEVEL)

    /**
     * 한 개의 지도 타일을 네이버 지도 이미지로 받아온다.
     * @return PNG/JPEG 바이트, 실패하면 null
     */
    fun fetchTile(
        z: Int,
        x: Int,
        y: Int,
        clientId: String,
        clientSecret: String,
        highDpi: Boolean = true
    ): ByteArray? {
        if (clientId.isBlank() || clientSecret.isBlank()) return null
        val (lat, lon) = tileCenter(z, x, y)
        val level = levelForZoom(z)
        val scale = if (highDpi) 2 else 1
        val q = buildString {
            append("/map-static/v2/raster")
            append("?w=").append(TILE_PX).append("&h=").append(TILE_PX)
            append("&center=").append(String.format(java.util.Locale.US, "%.6f,%.6f", lon, lat))
            append("&level=").append(level)
            append("&maptype=basic&format=png&scale=").append(scale).append("&lang=ko")
        }
        val bytes = NaverApi.getBytes(q, clientId, clientSecret) ?: return null
        if (bytes.size < 1000) return null // error page / empty answer
        return bytes
    }

    private fun sinh(v: Double): Double = (exp(v) - exp(-v)) / 2.0

    /** Utility kept for documentation/tests: Web Mercator Y for a latitude. */
    fun mercatorY(lat: Double): Double {
        val r = Math.toRadians(lat)
        return ln(tan(r) + 1.0 / kotlin.math.cos(r))
    }
}
