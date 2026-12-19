package com.rokid.hud.phone

import android.content.Context
import android.util.Log
import com.rokid.hud.shared.guide.SignalDisplayPolicy
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * v5.0: **실시간 신호등 정보** — 모델·파서·클라이언트.
 *
 * 1) **서울 T Data** `v2xSignalPhaseTimingFusionCurrentInfo` (data_id=10381)
 *    `(실시간) 신호제어기 신호정보 및 잔여시간 현시 정보 서비스`
 *    - 요청: `itstId`(교차로 ID, 5자리) · `sggCd`(선택) · `type=json` · `pageNo` · `numOfRows` · `apikey`
 *    - 응답: 행마다 8방향 × (직진·좌회전·유턴·보행·버스·자전거) 신호 상태(`…StatNm`)와 잔여 시간(`…RmdrCs`, 1/10초)
 *    - 샘플 상태값: `protected-Movement-Allowed`(진행) / `stop-And-Remain`(정지)
 *    - ※ 호출 시점의 참고용 데이터 — 통신 지연 등으로 실제 신호와 다를 수 있어 실제 신호등 확인 필수.
 *
 * 2) **경찰청 신호 개방 데이터** (공공데이터포털 data.go.kr/data/15159340, 인천·대전·대구)
 *    - 교차로 정적 정보(위치·현시 구성)와 동적 계획(TOD: 운영계획·평일·특수일·예약) 어댑터/모델.
 *    - [IncheonSignalAdapter.estimateTodPhase] 는 운영계획(주기·오프셋·A/B링 현시값)으로 현재 현시를 **추정**한다.
 *      계획표 기반 추정이므로 실제 제어기 상태와 오차가 있을 수 있다(estimated = true, 주의 문구 표시).
 *
 * 저작권·약관: 모든 데이터는 각 포털에서 사용자가 발급받은 키로만 조회하며, 샘플 키·하드코딩 키는 없다.
 * 안드로이드 의존은 [TrafficSignalClient] 네트워크 부분에만 있고, 파서·정책은 JVM 단위 테스트로 검증한다.
 */
data class SignalReading(
    /** `green` | `red` | `yellow` */
    val state: String,
    /** 남은 초 — 모르면 -1 */
    val remainSec: Int = -1,
    /** 방향/라벨(예: `직진`, `좌회전`, `유턴`) */
    val label: String = "",
    /** 계획표(TOD) 기반 추정값인가 — true 면 실제 신호와 다를 수 있음 */
    val estimated: Boolean = false,
    /** 어느 제공원인가 — `seoul` | `incheon_tod` */
    val source: String = ""
) {
    fun badgeText(): String = SignalDisplayPolicy.badgeText(state, remainSec)
}

// ── 1) 서울 T Data ───────────────────────────────────────────────────────────

object SeoulSignalApi {
    const val BASE_URL =
        "https://t-data.seoul.go.kr/apig/apiman-gateway/tapi/v2xSignalPhaseTimingFusionCurrentInfo/1.0"

    /** 8방향 접두어 — 북(0°)부터 시계 방향 45° 간격. */
    val DIRECTIONS = listOf("nt", "ne", "et", "se", "st", "sw", "wt", "nw")
    val DIRECTION_NAMES_KO = listOf("북", "북동", "동", "남동", "남", "남서", "서", "북서")

    /** 진행 방위(도, 0=북) → 가장 가까운 8방향 접두어. */
    fun directionPrefix(headingDeg: Float): String {
        val h = ((headingDeg % 360f) + 360f) % 360f
        val idx = ((h + 22.5f) / 45f).toInt() % 8
        return DIRECTIONS[idx]
    }

    /** 회전 방향(maneuver) → 신호 종류 접미어(직진·좌회전·유턴). 우회전은 직진 신호를 쓴다. */
    fun movementKey(maneuver: String?): String {
        val m = maneuver?.trim()?.lowercase().orEmpty()
        return when {
            m.contains("uturn") || m.contains("u_turn") || m.contains("u turn") -> "Utsg"
            m.contains("left") -> "Ltsg"
            else -> "Stsg"
        }
    }

    fun movementLabel(movementKey: String): String = when (movementKey) {
        "Ltsg" -> "좌회전"
        "Utsg" -> "유턴"
        "Pdsg" -> "보행"
        else -> "직진"
    }

