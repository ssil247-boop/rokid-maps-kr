package com.rokid.hud.shared.guide

import kotlin.math.cos
import kotlin.math.sqrt

/**
 * v0.99 (#7 `v0.99-NODELINK-TURNINFO-BUNDLE-01`): **국토교통부 표준노드링크 회전제한(TURNINFO) 공용 인덱스** — 순수 Kotlin.
 *
 * 출처: 국토교통부 표준노드링크(`TURNINFO.dbf`, `NODELINKDATA_20261217.zip`) · 공공누리 1유형(출처 표시).
 * 앱 `assets/nodelink_turninfo_20261217.csv` (44,108행 · 40,380교차로 · `nodeId` 오름차순)를 폰이 읽어 [install] 로 넣는다.
 *
 * **정직성 원칙(반드시 지킨다)**
 *  - 이 목록은 **제한이 있는 곳만** 수록한다(전국 교차로 899,620곳 대비 40,380곳 ≈ 4.5%).
 *    → **목록에 없다고 그 회전·유턴이 허용된다거나 합법이라고 절대 단정하지 않는다**([coverageDisclaimer]).
 *  - 목록에 있어도 **현장 표지·시간대·보조표지가 우선**한다.
 *  - `001` 비보호회전 · `002` 버스만회전 · `012` P-TURN 은 '전면 금지'와 다른 유형이라 같은 경고로 묶지 않는다([CONDITIONAL_TYPES]).
 *  - `turnOper=1`(시간제, 13행)은 시간 값이 없어 상시 경고로 쓰면 오안내 위험이 있다 → **경고에서 제외하고 별도 보관**([timeRestrictedNear]).
 *
 * 조회: `nodeId` 이분탐색([byNodeId]) + 격자 버킷 근접([nearby], 반경 25~30m).
 */
data class TurnInfo(
    val nodeId: String,
    val lat: Double,
    val lng: Double,
    val nodeName: String,
    /** TURN_TYPE 코드 — `011` 유턴 · `101` 좌회전금지 · `103` 우회전금지 · `102` 직진금지 · `003` 회전금지 · `001`/`002`/`012` 조건부 */
    val turnType: String,
    /** 0 전일제 · 1 시간제(시간 값 없음 — 상시 경고 금지) */
    val turnOper: Int,
    val stLink: String,
    val edLink: String
)

/** 회전 제한 경고 한 건 — [action] 은 `left`/`right`/`straight`/`uturn`/`any`. */
data class TurnWarning(
    val nodeId: String,
    val nodeName: String,
    val turnType: String,
    val turnOper: Int,
    val lat: Double,
    val lng: Double,
    val action: String,
    val label: String,
    val speech: String,
    /** `turnOper=1` 시간제 — 경고 문구로 쓰지 않고 별도 표시만(오안내 방지) */
    val timeRestricted: Boolean
)

object TurnInfoIndex {

    const val ASSET_NAME = "nodelink_turninfo_20261217.csv"
    /** 교차로 노드 매칭 반경(m) — 25~30m 권고의 상한 */
    const val NEARBY_RADIUS_M = 30.0
    /** 전방 경고 조회 반경(m) — 다음 회전 안내가 시작되는 거리 안 */
    const val WARN_RANGE_M = 120.0

    const val TYPE_UTURN = "011"
    const val TYPE_LEFT_BAN = "101"
    const val TYPE_STRAIGHT_BAN = "102"
    const val TYPE_RIGHT_BAN = "103"
    const val TYPE_NO_TURN = "003"
    const val TYPE_UNPROTECTED = "001"
    const val TYPE_BUS_ONLY = "002"
    const val TYPE_P_TURN = "012"

    /** 전면 금지(경고 대상) */
    val HARD_BAN_TYPES = setOf(TYPE_UTURN, TYPE_LEFT_BAN, TYPE_STRAIGHT_BAN, TYPE_RIGHT_BAN, TYPE_NO_TURN)
    /** 전면 금지와 다른 유형 — 같은 '금지' 경고로 묶지 않는다 */
    val CONDITIONAL_TYPES = setOf(TYPE_UNPROTECTED, TYPE_BUS_ONLY, TYPE_P_TURN)

