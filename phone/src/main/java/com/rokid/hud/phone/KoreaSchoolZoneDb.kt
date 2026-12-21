package com.rokid.hud.phone

import android.content.Context
import android.util.Log
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 「전국어린이보호구역표준데이터」의 어린이보호구역 한 곳.
 *
 * - [name]   : 대상시설명 (예: "효제초등학교")
 * - [kind]   : 시설종류 코드 (초등학교 1, 유치원 2, 어린이집 3, 국제학교 4, 특수학교 5, 그 밖 6)
 * - [radiusM]: 이 지점을 중심으로 경고할 반경(m). 보호구역은 도로 폭으로 지정되지만 표준데이터는
 *              시설 위치(점)만 주므로, 시설 앞을 지날 때 경고하도록 기본 150m 를 쓴다.
 */
data class SchoolZone(
    val lat: Double,
    val lng: Double,
    val name: String,
    val kind: Int = KIND_OTHER,
    val radiusM: Int = 150
) {
    /**
     * 같은 구역을 가리키는 키. 좌표 기준(약 1m 解放도) — v6.2 S-12: 동일 좌표·다른 이름 구역
     * (例: 원량초/욕지초)도 각각 안내되도록 이름을 포함한다.
     */
    val key: String get() = String.format(java.util.Locale.US, "%.5f,%.5f|%s", lat, lng, name)
    /** 좌표만의 키(같은 위치·다른 이름을 묶어 이름을 병합할 때) */
    val coordKey: String get() = String.format(java.util.Locale.US, "%.5f,%.5f", lat, lng)

    /** 화면·음성에 쓰는 시설종류 이름. */
    val kindLabel: String
        get() = when (kind) {
            KIND_ELEMENTARY -> "초등학교"
            KIND_KINDERGARTEN -> "유치원"
            KIND_DAYCARE -> "어린이집"
            KIND_INTL_SCHOOL -> "국제학교"
            KIND_SPECIAL_SCHOOL -> "특수학교"
            else -> "어린이보호구역"
        }

    /** "효제초등학교 어린이보호구역" 처럼 표시용 문구. */
    val displayName: String
        get() = if (name.isBlank()) "어린이보호구역" else "$name 어린이보호구역"

    companion object {
        const val KIND_ELEMENTARY = 1
        const val KIND_KINDERGARTEN = 2
        const val KIND_DAYCARE = 3
        const val KIND_INTL_SCHOOL = 4
        const val KIND_SPECIAL_SCHOOL = 5
        const val KIND_OTHER = 6
    }
}

/**
 * 공식 「전국어린이보호구역표준데이터」(경찰청·교육부·지방자치단체, 공공데이터포털 15012891,
 * 이용허락범위 제한 없음)를 앱에 내장한 경량 DB.
 *
 * - assets/kr_school_zones.bin.gz (magic `KSZ1`, 가변 길이 레코드, gzip) 을 한 번 읽어 메모리에 올린다.
 *   지하·터널·오프라인에서도 즉시 조회된다(네트워크 0ms).
 * - 격자(0.01° ≈ 1.1km) 인덱스로 반경 N m 안의 보호구역을 빠르게 찾는다.
 * - 전국 12,400곳(좌표 병합 기준) · 2026-09-22 수정본.
 */
class KoreaSchoolZoneDb private constructor(initial: List<SchoolZone>) {

    @Volatile private var zones: Array<SchoolZone> = initial.toTypedArray()
    @Volatile private var grid: Map<Long, IntArray> = emptyMap()

    /** asset 에서 정상 로드됐는지(단위 테스트는 [parse] 로 직접 만든다). */
    @Volatile var loadedFromAsset: Boolean = false
        private set

    init {
        rebuild(initial.toTypedArray())
    }

    val count: Int get() = zones.size

    /** (lat, lng) 반경 [radiusM] 안의 보호구역 목록(가까운 순). */
    fun getZonesNear(lat: Double, lng: Double, radiusM: Double = 300.0): List<SchoolZone> {
        if (lat == 0.0 && lng == 0.0 || radiusM <= 0.0) return emptyList()
        val arr = zones
        val g = grid
        val rLat = radiusM / 111_320.0
        val rLng = radiusM / (111_320.0 * maxOf(0.2, cos(Math.toRadians(lat))))
        val minX = floor((lng - rLng) / CELL_DEG).toInt()
        val maxX = floor((lng + rLng) / CELL_DEG).toInt()
        val minY = floor((lat - rLat) / CELL_DEG).toInt()
        val maxY = floor((lat + rLat) / CELL_DEG).toInt()
        val out = ArrayList<SchoolZone>()
        for (y in minY..maxY) {
            for (x in minX..maxX) {
                val idx = g[cellKey(x, y)] ?: continue
                for (i in idx) {
                    val z = arr[i]
                    val d = haversineM(lat, lng, z.lat, z.lng)
                    if (d <= maxOf(radiusM, z.radiusM.toDouble())) out.add(z)
                }
            }
        }
        out.sortBy { haversineM(lat, lng, it.lat, it.lng) }
        return out
    }

