package com.rokid.hud.glasses

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp

/**
 * v4.0: **스무스 AR 애니메이션 엔진** — 안경 HUD 의 AR 화살표(도보·차량 중앙)를 60fps 로 부드럽게 움직인다.
 * v4.1: 속도를 한층 더 느긋하게(τ 260→340ms, 슬라이드 300→380ms), 셰브론을 5중으로 늘렸다.
 * v4.3: **더 느리고 자연스럽게** — τ 450ms(슬라이드 480ms), 펄스 주기 3.0초,
 *       셰브론 알파·크기 곡선에 부드러운 사인 Ease-In-Out 페이드 인·아웃을 적용한다.
 *
 * 사용자 요청(2026-12-18): *"기존 AR 화살표 각도가 단계별로 뚝뚝 끊가지 않도록 지수 감쇠/lerp, 60fps 루프와
 * 앞으로 흐르는 3중 셰브론 펄스 애니메이션, 회전·차선 변경 시 화살표가 스르륵 휘어지고 이동하는 시각 효과"*.
 * v4.1 사용자 요청: *"스르륵 속도 더 천천히 — 펄스 1.9~2.0초, 보간 τ 340ms(차선 슬라이드 380ms), AR 셰브론 5개"*.
 *
 * - 값(각도·가로 이동)은 시간 기반 **지수 감쇠**(`value += (target - value) * (1 - e^(-dt/τ))`)로 따라간다.
 *   프레임 간격이 달라도(60fps·30fps·드랍) 같은 속도로 수렴한다.
 * - 각도는 -180..180 의 **짧은 쪽 호**로 보간한다(359° → 1° 는 +2° 로 이동).
 * - [pulsePhase]·[chevronFlowT]·[chevronAlpha] 로 5중 셰브론이 앞으로 흐르는 펄스를 만든다.
 *
 * 안드로이드 API 에 의존하지 않는 순수 계산이라 JVM 단위 테스트로 검증한다.
 */
