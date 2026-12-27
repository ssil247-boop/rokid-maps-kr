package com.rokid.hud.shared.guide

/** 경로 위에서 지나는 중간 지점 하나 — 이름과 현재 위치에서 남은 경로 거리(m). */
data class IntermediatePoint(val name: String, val distM: Int)

/**
 * v0.73 (CENTER-01): **가운데 화면 중간 경유 지점 텍스트** 정책 — 순수 함수.
 *
 * 사용자 요청(2026-12-24 21:55): *"가운데 화면에서 길안내 중간중간 지나는 지점 글로 표시해주면 좋겠어"*.
 *  - 데이터는 **실제 경로 스텝**의 도로명·교차로/랜드마크·IC/JC·시설물 이름에서만 만든다 — 지명을 지어내지 않는다.
 *  - 후보가 없으면 빈 문자열 → 안경은 아무것도 그리지 않는다.
 *  - 가까운 순으로 최대 [MAX_ITEMS] 곳, [MAX_DIST_M] 안만. 같은 이름(공백 무시)은 한 번만.
 *  - `직진`·`좌회전`·`도착` 같은 안내 문구의 일반 단어는 지점 이름이 아니므로 버린다.
 */
object IntermediatePointsPolicy {

    /** 가운데 보조 줄에 넣을 최대 지점 수 — 154px 폭에 들어가는 간결한 한 줄 */
    const val MAX_ITEMS = 2
    /** 이 거리(m)보다 먼 지점은 표시하지 않는다. */
    const val MAX_DIST_M = 5000
    /** 지점 구분자 */
    const val SEPARATOR = " · "
    /** 문구 전체 길이 상한(글자 수) — 넘으면 뒤쪽 지점을 버린다. */
    const val MAX_CHARS = 18

    private val GENERIC: Set<String> = setOf(
        "직진", "좌회전", "우회전", "유턴", "출발", "출발지", "도착", "도착지", "목적지", "경유지",
        "경로", "도로", "교차로", "사거리", "삼거리", "진행", "안내", "진입", "진출", "분기", "합류",
        "계속", "직진입니다", "좌회전입니다", "우회전입니다", "유턴입니다", "고속도로", "일반도로",
        "좌회전 후 직진", "우회전 후 직진", "직진 후 좌회전", "직진 후 우회전"
    )

    private fun clean(raw: String?): String =
        raw?.trim()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()

    /** v0.83 (VIAPOINTS-LEN-01): 경유 지점 이름 최대 길이 — 기존 14자 → 28자 */
    const val MAX_NAME_CHARS = 28

    private fun isGeneric(name: String): Boolean {
        if (name in GENERIC) return true
        // 안내 문장처럼 긴 글은 지점 이름이 아니다.
        // v0.83 (VIAPOINTS-LEN-01): 14자 제한 완화 — 28자까지 허용(긴 건물명·기관명이 빠지지 않게)
        if (name.length > MAX_NAME_CHARS) return true
        if (name.length < 2) return true
        // 숫자·기호만 있으면 지점 이름이 아니다.
        if (name.none { it.isLetter() }) return true
        return false
    }

    private fun keyOf(name: String): String = name.replace(" ", "").lowercase()

    /**
     * 후보를 정리한다 — 거리 범위 밖·빈 이름·일반 단어 제거, 가까운 순 정렬, 중복 제거, 최대 [MAX_ITEMS] 곳.
     */
    fun sanitize(candidates: List<IntermediatePoint>): List<IntermediatePoint> {
        val seen = HashSet<String>()
        val out = ArrayList<IntermediatePoint>(MAX_ITEMS)
        for (p in candidates.sortedBy { it.distM }) {
            if (p.distM < 0 || p.distM > MAX_DIST_M) continue
            val name = clean(p.name)
            if (name.isEmpty() || isGeneric(name)) continue
            if (!seen.add(keyOf(name))) continue
            out.add(IntermediatePoint(name, p.distM))
            if (out.size >= MAX_ITEMS) break
        }
        return out
    }

    /** 정리된 지점들을 `가정교차로 · 계산역` 한 줄로 — 없으면 빈 문자열. 글자 수 상한을 넘으면 뒤에서 버린다. */
    fun label(points: List<IntermediatePoint>): String {
        val cleaned = sanitize(points)
        if (cleaned.isEmpty()) return ""
        val out = ArrayList<String>(cleaned.size)
        for (p in cleaned) {
            val candidate = out + p.name
            if (candidate.joinToString(SEPARATOR).length > MAX_CHARS && out.isNotEmpty()) break
            out.add(p.name)
        }
        return out.joinToString(SEPARATOR)
    }

    /** 이미 정리된 이름 목록으로 한 줄 — [label] 과 같은 규칙. */
    fun labelFromNames(names: List<String>): String =
        label(names.mapIndexed { i, n -> IntermediatePoint(n, i) })
}
