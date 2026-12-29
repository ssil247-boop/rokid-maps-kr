package com.rokid.hud.shared.guide

/**
 * v0.78 (v0.78-TUNNEL-DR-01): **터널 데드레커닝(추측항법) 정책** — 순수 계산(공용).
 *
 * 지금은 GPS 공백을 60초(`GPS_STALE_MS`) 넘겨야 수신불량으로 본다. 터널은 수 초~수십 초 만에
 * GPS 가 끊기는데, 그동안 "GPS:양호" 로 남아 남은 거리가 굳고 터널 직후 IC 진출을 놓친다.
 *
 *  - 터널 안에서 GPS 가 [STALE_MS] (5초) 넘게 새 fix 없이 끊기면 **마지막 유효 속도**로 경로 진행을 추정한다.
 *  - 상태줄은 정직하게 `GPS 끊김 · 추정` 으로 바꾼다.
 *  - 남은 거리(다음 회전·출구까지)를 추정 진행만큼 줄여 카운트다운을 살린다.
 *  - [MAX_ESTIMATE_MS] 가 넘으면 더 이상 늘리지 않는다(오차가 커지니 멈춘다).
 */
object TunnelDeadReckoningPolicy {

    /** 이만큼(ms) GPS fix 가 없으면 터널 안에서 추정을 시작한다 — 4~6초 범위의 5초. */
    const val STALE_MS = 5_000L
    /**
     * v0.78 당시의 고정 상한(ms) — v0.90 (W-04) 부터는 경로 잔여 길이 기반 상한([maxEstimateMs])을 쓰고,
     * 이 값은 "저신뢰 구간" 기준으로만 남긴다(이 시간을 넘기면 [Estimate.lowConfidence] = true).
     */
    const val MAX_ESTIMATE_MS = 45_000L
    /** v0.90 (W-04): 스텝 길이 기반 추정 상한의 절대 상한(ms) — 장대터널 2.4km·80km/h ≈ 110초를 덮는다. */
    const val MAX_ESTIMATE_CEILING_MS = 180_000L
    /** v0.90 (W-04): 잔여 길이/속도로 상한을 잡을 때 쓰는 최저 기준 속도(m/s) — 정차 중에도 상한이 0이 되지 않게 */
    const val MIN_ESTIMATE_SPEED_MPS = 5.0
    /** 상태줄 문구 — `GPS 끊김 · 추정`. */
    const val STATUS_ESTIMATE = "GPS 끊김 · 추정"

    data class Estimate(
        /** 추정한 다음 스텝(출구·IC)까지 남은 거리(m) */
        val estimatedDistM: Double,
        /** 추정으로 진행했다고 본 거리(m) */
        val traveledM: Double,
        /** v0.90 (W-04): 45초를 넘겨 저신뢰 구간에 들어갔는가(표시는 유지, 신뢰 낮음) */
        val lowConfidence: Boolean = false
    )

    /** 터널 안인가 — 구조물 종류가 `tunnel` 이거나 안내문에 `터널` 이 들어 있을 때. */
    fun isInTunnel(structureKind: String?, structureName: String?, instruction: String?): Boolean {
        if (structureKind?.trim()?.lowercase() == "tunnel") return true
        val text = (structureName.orEmpty() + " " + instruction.orEmpty())
        return text.contains("터널")
    }

    /** 터널 안이고 GPS 가 [STALE_MS] 이상 오래됐으면 추정할지. */
    fun shouldEstimate(inTunnel: Boolean, gpsAgeMs: Long): Boolean = inTunnel && gpsAgeMs >= STALE_MS

    /**
     * 추정 계산 — 터널 진입 시 마지막 유효 fix 의 남은 거리([anchorDistM])·시각([anchorAtMs])·속도([speedMps])를 기준으로
     * 경과 시간만큼 속도 × 시간을 빼서 남은 거리를 구한다.
     * 조건을 못 채우거나 너무 오래되면 null.
     */
    fun estimate(
        inTunnel: Boolean,
        gpsAgeMs: Long,
        anchorDistM: Double,
        anchorAtMs: Long,
        speedMps: Float,
        nowMs: Long
    ): Estimate? {
        if (!shouldEstimate(inTunnel, gpsAgeMs)) return null
        if (!anchorDistM.isFinite() || anchorDistM < 0.0) return null
        if (anchorAtMs <= 0L || nowMs <= anchorAtMs) return null
        val cap = maxEstimateMs(anchorDistM, speedMps)
        val rawElapsed = nowMs - anchorAtMs
        val elapsed = rawElapsed.coerceAtMost(cap)
        val v = if (speedMps.isFinite() && speedMps > 0f) speedMps.toDouble() else 0.0
        val traveled = (v * elapsed / 1000.0).coerceAtLeast(0.0)
        val est = (anchorDistM - traveled).coerceAtLeast(0.0)
        return Estimate(est, traveled, lowConfidence = elapsed > MAX_ESTIMATE_MS)
    }

    /**
     * v0.90 (W-04): 스텝 길이 기반 추정 상한(ms) — `min(잔여 길이 / max(속도, 최저 속도), 180초)`.
     * 수정터널 1,815m·70km/h(19.4m/s) → 약 93초, 백양터널 2,433m·80km/h → 약 110초.
     * 45초에서 멈춰 남은 거리가 동결되던 문제를 없앤다.
     */
    fun maxEstimateMs(anchorDistM: Double, speedMps: Float): Long {
        if (!anchorDistM.isFinite() || anchorDistM <= 0.0) return MAX_ESTIMATE_MS
        val v = if (speedMps.isFinite() && speedMps > 0f) speedMps.toDouble() else 0.0
        val ref = v.coerceAtLeast(MIN_ESTIMATE_SPEED_MPS)
        val byDist = anchorDistM / ref * 1000.0
        return byDist.coerceIn(MAX_ESTIMATE_MS.toDouble(), MAX_ESTIMATE_CEILING_MS.toDouble()).toLong()
    }

    /** 안경 상태줄 문구 — 추정 중이면 `GPS 끊김 · 추정`, 아니면 null(기존 GPS 품질 표시를 쓴다). */
    fun statusLabel(estimating: Boolean): String? = if (estimating) STATUS_ESTIMATE else null
}