    private fun rebuild(arr: Array<SchoolZone>) {
        val cellMap = HashMap<Long, MutableList<Int>>()
        for (i in arr.indices) {
            val z = arr[i]
            val cx = floor(z.lng / CELL_DEG).toInt()
            val cy = floor(z.lat / CELL_DEG).toInt()
            cellMap.getOrPut(cellKey(cx, cy)) { ArrayList() }.add(i)
        }
        val built = HashMap<Long, IntArray>(cellMap.size)
        for ((k, v) in cellMap) built[k] = v.toIntArray()
        zones = arr
        grid = built
    }

    companion object {
        private const val TAG = "KoreaSchoolZoneDb"
        const val ASSET_NAME = "kr_school_zones.bin.gz"

        /**
         * aapt2 는 패키징할 때 `.gz` 에셋을 자동으로 풀어 `kr_school_zones.bin` 으로 넣는다.
         * 그래서 원본 이름과 풀린 이름 둘 다 시도한다(단속카메라 DB 와 같은 이유).
         */
        private val ASSET_CANDIDATES = listOf("kr_school_zones.bin.gz", "kr_school_zones.bin")
        private const val MAGIC = "KSZ1"
        private const val FORMAT_VERSION = 1
        /** 격자 한 변(도) — 약 1.1km × 0.9km */
        private const val CELL_DEG = 0.01
        /** 해상도 경계(위도·경도) — 이 범위를 벗어난 좌표는 쓰지 않는다. */
        private const val LAT_MIN = 33.0
        private const val LAT_MAX = 39.5
        private const val LNG_MIN = 124.0
        private const val LNG_MAX = 132.5
        /** 레코드 머리 크기 — latE7(4) + lngE7(4) + kind(1) + radiusX10(1) + nameLen(1) */
        private const val RECORD_HEAD = 11
        private const val MAX_NAME_BYTES = 120

        @Volatile private var instance: KoreaSchoolZoneDb? = null

        fun getInstance(context: Context): KoreaSchoolZoneDb {
            instance?.let { return it }
            synchronized(this) {
                instance?.let { return it }
                var db: KoreaSchoolZoneDb? = null
                var lastErr: Exception? = null
                for (name in ASSET_CANDIDATES) {
                    try {
                        db = context.applicationContext.assets.open(name).use { parse(it) }
                        break
                    } catch (e: Exception) {
                        lastErr = e
                    }
                }
                if (db != null) {
                    db.loadedFromAsset = true
                    Log.i(TAG, "내장 어린이보호구역 DB ${db.count}곳 로드")
                } else {
                    Log.w(TAG, "내장 어린이보호구역 DB 로드 실패: ${lastErr?.message}")
                    db = KoreaSchoolZoneDb(emptyList())
                }
                instance = db
                return db
            }
        }

        /** gzip(또는 비압축) `KSZ1` 바이너리를 읽어 DB 를 만든다. Android 의존성 없음(단위 테스트용). */
        fun parse(input: InputStream): KoreaSchoolZoneDb {
            var bytes = input.readBytes()
            if (bytes.size >= 2 && (bytes[0].toInt() and 0xff) == 0x1f &&
                (bytes[1].toInt() and 0xff) == 0x8b
            ) {
                bytes = GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
            }
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val magic = ByteArray(4)
            buf.get(magic)
            require(String(magic, Charsets.US_ASCII) == MAGIC) { "잘못된 내장 DB magic" }
            val version = buf.get().toInt() and 0xff
            buf.get() // reserved
            val count = buf.getInt()
            require(version == FORMAT_VERSION) { "지원하지 않는 내장 DB 버전: $version" }
            require(count >= 0 && count <= 200_000) { "잘못된 보호구역 수: $count" }
            val list = ArrayList<SchoolZone>(count)
            for (i in 0 until count) {
                if (buf.remaining() < RECORD_HEAD) break
                val latE7 = buf.getInt()
                val lngE7 = buf.getInt()
                val kind = buf.get().toInt() and 0xff
                val radiusX10 = buf.get().toInt() and 0xff
                val nameLen = (buf.get().toInt() and 0xff).coerceAtMost(minOf(MAX_NAME_BYTES, buf.remaining()))
                val nameBytes = ByteArray(nameLen)
                buf.get(nameBytes)
                val lat = latE7 / 1e7
                val lng = lngE7 / 1e7
                if (lat !in LAT_MIN..LAT_MAX || lng !in LNG_MIN..LNG_MAX) continue
                list.add(
                    SchoolZone(
                        lat = lat,
                        lng = lng,
                        name = String(nameBytes, Charsets.UTF_8).trim(),
                        kind = if (kind in 1..6) kind else SchoolZone.KIND_OTHER,
                        radiusM = if (radiusX10 in 1..255) radiusX10 * 10 else 150
                    )
                )
            }
            return KoreaSchoolZoneDb(list)
        }

        private fun cellKey(cellX: Int, cellY: Int): Long =
            (cellY.toLong() shl 32) xor (cellX.toLong() and 0xffffffffL)

        private fun haversineM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
            val r = 6371000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLng = Math.toRadians(lng2 - lng1)
            val a = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
            return r * 2 * kotlin.math.asin(sqrt(a))
        }
    }
}
