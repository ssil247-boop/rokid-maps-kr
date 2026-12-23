package com.rokid.hud.phone

import kotlin.math.roundToInt

/**
 * v4.6: TMAP 벤치마킹 **단속 카메라 600m 사전 예고** 문구·트리거 규칙 — 순수 로직(`SpeedCameraVoicePolicyTest`).
 *
 * 사용자 요청(2026-12-19): 참고 유튜브 `T-MAP내비게이션 경고음 뜻 알고 계신가요?`
 *  - ① 600m 앞 신호·과속 단속 구간 사전 예고
 *
 * TMAP의 음원·문구를 그대로 복제하지 않고, 같은 **안내 구조(거리 + 시속 + 단속 종류)** 로 자연스럽게 만든다.
 *
 *  - 신호과속 카메라: `약 600미터 앞에 시속 50킬로미터 신호과속 단속 구간입니다.`
 *  - 과속 카메라:     `약 600미터 앞에 시속 50킬로미터 과속 단속 구간입니다.`
 *  - 구간단속 시점:   `약 600미터 앞에 시속 80킬로미터 구간단속 구간입니다.`
 *  - 이동식 제보:     `약 600미터 앞에 이동식 단속 카메라 제보가 있습니다.` (제한속도를 알면 덧붙임)
 *  - 제한속도를 모르면: `약 600미터 앞에 과속 단속 구간입니다.` 처럼 시속 부분을 뺀다.
 *
 * 중복 방지: [SpeedCameraAdvanceTracker] 가 카메라 키별로 600m 예고를 **한 번만** 내보낸다.
 * v5.7: 쿨다운(20초마다 재허용)을 없애고 접근 1회 래치로 바꿨다.
 * 카메라가 2km 밖으로 멀어져 목록에서 빠지면 기록을 지워, 같은 곳을 다시 지날 때 또 안내한다.
 */
object SpeedCameraVoicePolicy {

    /** 예고 거리 문구 — 600m 기준(허용 범위 640m 안에 들어오면 이 문구로 읽는다). */
    fun distancePhrase(meters: Int = SpeedAlertPolicy.ADVANCE_SPOKEN_M): String {
        val rounded = ((meters.coerceAtLeast(50) + 25) / 50) * 50
        return if (rounded >= 1000) {
            if (rounded % 1000 == 0) "${rounded / 1000}킬로미터"
            else String.format(java.util.Locale.US, "%.1f킬로미터", rounded / 1000.0)
        } else {
            "${rounded}미터"
        }
    }

    /** 단속 종류 이름 — v6.2 S-07: typeMask 비트로 과속·신호·둘 다를 구분한다.
     *  (신호단속 전용 58.6%까지 "신호과속 단속 구간"으로 읽던 문제 수정) */
    fun kindLabel(isSignal: Boolean, isSection: Boolean, isMobile: Boolean, hasSpeedBit: Boolean = true, isSectionEnd: Boolean = false): String = when {
        isMobile -> "이동식 단속 카메라"
        // v0.70 (SC-06): 종점 카메라도 "구간단속 구간"으로 예고하던 문제 — 종점은 따로 부른다
        isSection && isSectionEnd -> "구간단속 종점"
        isSection -> "구간단속 구간"
        isSignal && hasSpeedBit -> "신호·과속 단속 구간"
        isSignal && !hasSpeedBit -> "신호 단속 구간"
        else -> "과속 단속 구간"
    }

