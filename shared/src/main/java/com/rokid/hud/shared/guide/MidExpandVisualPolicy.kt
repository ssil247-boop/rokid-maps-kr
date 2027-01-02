package com.rokid.hud.shared.guide

/**
 * v1.01 — **중앙 확장 도식 라벨·요약 카드·순서 배지 정책**(순수 Kotlin, SSOT).
 *
 *  - #4 `v1.01-HWY-EXIT-CONNECTED-FORK-01`: IC 분기 배지는 `부평IC 480m · 계양 ↗` — **거리 숫자를 크게** 강조.
 *    중앙 확장 중에는 하단 우측의 중복 대형 거리·표지판 카드를 숨기고 **간결한 2줄 요약 카드**만 남긴다.
 *  - #5 `v1.01-EXIT-CHAIN-SMOOTH-SCURVE-01`: `① 우측 출구` / `② 좌회전` 순서 배지 — 겹침 0px.
 *  - #2/#3: 지하차도 옆길 요약(`↗ 우측 옆길 유지` / 지하차도 이름).
 *
 * 실데이터(출구명·거리·방면명·시설 이름)가 없으면 지어내지 않고 빈 문자열/생략한다.
 */
object MidExpandVisualPolicy {

    /** 중앙 확장 라벨 박스(기존 drawMidExpandLabel) 높이·중심 오프셋과 동일 */
    const val LABEL_BOX_H = ConfusingRoadExpandPolicy.LABEL_BOX_HEIGHT

    /** 라벨 안 거리 숫자 강조 배율(기본 15.5px 대비) */
    const val DIST_TEXT_SCALE = 1.34f

    /** IC 분기 배지 구성 요소 — kind: name · dist · area */
    data class Part(val kind: String, val text: String)

    /**
     * IC/JC 분기 중앙 배지 — `부평IC` + `480m`(큰 글자) + `· 계양` + 방향 화살표(↗/↖).
     * 아는 값만 넣는다. 모두 없으면 빈 목록.
     */
    fun icForkSign(exitName: String, distM: Int, areaName: String, side: Int): List<Part> {
        val out = ArrayList<Part>(4)
        val n = exitName.trim()
        if (n.isNotEmpty()) out.add(Part("name", n))
        val d = ConfusingRoadExpandPolicy.distanceLabel(distM)
        if (d.isNotEmpty()) out.add(Part("dist", d))
        val a = areaName.trim()
        if (a.isNotEmpty()) out.add(Part("area", a))
        if (out.isNotEmpty()) out.add(Part("arrow", if (side < 0) "↖" else "↗"))
        return out
    }

    /** 배지 전체 문구(테스트·접근성용) — `부평IC 480m · 계양 ↗` */
    fun icForkLabel(exitName: String, distM: Int, areaName: String, side: Int): String {
        val parts = icForkSign(exitName, distM, areaName, side)
        if (parts.isEmpty()) return ""
        val arrow = parts.last().text
        val head = parts.dropLast(1).filter { it.kind == "name" || it.kind == "dist" }.joinToString(" ") { it.text }
        val area = parts.firstOrNull { it.kind == "area" }?.text.orEmpty()
        val body = when {
            head.isNotEmpty() && area.isNotEmpty() -> "$head · $area"
            head.isNotEmpty() -> head
            else -> area
        }
        return "$body $arrow".trim()
    }

    /** `① 우측 출구` / `① 좌측 출구` */
    fun firstBadge(exitSide: Int): String = if (exitSide < 0) "① 좌측 출구" else "① 우측 출구"

    /** `② 좌회전` / `② 우회전` (다음 회전 방향을 모르면 빈 문자열) */
    fun secondBadge(turnSide: Int): String = when {
        turnSide < 0 -> "② 좌회전"
        turnSide > 0 -> "② 우회전"
        else -> ""
    }

