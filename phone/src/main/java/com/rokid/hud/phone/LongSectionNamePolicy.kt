package com.rokid.hud.phone

/**
 * v0.84 (LONG-SECTION-NAME-PERSIST-01): **긴 구간(고속도로·대교·지하차도·고가도로·터널) 이름 지속 표기 정책** — 순수 Kotlin.
 *
 * 발니님 요청(2026-12-27 19:13): *"고속도로·대교·지하차도·고가도로 등 긴 구간 진입 시 진출할 때까지
 * 해당 구간 이름을 계속 표기"*.
 *
 * 기존에는 진입 스텝(`structureAt`)이 지나가면(또는 450m 밖이 되면) 구조물 감지가 사라져 긴 대교·터널
 * 한가운데서 이름이 사라졌다. 이 정책은 **진입한 구간을 기억**하고, 진출 신호가 올 때까지 유지한다.
 *
 * 진출 판정(우선순위):
 *  1. 길안내가 끝났거나 주행이 아니면 해제.
 *  2. 새 구조물이 감지되면 그 구간으로 전환(중첩 시 새 감지 우선, [priority] 높은 종류 우선).
 *  3. **도로명이 진입 때와 달라지면** 진출로 보고 해제(단, 진입 직후 [MIN_HOLD_MS] 는 유지).
 *  4. **같은 도로명 안에서도** 구조물이 더 이상 감지되지 않은 채 [EXIT_GRACE_MS] 가 지나면 진출로 보고 해제한다
 *     (v0.87 TUNNEL-PERSIST-EXIT-FIX-01 — `원이시루 터널` 이후 같은 `만수로` 구간에서 터널 그림이 도착까지 남던 버그).
 *  5. 최대 유지 [MAX_HOLD_MS] 를 넘으면 해제(센서·스텝 누락 시 무한 잔류 방지).
 *
 * 실주행·모의주행 공통으로 쓴다.
 */
object LongSectionNamePolicy {

    /** 진입 직후 이 시간 안에는 도로명 변화로 바로 해제하지 않는다(모의주행·보간 흔들림 가드). */
    const val MIN_HOLD_MS = 1_500L
    /** 한 구간을 최대 이만큼까지 유지한다(안전 상한). */
    const val MAX_HOLD_MS = 300_000L
    /**
     * v0.87: 구조물이 **더 이상 감지되지 않을 때** 진출로 보는 유예(ms).
     * 같은 도로명이 이어져도 이 시간 넘게 감지가 없으면 해제한다(진출 직후 1~2프레임 누락은 유지).
     */
    const val EXIT_GRACE_MS = 2_000L
    /** 표시 이름 최대 글자 수(짧은 폭 말줄임 기준). */
    const val MAX_NAME_CHARS = 12

    data class Active(
        val kind: String = "",
        val name: String = "",
        /** 진입 때의 도로명 — 이 값이 달라지면 진출로 본다. */
        val roadName: String = "",
        val sinceMs: Long = 0L,
        val seenAtMs: Long = 0L
    ) {
        val active: Boolean get() = kind.isNotBlank()
    }

    /** 구조물 종류 우선순위 — 겹칠 때 높은 값이 표시를 차지한다(교량 > 고가 > 터널/지하차도 > 고속도로). */
    fun priority(kind: String?): Int = when (kind?.trim()?.lowercase().orEmpty()) {
        "bridge" -> 4
        "overpass", "overpass_side" -> 3
        "tunnel", "underpass", "underpass_side" -> 2
        "highway", "highway_entry" -> 1
        else -> 0
    }

    /**
     * 감지된 구조물([seenKind]/[seenName])과 도로명([roadName])으로 유지 상태를 갱신한다.
     * @param active 지금 길안내·주행 중인가(아니면 즉시 해제)
     */
    fun update(
        prev: Active,
        seenKind: String?,
        seenName: String?,
        roadName: String?,
        nowMs: Long,
        active: Boolean,
        /** v0.87: 명시적 진출 신호(예: 모의주행 다음 구간이 구조물 아님·터널 끝) — 즉시 해제 */
        exitNow: Boolean = false
    ): Active {
        if (!active || exitNow) return Active()
        val k = seenKind?.trim()?.lowercase().orEmpty()
        val n = seenName?.trim().orEmpty()
        val r = roadName?.trim().orEmpty()
        if (k.isNotBlank()) {
            // 같은 구간이 계속 감지되면 seenAt 만 갱신(이름 보강)
            if (prev.active && prev.kind == k && (n.isBlank() || prev.name.isBlank() || prev.name == n)) {
                return prev.copy(name = n.ifBlank { prev.name }, roadName = r.ifBlank { prev.roadName }, seenAtMs = nowMs)
            }
            return Active(kind = k, name = n, roadName = r, sinceMs = nowMs, seenAtMs = nowMs)
        }
        if (!prev.active) return Active()
        // v0.87: 감지가 끊긴 지 [EXIT_GRACE_MS] 가 지나면 같은 도로명이어도 진출 처리
        if (nowMs - prev.seenAtMs > EXIT_GRACE_MS) return Active()
        // 진출: 도로명이 진입 때와 달라졌으면 해제(진입 직후 짧은 유예)
        if (prev.roadName.isNotBlank() && r.isNotBlank() && r != prev.roadName && nowMs - prev.sinceMs > MIN_HOLD_MS) {
            return Active()
        }
        if (nowMs - prev.sinceMs > MAX_HOLD_MS) return Active()
        return prev
    }

    /** 표시 이름을 말줄임 — 빈 이름이면 종류 기본 이름. */
    fun displayName(kind: String?, name: String?, maxChars: Int = MAX_NAME_CHARS): String {
        val base = name?.trim().orEmpty().ifBlank {
            when (kind?.trim()?.lowercase().orEmpty()) {
                "bridge" -> "교량"
                "overpass", "overpass_side" -> "고가도로"
                "tunnel" -> "터널"
                "underpass", "underpass_side" -> "지하차도"
                else -> ""
            }
        }
        if (base.length <= maxChars) return base
        return base.take((maxChars - 1).coerceAtLeast(1)) + "…"
    }
}