    /**
     * 600m 사전 예고 문장.
     *
     * @param limitKmh 카메라의 제한속도(km/h) — 모르면 0 이하
     * @param typeMask [SpeedCamera.typeMask] (TYPE_SIGNAL 비트가 있으면 신호과속)
     * @param isSection 구간단속 시점/구간인지
     * @param isMobile 사용자 제보 이동식 카메라인지
     * @param distanceM 문구에 읽을 거리(m) — 기본 600
     */
    fun advanceText(
        limitKmh: Int,
        typeMask: Int = SpeedCamera.TYPE_SPEED,
        isSection: Boolean = false,
        isMobile: Boolean = false,
        distanceM: Int = SpeedAlertPolicy.ADVANCE_SPOKEN_M,
        isSectionEnd: Boolean = false
    ): String {
        val d = distancePhrase(distanceM)
        if (isMobile) {
            val tail = if (limitKmh > 0) " 시속 ${limitKmh}킬로미터 구간입니다." else " 제한속도를 확인하세요."
            return "약 ${d} 앞에 이동식 단속 카메라 제보가 있습니다.$tail"
        }
        val signal = (typeMask and SpeedCamera.TYPE_SIGNAL) != 0
        val section = isSection || (typeMask and SpeedCamera.TYPE_SECTION) != 0
        val speedBit = (typeMask and SpeedCamera.TYPE_SPEED) != 0 || section || typeMask == 0
        val limitPart = if (limitKmh > 0) "시속 ${limitKmh}킬로미터 " else ""
        return "약 ${d} 앞에 ${limitPart}${kindLabel(signal, section, false, speedBit, isSectionEnd)}입니다."
    }

    /** 카메라 한 곳의 600m 예고 문장 — [SpeedCamera] 그대로 받는 편의 함수. */
    fun advanceText(camera: SpeedCamera, distanceM: Int = SpeedAlertPolicy.ADVANCE_SPOKEN_M): String =
        advanceText(
            limitKmh = camera.maxspeedKmh,
            typeMask = camera.typeMask,
            isSection = camera.isSection,
            isMobile = camera.isMobile,
            distanceM = distanceM,
            isSectionEnd = camera.isSectionEnd
        )

    /** 이 거리에서 600m 예고를 띄워야 하는가 — 640m 안(허용 범위). */
    fun isAdvanceRange(distM: Double): Boolean =
        !distM.isNaN() && distM >= 0.0 && distM <= SpeedAlertPolicy.ADVANCE_RADIUS_M

    /**
     * v5.7: 600m 예고를 **접근 1회**로 제한한다. 예전에는 20초 쿨다운이어서 천천히 가면 20초마다 반복됐다.
     *   기록은 카메라가 반경 밖으로 멀어져 [SpeedCameraAdvanceTracker.retain] 에서 빠지거나 [reset] 때까지 유지된다.
     */
    const val RE_ANNOUNCE_COOLDOWN_MS = 20_000L
}

/**
 * 카메라 키별 600m 사전 예고 1회 기록.
 *
 * v5.7: [shouldAnnounce] 는 쿨다운이 아니라 **래치**다 — 같은 카메라 키는 한 번 안내하면
 * 카메라가 반경 밖으로 멀어져 [retain] 에서 빠지거나 [reset] 될 때까지 다시 울리지 않는다.
 */
class SpeedCameraAdvanceTracker(
    @Suppress("unused") private val cooldownMs: Long = SpeedCameraVoicePolicy.RE_ANNOUNCE_COOLDOWN_MS
) {
    private val announcedAt = HashMap<String, Long>()

    /** 테스트·디버그용 — 지금 기억 중인 카메라 수. */
    val size: Int get() = announcedAt.size

    fun shouldAnnounce(key: String, distM: Double, nowMs: Long): Boolean {
        if (key.isEmpty()) return false
        if (!SpeedCameraVoicePolicy.isAdvanceRange(distM)) return false
        // v5.7: 접근 1회 래치 — 이미 안내한 카메라는 시간이 지나도 다시 안내하지 않는다.
        if (announcedAt[key] != null) return false
        announcedAt[key] = nowMs
        return true
    }

    /** 현재 반경 안 카메라 키 집합만 남긴다(멀어진 카메라는 기록 삭제 → 재접근 시 다시 안내). */
    fun retain(keys: Set<String>) {
        if (announcedAt.isEmpty()) return
        announcedAt.keys.retainAll(keys)
    }

    fun reset() {
        announcedAt.clear()
    }
}