    /**
     * 중앙 확장 중 하단 우측(안내 칸) **간결한 2줄 요약 카드** 문구.
     *  - IC 분기: `OUT · 부평IC` / `계양 방향 진출`
     *  - 지하차도 옆길: `↗ 우측 옆길 유지` / `계양지하차도`
     *  - 출구→연속 회전: `① 우측 출구` / `② 좌회전`
     *  - 고가 아래길: `↑ 아래길 유지` / 이름
     *  - 터널·톨게이트: 이름 / 거리
     */
    fun summaryLines(e: ConfusingRoadExpandPolicy.Expand, areaName: String = ""): List<String> {
        val d = ConfusingRoadExpandPolicy.distanceLabel(e.distM)
        val nm = e.name.trim()
        val area = areaName.trim()
        return when (e.kind) {
            ConfusingRoadExpandPolicy.KIND_IC_FORK -> {
                val l1 = "OUT · " + (e.exitName.trim().ifBlank { "출구" })
                val l2 = if (area.isNotEmpty()) "$area 방향 진출" else "출구 방향 진출"
                listOf(l1, l2)
            }
            ConfusingRoadExpandPolicy.KIND_UNDERPASS_SIDE -> {
                val l1 = if (e.side < 0) "↖ 좌측 옆길 유지" else "↗ 우측 옆길 유지"
                if (nm.isNotEmpty()) listOf(l1, nm) else listOf(l1)
            }
            ConfusingRoadExpandPolicy.KIND_OVERPASS_BELOW -> {
                if (nm.isNotEmpty()) listOf("↑ 아래길 유지", nm) else listOf("↑ 아래길 유지")
            }
            ConfusingRoadExpandPolicy.KIND_EXIT_CHAIN -> {
                val l1 = firstBadge(e.side)
                val l2 = secondBadge(e.turnSide)
                if (l2.isNotEmpty()) listOf(l1, l2) else listOf(l1)
            }
            ConfusingRoadExpandPolicy.KIND_TOLLGATE -> {
                val l1 = nm.ifBlank { "영업소" }
                if (d.isNotEmpty()) listOf(l1, d) else listOf(l1)
            }
            ConfusingRoadExpandPolicy.KIND_TUNNEL -> {
                val l1 = nm.ifBlank { "터널 진입" }
                if (d.isNotEmpty()) listOf(l1, d) else listOf(l1)
            }
            else -> emptyList()
        }
    }

    // ── 순서 배지(①·②) 레이아웃 — 겹침 0px 보장 ────────────────────────────

    const val BADGE_H = 17f
    const val BADGE_TEXT_SIZE = 12.5f
    const val BADGE_CHAR_W = 7.5f
    const val BADGE_PAD_X = 7f

    fun badgeWidthPx(text: String): Float = BADGE_CHAR_W * text.length + BADGE_PAD_X * 2f

    /**
     * 중앙 확장 레이어(`top..bottom`) 안 순서 배지 2개의 사각형.
     *  - ① 은 아래쪽, ② 는 그 위(행간 3px).
     *  - 출구가 오른쪽이면 배지도 오른쪽 정렬, 왼쪽이면 왼쪽 정렬(도식과 같은 쪽).
     *  - 라벨 박스(하단 top + 27)보다 항상 아래, 레이어 아래쪽 끝(bottom) 안에 머문다.
     */
    fun badgeRects(w: Float, top: Float, bottom: Float, exitSide: Int, b1: String, b2: String): List<FloatArray> {
        val out = ArrayList<FloatArray>(2)
        val w1 = badgeWidthPx(b1)
        val rightSide = exitSide >= 0
        val y1 = (bottom - BADGE_H - 2f).coerceAtLeast(top + LABEL_BOX_H + 4f)
        out.add(floatArrayOf(if (rightSide) w - 4f - w1 else 4f, y1, if (rightSide) w - 4f else 4f + w1, y1 + BADGE_H))
        if (b2.isNotEmpty()) {
            val w2 = badgeWidthPx(b2)
            val y2 = (y1 - BADGE_H - 3f).coerceAtLeast(top + LABEL_BOX_H + 3f)
            out.add(floatArrayOf(if (rightSide) w - 4f - w2 else 4f, y2, if (rightSide) w - 4f else 4f + w2, y2 + BADGE_H))
        }
        return out
    }
}
