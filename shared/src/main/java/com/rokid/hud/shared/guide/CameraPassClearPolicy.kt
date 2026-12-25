package com.rokid.hud.shared.guide

/**
 * v0.79 (CAMERA-PASS-CLEAR-01): **과속단속카메라 단속지점을 통과하면 즉시 경고표지·아이콘·거리/과속 문구·
 * 경고음(차임/TTS)을 완전히 지운다**.
 *
 * 발니님 요청(2026-12-25 20:49): `"과속단속카메라 단속지점 통과한후에는 / 경고표지 알림등 없앨것"`.
 *
 * 통과 판정:
 *  - **부호 반전**: 직전 tick 에 전방(+)이던 카메라가 이번 tick 에서 0 이하(뒤/옆)가 되면 즉시 통과.
 *    (기존 `fwdNow < -3.0` 히스테리시스가 저속에서 1~3초 늦게 지워 `0~3m 전방` 표지·차임이 남던 것을 없앤다.)
 *  - **가까워지다 멀어짐**: 직전 거리 ≤ 60m 이고 이번 거리가 직전보다 [CLOSER_MARGIN_M] 보다 더 멀어지면 통과
 *    (기존 `+12m` 여유는 저속에서 몇 tick 이나 지나야 성립했다).
 *  - 직전 tick 에 전방이 아니었던 카메라(반대차선·옆 도로)·방금 제보한 이동식 카메라(5m 안 self-report)는 통과로 보지 않는다.
 *
 * 통과 뒤에는 같은 카메라를 [PASS_RETENTION_MS] 동안 다시 표시·경고하지 않는다.
 * 안드로이드에 의존하지 않는 순수 정책이라 JVM 단위 테스트로 검증한다.
 */
object CameraPassClearPolicy {

    /** 통과한 카메라를 다시 경고하지 않는 시간(ms) — 5분 */
    const val PASS_RETENTION_MS = 5 * 60 * 1000L

    /** '가까워지다 멀어짐' 판정에 쓰는 직전 거리 상한(m) — 이 안에서만 통과로 본다 */
    const val PASSED_DIST_LIMIT_M = 60.0

    /** 거리가 직전보다 이만큼(m) 더 멀어지면 통과(접근 중 GPS 흔들림 < 1.5m 는 무시) */
    const val CLOSER_MARGIN_M = 1.5

    /** 전방 부호 거리(m)가 이 값 이하이면 카메라가 차 옆/뒤 — 통과 */
    const val BEHIND_EPS_M = 0.0

    /** 방금 제보한 이동식 카메라를 통과로 오인하지 않는 self-report 거리(m) */
    const val SELF_REPORT_DIST_M = 5.0

    /**
     * 이번 tick 에 카메라를 **통과**했는가.
     *
     * @param prevAhead 직전 tick 에 전방(+)으로 판정됐는지
     * @param prevDistM 직전 tick 카메라까지 거리(m, 없으면 null)
     * @param distM 이번 tick 거리(m)
     * @param prevFwdM 직전 tick 진행 방위 기준 부호 거리(m, 없으면 null)
     * @param fwdM 이번 tick 부호 거리(m, 모르면 NaN)
     * @param selfReportedMobile 이동식이면서 직전 거리 < 5m (방금 제보한 카메라)
     */
    fun passed(
        prevAhead: Boolean,
        prevDistM: Double?,
        distM: Double,
        prevFwdM: Double?,
        fwdM: Double,
        selfReportedMobile: Boolean = false
    ): Boolean = prevAhead && !selfReportedMobile &&
        (passedBySign(prevFwdM, fwdM) || passedByDistance(prevDistM, distM))

    /** 부호 반전 통과 — 직전 전방(+) 부호 거리가 이번 tick 0 이하(뒤/옆)로 바뀌었다. */
    fun passedBySign(prevFwdM: Double?, fwdM: Double): Boolean =
        prevFwdM != null && fwdM.isFinite() && prevFwdM.isFinite() &&
            prevFwdM > 0.0 && fwdM <= BEHIND_EPS_M

    /** 가까워지다 멀어짐 통과 — 직전 ≤ 60m 이던 카메라가 이번 tick [CLOSER_MARGIN_M] 넘게 더 멀어졌다. */
    fun passedByDistance(prevDistM: Double?, distM: Double): Boolean =
        prevDistM != null && distM.isFinite() && prevDistM <= PASSED_DIST_LIMIT_M &&
            distM > prevDistM + CLOSER_MARGIN_M

    /** 통과한 카메라를 아직 다시 경고하지 않아야 하는가 — 통과 시각으로부터 5분. */
    fun stillSuppressed(passedAtMs: Long, nowMs: Long): Boolean =
        passedAtMs > 0L && nowMs - passedAtMs in 0 until PASS_RETENTION_MS

    /**
     * 통과·전방 카메라 없음 뒤 표시 상태가 **완전히 비워졌는지**(잔류 0 검증).
     *  - 전방 카메라 활성 false · 표시 거리 -1 · 카메라존 과속 false · 카메라 제한 -1.
     */
    fun isDisplayCleared(
        cameraAheadActive: Boolean,
        cameraDistM: Int,
        cameraZoneSpeeding: Boolean,
        cameraAheadLimitKmh: Int
    ): Boolean = !cameraAheadActive && cameraDistM == -1 && !cameraZoneSpeeding && cameraAheadLimitKmh == -1
}
