package com.rokid.hud.shared.guide

import java.util.Locale

/**
 * v0.69 (3·5): **하단 3분할 중앙 안내 화살표 방향 정책** — 순수 함수.
 *
 *  - 한글 안내가 `대각선`(비스듬한 좌/우)인데 방향 표기가 비어 있거나 `straight` 면
 *    안내 문장에서 `slight_left`/`slight_right` 를 읽어 대각선 화살표로 그린다.
 *  - 안내 방향 표기에 좌/우가 분명히 있으면(좌회전·우회전·대각선·급회전) **그 좌/우를 절대 뒤집지 않는다**.
 *    v6.8 은 경로 기하 각도(`turnExitHeadingDeg - displayBearingDeg`)를 우선해 좌/우를 뒤집거나
 *    대각선(|각도| < 25°)을 직진으로 덮어쓰는 오판이 있었다.
 *  - 방향 표기가 `straight`/알 수 없음일 때만 기하 각도로 좌/우를 보완한다.
 *  - 회전교차로·유턴·도착·출발은 기하로 덮지 않는다.
 */
object CenterManeuverPolicy {

    /** 방향 표기 문자열을 키로 정규화한다(안경 `HudView.maneuverKey` 와 같은 규칙).
     *  v0.70 (화살표-17): `-`·공백을 밑줄로 정규화해 `u-turn`/`keep left` 도 같은 키로 읽는다.
     *  v0.70 (LA-06): `merge`/`fork`/`ramp`/`exit` 는 직진이 아니라 별도 키로 둬 게이트 밖에서 기하로
     *  좌/우 화살표가 되지 않게 한다. */
    fun key(maneuver: String?): String {
        val m = maneuver?.trim()?.lowercase(Locale.US).orEmpty()
            .replace('-', '_').replace(' ', '_')
        if (m.isEmpty()) return "straight"
        return when {
            m.contains("arrive") -> "arrive"
            m.contains("depart") || m.contains("start") -> "depart"
            m.contains("uturn") || m.contains("u_turn") || m.contains("u turn") -> "uturn"
            m.contains("roundabout") || m.contains("rotary") || m.contains("회전교차로") || m.contains("로터리") -> "roundabout"
            m.contains("sharp_left") || m.contains("sharpleft") -> "sharp_left"
            m.contains("sharp_right") || m.contains("sharpright") -> "sharp_right"
            m.contains("slight_left") || m.contains("slightleft") -> "slight_left"
            m.contains("slight_right") || m.contains("slightright") -> "slight_right"
            m.contains("keep_left") || m.contains("keepleft") -> "slight_left"
            m.contains("keep_right") || m.contains("keepright") -> "slight_right"
            m.contains("left") -> "left"
            m.contains("right") -> "right"
            m.contains("merge") -> "merge"
            m.contains("fork") -> "fork"
            m.contains("ramp") -> "ramp"
            m.contains("exit") -> "exit"
            else -> "straight"
        }
    }

    /** 게이트 밖에서 기하 각도로 좌/우를 보완해도 되는(방향 표기가 없는) 키인가. */
    fun allowsGeometric(maneuver: String?): Boolean = when (key(maneuver)) {
        "merge", "fork", "ramp", "exit" -> true
        else -> false
    }

    /** 방향 표기의 좌/우 부호 — 왼쪽 계열 −1, 오른쪽 계열 +1, 그 밖 0. */
    fun sideSign(maneuver: String?): Int = when (key(maneuver)) {
        "left", "sharp_left", "slight_left" -> -1
        "right", "sharp_right", "slight_right" -> 1
        else -> 0
    }

    /** 대각선(비스듬한 좌/우) 화살표인가. */
    fun isDiagonal(maneuver: String?): Boolean {
        val k = key(maneuver)
        return k == "slight_left" || k == "slight_right"
    }

    /**
     * v0.69 (3): 안내 문장에 `대각선` 이 있고 방향 표기가 비었거나 `straight` 면 안내 문장에서
     * 대각선 좌/우를 읽는다. `왼쪽 대각선 방향` → `slight_left`, `오른쪽 대각선 방향` → `slight_right`.
     * 그 밖에는 원래 방향 표기를 그대로 돌려준다.
     */
    fun inferFromInstruction(maneuver: String?, instruction: String?): String {
        val base = maneuver?.trim().orEmpty()
        val k = key(base)
        if (base.isNotBlank() && k != "straight") return base
        val text = instruction.orEmpty()
        if (text.isBlank() || !text.contains("대각선")) return base
        val left = text.contains("왼쪽") || text.contains("좌측") || text.contains("좌대각선") || text.contains("↖")
        val right = text.contains("오른쪽") || text.contains("우측") || text.contains("우대각선") || text.contains("↗")
        return when {
            left && !right -> "slight_left"
            right && !left -> "slight_right"
            else -> base
        }
    }