    private const val BUCKET_DEG = 0.0005

    @Volatile private var rows: List<TurnInfo> = emptyList()
    @Volatile private var buckets: Map<Long, List<TurnInfo>> = emptyMap()
    @Volatile private var grid: Map<Long, List<TurnInfo>> = emptyMap()

    fun isLoaded(): Boolean = rows.isNotEmpty()
    fun size(): Int = rows.size
    fun clear() { rows = emptyList(); buckets = emptyMap(); grid = emptyMap() }

    /** CSV 텍스트로 인덱스 교체. 반환값은 채택 행 수. */
    fun install(csvText: String): Int {
        val list = loadCsv(csvText)
        rows = list
        buckets = list.groupBy { it.nodeId.toLongOrNull() ?: 0L }
        grid = buildGrid(list)
        return list.size
    }

    private fun cellKey(lat: Double, lng: Double): Long {
        val a = Math.round(lat / BUCKET_DEG)
        val b = Math.round(lng / BUCKET_DEG)
        return (a shl 32) xor (b and 0xFFFFFFFFL)
    }

    private fun buildGrid(list: List<TurnInfo>): Map<Long, List<TurnInfo>> {
        val m = HashMap<Long, ArrayList<TurnInfo>>()
        for (t in list) m.getOrPut(cellKey(t.lat, t.lng)) { ArrayList() }.add(t)
        return m
    }

    /** `nodelink_turninfo_20261217.csv` 파서 — 헤더 1줄, `nodeId` 오름차순 정렬(같은 노드는 원본 순서 유지). */
    fun loadCsv(text: String): List<TurnInfo> {
        val out = ArrayList<TurnInfo>(45000)
        var headerSkipped = false
        for (raw in text.lineSequence()) {
            val line = raw.trimStart('\uFEFF').trim()
            if (line.isEmpty()) continue
            if (!headerSkipped) {
                headerSkipped = true
                if (line.startsWith("nodeId")) continue
            }
            // nodeName 에 쉼표가 든 따옴표 필드(`"하계5,6단지앞교차로"`)가 13행 있다 — 따옴표 인식 파서로 분리
            val p = splitCsvLine(line)
            if (p.size < 8) continue
            val nodeId = p[0]
            val lat = p[1].toDoubleOrNull() ?: continue
            val lng = p[2].toDoubleOrNull() ?: continue
            if (nodeId.isEmpty() || lat !in 33.0..39.0 || lng !in 124.0..132.0) continue
            val turnType = p[4]
            val turnOper = p[5].toIntOrNull() ?: 0
            out.add(TurnInfo(nodeId, lat, lng, p[3], turnType, turnOper, p[6], p[7]))
        }
        // nodeId 오름차순 안정 정렬 — 이분탐색 전제
        return out.sortedWith(compareBy<TurnInfo> { it.nodeId.toLongOrNull() ?: Long.MAX_VALUE }.thenBy { it.nodeId })
    }

    /** 따옴표로 감싼 필드(쉼표 포함)를 인식하는 CSV 한 줄 분리. */
    internal fun splitCsvLine(line: String): List<String> {
        val out = ArrayList<String>(8)
        val sb = StringBuilder()
        var inQuote = false
        var i = 0
        val s = line.trimStart('\uFEFF').trimEnd('\r')
        while (i < s.length) {
            val c = s[i]
            if (inQuote) {
                if (c == '"') {
                    if (i + 1 < s.length && s[i + 1] == '"') { sb.append('"'); i++ } else inQuote = false
                } else sb.append(c)
            } else {
                when (c) {
                    '"' -> inQuote = true
                    ',' -> { out.add(sb.toString().trim()); sb.setLength(0) }
                    else -> sb.append(c)
                }
            }
            i++
        }
        out.add(sb.toString().trim())
        return out
    }

