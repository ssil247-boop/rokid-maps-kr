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
 *
 * v2.14 부터는 `majorOnly` 로 두 모드를 나눈다.
 *  - `majorOnly = true` (**주행/일반**, 캐시 키 `drive:z/x/y`) : **v2.18 부터 건물을 한 개도 그리지 않고
 *    도로 채움색만 골라 1px 단선(중심선)으로 그린다**. 자잘한 주택·상가 사각형과 도로 양쪽 테두리
 *    (이중선)·지도 글자가 모두 사라져 운전 시야가 깔끔해진다. 경찰서·소방서·구청 같은 주요 지점은
 *    타일이 아니라 폰이 보내 준 랜드마크를 HudView 가 단선 마름모 + 이름으로 그린다.
 *  - `majorOnly = false` (**도보**, 캐시 키 `walk:z/x/y`) : v2.17 처럼 주변 건물 윤곽선까지 그려
 *    골목·상점을 확인한다(보행 중에는 건물 윤곽이 방향 파악에 도움이 된다).
 *    **v2.21 부터 도보 타일은 [HudRenderPolicy.WALK_MAP_SCALE] 배로 미리 키운 해상도에서 윤곽선을 뽑는다** —
 *    원본 256px 타일을 1.6배(410px)로 늘린 뒤 Sobel·NMS 를 돌리므로, 화면에서 건물이 커져도 선이
 *    뭉개지지 않고 1~2px 로 매끈하게 유지된다(그냥 그린 비트맵을 늘리면 선이 계단처럼 굵어진다).
 *    캐시는 픽셀 수가 늘어난 만큼 **바이트 기준(40MB)** 으로 관리한다.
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
        /** 메모리 캐시 상한(Byte) — 도보 타일은 512px 윤곽선(1MB/장)으로 묶어 처리한다. */
        private const val CACHE_BYTES = 64L * 1024 * 1024
        /** v6.0 O6-02: 폰 응답이 유실된 pending 타일은 이 시간이 지나면 만료하고 다시 요청한다. */
        private const val PENDING_TTL_MS = 12_000L
        /** v6.0 S6-17: 타일 응답 크기 상한(초과 시 폐기). */
        private const val MAX_TILE_BYTES = 256 * 1024
        /** 도보 타일 윤곽선을 뽑을 때의 최대 작업 배율을 정하는 기준 — v0.74 (WALKMAP-01): 3.2배 고정을 없애고
         *  512px 이상 안 올린다(512px @2x 원본을 1638px·10.7MB로 늘리면서 40MB 캐시가 비어 미니맵이 비었다). */
        private val WALK_OUTLINE_SCALE = HudRenderPolicy.WALK_MAP_SCALE

        /** 메모리 캐시·폰 타일 요청 id 키 — 주행(drive)과 도보(walk)를 분리한다. */
        fun tileKey(zoom: Int, x: Int, y: Int, majorOnly: Boolean): String =
            (if (majorOnly) "drive:" else "walk:") + "$zoom/$x/$y"

        /** 키 앞의 `drive:` / `walk:` 로 majorOnly 를 읽는다(프로토콜 TileReq.id 는 이 키를 그대로 돎는다). */
        fun isMajorKey(key: String): Boolean = key.startsWith("drive:")

        /** `drive:16/123/456` → zoom/x/y. 형식이 아니면 null. */
        fun parseTileCoords(key: String): IntArray? {
            val parts = key.substringAfter(':', key).split("/")
            if (parts.size != 3) return null
            val z = parts[0].toIntOrNull() ?: return null
            val x = parts[1].toIntOrNull() ?: return null
            val y = parts[2].toIntOrNull() ?: return null
            return intArrayOf(z, x, y)
        }
    }

    /** v6.0 O6-01: maxSize(Byte)와 sizeOf(Byte) 단위를 일치 — 실효 40MB(기존 1,024배=약 41GB 오류). */
    private val cache = object : LruCache<String, Bitmap>(CACHE_BYTES.toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount.coerceAtLeast(1)
    }

    /** 키 → 요청 시각(ms). v6.0 O6-02: 응답 유실·BT 끊김 시 만료 후 재요청. */
    private val pending = ConcurrentHashMap<String, Long>()
    private val executor = Executors.newFixedThreadPool(4)

    // v2.11: 이전 버전이 저장한 원본 타일(키 없는 CartoDB 안내 이미지 등)을 재사용하지 않도록 캐시 폴더를 분리한다.
    private val diskCache = DiskTileCache(
        context, cacheSizeMb.toLong() * 1024 * 1024, "map_tiles_outline"
    )

    var onTileRequestViaProxy: ((z: Int, x: Int, y: Int, id: String) -> Unit)? = null

    /**
     * [majorOnly] = true(기본) → 주행용: **도로 단선만**(건물 없음). false → 도보용: 자잘한 건물까지 윤곽선.
     * 두 모드의 결과는 따로 캐시된다(`drive:z/x/y` vs `walk:z/x/y`). 원본 타일 디스크 캐시는 공유한다.
     */
    fun getTile(zoom: Int, x: Int, y: Int, majorOnly: Boolean = true): Bitmap? {
        val key = tileKey(zoom, x, y, majorOnly)
        cache.get(key)?.let { return it }

        val now = System.currentTimeMillis()
        val prev = pending.putIfAbsent(key, now)
        val stale = prev != null && now - prev > PENDING_TTL_MS
        if (prev == null || (stale && pending.replace(key, prev!!, now))) {
            // Check disk cache first (on background thread)
            executor.submit {
                val diskBytes = diskCache.get(zoom, x, y)
                if (diskBytes != null) {
                    val bmp = BitmapFactory.decodeByteArray(diskBytes, 0, diskBytes.size)
                    if (bmp != null) {
                        storeTile(key, bmp, majorOnly)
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
                    fetchTile(zoom, x, y, key, majorOnly)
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
        // 키 형식: "drive:16/123/456" 또는 "walk:16/123/456" (시대 이전 "16/123/456" 도 받아 준다).
        val majorOnly = isMajorKey(key)
        val coords = parseTileCoords(key)
        executor.submit {
            try {
                val bytes = Base64.decode(base64Data, Base64.DEFAULT)
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp != null) {
                    storeTile(key, bmp, majorOnly)
                    // 원본은 디스크 캐시에 보관한다(다음 실행 때 다시 가공).
                    if (coords != null) {
                        diskCache.put(coords[0], coords[1], coords[2], bytes)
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

    /** v6.0 O6-02: 블루투스 연결이 끊겼을 때 대기 중인 타일을 모두 비워 재연결 후 다시 요청되게 한다. */
    fun clearPending() {
        pending.clear()
    }

    fun updateCacheSize(mb: Int) {
        diskCache.updateMaxSize(mb)
    }

    /**
     * 원본 타일 → 윤곽선 전용 비트맵(초록 1px 선 + 나머지 완전 투명/검정)으로 가공해 캐시에 넣는다.
     * LruCache 에는 가공된 비트맵이 들어가므로 drawLiveMap 은 다시 그리기만 한다.
     */
    private fun storeTile(key: String, src: Bitmap, majorOnly: Boolean) {
        val outline = try {
            toOutline(src, majorOnly)
        } catch (t: Throwable) {
            // v0.74 (WALKMAP-01): OOM 같은 Error 도 삼켜 타일 하나 때문에 지도 전체가 멈추지 않게 한다
            Log.w(TAG, "Outline filter failed for $key: ${t.javaClass.simpleName}: ${t.message}")
            null
        }
        if (outline != null) cache.put(key, outline)
    }

    /**
     * 밝기 기울기·도로색 분류 기반 변환 — 실제 계산은 [OutlineFilter] 에 둔다.
     * 바탕·건물·도로·공원의 **안쪽은 알파 0**(완전 투명 = 도파관에서 완전 검정)으로 남기고,
     * 주행([majorOnly] = true)은 도로 단선만, 도보는 모든 건물 윤곽선을 남긴다.
     */
    private fun toOutline(src: Bitmap, majorOnly: Boolean): Bitmap {
        // v0.74 (WALKMAP-01): 도보 윤곽선 작업 해상도를 512px 로 묶는다 — OSM 256px 원본은 2배(512px),
        //   Naver @2x 512px 원본은 그대로(1배). 화면에는 ~154px 로 그리므로 충분히 선명하고, 타일 당 메모리·연산이
        //   옛 3.2배(1638px, 10.7MB/장)보다 10배 가벼워져 3분할 우측 미니맵이 바로 채워진다.
        val workScale = if (majorOnly) 1f else HudRenderPolicy.walkOutlineWorkingScale(src.width)
        val source = if (majorOnly) src else upscale(src, workScale)
        val w = source.width
        val h = source.height
        if (w < 3 || h < 3) return source

        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        val out = OutlineFilter.toOutlinePixels(pixels, w, h, majorOnly, workScale)

        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        result.setPixels(out, 0, w, 0, 0, w, h)
        if (source !== src && source !== result) source.recycle()
        return result
    }

    /** 원본 타일을 [scale] 배로 늘린다(양선형 보간). 이미 같으면 원본을 그대로 돌려준다. */
    private fun upscale(src: Bitmap, scale: Float): Bitmap {
        if (scale <= 1f) return src
        val w = (src.width * scale).toInt().coerceAtLeast(3)
        val h = (src.height * scale).toInt().coerceAtLeast(3)
        if (w == src.width && h == src.height) return src
        return try {
            Bitmap.createScaledBitmap(src, w, h, true)
        } catch (e: Exception) {
            Log.w(TAG, "타일 확대 실패: ${e.message}")
            src
        }
    }

    private fun fetchTile(zoom: Int, x: Int, y: Int, key: String, majorOnly: Boolean) {
        try {
            for (template in TILE_URLS) {
                try {
                    val url = URL(String.format(java.util.Locale.US, template, zoom, x, y))
                    val conn = url.openConnection() as HttpURLConnection
                    conn.setRequestProperty("User-Agent", USER_AGENT)
                    conn.connectTimeout = 8000
                    conn.readTimeout = 8000

                    try {
                        if (conn.responseCode == 200) {
                            // v6.0 S6-17: 상한을 넘는 응답은 읽지 않고 폐기한다
                            val inputBytes = readCapped(conn.inputStream, MAX_TILE_BYTES) ?: continue
                            val bmp = BitmapFactory.decodeByteArray(inputBytes, 0, inputBytes.size)
                            if (bmp != null) {
                                storeTile(key, bmp, majorOnly)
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

    /** v6.0 S6-17: 최대 [maxBytes] 까지만 읽는다. 넘으면 null. */
    private fun readCapped(input: java.io.InputStream, maxBytes: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        try {
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) return null
                out.write(buf, 0, n)
            }
        } finally {
            try { input.close() } catch (_: Exception) {}
        }
        return out.toByteArray()
    }

    fun shutdown() {
        executor.shutdownNow()
        diskCache.shutdown()
    }
}