    /** Open API 요청 주소. 키는 호출자가 설정에서 읽어 넘긴다(하드코딩 금지). */
    fun buildUrl(apikey: String, itstId: String, sggCd: String = "", pageNo: Int = 1, numOfRows: Int = 10): String {
        val sb = StringBuilder(BASE_URL)
        sb.append("?itstId=").append(URLEncoder.encode(itstId, "UTF-8"))
        if (sggCd.isNotBlank()) sb.append("&sggCd=").append(URLEncoder.encode(sggCd, "UTF-8"))
        sb.append("&type=json&pageNo=").append(pageNo).append("&numOfRows=").append(numOfRows)
        sb.append("&apikey=").append(URLEncoder.encode(apikey, "UTF-8"))
        return sb.toString()
    }

    /** 응답 JSON 에서 데이터 행 목록을 꺼낸다 — 배열 최상위 또는 `rows`/`data` 래퍼 모두 지원. */
    fun rowsOf(body: String): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        val trimmed = body.trim()
        try {
            if (trimmed.startsWith("[")) {
                val arr = JSONArray(trimmed)
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.add(it) }
            } else if (trimmed.startsWith("{")) {
                val obj = JSONObject(trimmed)
                val arr = obj.optJSONArray("rows") ?: obj.optJSONArray("data") ?: obj.optJSONArray("body")
                if (arr != null) {
                    for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.add(it) }
                } else {
                    out.add(obj)
                }
            }
        } catch (_: Exception) {
            // 해석 불가 — 빈 목록
        }
        return out
    }

    /**
     * 응답 파싱 — 진행 방위와 회전 방향에 맞는 신호 하나를 고른다.
     * 상태 이름이 없거나 잔여 시간이 모두 비어 있으면 null(배지를 띄우지 않는다).
     */
    fun parse(body: String, headingDeg: Float, maneuver: String?): SignalReading? {
        val rows = rowsOf(body)
        val row = rows.lastOrNull { it.optString("itstId", "").isNotBlank() }
            ?: rows.lastOrNull { it.has("dataId") }
            ?: rows.lastOrNull()
            ?: return null
        val dir = directionPrefix(headingDeg)
        val primary = movementKey(maneuver)
        // 우선 선택한 신호 → 없으면 직진 → 좌회전 순으로 대체
        val candidates = listOf(primary, "Stsg", "Ltsg", "Utsg").distinct()
        for (mov in candidates) {
            val stat = optStringNullable(row, dir + mov + "StatNm")
            val state = SignalDisplayPolicy.stateFromStatusName(stat)
            if (state.isEmpty()) continue
            val cs = optDoubleNullable(row, dir + mov + "RmdrCs")
            val remain = if (cs != null && cs >= 0.0) (cs / 10.0).roundToInt() else -1
            return SignalReading(
                state = state,
                remainSec = remain,
                label = movementLabel(mov),
                estimated = false,
                source = "seoul"
            )
        }
        return null
    }

    private fun optStringNullable(obj: JSONObject, key: String): String? {
        if (!obj.has(key)) return null
        if (obj.isNull(key)) return null
        return obj.optString(key, "").takeIf { it.isNotBlank() && it != "null" }
    }

    private fun optDoubleNullable(obj: JSONObject, key: String): Double? {
        if (!obj.has(key) || obj.isNull(key)) return null
        return try {
            obj.getDouble(key)
        } catch (_: Exception) {
            obj.optString(key, "").toDoubleOrNull()
        }
    }
}

// ── 2) 경찰청 신호 개방 데이터 (인천 등) — 정적/동적 계획(TOD) 어댑터 ───────────

/** 교차로 정적 정보(지역코드·교차로번호·이름·위치 X/Y·노드 ID). */
data class IncheonIntersection(
    val regionCd: String,
    val intNo: String,
    val name: String,
    val xCoord: Double = 0.0,
    val yCoord: Double = 0.0,
    val nodeId: String = ""
)

/** 교차로 현시 구성 정보 — A링·B링 현시별 방향 설정 코드. */
data class IncheonPhaseComposition(
    val regionCd: String,
    val intNo: String,
    val name: String = "",
    val mapNo: String = "",
    val aRing: List<String> = emptyList(),
    val bRing: List<String> = emptyList()
)

/**
 * 교차로 운영계획(TOD) 한 건 — 주기·오프셋과 A/B링 1~8 현시 값(초).
 * 계획번호·인덱스·시/분으로 시간대별 계획을 구분한다.
 */
