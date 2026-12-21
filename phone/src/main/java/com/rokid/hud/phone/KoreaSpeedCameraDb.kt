package com.rokid.hud.phone

import android.content.Context
import android.util.Log
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 경찰청·지방자치단체 「전국무인교통단속카메라표준데이터」의 주행 관련 카메라 한 곳.
 *
 * - [maxspeedKmh] : 경찰청 표준데이터 `제한속도(lmttVe)` (0 = 미기재/제한속도 없음)
 * - [typeMask]    : 단속구분 `regltSe` 비트마스크 (TYPE_SPEED=1 과속, TYPE_SIGNAL=2 신호,
 *                   TYPE_SECTION=4 구간단속, TYPE_OTHER=8 기타(지자체 99 코드 등))
 * - [sectionPos]  : 단속구간위치구분 `regltSctnLcSe` (0 없음, 1 시점, 2 종점)
 * - [sectionLenM] : 과속단속구간길이 `ovrspdRegltSctnLt` 를 m 로 정규화한 값 (0 = 미기재)
 * - [directionCode]: 도로노선방향 `roadRouteDrc` 원본 코드 (0 = 미기재)
 * - [protectedZone]: 보호구역구분 — 앱 내부 코드(0 해당없음, 1 어린이, 2 노인).
 *   ※ v4.4: 원천 `prtcareaType` 은 **2=어린이, 1=노인** 이라 [protectedZoneFromSourceCode] 로 변환한다.
 * - [roadNameHash] : 도로노선명 `roadRouteNm` FNV-1a 해시 (0 = 미기재) — 현재 도로명과 비교용
 */
data class SpeedCamera(
    val lat: Double,
    val lng: Double,
    val maxspeedKmh: Int,
    val typeMask: Int = TYPE_SPEED,
    val sectionPos: Int = SECTION_NONE,
    val sectionLenM: Int = 0,
    val directionCode: Int = 0,
    val protectedZone: Int = PROTECTED_NONE,
    val roadNameHash: Int = 0,
    /** v2.22: 내장 DB 가 아니라 사용자가 제보한 이동식 카메라인지(30일 로컬 저장) */
    val isMobile: Boolean = false
) {
    /**
     * 같은 카메라를 가리키는 키. v6.0 H1-05: 같은 좌표(≈1m)에 일반·구간 시점·종점 카메라가 겹치던 충돌(123그룹 246대)을
     * 막기 위해 유형(typeMask)·구간 위치(sectionPos)·방향(directionCode)을 함께 넣는다.
     */
    val key: String get() = String.format(Locale.US, "%.5f,%.5f,%d,%d,%d", lat, lng, typeMask, sectionPos, directionCode)
    val isSection: Boolean get() = (typeMask and TYPE_SECTION) != 0 || sectionPos != SECTION_NONE
    /** v6.2 S-07/S-14: 과속 단속 비트(과속·신호+과속·구간·이동식)가 있는 카메라만 제한속도 단속 기준으로 본다. */
    val hasSpeedEnforcement: Boolean get() = isMobile || (typeMask and TYPE_SPEED) != 0 || isSection
    /** v6.2 S-07: 신호 단속 전용(과속 비트 없음) 카메라인지 */
    val isSignalOnly: Boolean get() = !isMobile && (typeMask and TYPE_SIGNAL) != 0 && (typeMask and TYPE_SPEED) == 0 && !isSection
    val isSectionStart: Boolean get() = sectionPos == SECTION_START
    val isSectionEnd: Boolean get() = sectionPos == SECTION_END

    companion object {
        const val TYPE_SPEED = 1
        const val TYPE_SIGNAL = 2
        const val TYPE_SECTION = 4
        const val TYPE_OTHER = 8
        const val SECTION_NONE = 0
        const val SECTION_START = 1
        const val SECTION_END = 2
        const val PROTECTED_NONE = 0
        const val PROTECTED_CHILD = 1
        const val PROTECTED_ELDERLY = 2
    }
}

