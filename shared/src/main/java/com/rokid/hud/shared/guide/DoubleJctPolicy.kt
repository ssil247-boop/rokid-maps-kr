package com.rokid.hud.shared.guide

/**
 * v0.78 (v0.78-DOUBLE-JCT-DIAGRAM-01): **고속도로 2연속 분기(JCT/IC) 도식 상태** — 순수 계산(공용).
 *
 * [NextTurnPreviewPolicy] 가 400m 안의 연속 분기를 찾았을 때, 안경이 한 그림 안에
 * "지금 진출(1단계) → 이어서 N m 뒤 다음 분기(2단계)" 를 함께 그릴 수 있도록 방향·거리·출구 번호를 담는다.
 * 출구 번호·이름은 실제 안내문에서만 파싱하며 없으면 빈 문자열(지어내지 않는다).
 */
data class DoubleJct(
    /** 지금 진출 방향 — `left` | `right` */
    val firstSide: String,
    /** 이어지는 분기 방향 — `left` | `right` */
    val secondSide: String,
    /** 지금 진출 지점에서 다음 분기까지 거리(m) */
    val gapM: Int,
    /** 지금 진출 지점까지 남은 거리(m) — 모르면 -1 */
    val firstDistM: Int = -1,
    /** 지금 진출 출구 라벨 (예: `42번 출구` · `서인천IC`) — 모르면 빈 문자열 */
    val firstLabel: String = "",
    /** 다음 분기 출구 라벨 — 모르면 빈 문자열 */
    val secondLabel: String = ""
)

object DoubleJctPolicy {

    /** 2연속 분기 도식을 띄우는 최대 간격(m) — NextTurnPreviewPolicy.MAX_GAP_M 과 같은 값. */
    const val MAX_GAP_M = 400.0
    const val MIN_GAP_M = 5.0

    /** 거리 글자 반올림 — NextTurnPreviewPolicy.roundMeters 와 같은 규칙(20m 미만 1m, 이상 10m). */
    private fun roundMeters(m: Double): Int {
        if (!m.isFinite() || m < 0.0) return 0
        return if (m < 20.0) kotlin.math.round(m).toInt().coerceAtLeast(0)
        else (kotlin.math.round(m / 10.0).toInt() * 10).coerceAtLeast(0)
    }

    private val EXIT_NUM = Regex("(\\d{1,3})\\s*번\\s*출구|출구\\s*(\\d{1,3})")
    private val IC_NAME = Regex("([가-힣A-Za-z]{1,10}(?:\\s?[가-힣A-Za-z]{1,6})?)\\s*(IC|JC|TG|톨게이트)")

    /**
     * v0.82 (DOUBLE-JCT-EXIT-LABEL-REGEX-01): IC/JC/TG 이름 앞에 붙은 불용어 —
     * `"약 300m 앞 서인천IC"` → `서인천IC`, `"우회전 후 용인JC"` → `용인JC`.
     * 정규식 캡처가 앞말(`앞 서인천`·`후 용인`)을 함께 삼키던 오류를 토큰 경계로 걷어낸다.
     */
    private val HEAD_STOP_TOKENS = setOf(
        "약", "앞", "후", "뒤", "지난", "다음", "우회전", "좌회전", "직진", "진출", "진입",
        "출구", "입구", "방면", "방향", "쪽", "에서", "까지", "고속도로", "도로"
    )

    /** 고속도로·자동차전용도로 문맥인가 — 도로 등급·고속도로 안내·도로명으로만 판정한다. */
    fun isHighwayContext(roadClass: String?, roadName: String?, highwayGuide: String?, highwayGuideKind: String?): Boolean {
        val rc = roadClass?.trim()?.lowercase().orEmpty()
        if (rc == "highway" || rc == "expressway") return true
        val name = roadName?.trim().orEmpty()
        if (name.contains("고속도로") || name.endsWith("고속")) return true
        if (!highwayGuide.isNullOrBlank() || !highwayGuideKind.isNullOrBlank()) return true
        return false
    }

    /** 안내문에서 출구 번호·IC 이름을 뽑는다. 없으면 빈 문자열. */
    fun exitLabel(instruction: String?): String {
        val t = instruction?.trim().orEmpty()
        if (t.isEmpty()) return ""
        EXIT_NUM.find(t)?.let { m ->
            val n = m.groupValues[1].ifBlank { m.groupValues[2] }.toIntOrNull()
            if (n != null && n in 1..999) return "${n}번 출구"
        }
        IC_NAME.find(t)?.let { m ->
            val head = cleanExitHead(m.groupValues[1])
            if (head.isNotEmpty()) return "${head}${m.groupValues[2]}"
        }
        return ""
    }

    /** v0.82 (#21): 캡처된 앞말에서 불용어·숫자 토큰을 걷어내고 실제 IC/JC/TG 이름만 남긴다. */
    private fun cleanExitHead(rawHead: String): String {
        val tokens = rawHead.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        for (t in tokens.asReversed()) {
            if (t in HEAD_STOP_TOKENS) continue
            if (t.all { it.isDigit() }) continue
            return t
        }
        return ""
    }

