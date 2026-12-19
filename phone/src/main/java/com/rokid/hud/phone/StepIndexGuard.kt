package com.rokid.hud.phone

/**
 * v5.1: **스텝 인덱스 안전 정책** — 길안내 시작 직후 경로를 계산하는 동안 `isNavigating=true` 이지만
 * `steps` 가 아직 비어 있는 구간이 있다. 이때 `currentStepIndex.coerceIn(0, steps.size - 1)` 은
 * `coerceIn(0, -1)` 이 되어 `IllegalArgumentException("Cannot coerce value to an empty range")` 로 앱이 즉사한다.
 *
 * 그래서 인덱스를 가두기 전에 **스텝 수를 먼저 확인**한다(비었으면 null).
 * 안드로이드에 의존하지 않는 순수 계산이라 JVM 단위 테스트(`V51CrashFixTest`)로 검증한다.
 */
object StepIndexGuard {

    /** 스텝 목록이 비어 있으면 null, 아니면 [currentIndex] 를 0..[stepCount]-1 로 가둔 인덱스. */
    fun indexOrNull(currentIndex: Int, stepCount: Int): Int? =
        if (stepCount <= 0) null else currentIndex.coerceIn(0, stepCount - 1)

    /** 다음 스텝 인덱스(마지막이면 그대로) — 스텝이 없으면 null. */
    fun nextIndexOrNull(currentIndex: Int, stepCount: Int): Int? {
        val idx = indexOrNull(currentIndex, stepCount) ?: return null
        return if (idx < stepCount - 1) idx + 1 else idx
    }
}
