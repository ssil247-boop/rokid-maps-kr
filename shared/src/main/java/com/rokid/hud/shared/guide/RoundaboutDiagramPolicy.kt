package com.rokid.hud.shared.guide

/**
 * v0.78 (v0.78-ROUNDABOUT-DIAGRAM-01): **회전교차로 출구 번호 도식** — 순수 계산(안경 HUD·JVM 테스트 공용).
 *
 * [RoundaboutPolicy.exitNumber] 로 이미 `2번째 출구` 를 파싱하지만 지금까지는 음성에만 썼다.
 * 이제 안경 HUD 가 **링 + 출구 번호 1..N + 내 출구까지 밝은 호** 를 그리는 데 쓰는 기하 계산이다.
 * 출구 번호를 모르면(`<= 0`) 도식을 그리지 않는다 — 번호를 지어내지 않는다.
 *
 * v0.82 (ROUNDABOUT-EXIT-ANGLE-FIX-01):
 *  - 진입점(아래 6시 = 90°)을 출구 자리에서 **비워 둔다** — 출구 각도를 `step = 360 / (count + 1)` 간격으로
 *    나눠, 4지 4번째 출구가 진입 화살표 자리(-270° ≡ 90°)와 겹치던 오류를 없앴다.
 *  - 5·6지에서 호 스윕이 360°를 넘던 것(378°/390°)도 `count * step < 360°` 라 한 바퀴를 넘지 않는다.
 *  - 출구 번호 7~20 강조 누락 — [exitCount] 상한을 6 → 20 으로 올려 `isTarget` 이 모든 번호에서 동작한다.
 */
object RoundaboutDiagramPolicy {

    /** 그릴 수 있는 출구 수 상한 — `RoundaboutPolicy.exitNumber` 가 읽는 1~20 과 같은 범위. */
    const val MAX_EXITS = 20

    /** 도식에 그릴 출구 수 — 목표 출구가 1~2여도 최소 3개(지나가는 출구가 있어야 회전교차로답게 보임). */
    fun exitCount(exitNumber: Int): Int = when {
        exitNumber <= 0 -> 0
        else -> exitNumber.coerceAtLeast(3).coerceAtMost(MAX_EXITS)
    }

    /** 출구 사이 각도 간격(도) — 진입점 자리를 비우기 위해 `count + 1` 등분. */
    fun exitStepDeg(count: Int): Float = 360f / (count.coerceAtLeast(1) + 1)

    /**
     * 출구 i(1부터)의 화면 각도(도, 0=3시 방향, 시계 방향 증가).
     * 진입은 아래(6시 = 90°), 우리나라 회전교차로는 **반시계** 진행이므로 출구 1 은 90°에서 step 만큼
     * 반시계로 돈 오른쪽 위(예: 3지 = 0°), 출구가 늘수록 화면 위쪽 12시 → 왼쪽 9시 쪽으로 돈다.
     * 마지막 출구도 진입점(90°)과 겹치지 않는다.
     */
    fun exitAngleDeg(index: Int, count: Int): Float {
        val n = count.coerceAtLeast(1)
        val k = (index - 1).coerceIn(0, n - 1)
        val step = exitStepDeg(n)
        return 90f - (k + 1) * step
    }

    /** 진입(90°)에서 목표 출구까지 반시계로 도는 호의 스윕(도). drawArc 에 넘기는 값은 음수 방향(반시계). */
    fun routeSweepDeg(exitNumber: Int, count: Int): Float {
        if (exitNumber <= 0 || count <= 0) return 0f
        val n = count.coerceAtLeast(1)
        val target = exitNumber.coerceIn(1, n)
        val targetAngle = exitAngleDeg(target, n)
        // 90° → targetAngle 까지 반시계(각도 감소)로 돈다. 진입점을 비워 뒀으므로 항상 0 < sweep < 360.
        return (90f - targetAngle).coerceIn(0f, 359.9f)
    }

    /** 출구 번호 라벨 — `3번째 출구`. 번호를 모르면 빈 문자열. */
    fun label(exitNumber: Int): String = if (exitNumber <= 0) "" else "${exitNumber}번째 출구"

