package com.rokid.hud.shared.guide

import java.util.Locale

/**
 * v0.81 (REMAINING-TIME-DIST-SINGLE-LINE-01): **남은 시간과 남은 거리 한 줄 표시** — 순수 Kotlin.
 *
 * 발니님 요청(2026-12-26 14:18): `"내비안내시 남은시간과 거리 한줄에표시"`.
 *
 * v0.80 까지는 안경 왼쪽 칸에 소요시간(`19분`)과 남은 거리(`남은 3.2km`)가 **서로 다른 두 줄**로 떠 있었다.
 * 이제 한 줄로 합친다 — 예: `18분 · 3.2km`, `1시간 23분 · 45.2km`, 거리만 알면 `3.2km`, 시간만 알면 `18분`.
 * 안경·폰이 같은 함수를 써서 문구가 어긋나지 않는다.
 */
object RemainingTimeDistPolicy {

    /** 남은 소요시간 문구 — `18분` · `1시간 23분` · `2시간`. 모르면(음수) 빈 문자열. */
    fun durationLabel(etaMinutes: Int): String {
        if (etaMinutes < 0) return ""
        val h = etaMinutes / 60
        val m = etaMinutes % 60
        return when {
            h <= 0 -> "${m}분"
            m == 0 -> "${h}시간"
            else -> "${h}시간 ${m}분"
        }
    }

    /** 남은 거리 문구 — `3.2km` · `850m`. 모르면(음수) 빈 문자열. */
    fun distanceLabel(distM: Int): String {
        if (distM < 0) return ""
        return if (distM >= 1000) String.format(Locale.US, "%.1fkm", distM / 1000.0) else "${distM}m"
    }

    /**
     * 남은 시간 · 남은 거리 한 줄 — `18분 · 3.2km`.
     * 둘 다 모르면 빈 문자열, 한쪽만 알면 그 값만 쓴다.
     */
    fun singleLine(etaMinutes: Int, distM: Int): String {
        val d = durationLabel(etaMinutes)
        val m = distanceLabel(distM)
        return when {
            d.isNotEmpty() && m.isNotEmpty() -> "$d · $m"
            d.isNotEmpty() -> d
            m.isNotEmpty() -> m
            else -> ""
        }
    }
}