data class IncheonTodPlan(
    val regionCd: String,
    val intNo: String,
    val name: String = "",
    val planNo: Int = 0,
    val indexNo: Int = 0,
    val hour: Int = 0,
    val minute: Int = 0,
    val cycleSec: Int = 0,
    val offsetSec: Int = 0,
    /** A링 1~8 현시 값(초) — 0이면 쓰지 않는 현시 */
    val aRing: List<Int> = emptyList(),
    /** B링 1~8 현시 값(초) */
    val bRing: List<Int> = emptyList()
)

data class IncheonWeekdayPlan(
    val regionCd: String,
    val intNo: String,
    val name: String = "",
    val planDay: String = "",
    val planNo: Int = 0
)

data class IncheonSignalMap(
    val regionCd: String,
    val intNo: String,
    val name: String = "",
    val controllerType: Int = 0,
    val ringNo: Int = 0,
    val lampType: Int = 0,
    val planKind: Int = 0
)

object IncheonSignalAdapter {

    /** 계획표(TOD) 기반 추정에 항상 함께 붙이는 주의 문구. */
    const val ESTIMATE_CAUTION = "계획표(TOD) 기반 추정 · 실제 신호와 다를 수 있음"

    /** JSON 응답에서 데이터 행만 꺼낸다(첫 행의 `resultCode`/`totCount` 메타 행은 건너뛴다). */
    fun dataRows(body: String): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        val trimmed = body.trim()
        try {
            val arr: JSONArray? = when {
                trimmed.startsWith("[") -> JSONArray(trimmed)
                trimmed.startsWith("{") -> {
                    val o = JSONObject(trimmed)
                    o.optJSONArray("rows") ?: o.optJSONArray("data") ?: o.optJSONArray("items")
                }
                else -> null
            }
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    if (o.has("resultCode") && !o.has("REGION_CD")) continue
                    out.add(o)
                }
            } else if (trimmed.startsWith("{")) {
                val o = JSONObject(trimmed)
                if (o.has("REGION_CD")) out.add(o)
            }
        } catch (_: Exception) {
            // 해석 불가
        }
        return out
    }

    private fun pick(o: JSONObject, vararg keys: String): String? {
        for (k in keys) {
            if (!o.has(k)) continue
            if (o.isNull(k)) continue
            val v = o.optString(k, "").trim()
            if (v.isNotEmpty() && v != "null") return v
        }
        // 대소문자 무시 폴백
        val names = o.keys().asSequence().toList()
        for (k in keys) {
            val hit = names.firstOrNull { it.equals(k, ignoreCase = true) } ?: continue
            val v = o.optString(hit, "").trim()
            if (v.isNotEmpty() && v != "null") return v
        }
        return null
    }

    private fun pickInt(o: JSONObject, vararg keys: String): Int =
        pick(o, *keys)?.toDoubleOrNull()?.roundToInt() ?: 0

    /** 교차로 정적 정보 목록 파싱. */
    fun parseIntersections(body: String): List<IncheonIntersection> =
        dataRows(body).mapNotNull { o ->
            val region = pick(o, "REGION_CD", "regionCd") ?: return@mapNotNull null
            val intNo = pick(o, "INT_NO", "intNo") ?: return@mapNotNull null
            IncheonIntersection(
                regionCd = region,
                intNo = intNo,
                name = pick(o, "INT_NM", "intNm").orEmpty(),
                xCoord = pick(o, "X_COORD", "xCoord")?.toDoubleOrNull() ?: 0.0,
                yCoord = pick(o, "Y_COORD", "yCoord")?.toDoubleOrNull() ?: 0.0,
                nodeId = pick(o, "NODE_ID", "nodeId").orEmpty()
            )
        }

    /** 현시 구성 정보 파싱(A링·B링 현시별 방향 설정 코드). */
    fun parsePhaseComposition(body: String): List<IncheonPhaseComposition> =
        dataRows(body).mapNotNull { o ->
            val region = pick(o, "REGION_CD", "regionCd") ?: return@mapNotNull null
            val intNo = pick(o, "INT_NO", "intNo") ?: return@mapNotNull null
            IncheonPhaseComposition(
                regionCd = region,
                intNo = intNo,
                name = pick(o, "INT_NM", "intNm").orEmpty(),
                mapNo = pick(o, "MAP_NO", "mapNo").orEmpty(),
                aRing = (1..8).map { pick(o, "A_RING_$it", "A링_$it", "A_SIG_$it", "A$it").orEmpty() }.filter { it.isNotBlank() },
                bRing = (1..8).map { pick(o, "B_RING_$it", "B링_$it", "B_SIG_$it", "B$it").orEmpty() }.filter { it.isNotBlank() }
            )
        }

    /** 운영계획(TOD) 파싱 — 주기·오프셋·A/B링 현시값. 필드 이름이 문서마다 달라 후보 키를 모두 본다. */
    fun parseTodPlans(body: String): List<IncheonTodPlan> =
        dataRows(body).mapNotNull { o ->
            val region = pick(o, "REGION_CD", "regionCd") ?: return@mapNotNull null
            val intNo = pick(o, "INT_NO", "intNo") ?: return@mapNotNull null
            val aRing = (1..8).map { pickInt(o, "A_RING_$it", "A링_$it", "A_SIG_$it", "AR$it", "A$it") }
            val bRing = (1..8).map { pickInt(o, "B_RING_$it", "B링_$it", "B_SIG_$it", "BR$it", "B$it") }
            IncheonTodPlan(
                regionCd = region,
                intNo = intNo,
                name = pick(o, "INT_NM", "intNm").orEmpty(),
                planNo = pickInt(o, "PLAN_NO", "planNo", "CRD_PLAN_NO", "PLAN_CD"),
                indexNo = pickInt(o, "IDX_NO", "idxNo", "INDEX_NO"),
                hour = pickInt(o, "OPR_HH", "oprHh", "PLAN_HH", "HH", "OPER_HH"),
                minute = pickInt(o, "OPR_MI", "oprMi", "PLAN_MI", "MI", "OPER_MI"),
                cycleSec = pickInt(o, "CYCLE_VAL", "cycleVal", "CYCLE", "cycle", "CRS_CYC", "CYC_CYC"),
                offsetSec = pickInt(o, "OFFSET_VAL", "offsetVal", "OFFSET", "offset", "CRS_OFS"),
                aRing = aRing,
                bRing = bRing
            )
        }

    fun parseWeekdayPlans(body: String): List<IncheonWeekdayPlan> =
        dataRows(body).mapNotNull { o ->
            val region = pick(o, "REGION_CD", "regionCd") ?: return@mapNotNull null
            val intNo = pick(o, "INT_NO", "intNo") ?: return@mapNotNull null
            IncheonWeekdayPlan(
                regionCd = region,
                intNo = intNo,
                name = pick(o, "INT_NM", "intNm").orEmpty(),
                planDay = pick(o, "PLAN_DY", "planDy", "PLAN_DAY").orEmpty(),
                planNo = pickInt(o, "PLAN_NO", "planNo")
            )
        }

    fun parseSignalMaps(body: String): List<IncheonSignalMap> =
        dataRows(body).mapNotNull { o ->
            val region = pick(o, "REGION_CD", "regionCd") ?: return@mapNotNull null
            val intNo = pick(o, "INT_NO", "intNo") ?: return@mapNotNull null
            IncheonSignalMap(
                regionCd = region,
                intNo = intNo,
                name = pick(o, "INT_NM", "intNm").orEmpty(),
                controllerType = pickInt(o, "CTRL_TYPE", "ctrlType"),
                ringNo = pickInt(o, "RING_NO", "ringNo"),
                lampType = pickInt(o, "LAMP_TYPE", "lampType"),
                planKind = pickInt(o, "PLAN_KIND", "planKind")
            )
        }

    /**
     * TOD 운영계획으로부터 [nowMs] 시점의 신호를 **추정**한다.
     *
     * - 주기([IncheonTodPlan.cycleSec]) 안에서 `(현재초 + 오프셋)` 위치를 구해 A링 현시(1~8초 값의 합)를 따라간다.
     * - 고른 현시의 잔여 초를 돌려주고 `estimated = true` 로 표시한다(계획표 기반 오차 주의).
     * - 주기·현시 값이 없으면 null.
     * - [phasePredicate] 로 "그 현시가 진행(초록)인가" 를 판단한다(현시 구성 방향 코드는 코드 정의서가 필요해 호출자가 넘긴다).
     */
    fun estimateTodPhase(
        plan: IncheonTodPlan,
        nowMs: Long,
        phasePredicate: (phaseIndex: Int) -> String
    ): SignalReading? {
        val cycle = plan.cycleSec
        if (cycle <= 0) return null
        val phases = plan.aRing.take(8)
        val total = phases.sum()
        if (total <= 0) return null
        val secOfDay = ((nowMs / 1000L) % 86400L + 86400L) % 86400L
        val pos = ((secOfDay + plan.offsetSec) % cycle + cycle) % cycle
        var acc = 0
        for (i in phases.indices) {
            val d = phases[i]
            if (d <= 0) continue
            // 주기(cycle)가 현시 합(total)보다 길면 남는 시간은 마지막 현시가 이어지는 것으로 본다.
            val effective = if (i == phases.indexOfLast { it > 0 } && total < cycle) d + (cycle - total) else d
            if (pos < acc + effective) {
                val remain = (acc + effective - pos).toInt().coerceAtLeast(0)
                val state = phasePredicate(i)
                if (state.isEmpty()) return null
                return SignalReading(
                    state = state,
                    remainSec = remain,
                    label = "${plan.indexNo}현시",
                    estimated = true,
                    source = "incheon_tod"
                )
            }
            acc += effective
            if (acc >= cycle) break
        }
        return null
    }
}