class ArMotionSmoother(
    /**
     * 시간 상수 τ(ms) — 작을수록 빠르게 따라간다. v4.3 값은 **450ms** —
     * 16ms(60fps) 프레임당 계수 약 0.035, 반감기 약 0.31초로 한층 더 부드럽게 스르륵 따라간다.
     * (v4.3 사용자 지시: "스르륵 속도 더 느리고 자연스럽게").
     */
    val tauMs: Float = 450f,
    /** 한 프레임에 반영하는 최대 dt(ms) — 앱이 멈췄다 돌아올 때 한 번에 튀지 않게. */
    private val maxStepMs: Long = 200L
) {
    /** 현재 평활된 값 */
    var value: Float = 0f
        private set

    /** 마지막으로 갱신한 시각(ms) — 아직 없으면 -1 */
    var lastUpdateMs: Long = -1L
        private set

    /** 값을 초기값으로 즉시 맞춘다(AR 이 꺼질 때·처음 나타날 때). */
    fun reset(v: Float = 0f) {
        value = if (v.isFinite()) v else 0f
        lastUpdateMs = -1L
    }

    /** 초기값을 주고 평활을 시작한다. */
    fun snapTo(v: Float, nowMs: Long) {
        reset(v)
        lastUpdateMs = nowMs
    }

    /**
     * 목표값을 향해 부드럽게 이동한다.
     *
     * @param target 목표값
     * @param nowMs 현재 시각(ms) — 호출부의 60fps 루프 시각
     * @param angular true 면 각도(도, ±180)의 짧은 쪽 호로 보간한다
     */
    fun update(target: Float, nowMs: Long, angular: Boolean = false): Float {
        if (!target.isFinite()) return value
        if (lastUpdateMs < 0L) {
            lastUpdateMs = nowMs
            value = target
            return value
        }
        val rawDt = nowMs - lastUpdateMs
        lastUpdateMs = nowMs
        val dt = rawDt.coerceIn(0L, maxStepMs).toFloat()
        if (dt <= 0f) return value
        val a = alpha(dt, tauMs)
        value = if (angular) lerpAngle(value, target, a) else lerp(value, target, a)
        return value
    }

    companion object {
        /** v4.3 시간 상수 기본값(ms) — 60fps 프레임당 계수 약 0.035, 반감기 약 0.31초 */
        const val DEFAULT_TAU_MS = 450f

        /** 시간 기반 지수 감쇠 계수 — dt 가 클수록 1에 가까워진다. τ≤0 이면 즉시 1. */
        fun alpha(dtMs: Float, tauMs: Float): Float {
            if (tauMs <= 0f || !tauMs.isFinite()) return 1f
            if (!dtMs.isFinite() || dtMs <= 0f) return 0f
            return (1.0 - exp(-dtMs / tauMs.toDouble())).toFloat()
        }

        /** 선형 보간. */
        fun lerp(from: Float, to: Float, alpha: Float): Float {
            val a = alpha.coerceIn(0f, 1f)
            return from + (to - from) * a
        }

        /** 각도의 짧은 쪽 호로 보간한다(-180..180). */
        fun lerpAngle(from: Float, to: Float, alpha: Float): Float {
            if (!from.isFinite()) return to
            if (!to.isFinite()) return from
            val a = alpha.coerceIn(0f, 1f)
            val delta = wrapDeg(to - from)
            return wrapDeg(from + delta * a)
        }

        /** 각도를 -180..180 으로 정규화한다. */
        fun wrapDeg(deg: Float): Float {
            if (!deg.isFinite()) return 0f
            var r = (deg + 180f) % 360f
            if (r < 0f) r += 360f
            return r - 180f
        }

        /** 0..1 주기 위상 — `nowMs` 가 `periodMs` 마다 0→1 로 반복한다. */
        fun pulsePhase(nowMs: Long, periodMs: Long): Float {
            if (periodMs <= 0L) return 0f
            val p = ((nowMs % periodMs) + periodMs) % periodMs
            return p.toFloat() / periodMs.toFloat()
        }

        /** 셰브론 [index] 의 흐름 위치 — 0(가까움·아래) → 1(멈·위). 셰브론마다 1/count 만큼 어긋나 연속으로 흐른다. */
        fun chevronFlowT(phase: Float, index: Int, count: Int = 5): Float {
            if (count <= 0) return 0f
            val p = phase + index.toFloat() / count.toFloat()
            val wrapped = ((p % 1f) + 1f) % 1f
            return wrapped
        }

        /**
         * v4.3: 0..1 구간의 부드러운 사인 Ease-In-Out (0→1) — 양 끝 기울기가 0 이다.
         */
        fun easeInOutSine(t: Float): Float {
            val v = if (t.isFinite()) t.coerceIn(0f, 1f) else 0f
            return (0.5 - 0.5 * cos(v * PI)).toFloat()
        }

        /**
         * v4.3: 셰브론 흐름 페이드 인·아웃 — 흐름 t 0(맨 앞)과 1(맨 뒤)에서 0, 가운데(0.5)에서 1.
         * 사인 Ease-In-Out 을 한 번 더 감싸 양 끝에서 훨씬 부드럽게 나타나고 사라진다.
         */
        fun easeInOutFade(t: Float): Float {
            val v = if (t.isFinite()) t.coerceIn(0f, 1f) else 0f
            val triangle = 1f - abs(2f * v - 1f) // 0 → 1 → 0
            return easeInOutSine(triangle)
        }

        /** v4.3: 셰브론 [index] 의 밝기(0..1) — 사인 Ease-In-Out 페이드 인·아웃(양 끝 0, 가운데 1). */
        fun chevronAlpha(phase: Float, index: Int, count: Int = 5): Float {
            val t = chevronFlowT(phase, index, count)
            return easeInOutFade(t)
        }

        /**
         * 좌우 휘어짐(0..1) — 회전 각도가 클수록(±60° 기준) 셰브론이 그 방향으로 휘어 보인다.
         * `yawDeg` 양수 = 오른쪽.
         */
        fun bendAmount(yawDeg: Float, maxYawDeg: Float = 60f): Float {
            if (!yawDeg.isFinite() || maxYawDeg <= 0f) return 0f
            return (yawDeg / maxYawDeg).coerceIn(-1f, 1f)
        }

        /** 두 값이 사실상 같은지(수렴 판정·테스트용). */
        fun nearlyEqual(a: Float, b: Float, eps: Float = 0.01f): Boolean =
            a.isFinite() && b.isFinite() && abs(a - b) <= eps
    }
}
