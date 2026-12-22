package com.rokid.hud.phone

import java.util.Calendar
import java.util.Locale

/**
 * v6.3 (사용자 지시 10②): **도착 예정 시간 공유 문구** — Android 기본 공유 시트(`ACTION_SEND`)로 보낸다(추가 API·비용 0원).
 */
object EtaSharePolicy {

    fun clockText(arriveAtMs: Long): String {
        if (arriveAtMs <= 0L) return ""
        val cal = Calendar.getInstance()
        cal.timeInMillis = arriveAtMs
        return String.format(Locale.US, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
    }

    /**
     * 공유 문구 — 예: `[Balni 내비] 강남역까지 12분 · 도착 예정 14:32`
     *  ETA 를 모르면 `도착 예정 시간 계산 중`.
     */
    fun text(destName: String, etaMinutes: Int, nowMs: Long): String {
        val name = destName.trim().ifBlank { "목적지" }
        if (etaMinutes < 0) return "[Balni 내비] $name 가는 중 — 도착 예정 시간 계산 중"
        val eta = etaMinutes.coerceAtLeast(1)
        val arriveAt = nowMs + eta * 60_000L
        val clock = clockText(arriveAt)
        val dur = if (eta < 60) "${eta}분" else "${eta / 60}시간 ${eta % 60}분"
        return "[Balni 내비] $name 까지 약 $dur · 도착 예정 $clock"
    }
}

/**
 * v6.3 (사용자 지시 10④): **앱 내 문제 보고** — 현재 상태·CrashRecorder 로그 꼬리·진단값을 모아
 * `VoiceFeedbackUploader`(비공개 GitHub `feedback/`)로 보낸 횟수를 관리한다.
 * 서버·키가 없으면 로컬 `filesDir/fieldreports` 에만 보관된다(기존 음성 피드백 파이프라인 재사용).
 */
object ProblemReportPolicy {

    /** 같은 문제 보고를 연속으로 누를 때의 최소 간격(ms) */
    const val MIN_INTERVAL_MS = 5_000L

    fun shouldSend(lastSentAtMs: Long, nowMs: Long): Boolean =
        lastSentAtMs <= 0L || nowMs - lastSentAtMs >= MIN_INTERVAL_MS

    /** 문제 보고 요약 문구 — 업로드 결과 안내용 */
    fun resultMessage(uploaded: Boolean, hasToken: Boolean): String = when {
        uploaded -> "문제 보고를 보냈습니다 (비공개 feedback 폴더)"
        hasToken -> "문제 보고를 로컬에 저장했습니다 — 업로드는 연결 후 다시 시도됩니다"
        else -> "문제 보고를 로컬에 저장했습니다 (GitHub 피드백 저장소·토큰을 설정하면 자동 업로드)"
    }

    /** 보고서 제목 — 예: `수동 보고 2026-12-23 04:31` */
    fun title(nowMs: Long): String {
        val cal = Calendar.getInstance()
        cal.timeInMillis = nowMs
        return String.format(
            Locale.US, "수동 보고 %04d-%02d-%02d %02d:%02d",
            cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH),
            cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE)
        )
    }
}

/**
 * v6.3 (사용자 지시 5): **주변 목적지 단계별 반경 검색 적용** — 검색 결과 목록을 단계 반경으로 거른다.
 * (순수 규칙은 [com.rokid.hud.shared.guide.NearbyRadiusPolicy] 에 있다)
 */
object NearbySearchPolicy {

    /** 검색어가 "주변 …" 형태인지 — 이때만 반경 단계(1→3→전국 / 3→10→전국)를 적용한다. */
    fun isNearbyQuery(query: String): Boolean {
        val q = query.trim()
        return q.startsWith("주변") || q.startsWith("근처") || q.startsWith("가까운")
    }

    /** "주변 카페" → "카페" */
    fun nearbyQuery(query: String): String =
        query.trim().removePrefix("주변").removePrefix("근처").removePrefix("가까운").trim()

    /**
     * 결과를 단계 반경으로 거른다 — `3곳 미만`이면 다음 단계로 확장.
     * @return Pair(단계 라벨, 결과)
     */
    fun <T> staged(
        items: List<T>,
        modeKey: String,
        isEv: Boolean,
        distanceOf: (T) -> Double
    ): Pair<String, List<T>> {
        val stages = com.rokid.hud.shared.guide.NearbyRadiusPolicy.stages(modeKey, isEv)
        var idx = 0
        while (true) {
            val radius = stages[idx]
            val filtered = com.rokid.hud.shared.guide.NearbyRadiusPolicy.filterAndSort(items, radius, distanceOf)
            val next = com.rokid.hud.shared.guide.NearbyRadiusPolicy.nextStage(idx, filtered.size, stages)
            if (next < 0) {
                return com.rokid.hud.shared.guide.NearbyRadiusPolicy.stageLabel(radius) to filtered
            }
            idx = next
        }
    }

    /** 결과 표시 문구 — `이름 · 127m` */
    fun label(name: String, distanceM: Double): String {
        val d = com.rokid.hud.shared.guide.NearbyRadiusPolicy.distanceLabel(distanceM)
        return if (distanceM.isFinite() && distanceM >= 0) "$name · $d" else name
    }
}
