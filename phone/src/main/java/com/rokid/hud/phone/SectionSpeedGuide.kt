package com.rokid.hud.phone

import java.util.Locale

/**
 * v3.9: **속도 구간단속 안내 강화** — 진입 안내 문장·`띠링띠링` 경고음·남은 거리 음성(1km·500m 등)·
 * 폰/안경 표시 문구를 한 곳에 모은 순수 정책(단위 테스트 대상).
 *
 * - 진입: `"지금부터 80킬로 속도 구간단속 1.2킬로미터 구간입니다."`
 *   (구간 길이를 모르면 `"지금부터 80킬로 속도 구간단속 구간입니다."`)
 * - 진행 중: `"구간단속 1.2km 남음"` — 폰 상단 배너·안경 HUD 중앙에 실시간 표시.
 * - 주요 지점(1km·500m·200m·100m)을 지날 때 한 번씩만 간결하게 음성 안내한다(중복 발화 방지).
 */
object SectionSpeedGuide {

    /** 남은 거리 음성 안내 지점(m) — 큰 것부터. */
    val REMAINING_THRESHOLDS_M: List<Int> = listOf(1000, 500, 200, 100)

    /** 진입 음성 — `"지금부터 ○○킬로 속도 구간단속 [○.○킬로미터] 구간입니다."` */
    fun entrySpeech(limitKmh: Int, lengthM: Int): String {
        val speedPart = if (limitKmh > 0) "${limitKmh}킬로 " else ""
        val lengthPart = if (lengthM > 0) {
            String.format(Locale.US, "%.1f킬로미터 ", lengthM / 1000.0)
        } else ""
        return "지금부터 ${speedPart}속도 구간단속 ${lengthPart}구간입니다.".replace("  ", " ")
    }

    /** 남은 거리 음성 — `"구간단속 1킬로미터 남았습니다."`, `"구간단속 500미터 남았습니다."` */
    fun remainingSpeech(remainingM: Int): String {
        val distance = when {
            remainingM >= 1000 -> {
                val km = remainingM / 1000.0
                if (km == km.toInt().toDouble()) "${km.toInt()}킬로미터" else String.format(Locale.US, "%.1f킬로미터", km)
            }
            else -> "${remainingM}미터"
        }
        return "구간단속 ${distance} 남았습니다."
    }

    /**
     * 표시용 남은 거리 문구 — `"구간단속 1.2km 남음"` (1km 미만은 `"구간단속 800m 남음"`).
     */
    fun displayText(remainingM: Int, limitKmh: Int = -1, avgKmh: Float = -1f): String {
        val dist = if (remainingM >= 1000) {
            String.format(Locale.US, "%.1fkm", remainingM / 1000.0)
        } else {
            "${remainingM.coerceAtLeast(0)}m"
        }
        val sb = StringBuilder("구간단속 ").append(dist).append(" 남음")
        if (limitKmh > 0) sb.append(" · 제한 ${limitKmh}km/h")
        if (avgKmh > 0f) sb.append(" · 평균 ${Math.round(avgKmh)}km/h")
        return sb.toString()
    }

    /**
     * 구간 안에서 남은 거리를 받아 주요 지점(1km·500m·200m·100m)을 지날 때만 한 번씩 문장을 돌려준다.
     * 한 번 알린 지점은 다시 알리지 않는다(중복 발화 방지). 구간이 바뀌면 [reset].
     */
    class RemainingAnnouncer(private val thresholds: List<Int> = REMAINING_THRESHOLDS_M) {
        private val announced = HashSet<Int>()

        /** 남은 거리(m) → 지금 읽을 문장(없으면 null). */
        fun onRemaining(remainingM: Int): String? {
            if (remainingM < 0) return null
            // 아래로 지나가는 지점들 — 가장 가까운(마지막으로 지난) 지점 하나만 읽는다.
            var crossed: Int? = null
            for (t in thresholds) {
                if (remainingM <= t && announced.add(t)) crossed = t
            }
            return crossed?.let { remainingSpeech(it) }
        }

        fun reset() {
            announced.clear()
        }

        /** 테스트·진단용 */ fun announcedThresholds(): Set<Int> = announced.toSet()
    }
}