    /**
     * maneuver 문자열 → `left` | `right` (알 수 없으면 straight 로 두지 않고 빈 문자열).
     * v0.89 (#6 FORK-SIDE-FROM-INSTRUCTION-01): TMAP/네이버 고속 진출입·분기의 `ramp`/`fork`/`exit`/`merge` 는
     * 좌우를 maneuver 에 싣지 않으므로 **안내문**(`오른쪽 고속도로 출구`·`왼쪽 …`)에서 좌우를 판독한다.
     */
    fun sideOf(maneuver: String?, instruction: String? = null): String {
        val m = maneuver?.trim()?.lowercase().orEmpty()
        when {
            m.contains("left") || m.contains("좌회전") || m.contains("좌측") -> return "left"
            m.contains("right") || m.contains("우회전") || m.contains("우측") -> return "right"
        }
        val forkLike = m.contains("ramp") || m.contains("fork") || m.contains("exit") || m.contains("merge") || m.isEmpty()
        if (!forkLike) return ""
        return sideFromText(instruction)
    }

    /** 안내문의 좌/우 표현 판독 — `왼쪽/좌측` → left, `오른쪽/우측` → right. 둘 다 있으면 먼저 나온 쪽. */
    fun sideFromText(instruction: String?): String {
        val t = instruction?.trim().orEmpty()
        if (t.isEmpty()) return ""
        val l = listOf("왼쪽", "좌측", "left").map { t.indexOf(it, ignoreCase = true) }.filter { it >= 0 }.minOrNull()
        val r = listOf("오른쪽", "우측", "right").map { t.indexOf(it, ignoreCase = true) }.filter { it >= 0 }.minOrNull()
        return when {
            l != null && (r == null || l < r) -> "left"
            r != null -> "right"
            else -> ""
        }
    }

    /**
     * 2연속 분기 상태를 만든다. 조건을 하나라도 못 채우면 null.
     *  - [highway] 고속도로·자동차전용도로 문맥
     *  - [secondManeuver] 400m 안의 이어지는 회전·분기 방향
     *  - [gapM] 두 분기 사이 간격(> MIN_GAP, ≤ MAX_GAP)
     */
    fun build(
        highway: Boolean,
        firstManeuver: String?,
        firstDistM: Double,
        firstInstruction: String?,
        secondManeuver: String?,
        secondInstruction: String?,
        gapM: Double
    ): DoubleJct? {
        if (!highway) return null
        if (!gapM.isFinite() || gapM < MIN_GAP_M || gapM > MAX_GAP_M) return null
        val m2 = secondManeuver?.trim().orEmpty()
        if (m2.isEmpty()) return null
        val first = sideOf(firstManeuver, firstInstruction)
        val second = sideOf(m2, secondInstruction)
        // 직진 분기는 좌우 어느 쪽도 아니므로 도식 대상이 아니다.
        if (first.isEmpty() || second.isEmpty()) return null
        return DoubleJct(
            firstSide = first,
            secondSide = second,
            gapM = roundMeters(gapM),
            firstDistM = if (firstDistM.isFinite() && firstDistM >= 0.0) roundMeters(firstDistM) else -1,
            firstLabel = exitLabel(firstInstruction),
            secondLabel = exitLabel(secondInstruction)
        )
    }

    /** 안경 전송용 직렬화 — `R|L|180|350|42번 출구|43번 출구`. 없으면 빈 문자열. */
    fun encode(j: DoubleJct?): String {
        if (j == null) return ""
        val a = if (j.firstSide == "left") "L" else "R"
        val b = if (j.secondSide == "left") "L" else "R"
        return listOf(a, b, j.gapM.toString(), j.firstDistM.toString(), clean(j.firstLabel), clean(j.secondLabel)).joinToString("|")
    }

    private fun clean(s: String): String = s.replace("|", "/").replace(";", " ").trim()

    fun decode(encoded: String?): DoubleJct? {
        val s = encoded?.trim().orEmpty()
        if (s.isEmpty()) return null
        val p = s.split("|")
        if (p.size < 4) return null
        val first = when (p[0].uppercase()) { "L" -> "left"; "R" -> "right"; else -> return null }
        val second = when (p[1].uppercase()) { "L" -> "left"; "R" -> "right"; else -> return null }
        val gap = p[2].toIntOrNull() ?: return null
        if (gap <= 0) return null
        val firstDist = p[3].toIntOrNull() ?: -1
        return DoubleJct(
            firstSide = first, secondSide = second, gapM = gap, firstDistM = firstDist,
            firstLabel = p.getOrNull(4).orEmpty(), secondLabel = p.getOrNull(5).orEmpty()
        )
    }

    /** 도식 거리 라벨 — `이어서 180m`. */
    fun gapLabel(j: DoubleJct): String = "이어서 ${j.gapM}m"

    /**
     * v0.82 (#15): 2연속 분기 도식 **위쪽 줄** — 경로가 도달하는 2단계 출구 + 간격 거리.
     * 2단계 출구 이름이 있어도 `이어서 N m` 를 빠뜨리지 않는다(`43번 출구 · 이어서 180m`).
     */
    fun diagramTopLabel(j: DoubleJct): String {
        val second = j.secondLabel.trim()
        return if (second.isNotEmpty()) "$second · ${gapLabel(j)}" else gapLabel(j)
    }

    /** v0.82 (#15): 2연속 분기 도식 **아래쪽 줄** — 지금 1단계 진출(이름 → 거리 → `진출` 순 폴백). */
    fun diagramBottomLabel(j: DoubleJct): String =
        j.firstLabel.ifBlank { if (j.firstDistM >= 0) "${j.firstDistM}m" else "진출" }
}