/**
 * 경찰청 공식 「전국무인교통단속카메라표준데이터」를 앱에 내장한 경량 DB(v2.15).
 *
 * - assets/kr_speed_cameras.bin.gz (magic `KSC1`, 20바이트 레코드, gzip) 을 한 번 읽어 메모리에 올린다.
 *   지하·터널·오프라인에서도 즉시(네트워크 0ms) 조회된다.
 * - 격자(0.01° ≈ 1.1km) 인덱스로 반경 N m 안의 카메라를 빠르게 찾는다.
 * - 공공데이터 오픈API(`KoreaTrafficCameraApiClient`)가 성공하면 [mergeFromApi] 로 최신 행을 겹쳐
 *   보완한다(내장 DB는 그대로 유지, 같은 좌표는 병합).
 *
 * 데이터 원천·라이선스: 경찰청·지방자치단체, 공공데이터포털 「전국무인교통단속카메라표준데이터」
 * (https://www.data.go.kr/data/15028200/standard.do), 이용허락범위 제한 없음. 수정일 2026-12-09.
 */
class KoreaSpeedCameraDb private constructor(initial: List<SpeedCamera>) {

    @Volatile private var cameras: Array<SpeedCamera> = initial.toTypedArray()
    @Volatile private var grid: Map<Long, IntArray> = emptyMap()
    private val lock = Any()

    /** asset 에서 정상 로드됐는지(단위 테스트는 [parse] 로 직접 만든다). */
    @Volatile var loadedFromAsset: Boolean = false
        private set

    /** 오픈API 로 보완 병합된 카메라 수. */
    @Volatile var apiMergedCount: Int = 0
        private set

    init {
        rebuild(initial.toTypedArray())
    }

    val count: Int get() = cameras.size

    /** (lat, lng) 반경 [radiusM] 안의 카메라 목록(가까운 순). */
    fun getCamerasNear(lat: Double, lng: Double, radiusM: Double = 600.0): List<SpeedCamera> {
        if (lat == 0.0 && lng == 0.0 || radiusM <= 0.0) return emptyList()
        val arr = cameras
        val g = grid
        val rLat = radiusM / 111_320.0
        val rLng = radiusM / (111_320.0 * maxOf(0.2, cos(Math.toRadians(lat))))
        val minX = floor((lng - rLng) / CELL_DEG).toInt()
        val maxX = floor((lng + rLng) / CELL_DEG).toInt()
        val minY = floor((lat - rLat) / CELL_DEG).toInt()
        val maxY = floor((lat + rLat) / CELL_DEG).toInt()
        val out = ArrayList<SpeedCamera>()
        for (y in minY..maxY) {
            for (x in minX..maxX) {
                val idx = g[cellKey(x, y)] ?: continue
                for (i in idx) {
                    val c = arr[i]
                    if (haversineM(lat, lng, c.lat, c.lng) <= radiusM) out.add(c)
                }
            }
        }
        out.sortBy { haversineM(lat, lng, it.lat, it.lng) }
        return out
    }

    /** 반경 [radiusM] 안에서 제한속도가 있는 가장 가까운 카메라의 제한속도(km/h). 없으면 -1. */
    fun nearestCameraSpeedLimit(lat: Double, lng: Double, radiusM: Double = 120.0): Int {
        return getCamerasNear(lat, lng, radiusM).firstOrNull { it.maxspeedKmh > 0 }?.maxspeedKmh ?: -1
    }

    /**
     * 공공데이터 오픈API 응답(최신)을 내장 DB에 보완 병합한다.
     * 같은 좌표(1e-7도)에 이미 카메라가 있으면 제한속도·단속구분·구간정보를 합치고, 없으면 추가한다.
     * @return 새로 추가/갱신된 카메라 수(대략)
     */
    fun mergeFromApi(items: List<SpeedCamera>): Int {
        if (items.isEmpty()) return 0
        synchronized(lock) {
            val byKey = HashMap<Long, SpeedCamera>(cameras.size + items.size)
            for (c in cameras) byKey[camKey(c.lat, c.lng)] = c
            var changed = 0
            for (c in items) {
                val k = camKey(c.lat, c.lng)
                val old = byKey[k]
                if (old == null) {
                    byKey[k] = c
                    changed++
                } else {
                    val merged = old.copy(
                        maxspeedKmh = maxOf(old.maxspeedKmh, c.maxspeedKmh),
                        typeMask = old.typeMask or c.typeMask,
                        sectionPos = if (c.sectionPos != SpeedCamera.SECTION_NONE) c.sectionPos else old.sectionPos,
                        sectionLenM = maxOf(old.sectionLenM, c.sectionLenM),
                        directionCode = if (c.directionCode != 0) c.directionCode else old.directionCode,
                        protectedZone = if (c.protectedZone != 0) c.protectedZone else old.protectedZone,
                        roadNameHash = if (c.roadNameHash != 0) c.roadNameHash else old.roadNameHash
                    )
                    if (merged != old) {
                        byKey[k] = merged
                        changed++
                    }
                }
            }
            if (changed > 0) {
                rebuild(byKey.values.toTypedArray())
                apiMergedCount += changed
            }
            return changed
        }
    }