    fun restrictionClass(turnType: String?): String = when (turnType?.trim()) {
        in HARD_BAN_TYPES -> "HARD_BAN"
        in CONDITIONAL_TYPES -> "CONDITIONAL"
        else -> "UNKNOWN"
    }

    fun isHardBan(turnType: String?): Boolean = turnType?.trim() in HARD_BAN_TYPES
    fun isConditional(turnType: String?): Boolean = turnType?.trim() in CONDITIONAL_TYPES
    fun isTimeRestricted(turnOper: Int): Boolean = turnOper == 1

    /** 회전 방향 키 — `left`/`right`/`straight`/`uturn`/`any`. 모르는 코드는 빈 문자열. */
    fun actionOf(turnType: String?): String = when (turnType?.trim()) {
        TYPE_LEFT_BAN -> "left"
        TYPE_RIGHT_BAN -> "right"
        TYPE_STRAIGHT_BAN -> "straight"
        TYPE_UTURN -> "uturn"
        TYPE_NO_TURN -> "any"
        else -> ""
    }

    /** 기동 문자열(`left_turn`·`slight_right`·`uturn`·`straight`) → 회전 방향 키. */
    fun actionOfManeuver(maneuver: String?): String {
        val m = maneuver?.trim()?.lowercase()?.replace('_', ' ')?.replace('-', ' ') ?: return ""
        if (m.contains("uturn") || m.contains("u turn") || m.contains("reverse")) return "uturn"
        if (m.contains("left")) return "left"
        if (m.contains("right")) return "right"
        if (m.contains("straight")) return "straight"
        return ""
    }

    fun label(turnType: String?): String = when (turnType?.trim()) {
        TYPE_LEFT_BAN -> "좌회전 금지"
        TYPE_RIGHT_BAN -> "우회전 금지"
        TYPE_STRAIGHT_BAN -> "직진 금지"
        TYPE_UTURN -> "유턴 금지"
        TYPE_NO_TURN -> "회전 금지"
        TYPE_UNPROTECTED -> "비보호 회전"
        TYPE_BUS_ONLY -> "버스만 회전"
        TYPE_P_TURN -> "P턴"
        else -> "회전 제한"
    }

    fun speech(turnType: String?): String = when (turnType?.trim()) {
        TYPE_LEFT_BAN -> "전방 교차로 좌회전 금지입니다."
        TYPE_RIGHT_BAN -> "전방 교차로 우회전 금지입니다."
        TYPE_STRAIGHT_BAN -> "전방 교차로 직진 금지입니다."
        TYPE_UTURN -> "전방 교차로 유턴 금지입니다."
        TYPE_NO_TURN -> "전방 교차로 회전 금지입니다."
        else -> "전방 교차로 ${label(turnType)} 구간입니다."
    }

