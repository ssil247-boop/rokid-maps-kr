package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.StateMessage

/**
 * v5.8 (6): **안경 원터치 + 음성 AR 방향 수정** — 주행 중 안경테를 한 번 터치하고
 * `"좌회전 방향으로 바꿔"` · `"우회전으로 수정"` · `"직진으로 정정"` 처럼 말하면
 * AR 화살표 표시 방향을 즉시 그 방향으로 보정한다.
 *
 * - 수정값은 [TTL_MS] 120초 동안 또는 다음 안내 스텝으로 넘어갈 때까지 유지된다(자동 해제).
 * - 차량 AR(`driveArMode`)과 3분할 중앙 안내 방향(`stateManeuver`)을 같은 방향으로 맞추고,
 *   안경에는 `arDirectionOverride`(프로토콜 `arDir`)로 보내 교차로 임박 거리와 무관하게 즉시 그린다.
 * - 순수 Kotlin(안드로이드 비의존)이라 JVM 단위 테스트로 검증한다.
 */
object ArDirectionCorrection {

    /** 수정값 자동 만료 시간(ms) */
    const val TTL_MS = 120_000L

    const val LEFT = "left"
    const val RIGHT = "right"
    const val STRAIGHT = "straight"

    /** 원시 값(영문/한글)을 `left`|`right`|`straight` 로 정규화한다. 유턴은 좌회전(좌측 차로)으로 본다. */
    fun normalize(raw: String): String {
        val t = raw.trim().lowercase()
        return when {
            t == LEFT || t == "좌회전" || t == "좌측" || t == "왼쪽" -> LEFT
            t == RIGHT || t == "우회전" || t == "우측" || t == "오른쪽" -> RIGHT
            t == STRAIGHT || t == "직진" || t == "직선" -> STRAIGHT
            t == "uturn" || t == "유턴" -> LEFT
            else -> ""
        }
    }

    /** 3분할 중앙·AR 방향 통일에 쓰는 maneuver 키 */
    fun maneuverKey(raw: String): String = when (normalize(raw)) {
        LEFT -> "left"
        RIGHT -> "right"
        STRAIGHT -> "straight"
        else -> ""
    }

    /** 안경 StateMessage.driveArMode 값 */
    fun driveArMode(raw: String): String = when (normalize(raw)) {
        LEFT -> DriveArArrowPolicy.MODE_TURN_LEFT
        RIGHT -> DriveArArrowPolicy.MODE_TURN_RIGHT
        STRAIGHT -> DriveArArrowPolicy.MODE_STRAIGHT
        else -> ""
    }

    /** 차선변경 방향(-1 왼쪽 · 0 없음 · +1 오른쪽) */
    fun laneDir(raw: String): Int = when (normalize(raw)) {
        LEFT -> -1
        RIGHT -> 1
        else -> 0
    }

    fun label(raw: String): String = when (normalize(raw)) {
        LEFT -> "좌회전"
        RIGHT -> "우회전"
        STRAIGHT -> "직진"
        else -> ""
    }

    /** 수정값이 아직 유효한가 — 빈 값 아님 · [TTL_MS] 이내 · 같은 안내 스텝. */
    fun isActive(
        override: String,
        setAtMs: Long,
        nowMs: Long,
        setStepKey: String,
        currentStepKey: String,
        ttlMs: Long = TTL_MS
    ): Boolean {
        if (normalize(override).isEmpty()) return false
        if (setAtMs <= 0L) return false
        val age = nowMs - setAtMs
        if (age < 0L || age > ttlMs) return false
        if (setStepKey.isNotEmpty() && currentStepKey.isNotEmpty() && setStepKey != currentStepKey) return false
        return true
    }

    /** 안경으로 보낼 StateMessage 에 수정 방향을 덮어씌운다(차량 안내일 때만). */
    fun apply(msg: StateMessage, override: String): StateMessage {
        val key = maneuverKey(override)
        val mode = driveArMode(override)
        if (key.isEmpty() || mode.isEmpty()) return msg
        val driving = msg.travelMode.isBlank() || msg.travelMode == TravelMode.DRIVING.key
        if (!driving) return msg
        return msg.copy(
            stateManeuver = key,
            driveArActive = true,
            driveArMode = mode,
            driveArLaneDir = laneDir(override),
            driveArRelativeBearing = 0f,
            arDirectionOverride = normalize(override)
        )
    }
}