    private fun rebuild(arr: Array<SpeedCamera>) {
        val cellMap = HashMap<Long, MutableList<Int>>()
        for (i in arr.indices) {
            val c = arr[i]
            val cx = floor(c.lng / CELL_DEG).toInt()
            val cy = floor(c.lat / CELL_DEG).toInt()
            cellMap.getOrPut(cellKey(cx, cy)) { ArrayList() }.add(i)
        }
        val built = HashMap<Long, IntArray>(cellMap.size)
        for ((k, v) in cellMap) built[k] = v.toIntArray()
        cameras = arr
        grid = built
    }

    private fun camKey(lat: Double, lng: Double): Long {
        val y = Math.round(lat * 1e7)
        val x = Math.round(lng * 1e7)
        return (y shl 32) xor (x and 0xffffffffL)
    }

    companion object {
        private const val TAG = "KoreaSpeedCamDb"
        const val ASSET_NAME = "kr_speed_cameras.bin.gz"
        /**
         * aapt2 는 패키징할 때 `.gz` 에셋을 자동으로 풀어 `kr_speed_cameras.bin` 으로 넣는다.
         * (APK 안 zip 항목은 .bin) 그래서 원본 이름과 풀린 이름 둘 다 시도한다.
         */
        private val ASSET_CANDIDATES = listOf("kr_speed_cameras.bin.gz", "kr_speed_cameras.bin")
        private const val MAGIC = "KSC1"
        private const val FORMAT_VERSION = 1
        private const val RECORD_SIZE = 20
        /** 격자 한 변(도) — 약 1.1km × 0.9km */
        private const val CELL_DEG = 0.01
        /** 해상도 경계(위도) — 이 범위를 벗어난 좌표는 쓰지 않는다. */
        private const val LAT_MIN = 33.0
        private const val LAT_MAX = 39.5
        private const val LNG_MIN = 124.0
        private const val LNG_MAX = 132.5

        @Volatile private var instance: KoreaSpeedCameraDb? = null

        fun getInstance(context: Context): KoreaSpeedCameraDb {
            instance?.let { return it }
            synchronized(this) {
                instance?.let { return it }
                val loaded = try {
                    var db: KoreaSpeedCameraDb? = null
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
                        Log.i(TAG, "내장 경찰청 단속카메라 DB ${db.count}곳 로드 (asset=$ASSET_CANDIDATES)")
                        db
                    } else {
                        Log.w(TAG, "내장 경찰청 단속카메라 DB 로드 실패: ${lastErr?.message}")
                        KoreaSpeedCameraDb(emptyList())
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "내장 경찰청 단속카메라 DB 로드 실패: ${e.message}")
                    KoreaSpeedCameraDb(emptyList())
                }
                instance = loaded
                return loaded
            }
        }

        /** gzip(또는 비압축) `KSC1` 바이너리를 읽어 DB 를 만든다. Android 의존성 없음(단위 테스트용). */
        fun parse(input: InputStream): KoreaSpeedCameraDb {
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
            val recordSize = buf.get().toInt() and 0xff
            buf.getShort() // reserved
            val count = buf.getInt()
            require(version == FORMAT_VERSION) { "지원하지 않는 내장 DB 버전: $version" }
            require(recordSize == RECORD_SIZE) { "잘못된 레코드 크기: $recordSize" }
            require(count >= 0 && count <= 500_000) { "잘못된 카메라 수: $count" }
            val list = ArrayList<SpeedCamera>(count)
            for (i in 0 until count) {
                val latE7 = buf.getInt()
                val lngE7 = buf.getInt()
                val limit = buf.getShort().toInt() and 0xffff
                val typeMask = buf.get().toInt() and 0xff
                val sectionPos = buf.get().toInt() and 0xff
                val sectionLen = buf.getShort().toInt() and 0xffff
                val directionCode = buf.get().toInt() and 0xff
                val flags = buf.get().toInt() and 0xff
                val roadHash = buf.getInt()
                val lat = latE7 / 1e7
                val lng = lngE7 / 1e7
                if (lat !in LAT_MIN..LAT_MAX || lng !in LNG_MIN..LNG_MAX) continue
                val protectedZone = when {
                    (flags and 1) != 0 -> SpeedCamera.PROTECTED_CHILD
                    (flags and 2) != 0 -> SpeedCamera.PROTECTED_ELDERLY
                    else -> SpeedCamera.PROTECTED_NONE
                }
                list.add(
                    SpeedCamera(
                        lat = lat, lng = lng, maxspeedKmh = limit,
                        typeMask = typeMask, sectionPos = sectionPos, sectionLenM = sectionLen,
                        directionCode = directionCode, protectedZone = protectedZone,
                        roadNameHash = roadHash
                    )
                )
            }
            return KoreaSpeedCameraDb(list)
        }

