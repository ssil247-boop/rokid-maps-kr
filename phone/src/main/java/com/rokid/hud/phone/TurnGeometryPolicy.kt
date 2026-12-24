package com.rokid.hud.phone

import com.rokid.hud.shared.guide.TurnBendPolicy
import com.rokid.hud.shared.protocol.Waypoint

/**
 * v0.72 (V072-MANEUVER): **경로선 기하 기준으로 대각선(slight) 안내를 직진으로 정규화**.
 *
 * 실주행 제보(2026-12-24 19:20:53·19:23:43 봉오대로): 직진 방향인데 TMAP `turnType 18`
 * 때문에 `"2시 방향 우회전"` 문구와 대각선 화살표가 떴다. 경로선(우측 미니맵이 그리는 선)이 그 지점에서
 * 거의 직진(|꺾임| ≤ [TurnBendPolicy.NEAR_STRAIGHT_DEG])이면 대각선 안내를 `straight` 로 내리고
 * 문구 앞머리도 `"직진 — …"` 으로 바꾼다. 진짜 대각선(> 20°)이나 기하를 모르면 기존 안내를 그대로 둔다.
 */
object TurnGeometryPolicy {

    /** 대각선(slight·keep) 안내가 경로선상 거의 직진이면 직진으로 정규화한다. */
    fun normalizeSlightSteps(steps: List<NavigationStep>, waypoints: List<Waypoint>): List<NavigationStep> {
        if (steps.isEmpty() || waypoints.size < 3) return steps
        var changed = false
        val out = steps.map { s ->
            if (!TurnBendPolicy.isSlightManeuver(s.maneuver)) return@map s
            val delta = TurnBendPolicy.exitDeltaDeg(waypoints, s.locationLat, s.locationLng) ?: return@map s
            if (!TurnBendPolicy.isNearStraight(delta)) return@map s
            changed = true
            s.copy(maneuver = "straight", instruction = straightenInstruction(s.instruction))
        }
        return if (changed) out else steps
    }

    /**
     * 방향 접두 문구를 `"직진"` 으로 바꾼다.
     *  - `"2시 방향 우회전 — 봉오대로"` → `"직진 — 봉오대로"`
     *  - `"2시 방향 우회전"` → `"직진"`
     *  - 이미 `"직진"` 이 들어간 접두는 그대로 둔다.
     */
    fun straightenInstruction(instruction: String): String {
        val t = instruction.trim()
        if (t.isEmpty()) return t
        val sep = " — "
        val i = t.indexOf(sep)
        val prefix = if (i >= 0) t.substring(0, i) else t
        if (prefix.contains("직진")) return t
        val desc = if (i >= 0) t.substring(i + sep.length).trim() else ""
        return if (desc.isNotEmpty()) "직진$sep$desc" else "직진"
    }

    /** 이 스텝이 경로선상 거의 직진인가(테스트·진단용). 기하를 모르면 false. */
    fun isNearStraightAt(step: NavigationStep, waypoints: List<Waypoint>): Boolean =
        TurnBendPolicy.isNearStraight(TurnBendPolicy.exitDeltaDeg(waypoints, step.locationLat, step.locationLng))
}