    /** `nodeId` 이분탐색 — 같은 교차로의 여러 제한 행을 원본 순서대로. 없으면 빈 목록. */
    fun byNodeId(nodeId: String): List<TurnInfo> {
        val key = nodeId.trim().toLongOrNull() ?: return emptyList()
        val list = rows
        var lo = 0
        var hi = list.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val v = list[mid].nodeId.toLongOrNull() ?: break
            if (v == key) { found = mid; break }
            if (v < key) lo = mid + 1 else hi = mid - 1
        }
        if (found < 0) return emptyList()
        var a = found
        while (a > 0 && list[a - 1].nodeId.toLongOrNull() == key) a--
        var b = found
        while (b + 1 < list.size && list[b + 1].nodeId.toLongOrNull() == key) b++
        return list.subList(a, b + 1).toList()
    }

    fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dy = (lat2 - lat1) * 111_320.0
        val dx = (lng2 - lng1) * 111_320.0 * cos(Math.toRadians(lat1))
        return sqrt(dx * dx + dy * dy)
    }

    /** 격자 버킷 근접 조회 — [radiusM] 안의 모든 회전제한 행(가까운 순). */
    fun nearby(lat: Double, lng: Double, radiusM: Double = NEARBY_RADIUS_M): List<TurnInfo> {
        if (rows.isEmpty()) return emptyList()
        if (!lat.isFinite() || !lng.isFinite() || (lat == 0.0 && lng == 0.0)) return emptyList()
        val a0 = Math.round(lat / BUCKET_DEG)
        val b0 = Math.round(lng / BUCKET_DEG)
        val hit = ArrayList<TurnInfo>()
        for (da in -1L..1L) for (db in -1L..1L) {
            val key = ((a0 + da) shl 32) xor ((b0 + db) and 0xFFFFFFFFL)
            grid[key]?.forEach { hit.add(it) }
        }
        return hit.filter { distanceM(lat, lng, it.lat, it.lng) <= radiusM }
            .sortedBy { distanceM(lat, lng, it.lat, it.lng) }
    }

    /**
     * 전방 회전 제한 경고 후보 — **전일제·전면 금지** 중 진행 방향([maneuver])과 일치하는 행만.
     * - `turnOper=1`(시간제)은 제외한다([timeRestrictedNear] 로 따로 조회).
     * - `001`/`002`/`012`(조건부)는 제외한다([conditionalNear] 로 따로 조회).
     * - 목록에 없으면 빈 목록 — **허용을 뜻하지 않는다**.
     */
    fun warningsNear(
        lat: Double,
        lng: Double,
        maneuver: String?,
        radiusM: Double = WARN_RANGE_M
    ): List<TurnWarning> {
        val act = actionOfManeuver(maneuver)
        if (act.isEmpty()) return emptyList()
        val out = ArrayList<TurnWarning>()
        for (t in nearby(lat, lng, radiusM)) {
            if (!isHardBan(t.turnType)) continue
            if (isTimeRestricted(t.turnOper)) continue
            val a = actionOf(t.turnType)
            if (a != act && !(a == "any" && act in setOf("left", "right", "uturn"))) continue
            out.add(
                TurnWarning(
                    nodeId = t.nodeId, nodeName = t.nodeName, turnType = t.turnType, turnOper = t.turnOper,
                    lat = t.lat, lng = t.lng, action = a,
                    label = label(t.turnType), speech = speech(t.turnType), timeRestricted = false
                )
            )
        }
        return out
    }

    /** 시간제(`turnOper=1`) 제한 — 시간 값을 모르므로 경고하지 않고 참고 목록으로만 돌려준다. */
    fun timeRestrictedNear(lat: Double, lng: Double, radiusM: Double = WARN_RANGE_M): List<TurnWarning> =
        nearby(lat, lng, radiusM).filter { isTimeRestricted(it.turnOper) }.map { t ->
            TurnWarning(t.nodeId, t.nodeName, t.turnType, t.turnOper, t.lat, t.lng, actionOf(t.turnType),
                label(t.turnType), "시간제 ${label(t.turnType)} 구간입니다.", timeRestricted = true)
        }

    /** 조건부 유형(`001` 비보호회전 · `002` 버스만회전 · `012` P-TURN) — 전면 금지 경고와 분리. */
    fun conditionalNear(lat: Double, lng: Double, radiusM: Double = WARN_RANGE_M): List<TurnWarning> =
        nearby(lat, lng, radiusM).filter { isConditional(it.turnType) }.map { t ->
            TurnWarning(t.nodeId, t.nodeName, t.turnType, t.turnOper, t.lat, t.lng, actionOf(t.turnType),
                label(t.turnType), "${label(t.turnType)} 구간입니다.", isTimeRestricted(t.turnOper))
        }

    /** 정직성 고지 — 목록에 없다고 허용·합법이라고 단정하지 않는다. */
    fun coverageDisclaimer(): String =
        "표준노드링크 회전제한은 제한이 있는 교차로만 수록(전국 약 4.5%) — 목록에 없다고 회전·유턴이 허용된다는 뜻이 아니며, 현장 표지·시간대·보조표지가 우선합니다."
}