        // ── 공식 표준데이터 필드 정규화 (KoreaTrafficCameraApiClient 와 공유, 단위 테스트 대상) ──

        /** "01" → "1", "01+02" → "1+2" 처럼 코드 토큰을 정규화한다. */
        fun normalizeFieldCode(raw: String?): String {
            val s = raw?.trim().orEmpty()
            if (s.isEmpty()) return ""
            return s.split('+').mapNotNull { part ->
                val t = part.trim()
                if (t.isEmpty()) null else (t.toIntOrNull()?.toString() ?: t)
            }.joinToString("+")
        }

        /**
         * 단속구분 `regltSe` → 타입 비트마스크.
         * 주행 관련(1 속도, 2 신호, 99 기타(지자체 구간단속·속도/신호 표기))만 채택하고,
         * 3 통행위반·4 불법주정차·그 밖의 비주행 단속은 0(제외)을 돌려준다.
         */
        fun typeMaskFromRegltSe(raw: String?): Int {
            val toks = normalizeFieldCode(raw).split('+').filter { it.isNotEmpty() }.toSet()
            if (toks.isEmpty()) return 0
            if (!toks.all { it == "1" || it == "2" || it == "99" }) return 0
            var mask = 0
            if ("1" in toks) mask = mask or SpeedCamera.TYPE_SPEED
            if ("2" in toks) mask = mask or SpeedCamera.TYPE_SIGNAL
            if ("99" in toks) mask = mask or SpeedCamera.TYPE_OTHER
            return mask
        }

        /**
         * v4.4: 원천 보호구역구분 `prtcareaType` 코드 → [SpeedCamera.protectedZone].
         * 원천: 1=노인보호구역, 2=어린이보호구역(그 밖의 값·빈 값은 0).
         * (v4.3 이전에는 1/2 를 반대로 읽어 어린이/노인 보호구역이 뒤바뀌어 있었다)
         */
        fun protectedZoneFromSourceCode(sourceCode: Int): Int = when (sourceCode) {
            2 -> SpeedCamera.PROTECTED_CHILD
            1 -> SpeedCamera.PROTECTED_ELDERLY
            else -> SpeedCamera.PROTECTED_NONE
        }

        /** 단속구간위치구분 `regltSctnLcSe` → 1 시점, 2 종점, 0 없음. */
        fun sectionPosFromCode(raw: String?): Int {
            val n = normalizeFieldCode(raw).split('+').firstOrNull()?.toIntOrNull() ?: return SpeedCamera.SECTION_NONE
            return when (n) {
                1 -> SpeedCamera.SECTION_START
                2 -> SpeedCamera.SECTION_END
                else -> SpeedCamera.SECTION_NONE
            }
        }

        /**
         * 과속단속구간길이 `ovrspdRegltSctnLt` → m.
         * 기관마다 단위가 섞여 있어(예: 7.97 = km, 5322 = m) 100 이상은 m, 100 미만은 km 로 본다.
         */
        fun sectionLengthMeters(raw: String?): Int {
            val v = raw?.trim()?.toDoubleOrNull() ?: return 0
            if (v <= 0.0) return 0
            val m = if (v < 100.0) v * 1000.0 else v
            return m.roundToInt().coerceIn(0, 65535)
        }

        /** 도로노선명 정규화 해시(FNV-1a 32bit, 공백 제거). 빈 이름은 0. */
        fun roadNameHash(roadName: String?): Int {
            val s = roadName?.filterNot { it.isWhitespace() }.orEmpty()
            if (s.isEmpty()) return 0
            var h = -0x7ee3623b // 0x811C9DC5
            for (b in s.toByteArray(Charsets.UTF_8)) {
                h = h xor (b.toInt() and 0xff)
                h *= 0x01000193
            }
            return h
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
