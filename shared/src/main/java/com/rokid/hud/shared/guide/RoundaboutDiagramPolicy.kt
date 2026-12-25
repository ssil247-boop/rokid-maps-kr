package com.rokid.hud.shared.guide

/**
 * v0.78 (v0.78-ROUNDABOUT-DIAGRAM-01): **회전교차로 출구 번호 도식** — 순수 계산(안경 HUD·JVM 테스트 공용).
 *
 * [RoundaboutPolicy.exitNumber] 로 이미 `2번째 출구` 를 파싱하지만 지금까지는 음성에만 썼다.
 * 이제 안경 HUD 가 **링 + 출구 번호 1..N + 내 출구까지 밝은 호** 를 그리는 데 쓰는 기하 계산이다.
 * 출구 번호를 모르면(`<= 0`) 도식을 그리지 않는다 — 번호를 지어내지 않는다.
 */
object RoundaboutDiagramPolicy {

    /** 도식에 그릴 출구 수 — 목표 출구가 1~2여도 최소 3개(지나가는 출구가 있어야 회전교차로답게 보임). */
    fun exitCount(exitNumber: Int): Int = when {
        exitNumber <= 0 -> 0
        else -> exitNumber.coerceAtLeast(3).coerceAtMost(6)
    }

    /**
     * 출구 i(1부터)의 화면 각도(도, 0=3시 방향, 시계 방향 증가).
     * 진입은 아래(6시 = 90°), 우리나라 회전교차로는 **반시계** 진행이므로 출구 1 은 오른쪽(0°),
     * 출구가 늘수록 화면 위쪽 12시 → 왼쪽 9시 쪽으로 돈다.
     */
    fun exitAngleDeg(index: Int, count: Int): Float {
        val n = count.coerceAtLeast(1)
        val k = (index - 1).coerceIn(0, n - 1)
        val step = 360f / n
        return -(k * step)
    }

    /** 진입(90°)에서 목표 출구까지 반시계로 도는 호의 스윕(도). drawArc 에 넘기는 값은 음수 방향(반시계). */
    fun routeSweepDeg(exitNumber: Int, count: Int): Float {
        if (exitNumber <= 0 || count <= 0) return 0f
        val n = count.coerceAtLeast(1)
        val target = exitNumber.coerceIn(1, n)
        val targetAngle = exitAngleDeg(target, n)
        // 90° → targetAngle 까지 반시계(각도 감소)로 돈다. targetAngle 이 -270 이면 스윕 -360.
        val raw = 90f - targetAngle
        return if (raw < 0f) 90f + (360f - (-(targetAngle % 360f) + 360f) % 360f) else raw
    }

    /** 출구 번호 라벨 — `3번째 출구`. 번호를 모르면 빈 문자열. */
    fun label(exitNumber: Int): String = if (exitNumber <= 0) "" else "${exitNumber}번째 출구"

    /** 출구 번호 i 가 내 출구인가. */
    fun isTarget(index: Int, exitNumber: Int): Boolean = exitNumber > 0 && index == exitNumber
}