    /** 출구 번호 i 가 내 출구인가. */
    fun isTarget(index: Int, exitNumber: Int): Boolean = exitNumber > 0 && index == exitNumber

    // ── v0.87 (ROUNDABOUT-SMALL-DIAGRAM-GUARD-01): 480×380 소형 화면 반지름·출구번호 넘침 가드 ──

    data class Layout(
        /** 링 반지름(px) */
        val radius: Float,
        /** 링 바깥 출구 눈금 길이(px) */
        val tickLen: Float,
        /** 번호 글자 중심 거리(반지름 기준, px) */
        val numberRadius: Float,
        /** 번호 글자 크기(px) */
        val numberTextPx: Float,
        /** 링 선 두께(px) */
        val ringStrokePx: Float,
        /** 내 출구 호 두께(px) */
        val arcStrokePx: Float,
        /** 중심 라벨 글자 크기(px) */
        val centerTextPx: Float
    )

    /**
     * 도식 영역(zoneW × zoneH)과 출구 수에 맞춘 반지름·번호 거리·글자 크기.
     * 하단에 라벨 줄을 남기고, **번호 글자(반높이 포함)가 영역 안을 벗어나지 않도록** 계산한다.
     * 480×380(구역 174px ≈ 배율 0.882)에서는 v0.78 고정값보다 링·번호를 줄여 넘침 0px 를 만든다.
     */
    fun layout(zoneW: Float, zoneH: Float, exitCount: Int = 4): Layout {
        val count = exitCount.coerceIn(3, MAX_EXITS)
        // 아래 여백을 조금 남기고(중심을 살짝 위로) 영역 안에 번호 글자 반높이까지 들어가게 계산한다
        val cyShift = zoneH * 0.02f
        val usableH = zoneH * 0.92f
        val usableW = zoneW * 0.88f
        val numberText = (zoneH * 0.052f).coerceIn(5.5f, 8.5f)
        val halfText = numberText * 0.5f + 0.8f
        val maxHalf = maxOf(4f, minOf(usableW / 2f, usableH / 2f) - halfText)
        var tick = (zoneH * 0.03f).coerceIn(1.5f, 6f)
        var gap = (zoneH * 0.06f).coerceIn(2.5f, 12f)
        if (count > 6) { tick *= 0.8f; gap *= 0.8f }
        val inner = (maxHalf - tick - gap).coerceAtLeast(3f)
        val base = minOf(zoneH * 0.30f, zoneW * 0.24f)
        val radius = minOf(base, inner).coerceAtLeast(3f)
        val numberRadius = radius + tick + gap
        val scale = (zoneH / 197.33334f).coerceIn(0.7f, 1f)
        return Layout(
            radius = radius,
            tickLen = tick,
            numberRadius = numberRadius,
            numberTextPx = numberText,
            ringStrokePx = maxOf(1.4f, 2.0f * scale),
            arcStrokePx = maxOf(2.4f, 4.0f * scale),
            centerTextPx = maxOf(7f, 9f * scale)
        )
    }

    /** 번호 텍스트 중심·반높이까지 도식 영역 안에 들어가는가(480×380 넘침 0 검증). */
    fun numbersFitInside(zoneW: Float, zoneH: Float, exitNumber: Int): Boolean {
        if (exitNumber !in 1..MAX_EXITS) return true
        val count = exitCount(exitNumber)
        val lay = layout(zoneW, zoneH, count)
        val cx = zoneW / 2f
        val cy = zoneH / 2f - zoneH * 0.02f
        val half = lay.numberTextPx * 0.5f
        for (i in 1..count) {
            val deg = exitAngleDeg(i, count)
            val rad = Math.toRadians(deg.toDouble())
            val tx = cx + kotlin.math.cos(rad).toFloat() * lay.numberRadius
            val ty = cy + kotlin.math.sin(rad).toFloat() * lay.numberRadius
            if (tx - half < 0.5f || tx + half > zoneW - 0.5f) return false
            if (ty - half < 0.5f || ty + half > zoneH - 0.5f) return false
        }
        return true
    }
}
