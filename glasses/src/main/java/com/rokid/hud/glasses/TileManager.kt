package com.rokid.hud.glasses

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import android.util.LruCache
import com.rokid.hud.shared.cache.DiskTileCache
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 지도 타일 관리자 — **윤곽선 전용(Outline-only) 모드** (v2.11).
 *
 * 로키드 안경은 초록 한 색만 표시하는 도파관(waveguide) 디스플레이다. 기존에는 원본 래스터 타일을
 * 초록 색상 필터로 그대로 그려서 바탕·물·건물 안쪽이 회색/초록 음영으로 채워져 운전 시야를 가렸다.
 *
 * v2.11 부터는 타일을 **건물·도로·라벨의 윤곽선(1px)** 만 남기고 나머지(바탕, 도로/건물/공원 안쪽)는
 * **완전 검정 = 알파 0 (투명)** 으로 만든다. 밝은 안쪽 색은 전혀 남기지 않는다.
 *  - 4-이웃 Sobel 밝기 기울기 + 타일별 자동 임계값(히스토그램 88 백분위, 최소 26)
 *  - 그라디언트 방향 억제(NMS)로 선을 1px 로 얇게 유지
 *  - 윤곽선 픽셀만 초록 `(0, v, v*0.4)` — v 170~255 (기본색 #00FF66)
 *
 * 처리는 전부 **백그라운드 스레드에서 타일 1장당 한 번**만 하고 결과 비트맵을 LruCache 에 넣어 두므로
 * `HudView.drawLiveMap()` 의 `onDraw` 는 매 프레임 비트맵을 그리기만 한다(프레임 지연 0).
 */
class TileManager(context: Context, cacheSizeMb: Int = 100, private val onTileLoaded: () -> Unit) {

    companion object {
        private const val TAG = "TileManager"

        /**
         * 무료·키 없이 동작하는 타일을 먼저 쓴다.
         * 윤곽선 추출에는 대비가 큰 밝은 타일(OSM)이 가장 깔끔하다.
         * (2026-12-16 확인: CartoDB basemaps 는 키 없이 요청하면 HTTP 200 으로
         *  "API KEY REQUIRED" 안내 이미지를 돌려주므로 뒤로 내렸다.)
         */
        private val TILE_URLS = arrayOf(
            "https://tile.openstreetmap.org/%d/%d/%d.png",
            "https://basemaps.cartocdn.com/dark_all/%d/%d/%d@2x.png",
            "https://basemaps.cartocdn.com/dark_all/%d/%d/%d.png"
        )
        private const val USER_AGENT = "RokidHudMaps/1.0 (Android; Rokid Glasses)"
        private const val CACHE_SIZE = 200

        /** 윤곽선 임계값을 정할 때 쓰는 그라디언트 백분위 (타일마다 자동 적응). */
        private const val EDGE_PERCENTILE = 0.88
        /** 아무리 평평한 타일이어도 이 값보다 약한 기울기는 선으로 보지 않는다(노이즈 차단). */
        private const val EDGE_MIN_GRADIENT = 26
        /** 윤곽선 최소/최대 밝기 — 너무 어두우면 도파관에서 안 보이고, 안쪽 음영은 남기지 않는다. */
        private const val EDGE_MIN_VALUE = 170
        private const val EDGE_FULL_VALUE = 255
    }

    private val cache = object : LruCache<String, Bitmap>(CACHE_SIZE) {
        override fun sizeOf(key: String, value: Bitmap) = 1
    }

    private val pending = ConcurrentHashMap<String, Boolean>()
    private val executor = Executors.newFixedThreadPool(4)

    // v2.11: 이전 버전이 저장한 원본 타일(키 없는 CartoDB 안내 이미지 등)을 재사용하지 않도록 캐시 폴더를 분리한다.
    private val diskCache = DiskTileCache(
        context, cacheSizeMb.toLong() * 1024 * 1024, "map_tiles_outline"
    )

    var onTileRequestViaProxy: ((z: Int, x: Int, y: Int, id: String) -> Unit)? = null

    fun getTile(zoom: Int, x: Int, y: Int): Bitmap? {
        val key = "$zoom/$x/$y"
        cache.get(key)?.let { return it }

        if (pending.putIfAbsent(key, true) == null) {
            // Check disk cache first (on background thread)
            executor.submit {
                val diskBytes = diskCache.get(zoom, x, y)
                if (diskBytes != null) {
                    val bmp = BitmapFactory.decodeByteArray(diskBytes, 0, diskBytes.size)
                    if (bmp != null) {
                        storeTile(key, bmp)
                        pending.remove(key)
                        onTileLoaded()
                        return@submit
                    }
                }
                // Not on disk — try proxy or network
                val proxy = onTileRequestViaProxy
                if (proxy != null) {
                    proxy(zoom, x, y, key)
                } else {
                    fetchTile(zoom, x, y, key)
                }
            }
        }
        return null
    }

    fun deliverTile(key: String, base64Data: String?) {
        if (base64Data.isNullOrEmpty()) {
            pending.remove(key)
            return
        }
        // 폰이 보내 준 원본 타일도 윤곽선 모드로 가공한다.
        // (블루투스 수신 스레드를 막지 않도록 가공은 워커 스레드에서)
        executor.submit {
            try {
                val bytes = Base64.decode(base64Data, Base64.DEFAULT)
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp != null) {
                    storeTile(key, bmp)
                    // 원본은 디스크 캐시에 보관한다(다음 실행 때 다시 가공).
                    val parts = key.split("/")
                    if (parts.size == 3) {
                        diskCache.put(parts[0].toInt(), parts[1].toInt(), parts[2].toInt(), bytes)
                    }
                    onTileLoaded()
                }
            } catch (e: Exception) {
                Log.w(TAG, "deliverTile $key failed: ${e.message}")
            } finally {
                pending.remove(key)
            }
        }
    }

    fun updateCacheSize(mb: Int) {
        diskCache.updateMaxSize(mb)
    }

    /**
     * 원본 타일 → 윤곽선 전용 비트맵(초록 1px 선 + 나머지 완전 투명/검정)으로 가공해 캐시에 넣는다.
     * LruCache 에는 가공된 비트맵이 들어가므로 drawLiveMap 은 다시 그리기만 한다.
     */
    private fun storeTile(key: String, src: Bitmap) {
        val outline = try {
            toOutline(src)
        } catch (e: Exception) {
            Log.w(TAG, "Outline filter failed for $key: ${e.message}")
            null
        }
        if (outline != null) cache.put(key, outline)
    }

    /**
     * 밝기 기울기(Sobel) 기반 윤곽선 추출.
     * 바탕·건물·도로·공원의 **안쪽은 알파 0**(완전 투명 = 도파관에서 완전 검정)으로 남기고,
     * 윤곽선 픽셀만 초록으로 켠다.
     */
    private fun toOutline(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        if (w < 3 || h < 3) return src

        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        // 1) 밝기 (투명 배경은 0)
        val lum = IntArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            val a = (c ushr 24) and 0xFF
            lum[i] = if (a < 8) 0 else {
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                (r * 77 + g * 150 + b * 29) shr 8
            }
        }

        // 2) Sobel 기울기
        val gxArr = IntArray(w * h)
        val gyArr = IntArray(w * h)
        val hist = IntArray(1024)
        var interiorCount = 0
        for (y in 1 until h - 1) {
            var idx = y * w + 1
            for (x in 1 until w - 1) {
                val l00 = lum[idx - w - 1]; val l01 = lum[idx - w]; val l02 = lum[idx - w + 1]
                val l10 = lum[idx - 1];     val l12 = lum[idx + 1]
                val l20 = lum[idx + w - 1]; val l21 = lum[idx + w]; val l22 = lum[idx + w + 1]
                val gx = (-l00 + l02) - 2 * l10 + 2 * l12 - l20 + l22
                val gy = (-l00 - 2 * l01 - l02) + (l20 + 2 * l21 + l22)
                gxArr[idx] = gx
                gyArr[idx] = gy
                val mag = sqrt((gx * gx + gy * gy).toDouble()).toInt()
                hist[if (mag > 1023) 1023 else mag]++
                interiorCount++
                idx++
            }
        }
        if (interiorCount == 0) return src

        // 3) 타일별 자동 임계값 — 상위 (1-EDGE_PERCENTILE) 만 윤곽선으로 남긴다
        val target = (interiorCount * EDGE_PERCENTILE).toInt()
        var acc = 0
        var percentileMag = 1023
        for (m in hist.indices) {
            acc += hist[m]
            if (acc >= target) { percentileMag = m; break }
        }
        val threshold = maxOf(EDGE_MIN_GRADIENT, percentileMag)
        val span = (1023 - threshold).coerceAtLeast(1)

        // 4) 그라디언트 방향 억제(NMS) → 1px 윤곽선
        val keep = BooleanArray(w * h)
        val magArr = IntArray(w * h)
        val diag = 2.414f // tan(67.5°) — 대각선/축 판정 경계
        for (y in 1 until h - 1) {
            var idx = y * w + 1
            for (x in 1 until w - 1) {
                val gx = gxArr[idx]
                val gy = gyArr[idx]
                if (gx == 0 && gy == 0) { idx++; continue }
                val mag = sqrt((gx * gx + gy * gy).toDouble()).toInt()
                magArr[idx] = mag
                if (mag < threshold) { idx++; continue }

                val ax = abs(gx)
                val ay = abs(gy)
                val (n1, n2) = when {
                    ax > ay * diag -> idx - 1 to idx + 1                            // 가로 기울기 → 좌우 비교
                    ay > ax * diag -> idx - w to idx + w                            // 세로 기울기 → 위아래 비교
                    gx * gy > 0 -> idx - w - 1 to idx + w + 1                       // ↘ 방향
                    else -> idx - w + 1 to idx + w - 1                              // ↗ 방향
                }
                val m1 = magArr[n1].let { if (it != 0) it else gradientMag(gxArr, gyArr, n1) }
                val m2 = magArr[n2].let { if (it != 0) it else gradientMag(gxArr, gyArr, n2) }
                if (mag < m1 || mag < m2) { idx++; continue }
                keep[idx] = true
                idx++
            }
        }

        // 5) 윤곽선만 초록으로. 안쪽 채움색은 남기지 않는다(알파 0 = 완전 투명).
        val out = IntArray(w * h) // 기본값 0
        for (i in keep.indices) {
            if (!keep[i]) continue
            val strength = ((magArr[i] - threshold).toFloat() / span).coerceIn(0f, 1f)
            val v = (EDGE_MIN_VALUE + (EDGE_FULL_VALUE - EDGE_MIN_VALUE) * strength).toInt()
            val blue = (v * 102) / 255 // #00FF66 계열
            out[i] = (0xFF shl 24) or (v shl 8) or blue
        }

        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        result.setPixels(out, 0, w, 0, 0, w, h)
        return result
    }

    private fun gradientMag(gxArr: IntArray, gyArr: IntArray, i: Int): Int {
        val gx = gxArr[i]
        val gy = gyArr[i]
        return sqrt((gx * gx + gy * gy).toDouble()).toInt()
    }

    private fun fetchTile(zoom: Int, x: Int, y: Int, key: String) {
        try {
            for (template in TILE_URLS) {
                try {
                    val url = URL(String.format(template, zoom, x, y))
                    val conn = url.openConnection() as HttpURLConnection
                    conn.setRequestProperty("User-Agent", USER_AGENT)
                    conn.connectTimeout = 8000
                    conn.readTimeout = 8000

                    try {
                        if (conn.responseCode == 200) {
                            val inputBytes = conn.inputStream.readBytes()
                            val bmp = BitmapFactory.decodeByteArray(inputBytes, 0, inputBytes.size)
                            if (bmp != null) {
                                storeTile(key, bmp)
                                diskCache.put(zoom, x, y, inputBytes)
                                onTileLoaded()
                                return
                            }
                        }
                    } finally {
                        conn.disconnect()
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Tile fetch ($key) from ${template.substringBefore("%d")}: ${e.message}")
                }
            }
        } finally {
            pending.remove(key)
        }
    }

    fun shutdown() {
        executor.shutdownNow()
        diskCache.shutdown()
    }
}