// ── 3) 신호 조회 오케스트레이터 — 설정 키로만 조회(키 없으면 조용히 숨김) ─────────

object TrafficSignalClient {
    private const val TAG = "TrafficSignal"
    private const val TIMEOUT_MS = 6_000
    private const val MIN_INTERVAL_MS = 3_000L
    private const val READING_TTL_MS = 8_000L
    /** 서울 대략 경계(위도·경도) — 서울 T Data 신호는 서울 교차로만 제공 */
    private const val SEOUL_LAT_MIN = 37.40
    private const val SEOUL_LAT_MAX = 37.72
    private const val SEOUL_LNG_MIN = 126.73
    private const val SEOUL_LNG_MAX = 127.22

    @Volatile private var latest: SignalReading? = null
    @Volatile private var latestAtMs = 0L
    @Volatile private var lastRequestAtMs = 0L
    private val inFlight = AtomicBoolean(false)
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "traffic-signal-client").apply { isDaemon = true }
    }

    fun isSeoulArea(lat: Double, lng: Double): Boolean =
        lat in SEOUL_LAT_MIN..SEOUL_LAT_MAX && lng in SEOUL_LNG_MIN..SEOUL_LNG_MAX

    /** 마지막으로 받은 신호(8초 안) — 없거나 오래되면 null. */
    fun latest(nowMs: Long = System.currentTimeMillis()): SignalReading? {
        val reading = latest ?: return null
        if (nowMs - latestAtMs > READING_TTL_MS) return null
        return reading
    }

    /** 테스트용 — 캐시 초기화 */
    fun clearForTests() {
        latest = null
        latestAtMs = 0L
        lastRequestAtMs = 0L
        inFlight.set(false)
    }

    /**
     * 현재 위치·진행 방위·회전 방향에 맞는 신호를 백그라운드로 갱신한다.
     * 키가 없거나 서울 교차로 ID(itstId)가 비어 있으면 **아무 것도 하지 않는다**(조용히 숨김).
     *
     * v5.1: 호출은 위치·상태 틱마다 **메인 스레드**에서 일어난다. 예전에는 여기서 `RouteApiSettings.load`
     *      (EncryptedSharedPreferences 복호화 10여 회)를 메인 스레드에서 했는데, 이제는 값싼 거리·간격
     *      확인만 메인에서 하고 키 읽기·네트워크는 백그라운드 실행기에서 한다.
     */
    fun refresh(context: Context, lat: Double, lng: Double, headingDeg: Float, maneuver: String?) {
        if (lat == 0.0 && lng == 0.0) return
        if (!isSeoulArea(lat, lng)) return
        val now = System.currentTimeMillis()
        if (now - lastRequestAtMs < MIN_INTERVAL_MS) return
        if (!inFlight.compareAndSet(false, true)) return
        lastRequestAtMs = now
        val appContext = context.applicationContext ?: context
        executor.execute {
            try {
                val keys = RouteApiSettings.load(appContext)
                if (!keys.hasSeoulTData) return@execute
                val itstId = keys.seoulSignalItstId.trim()
                if (itstId.isBlank()) return@execute
                val url = SeoulSignalApi.buildUrl(keys.seoulTDataKey, itstId)
                val body = httpGet(url)
                if (body != null) {
                    val reading = SeoulSignalApi.parse(body, headingDeg, maneuver)
                    if (reading != null) {
                        latest = reading
                        latestAtMs = System.currentTimeMillis()
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "서울 T Data 신호 조회 실패: ${e.message}")
            } finally {
                inFlight.set(false)
            }
        }
    }

    private fun httpGet(url: String): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "BalniHudMaps/5.0")
            setRequestProperty("Accept-Encoding", "identity")
        }
        try {
            if (conn.responseCode != 200) return null
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            try { conn.disconnect() } catch (_: Exception) {}
        }
    }
}