    /**
     * v0.69 (3·5): 탄력 게이트를 통과한 방향 표기([maneuver])와 기하 각도([geometricDeltaDeg],
     * 진행 방위 기준 진출 방위 차이 — 왼쪽 < 0, 오른쪽 > 0)로 중앙 화살표 방향을 최종 결정한다.
     *
     *  - 안내 방향 표기에 좌/우가 있으면 **그 부호를 그대로 유지**한다(대각선도 대각선 그대로).
     *    기하 각도는 쓰지 않는다 — 좌우 뒤집힘·대각선→직진 덮어쓰기 금지.
     *  - 방향 표기가 `straight`/알 수 없을 때만 기하 각도로 좌/우를 보완한다.
     */
    fun resolveCenter(maneuver: String?, geometricDeltaDeg: Double?): String {
        val base = maneuver?.trim().orEmpty()
        if (base.isEmpty()) return base
        val k = key(base)
        if (k == "roundabout" || k == "uturn" || k == "arrive" || k == "depart") return base
        if (sideSign(base) != 0) return base
        // v0.70 (화살표-09): 명시적 "직진" 안내는 기하 보완 대상이 아니다 — 문구는 "직진", 화살표만 ↱/↰ 금지.
        //   기하 보완은 방향 표기가 없는 분기(merge/fork/ramp/exit)와 빈 표기에만 허용한다.
        if (!allowsGeometric(base)) return base
        val d = geometricDeltaDeg
        if (d == null || !d.isFinite()) return "straight"
        return when {
            d > GEOMETRIC_MIN_DEG && d < GEOMETRIC_MAX_DEG -> "right"
            d < -GEOMETRIC_MIN_DEG && d > -GEOMETRIC_MAX_DEG -> "left"
            else -> "straight"
        }
    }

    /**
     * v0.71 (HUD-01): **원본 길안내(스텝 maneuver·instruction = 음성안내·하단 안내와 같은 SSOT)에 맞춘 중앙 화살표 보정**.
     *
     * 사용자 제보: *"음성안내는 직진인데 화면 하단 3분할 중앙 화면에 우회전 화살표가 뜨는 등 안 맞는 오류 —
     * 화면 하단 오른쪽 안내 길안내에 맞게 수정"*. 상태 메시지의 [stateManeuver] 가 직전 회전을 물고 있는 등으로
     * 원본 안내와 어긋나도, **원본이 직진이면 중앙 화살표도 직진**으로 두고, 원본이 좌/우인데 중앙이 반대 좌/우면
     * 원본 방향으로 돌린다. 원본이 회전교차로·유턴·분기(기하 보완 대상)면 중앙 계산값을 그대로 쓴다.
     */
    fun alignWithGuidance(centerManeuver: String, stepManeuver: String?, stepInstruction: String?): String {
        val orig = inferFromInstruction(stepManeuver, stepInstruction)
        val origKey = key(orig)
        if (origKey == "straight") return "straight"
        val origSide = sideSign(origKey)
        if (origSide == 0) return centerManeuver
        val centerSide = sideSign(centerManeuver)
        if (centerSide != origSide) {
            // 반대 좌/우 또는 직진/기타로 어긋남 → 원본 방향(대각선이면 대각선)으로
            return when {
                origKey == "slight_left" -> "slight_left"
                origKey == "slight_right" -> "slight_right"
                origKey == "sharp_left" -> "left"
                origKey == "sharp_right" -> "right"
                origSide < 0 -> "left"
                else -> "right"
            }
        }
        return centerManeuver
    }

    /**
     * v0.72 (V072-MANEUVER): **우측 미니맵 경로선(기하)과 중앙 안내 화살표 일치** — 실주행 제보
     * `"하단 화면 3분할씩 우측지도 방향에 따라서 정중앙 안내하도록 할 것"` 반영.
     *
     * 우측 미니맵이 그리는 경로선이 다음 회전 지점에서 거의 직진([TurnBendPolicy.NEAR_STRAIGHT_DEG] 이하)이면
     * 중앙 화살표도 직진으로 내린다. **좌/우를 뒤집지는 않는다** — 기하가 반대 방향이어도 기존 안내를 유지한다
     * (v6.8 에서 기하 우선이 좌/우 반전·대각선→직진 오판을 만들었던 회귀를 반복하지 않는다).
     */
    fun alignWithMapGeometry(maneuver: String, bendDeltaDeg: Double?, thresholdDeg: Double = 20.0): String {
        if (bendDeltaDeg == null || !bendDeltaDeg.isFinite()) return maneuver
        val k = key(maneuver)
        if (k == "arrive" || k == "depart" || k == "straight" || k == "roundabout" || k == "uturn") return maneuver
        if (kotlin.math.abs(bendDeltaDeg) <= thresholdDeg) return "straight"
        return maneuver
    }

    /** 기하 각도로 좌/우를 판정하는 최소 도(°) — 이보다 작으면 직진으로 둔다. */
    const val GEOMETRIC_MIN_DEG = 25.0
    /** 기하 각도로 좌/우를 판정하는 최대 도(°) — 이보다 크면(거의 U턴) 방향 표기를 따른다. */
    const val GEOMETRIC_MAX_DEG = 160.0
}
