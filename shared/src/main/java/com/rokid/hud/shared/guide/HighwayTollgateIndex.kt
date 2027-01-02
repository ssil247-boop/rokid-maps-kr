package com.rokid.hud.shared.guide

import kotlin.math.cos
import kotlin.math.sqrt

/**
 * v0.99 (#6 `v0.99-EX-TOLLGATE-LOCATION-BUNDLE-01`): **한국도로공사 영업소(톨게이트) 위치정보 공용 인덱스** — 순수 Kotlin.
 *
 * 출처: 한국도로공사 `영업소 현황`(data.ex.co.kr, 398건 · 2027-01-02 실시간 스냅샷 + `영업소` 2027-01-01 기준 코드 결합).
 * 라이선스: 무료 · 영리 포함 자유이용 보장(공공데이터법 제1·3조 / 저작권법 제24조의2).
 * 앱 `assets/ex_tollgate_location.csv` 를 폰이 읽어 [install] 로 넣는다.
 *
 * 주의(정직성): 구 LOD JSON 스냅샷(382건)에만 있던 민자 일부 활성 영업소(청라 `099`·북인천·신공항 등)는
 * 이 공식 398건 파일에 없다 — **민자 운영사(신공항하이웨이·인천대교 등)는 별도 고지 없이 포함 0건**으로 본다.
 * 데이터가 없으면 기존 OSM `barrier=toll_booth`·TMAP 경로 요금소만 쓴다.
 */
data class HighwayTollgate(
    val code: String,
    val name: String,
    val routeNo: String,
    val routeName: String,
    val lat: Double,
    val lng: Double
) {
    /** 표시용 이름 — `인천` → `인천톨게이트`(이미 톨게이트·TG 가 붙어 있으면 그대로). */
    val displayName: String get() {
        val n = name.trim()
        if (n.isEmpty()) return ""
        return if (n.contains("톨게이트") || n.endsWith("TG") || n.contains("영업소")) n else "${n}톨게이트"
    }

    /** `경인선` → `경인고속도로` 표시 보정. */
    val routeDisplay: String get() {
        val r = routeName.trim()
        if (r.isEmpty()) return ""
        return if (r.endsWith("선") && !r.contains("고속")) "${r.removeSuffix("선")}고속도로" else r
    }
}

object HighwayTollgateIndex {

    const val ASSET_NAME = "ex_tollgate_location.csv"
    /** 영업소 좌표 최대 조회 반경(m) — 톨게이트 500m 전 요금 안내(600m) 여유 포함 */
    const val NEARBY_RADIUS_M = 1200.0
    /** 고속도로 진입 전 요금소 접근 확장 도식 반경(m) — 500m 전부터 */
    const val EXPAND_RANGE_M = 500.0

    @Volatile private var rows: List<HighwayTollgate> = emptyList()

    fun isLoaded(): Boolean = rows.isNotEmpty()
    fun all(): List<HighwayTollgate> = rows
    fun size(): Int = rows.size
    fun clear() { rows = emptyList() }

    /** CSV 텍스트로 인덱스 교체. 반환값은 채택 행 수. */
    fun install(csvText: String): Int {
        rows = loadCsv(csvText)
        return rows.size
    }

    /** 따옴표 CSV 한 줄 분리(CRLF·BOM 허용). */
    internal fun splitCsvLine(line: String): List<String> {
        val out = ArrayList<String>()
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

    /** `ex_tollgate_location.csv` 파서 — 헤더·빈 줄·좌표 범위 밖·중복 코드/좌표 결측 행은 건너뛴다. */
    fun loadCsv(text: String): List<HighwayTollgate> {
        val out = ArrayList<HighwayTollgate>(420)
        val seen = HashSet<String>()
        var headerSkipped = false
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val cols = splitCsvLine(line)
            if (cols.size < 6) continue
            if (!headerSkipped) {
                headerSkipped = true
                if (cols[0].contains("unitCode") || cols[0].contains("코드") || cols[4].toDoubleOrNull() == null) continue
            }
            val code = cols[0].trim()
            val name = cols[1].trim()
            val routeNo = cols[2].trim()
            val routeName = cols[3].trim()
            val lng = cols[4].toDoubleOrNull() ?: continue
            val lat = cols[5].toDoubleOrNull() ?: continue
            if (code.isEmpty() || name.isEmpty()) continue
            if (lat !in 33.0..39.0 || lng !in 124.0..132.0) continue
            if (!seen.add(code)) continue
            out.add(HighwayTollgate(code, name, routeNo, routeName, lat, lng))
        }
        return out
    }

    /** 코드 조회 — 예: `011`(인천) · `053`(남인천) · `101`(서울) · `065`(판교) · `061`(성남). */
    fun byCode(code: String?): HighwayTollgate? {
        val c = code?.trim().orEmpty()
        if (c.isEmpty()) return null
        return rows.firstOrNull { it.code == c }
    }

    /** 이름 조회 — `인천`·`남인천`·`서울`·`판교`·`성남`(접미 `톨게이트`/`TG` 무시). */
    fun findByName(name: String?): HighwayTollgate? {
        val n = normalizeName(name)
        if (n.isEmpty()) return null
        return rows.firstOrNull { normalizeName(it.name) == n }
    }

    fun normalizeName(raw: String?): String =
        raw?.trim().orEmpty().replace(Regex("\\s+"), "").removeSuffix("톨게이트").removeSuffix("TG").removeSuffix("영업소")

    /** 좌표에서 가장 가까운 공식 영업소 — [radiusM] 밖이면 null. */
    fun nearest(lat: Double, lng: Double, radiusM: Double = NEARBY_RADIUS_M): HighwayTollgate? {
        if (rows.isEmpty()) return null
        if (!lat.isFinite() || !lng.isFinite() || (lat == 0.0 && lng == 0.0)) return null
        var best: HighwayTollgate? = null
        var bestD = Double.MAX_VALUE
        for (r in rows) {
            val d = distanceM(lat, lng, r.lat, r.lng)
            if (d <= radiusM && d < bestD) { bestD = d; best = r }
        }
        return best
    }

    /** 반경 안 영업소 — 가까운 순. */
    fun nearby(lat: Double, lng: Double, radiusM: Double = NEARBY_RADIUS_M): List<HighwayTollgate> =
        if (rows.isEmpty()) emptyList()
        else rows.filter { distanceM(lat, lng, it.lat, it.lng) <= radiusM }
            .sortedBy { distanceM(lat, lng, it.lat, it.lng) }

    fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dy = (lat2 - lat1) * 111_320.0
        val dx = (lng2 - lng1) * 111_320.0 * cos(Math.toRadians(lat1))
        return sqrt(dx * dx + dy * dy)
    }

    /** 데이터 성격 한 줄 — 민자 영업소 미포함을 정직하게 밝힌다. */
    fun coverageNote(): String =
        "한국도로공사 영업소 ${rows.size}곳(재정 고속도로 중심, 민자 운영사 영업소는 포함되지 않음)"
}
