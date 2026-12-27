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
    val source: String = "",
    /**
     * v0.83 (SIGNAL-BADGE-INTERSECTION-ANCHOR-01): 이 신호를 가져온 **교차로 좌표**.
     * 배지 앞/뒤·통과 판정을 다음 안내 회전점이 아니라 실제 교차로 기준으로 한다. 모르면 0.
     */
    val interLat: Double = 0.0,
    val interLng: Double = 0.0
) {
    /** v5.2 (#17): 추정값이면 배지에 `·추정` 이 붙는다. */
    fun badgeText(): String = SignalDisplayPolicy.badgeText(state, remainSec, estimated)
    /** v5.2 (#17): 출처 라벨 — `서울 T Data 실시간` / `인천 경찰청 TOD 계획표 추정`. */
    fun sourceLabel(): String = SignalDisplayPolicy.sourceLabel(source, estimated)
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

    /** v5.2 (#17): 응답 데이터가 이보다 오래되면 표시하지 않는다(통신 지연·정지 데이터 방지). */
    const val MAX_DATA_AGE_MS = 15_000L

    /**
     * v5.2 (#17): `trsmUtcTime`(전송 UTC epoch ms)을 꺼낸다 — 지수 표기(`1.79E12`)도 처리.
     * 없으면 null.
     */
    fun trsmUtcTimeMs(row: JSONObject): Long? {
        val v = optDoubleNullable(row, "trsmUtcTime") ?: return null
        if (v <= 0.0) return null
        return v.toLong()
    }

    /**
     * 응답 파싱 — 진행 방위와 회전 방향에 맞는 신호 하나를 고른다.
     * v5.2 (#17): 여러 행이면 **가장 최신 전송 시각(`trsmUtcTime`)** 행을 고르고,
     *   [MAX_DATA_AGE_MS] 보다 오래된 데이터는 버리며, 지연된 시간만큼 잔여 초를 깎는다.
     * 상태 이름이 없거나 잔여 시간이 모두 비어 있으면 null(배지를 띄우지 않는다).
     */
    fun parse(body: String, headingDeg: Float, maneuver: String?, nowMs: Long = System.currentTimeMillis()): SignalReading? {
        val rows = rowsOf(body)
        if (rows.isEmpty()) return null
        val candidatesRows = rows.filter { it.optString("itstId", "").isNotBlank() }.ifEmpty { rows }
        val dir = directionPrefix(headingDeg)
        val primary = movementKey(maneuver)
        // 우선 선택한 신호 → 없으면 직진 → 좌회전 순으로 대체
        val candidates = listOf(primary, "Stsg", "Ltsg", "Utsg").distinct()
        // v6.0 P5-06: 최신 행에 상태가 비어 있으면 **최신순으로 내려가며 유효한 상태가 있는 첫 행**을 채택한다
        val sorted = candidatesRows.sortedByDescending { trsmUtcTimeMs(it) ?: Long.MIN_VALUE }
        for (row in sorted) {
            val sentAt = trsmUtcTimeMs(row)
            if (sentAt != null && nowMs - sentAt > MAX_DATA_AGE_MS) continue
            val ageSec = if (sentAt != null) ((nowMs - sentAt).coerceAtLeast(0L) / 1000L) else 0L
            for (mov in candidates) {
                val stat = optStringNullable(row, dir + mov + "StatNm")
                val state = SignalDisplayPolicy.stateFromStatusName(stat)
                if (state.isEmpty()) continue
                val cs = optDoubleNullable(row, dir + mov + "RmdrCs")
                val remain = if (cs != null && cs >= 0.0) {
                    ((cs / 10.0).roundToInt() - ageSec.toInt()).coerceAtLeast(0)
                } else -1
                return SignalReading(
                    state = state,
                    remainSec = remain,
                    label = movementLabel(mov),
                    estimated = false,
                    source = "seoul"
                )
            }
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

/**
 * v5.2 (#17): **서울 T Data 교차로 Map 정보**(data_id=10121) — 현재 위치에서 가장 가까운 교차로의
 * `itstId`(5자리)를 자동으로 찾는다. 사용자가 itstId 를 몰라도 서울 T Data 실시간 신호가 동작한다.
 *   요청: `https://t-data.seoul.go.kr/apig/apiman-gateway/tapi/v2xCrossroadMapInformation/1.0`
 *         `?type=json&pageNo=..&numOfRows=..&apiKey=..`
 *   출력: itstId · itstNm · mapCtptIntLat(위도) · mapCtptIntLot(경도)
 */
object SeoulCrossroadMapApi {
    const val BASE_URL =
        "https://t-data.seoul.go.kr/apig/apiman-gateway/tapi/v2xCrossroadMapInformation/1.0"

    data class Crossroad(val itstId: String, val name: String, val lat: Double, val lng: Double)

    fun buildUrl(apiKey: String, pageNo: Int = 1, numOfRows: Int = 1000): String =
        "$BASE_URL?type=json&pageNo=$pageNo&numOfRows=$numOfRows&apiKey=" +
            URLEncoder.encode(apiKey, "UTF-8")

    fun parse(body: String): List<Crossroad> {
        val out = ArrayList<Crossroad>()
        for (row in SeoulSignalApi.rowsOf(body)) {
            val id = row.optString("itstId", "").trim()
            val lat = row.optDouble("mapCtptIntLat", Double.NaN)
            val lng = row.optDouble("mapCtptIntLot", Double.NaN)
            if (id.isEmpty() || lat.isNaN() || lng.isNaN()) continue
            out.add(Crossroad(id, row.optString("itstNm", "").trim(), lat, lng))
        }
        return out
    }

    /** 현재 위치에서 [maxDistM] 안 가장 가까운 교차로 — 없으면 null. */
    fun nearest(body: String, lat: Double, lng: Double, maxDistM: Double = 200.0): Crossroad? {
        val list = parse(body)
        if (list.isEmpty()) return null
        var best: Crossroad? = null
        var bestD = Double.MAX_VALUE
        for (c in list) {
            val dLat = (c.lat - lat) * 111_320.0
            val dLng = (c.lng - lng) * 111_320.0 * kotlin.math.cos(Math.toRadians(lat))
            val d = kotlin.math.sqrt(dLat * dLat + dLng * dLng)
            if (d < bestD) { bestD = d; best = c }
        }
        return if (best != null && bestD <= maxDistM) best else null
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

/**
 * v5.2 (#17): **인천 경찰청 신호 개방 데이터(공공데이터포털 15159340 · UTIC)** 실제 스펙 연동.
 *
 * 도시교통정보센터(UTIC) 공개 명세서(`CrossRoadInfoService.hwp`, `PlanCrossRoadInfoService.hwp`)에서
 * 확인한 주소만 쓴다:
 *  - 교차로 기반 정보: `http://tsihub.utic.go.kr/tsi/api/CrossRoadInfoService/download/crossInfo`
 *  - 교차로 운영계획(TOD): `http://tsihub.utic.go.kr/tsi/api/PlanCrossRoadInfoService/getPlanCROPInfo`
 *    `?serviceKey=..&type=json&srchCTId=..&srchCRNm=..&pageNo=..&numOfRows=..`
 *
 * ★ 이 데이터는 **하루 1회(변경 시) 갱신되는 계획표(TOD)** 이지 실시간 제어기 신호가 아니다.
 *   그래서 여기서는 계획표의 주기·오프셋으로 **현재 현시 구간과 남은 초만 추정**하고,
 *   신호 색(진행/정지)은 단정하지 않는다(`state = "tod"`, `estimated = true`).
 *   서울 T Data(실시간)와 화면에서 `추정` 이라고 솔직히 구분해 표시한다.
 */
object IncheonSignalApi {
    const val BASE = "http://tsihub.utic.go.kr/tsi/api"
    const val CROSS_INFO_PATH = "/CrossRoadInfoService/download/crossInfo"
    const val TOD_PLAN_PATH = "/PlanCrossRoadInfoService/getPlanCROPInfo"

    /**
     * 인천 대략 경계 — 인천 경찰청 데이터는 인천 교차로만 제공.
     * 서울 경계(37.40~37.72, 126.73~127.22)와 겹치는 동부 지역은 서울 T Data 를 우선하기 위해 제외한다.
     */
    fun isIncheonArea(lat: Double, lng: Double): Boolean {
        if (lat !in 37.20..37.80 || lng !in 126.30..126.95) return false
        val seoulBox = lat in 37.40..37.72 && lng in 126.73..127.22
        return !seoulBox
    }

    fun crossInfoUrl(serviceKey: String): String =
        "$BASE$CROSS_INFO_PATH?serviceKey=" + URLEncoder.encode(serviceKey, "UTF-8") + "&type=json"

    fun todPlanUrl(serviceKey: String, regionCode: String = "", crName: String = "", pageNo: Int = 1, numOfRows: Int = 40): String {
        val sb = StringBuilder(BASE).append(TOD_PLAN_PATH)
        sb.append("?serviceKey=").append(URLEncoder.encode(serviceKey, "UTF-8"))
        sb.append("&type=json&pageNo=").append(pageNo).append("&numOfRows=").append(numOfRows)
        if (regionCode.isNotBlank()) sb.append("&srchCTId=").append(URLEncoder.encode(regionCode, "UTF-8"))
        if (crName.isNotBlank()) sb.append("&srchCRNm=").append(URLEncoder.encode(crName, "UTF-8"))
        return sb.toString()
    }

    /** KATEC 좌표가 있는 교차로 중 현재 위치에서 가장 가까운 곳 — 없으면 null. */
    fun nearestIntersection(
        intersections: List<IncheonIntersection>,
        lat: Double,
        lng: Double,
        maxDistM: Double = 150.0
    ): IncheonIntersection? {
        val me = KatecConverter.toKatec(lat, lng) ?: return null
        var best: IncheonIntersection? = null
        var bestD = Double.MAX_VALUE
        for (it in intersections) {
            if (it.xCoord == 0.0 || it.yCoord == 0.0) continue
            val dx = it.xCoord - me.x
            val dy = it.yCoord - me.y
            val d = kotlin.math.sqrt(dx * dx + dy * dy)
            if (d < bestD) { bestD = d; best = it }
        }
        return if (best != null && bestD <= maxDistM) best else null
    }

    /** 현재 시각(hour:minute) 이하에서 가장 늦은 운영계획(TOD)을 고른다 — 없으면 첫 계획. */
    fun selectPlanForTime(plans: List<IncheonTodPlan>, hour: Int, minute: Int): IncheonTodPlan? {
        if (plans.isEmpty()) return null
        val nowMin = hour * 60 + minute
        val fit = plans.filter { it.hour * 60 + it.minute <= nowMin && it.cycleSec > 0 }
        return fit.maxByOrNull { it.hour * 60 + it.minute } ?: plans.filter { it.cycleSec > 0 }.minByOrNull { it.hour * 60 + it.minute }
    }

    /**
     * TOD 계획표로 현재 **현시 구간(1~8)과 남은 초**를 추정한다(색은 단정하지 않음).
     * @return (phaseIndex 1~8, remainSec) 또는 null
     */
    fun estimatePhaseWindow(plan: IncheonTodPlan, nowMs: Long): Pair<Int, Int>? {
        val cycle = plan.cycleSec
        val phases = plan.aRing.take(8)
        val total = phases.sum()
        if (cycle <= 0 || total <= 0) return null
        val secOfDay = ((nowMs / 1000L) % 86400L + 86400L) % 86400L
        val pos = ((secOfDay + plan.offsetSec) % cycle + cycle) % cycle
        val lastNonZero = phases.indexOfLast { it > 0 }
        var acc = 0
        for (i in phases.indices) {
            val d = phases[i]
            if (d <= 0) continue
            val effective = if (i == lastNonZero && total < cycle) d + (cycle - total) else d
            if (pos < acc + effective) {
                val remain = (acc + effective - pos).toInt().coerceAtLeast(0)
                return Pair(i + 1, remain)
            }
            acc += effective
            if (acc >= cycle) break
        }
        return null
    }

    /** TOD 추정 → [SignalReading] (`state="tod"`, `estimated=true`, `label="n현시"`). */
    fun readingFromPlan(plan: IncheonTodPlan, nowMs: Long): SignalReading? {
        val (phase, remain) = estimatePhaseWindow(plan, nowMs) ?: return null
        return SignalReading(
            state = SignalDisplayPolicy.STATE_TOD,
            remainSec = remain,
            label = "${phase}현시",
            estimated = true,
            source = "incheon_tod"
        )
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
    /** v5.9 (9): 마지막으로 조회한 지역 — 지역이 바뀌면 이전 지역의 신호를 즉시 버린다(자동 전환). */
    @Volatile private var lastRegion: SignalRegion = SignalRegion.UNSUPPORTED
    private val inFlight = AtomicBoolean(false)
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "traffic-signal-client").apply { isDaemon = true }
    }

    fun isSeoulArea(lat: Double, lng: Double): Boolean =
        lat in SEOUL_LAT_MIN..SEOUL_LAT_MAX && lng in SEOUL_LNG_MIN..SEOUL_LNG_MAX

    /** 마지막으로 받은 신호(실시간 8초 안 · TOD 추정 60초 안) — 없거나 오래되면 null.
     *  v0.82 (#11 SIGNAL-DIRECTION-COUNTDOWN-01): 받은 뒤 흐른 초만큼 남은 초를 로컬에서 차감해 돌려준다 —
     *  30초만에 한 번 갱신되는 TOD 도 초가 줄어들고, 현시가 끝나면(0초) 새 값이 올 때까지 슬겼다. */
    fun latest(nowMs: Long = System.currentTimeMillis()): SignalReading? {
        val reading = latest ?: return null
        // v5.9 (9): 지금 지역에서 나온 신호가 아니면 숨긴다(지역 자동 전환 시 이전 지역 신호 잔상 0).
        if (!SignalProviderRouter.sourceAllowedInRegion(reading.source, lastRegion)) return null
        val ttl = if (reading.estimated) 60_000L else READING_TTL_MS
        val elapsed = nowMs - latestAtMs
        if (elapsed > ttl) return null
        if (elapsed <= 0L) return reading
        if (com.rokid.hud.shared.guide.SignalDirectionCountdownPolicy.isReadingExpired(reading.remainSec, elapsed)) return null
        val cd = com.rokid.hud.shared.guide.SignalDirectionCountdownPolicy.countdownRemainSec(reading.remainSec, elapsed)
        return if (reading.remainSec < 0 || cd == reading.remainSec) reading else reading.copy(remainSec = cd)
    }

    /** v0.82 (#11): 교차로를 지나치거나 범위 밖으로 나가면 신호를 즉시 지운다(이전 교차로 신호 잔류 방지). */
    fun clearOnLeave() {
        clearLatestForRegion(lastRegion)
    }

    /** 테스트용 — 캐시 초기화 */
    fun clearForTests() {
        latest = null
        latestAtMs = 0L
        lastRequestAtMs = 0L
        lastRegion = SignalRegion.UNSUPPORTED
        inFlight.set(false)
    }

    /** v5.9 (9): 현재 지역의 신호만 남기고 즉시 숨김 — 미개방 지역·교차로 이탈·조회 실패 시. */
    internal fun clearLatestForRegion(region: SignalRegion) {
        // 지역이 바뀌거나 교차로 범위를 벗어나면 이전 지역·이전 교차로 신호를 남기지 않는다.
        latest = null
        latestAtMs = 0L
    }

    /** 테스트용 — 특정 지역·출처 상태를 직접 넣는다. */
    internal fun putReadingForTests(reading: SignalReading, atMs: Long, region: SignalRegion) {
        latest = reading
        latestAtMs = atMs
        lastRegion = region
    }

    // v5.2 (#17): 교차로 Map 정보 캐시(서울 itstId 자동 매칭) · 인천 교차로 캐시
    @Volatile private var seoulCrossroads: List<SeoulCrossroadMapApi.Crossroad> = emptyList()
    @Volatile private var seoulCrossroadsAtMs = 0L
    @Volatile private var incheonIntersections: List<IncheonIntersection> = emptyList()
    @Volatile private var incheonIntersectionsAtMs = 0L
    @Volatile private var lastIncheonKey: String = ""
    private const val CROSSROAD_CACHE_MS = 10 * 60 * 1000L
    private const val CROSSROAD_MIN_INTERVAL_MS = 60_000L
    @Volatile private var lastCrossroadFetchMs = 0L

    /** 테스트용 — 캐시 초기화 */
    fun clearCachesForTests() {
        seoulCrossroads = emptyList(); seoulCrossroadsAtMs = 0L
        incheonIntersections = emptyList(); incheonIntersectionsAtMs = 0L
        lastIncheonKey = ""; lastCrossroadFetchMs = 0L
        clearForTests()
    }

    /**
     * 현재 위치·진행 방위·회전 방향에 맞는 신호를 백그라운드로 갱신한다.
     *
     * v5.2 (#17):
     *  - **서울**: T Data 키만 있으면 교차로 Map 정보(data_id=10121)로 현재 위치 근처 `itstId` 를 자동으로 찾아
     *    실시간 신호(10381)를 조회한다(사용자가 itstId 를 몰라도 동작 — 직접 입력하면 그것을 우선).
     *  - **인천**: 경찰청 신호 개방 키가 있으면 UTIC 교차로 정보에서 가장 가까운 교차로를 찾고
     *    운영계획(TOD)으로 **현시 구간·남은 초를 추정**한다(실시간 아님 → `estimated = true`, `state="tod"`).
     *  - 키가 없으면 조용히 아무 것도 하지 않는다(가짜 데이터 없음).
     */
    fun refresh(context: Context, lat: Double, lng: Double, headingDeg: Float, maneuver: String?) {
        // v5.9 (9): 위치 기반 자동 전환 — 서울(실시간) ↔ 인천(TOD 추정) ↔ 미개방 지역(숨김).
        val region = SignalProviderRouter.regionFor(lat, lng)
        if (region != lastRegion) {
            // 지역이 바뀌면 이전 지역 신호를 즉시 폐기한다.
            latest = null
            latestAtMs = 0L
            lastRegion = region
        }
        if (region == SignalRegion.UNSUPPORTED) {
            // 미개방 지역・서울·인천 밖은 깔끔하게 숨김 표시(엄위·추정 값 없음).
            clearLatestForRegion(SignalRegion.UNSUPPORTED)
            return
        }
        val seoul = region == SignalRegion.SEOUL
        val incheon = region == SignalRegion.INCHEON
        val now = System.currentTimeMillis()
        if (now - lastRequestAtMs < MIN_INTERVAL_MS) return
        // 인천 TOD 추정은 계획표(하루 1회 갱신)라 30초마다만 다시 본다(불필요한 호출 방지)
        if (incheon && latest?.source == "incheon_tod" && now - latestAtMs < 30_000L) return
        if (!inFlight.compareAndSet(false, true)) return
        lastRequestAtMs = now
        val appContext = context.applicationContext ?: context
        executor.execute {
            try {
                val keys = RouteApiSettings.load(appContext)
                if (seoul) {
                    if (!keys.hasSeoulTData) { clearLatestForRegion(SignalRegion.SEOUL); return@execute }
                    val explicitId = keys.seoulSignalItstId.trim()
                    val itstId = explicitId.ifBlank {
                        autoSeoulItstId(keys.seoulTDataKey, lat, lng, headingDeg)
                    }
                    if (itstId.isBlank()) { clearLatestForRegion(SignalRegion.SEOUL); return@execute }
                    val url = SeoulSignalApi.buildUrl(keys.seoulTDataKey, itstId)
                    val body = httpGet(url)
                    if (body != null) {
                        val reading = SeoulSignalApi.parse(body, headingDeg, maneuver)
                        if (reading != null) {
                            // v0.83 (SIGNAL-BADGE-INTERSECTION-ANCHOR-01): 교차로 좌표를 실어 보낸다
                            // v0.84 (SEOUL-SIGNAL-BEARING-01): 명시 itstId 의 교차로가 목록에 없을 때도
                            //   방위·전방 조건으로 찾은 자동 교차로 좌표로 폴백한다(interLat=0 고정 방지)
                            val cross = seoulCrossroads.firstOrNull { it.itstId == itstId }
                                ?: seoulCrossroads.firstOrNull { it.itstId == autoSeoulItstId(keys.seoulTDataKey, lat, lng, headingDeg) }
                            latest = reading.copy(interLat = cross?.lat ?: 0.0, interLng = cross?.lng ?: 0.0)
                            latestAtMs = System.currentTimeMillis()
                        } else clearLatestForRegion(SignalRegion.SEOUL)
                    } else clearLatestForRegion(SignalRegion.SEOUL)
                } else if (incheon) {
                    if (!keys.hasPoliceSignal) { clearLatestForRegion(SignalRegion.INCHEON); return@execute }
                    val key = keys.policeSignalKey.trim()
                    val nearest = ensureIncheonIntersections(key)?.let { list ->
                        IncheonSignalApi.nearestIntersection(list, lat, lng)
                    }
                    if (nearest == null) { clearLatestForRegion(SignalRegion.INCHEON); return@execute }
                    val url = IncheonSignalApi.todPlanUrl(key, nearest.regionCd, nearest.name.ifBlank { "" })
                    val body = httpGet(url)
                    if (body != null) {
                        val plans = IncheonSignalAdapter.parseTodPlans(body)
                        val cal = java.util.Calendar.getInstance()
                        val plan = IncheonSignalApi.selectPlanForTime(
                            plans, cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE)
                        )
                        val reading = plan?.let { IncheonSignalApi.readingFromPlan(it, System.currentTimeMillis()) }
                        if (reading != null) {
                            // v0.83 (SIGNAL-BADGE-INTERSECTION-ANCHOR-01): 실제 교차로 좌표를 싣는다(x=경도, y=위도)
                            latest = reading.copy(interLat = nearest.yCoord, interLng = nearest.xCoord)
                            latestAtMs = System.currentTimeMillis()
                        } else clearLatestForRegion(SignalRegion.INCHEON)
                    } else clearLatestForRegion(SignalRegion.INCHEON)
                }
            } catch (e: Exception) {
                Log.w(TAG, "신호 조회 실패: ${e.message}")
                clearLatestForRegion(region)
            } finally {
                inFlight.set(false)
            }
        }
    }

    /**
     * 서울 교차로 Map 정보로 현재 위치·진행 방위에 맞는 itstId 자동 매칭(캐시 10분).
     * v0.84 (SEOUL-SIGNAL-BEARING-01): 방위 ±60°·전방 0~150m 조건을 추가한다 — 지났거나 옆 골목 교차로가
     * 최근접이라 배지가 숨던 문제를 고치고, 방위를 모르면(비정상 값) 기존처럼 최근접으로 폴백한다.
     */
    private fun autoSeoulItstId(apiKey: String, lat: Double, lng: Double, headingDeg: Float? = null): String {
        val now = System.currentTimeMillis()
        var list = seoulCrossroads
        val stale = list.isEmpty() || now - seoulCrossroadsAtMs > CROSSROAD_CACHE_MS
        if (stale && now - lastCrossroadFetchMs > CROSSROAD_MIN_INTERVAL_MS) {
            lastCrossroadFetchMs = now
            val body = httpGet(SeoulCrossroadMapApi.buildUrl(apiKey))
            if (body != null) {
                val parsed = SeoulCrossroadMapApi.parse(body)
                if (parsed.isNotEmpty()) {
                    seoulCrossroads = parsed
                    seoulCrossroadsAtMs = now
                    list = parsed
                }
            }
        }
        if (list.isEmpty()) return ""
        val h = headingDeg?.takeIf { it.isFinite() }?.let { ((it % 360f) + 360f) % 360f }
        var best = ""
        var bestD = Double.MAX_VALUE
        var fallback = ""
        var fallbackD = Double.MAX_VALUE
        for (c in list) {
            val dNorth = (c.lat - lat) * 111_320.0
            val dEast = (c.lng - lng) * 111_320.0 * kotlin.math.cos(Math.toRadians(lat))
            val d = kotlin.math.sqrt(dNorth * dNorth + dEast * dEast)
            if (d > 150.0) continue
            if (d < fallbackD) { fallbackD = d; fallback = c.itstId }
            if (h != null) {
                val bearing = (Math.toDegrees(kotlin.math.atan2(dEast, dNorth)) + 360.0) % 360.0
                val diff = kotlin.math.abs(((bearing - h) % 360.0 + 540.0) % 360.0 - 180.0)
                val forward = dNorth * kotlin.math.cos(Math.toRadians(h.toDouble())) +
                    dEast * kotlin.math.sin(Math.toRadians(h.toDouble()))
                if (diff > 60.0 || forward < 0.0) continue
            }
            if (d < bestD) { bestD = d; best = c.itstId }
        }
        if (h != null) return best
        // 방위를 모를 때만 반경 150m 최근접으로 폴백(방위를 알면 지나간· 교차로는 고르지 않는다)
        return if (fallbackD <= 150.0) fallback else ""
    }

    /** 인천 교차로 기반 정보(UTIC crossInfo)를 세션당 한 번 가져와 캐시한다. */
    private fun ensureIncheonIntersections(serviceKey: String): List<IncheonIntersection>? {
        val now = System.currentTimeMillis()
        val cached = incheonIntersections
        if (cached.isNotEmpty() && now - incheonIntersectionsAtMs < CROSSROAD_CACHE_MS && lastIncheonKey == serviceKey) {
            return cached
        }
        if (now - incheonIntersectionsAtMs < CROSSROAD_MIN_INTERVAL_MS && lastIncheonKey == serviceKey) return cached
        lastIncheonKey = serviceKey
        val body = httpGet(IncheonSignalApi.crossInfoUrl(serviceKey))
        if (body != null) {
            val parsed = IncheonSignalAdapter.parseIntersections(body)
            if (parsed.isNotEmpty()) {
                incheonIntersections = parsed
                incheonIntersectionsAtMs = now
                return parsed
            }
        }
        incheonIntersectionsAtMs = now
        return cached.ifEmpty { null }
    }

    private fun httpGet(url: String): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "BalniHudMaps/5.2")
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

// ── v5.9 (9): 지자체 공개 신호등 API 자동 전환 정책 ──────────────────────────

/** 위치 기반 신호등 제공 지역. */
enum class SignalRegion(val key: String) {
    /** 서울 T Data 실시간 신호 */
    SEOUL("seoul"),
    /** 인천 경찰청 UTIC TOD 계획표 추정 */
    INCHEON("incheon"),
    /** 공개 신호 API 가 없는 미개방 지역(표시 숨김) */
    UNSUPPORTED("none")
}

/**
 * v5.9 (9): 위치 → 신호등 제공원 자동 전환을 담당하는 순수 정책.
 * - 서울 경계면 `SEOUL`(T Data 실시간), 인천 경계(서울과 겹치는 동부 제외)면 `INCHEON`(경찰청 TOD 추정),
 *   그 밖은 `UNSUPPORTED` — 미개방 지역은 허위·추정 실시간 표시 없이 깔끔히 숨긴다.
 * - 지역이 바뀌면 이전 지역의 신호는 즉시 폐기(잔상 0)하고, 출처 라벨은 항상 제공원을 그대로 밝힌다.
 */
object SignalProviderRouter {
    const val SEOUL_LAT_MIN = 37.40
    const val SEOUL_LAT_MAX = 37.72
    const val SEOUL_LNG_MIN = 126.73
    const val SEOUL_LNG_MAX = 127.22

    fun isSeoulArea(lat: Double, lng: Double): Boolean =
        lat in SEOUL_LAT_MIN..SEOUL_LAT_MAX && lng in SEOUL_LNG_MIN..SEOUL_LNG_MAX

    fun regionFor(lat: Double, lng: Double): SignalRegion {
        if (!lat.isFinite() || !lng.isFinite() || (lat == 0.0 && lng == 0.0)) return SignalRegion.UNSUPPORTED
        if (isSeoulArea(lat, lng)) return SignalRegion.SEOUL
        if (IncheonSignalApi.isIncheonArea(lat, lng)) return SignalRegion.INCHEON
        return SignalRegion.UNSUPPORTED
    }

    fun isSupported(region: SignalRegion): Boolean = region != SignalRegion.UNSUPPORTED

    /** 이 지역에서 허용되는 응답 출처인가 — 다른 지역·추정 불가 출처의 잔상 차단. */
    fun sourceAllowedInRegion(source: String, region: SignalRegion): Boolean = when (region) {
        SignalRegion.SEOUL -> source == "seoul"
        SignalRegion.INCHEON -> source == "incheon_tod"
        SignalRegion.UNSUPPORTED -> false
    }

    /** 제공원 출처 표시 — 실제 응답의 `source`/`estimated` 기준([SignalDisplayPolicy])과 같은 문구. */
    fun providerLabel(region: SignalRegion): String = when (region) {
        SignalRegion.SEOUL -> "서울 T Data 실시간"
        SignalRegion.INCHEON -> "인천 경찰청 TOD 계획표 추정"
        SignalRegion.UNSUPPORTED -> ""
    }
}
