package com.rokid.hud.shared.guide

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * v0.99 (#3 `v0.99-EX-IC-JC-525-BUNDLE-01`): **한국도로공사 고속도로 출입시설(IC/JC) 위치정보 공용 인덱스** — 순수 Kotlin.
 *
 * 출처: 한국도로공사 `고속도로 출입시설 위치정보`(2026.11.01 기준, 525행 · data.ex.co.kr / data.go.kr 15112762).
 * 라이선스: 무료 · 이용허락범위 제한 없음(공공누리 1유형 상당).
 * 앱 `assets/ex_ic_jc_202611.csv` 를 폰이 읽어 [install] 로 넣는다. 데이터가 없으면 기존 OSM/TMAP 값만 쓴다.
 *
 * 쓰임:
 *  - `ConfusingRoadExpandPolicy` — IC/JC 분기·출구 중앙 확장에서 공식 출구명이 비었을 때 좌표 근접 조회로 보강.
 *  - `OutgoingDirectionGuardPolicy` — 고속도로 출구 문맥에서 공식 IC/JC 이름(지역명)을 방면 후보로 확인.
 *  - `PublicMapDataRegistry` — 출처 표기.
 */
data class HighwayIcJc(
    val code: String,
    val name: String,
    val routeCode: String,
    val routeName: String,
    val lat: Double,
    val lng: Double
) {
    /** 노선명 표시 보정 — `경인선` → `경인고속도로` 처럼 읽기 쉽게(원본 보존, 표시 전용). */
    val routeDisplay: String get() {
        val r = routeName.trim()
        if (r.isEmpty()) return ""
        return if (r.endsWith("선") && !r.contains("고속")) "${r.removeSuffix("선")}고속도로" else r
    }
}

object HighwayIcJcIndex {

    const val ASSET_NAME = "ex_ic_jc_202611.csv"
    /** 공식 IC/JC 좌표 최대 조회 반경(m) — 확장 도식 출구명 보강용 */
    const val NEARBY_RADIUS_M = 600.0

    @Volatile private var rows: List<HighwayIcJc> = emptyList()

    fun isLoaded(): Boolean = rows.isNotEmpty()
    fun all(): List<HighwayIcJc> = rows
    fun size(): Int = rows.size

    /** 테스트·재로딩용 초기화. */
    fun clear() { rows = emptyList() }

    /** CSV 텍스트로 인덱스 교체. 반환값은 채택 행 수. */
    fun install(csvText: String): Int {
        rows = loadCsv(csvText)
        return rows.size
    }

    /** 한 줄 CSV 분리 — 따옴표로 감싼 값·CRLF·BOM 허용. */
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

    /** `ex_ic_jc_202611.csv` 파서 — 헤더·빈 줄·좌표 범위 밖·중복 코드/좌표 결측 행은 건너뛴다. */
    fun loadCsv(text: String): List<HighwayIcJc> {
        val out = ArrayList<HighwayIcJc>(600)
        val seen = HashSet<String>()
        var headerSkipped = false
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val cols = splitCsvLine(line)
            if (cols.size < 6) continue
            if (!headerSkipped) {
                headerSkipped = true
                if (cols[0].contains("코드") || cols[4].contains("좌표") || cols[4].toDoubleOrNull() == null) continue
            }
            val code = cols[0].trim()
            val name = cols[1].trim()
            val routeCode = cols[2].trim()
            val routeName = cols[3].trim()
            val lng = cols[4].toDoubleOrNull() ?: continue
            val lat = cols[5].toDoubleOrNull() ?: continue
            if (code.isEmpty() || name.isEmpty()) continue
            if (lat !in 33.0..39.0 || lng !in 124.0..132.0) continue
            if (!seen.add(code)) continue
            out.add(HighwayIcJc(code, name, routeCode, routeName, lat, lng))
        }
        return out
    }

    /** 이름 정규화 — 공백 제거·대문자·`JCT`/`JC`/`IC` 표기 통일. */
    fun normalizeName(raw: String?): String {
        var t = raw?.trim().orEmpty().replace(Regex("\\s+"), "").uppercase()
        t = t.removeSuffix("출구").removeSuffix("방면").removeSuffix("분기")
        t = t.replace("JUNCTION", "JCT")
        return t
    }

    /** 공식 IC/JC 이름 조회 — `계양IC`·`판교JCT`·`북여주IC`. 이름만(`계양`)도 유일하면 찾는다. */
    fun findByName(name: String?): HighwayIcJc? {
        val n = normalizeName(name)
        if (n.isEmpty()) return null
        rows.firstOrNull { normalizeName(it.name) == n }?.let { return it }
        // `계양` 처럼 접미 없는 이름 — IC/JCT 가 붙은 공식명과 유일하게 맞으면 채택
        val withSuffix = rows.filter { it.name.uppercase().startsWith(n) && normalizeName(it.name).length - n.length <= 3 }
        return if (withSuffix.size == 1) withSuffix.first() else null
    }

    /** 좌표에서 가장 가까운 공식 IC/JC — [radiusM] 밖이면 null. */
    fun nearest(lat: Double, lng: Double, radiusM: Double = NEARBY_RADIUS_M): HighwayIcJc? {
        if (rows.isEmpty()) return null
        if (!lat.isFinite() || !lng.isFinite() || (lat == 0.0 && lng == 0.0)) return null
        var best: HighwayIcJc? = null
        var bestD = Double.MAX_VALUE
        for (r in rows) {
            val d = distanceM(lat, lng, r.lat, r.lng)
            if (d <= radiusM && d < bestD) { bestD = d; best = r }
        }
        return best
    }

    /** 좌표 근접 + 이름 일치 — 안내문의 출구명(`부평IC`)이 공식 목록에 있으면 그 공식 행을 돌려준다. */
    fun matchNearby(lat: Double, lng: Double, name: String?, radiusM: Double = 2500.0): HighwayIcJc? {
        val byName = findByName(name) ?: return null
        if (!lat.isFinite() || !lng.isFinite() || (lat == 0.0 && lng == 0.0)) return byName
        return if (distanceM(lat, lng, byName.lat, byName.lng) <= radiusM) byName else null
    }

    /** 반경 안 모든 IC/JC — 가까운 순. */
    fun nearby(lat: Double, lng: Double, radiusM: Double): List<HighwayIcJc> {
        if (rows.isEmpty()) return emptyList()
        return rows.filter { distanceM(lat, lng, it.lat, it.lng) <= radiusM }
            .sortedBy { distanceM(lat, lng, it.lat, it.lng) }
    }

    /** 위경도 간 거리(m) — 등방 근사. */
    fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dy = (lat2 - lat1) * 111_320.0
        val dx = (lng2 - lng1) * 111_320.0 * cos(Math.toRadians(lat1))
        return sqrt(dx * dx + dy * dy)
    }

    /** 좌표가 공식 IC/JC 반경 안인지 — 확장 도식·방면 가드 공용. */
    fun isNear(lat: Double, lng: Double, radiusM: Double = NEARBY_RADIUS_M): Boolean = nearest(lat, lng, radiusM) != null

    /** 두 이름이 같은 출입시설인가(공백·접미·JCT/JC 표기 무시). */
    fun sameFacility(a: String?, b: String?): Boolean {
        val na = normalizeName(a).replace("JUNCTION", "JCT")
        val nb = normalizeName(b).replace("JUNCTION", "JCT")
        if (na.isEmpty() || nb.isEmpty()) return false
        if (na == nb) return true
        val sa = na.replace("IC", "").replace("JCT", "").replace("JC", "")
        val sb = nb.replace("IC", "").replace("JCT", "").replace("JC", "")
        return sa.isNotEmpty() && sa == sb && (abs(na.length - nb.length) <= 3)
    }
}
