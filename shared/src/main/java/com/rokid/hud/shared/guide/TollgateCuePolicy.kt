package com.rokid.hud.shared.guide

/**
 * v0.78 (v0.78-TOLLGATE-LANE-01): **요금소 하이패스 차로 확인 · 30km/h 서행 안내 정책** — 순수 계산(공용).
 *
 * 발니님 요청 범위(전국 감사 #8): 요금소 진입 시 `30km/h` 감속 주의와 `하이패스 차로 확인` 큐를
 * 기존 통행료 줄과 함께 보여 준다. **차로 번호(1~3차로 등)는 API 가 주지 않으므로 지어내지 않는다** —
 * 실제 차로 배정 자료가 없으면 "하이패스 차로 확인"까지만 안내한다.
 */
object TollgateCuePolicy {

    /** 요금소 감속 기준 속도(km/h) — 하이패스 차로 통과 속도 안내. */
    const val SPEED_CAUTION_KMH = 30
    const val CUE_HIPASS = "하이패스 차로 확인"
    const val CUE_SPEED = "30km/h"

    /** 요금소 안내가 뜨는 거리 범위(m) — 기존 톨게이트 줄(500m)과 같다. */
    const val RANGE_M = 500

    fun isActive(tollName: String?, distM: Int): Boolean = !tollName.isNullOrBlank() && distM in 1..RANGE_M

    /** HUD 한 줄 큐 — `하이패스 차로 확인 · 30km/h`. */
    fun cueLine(): String = "$CUE_HIPASS · $CUE_SPEED"

    /** 폰 배너 꼬리 — ` · 하이패스 차로 확인 · 30km/h`. */
    fun bannerSuffix(): String = " · " + cueLine()

    /** TTS 안내 문장 꼬리 — `하이패스 차로를 확인하고 30킬로 이하로 서행하세요.` */
    fun speechCue(): String = "하이패스 차로를 확인하고 30킬로 이하로 서행하세요."

    /** 차로 번호를 지어내지 않는 이유 문구(테스트·문서용). */
    const val HONEST_NO_LANE_NUMBER_NOTE = "차로 번호는 공공 API 가 제공하지 않아 안내하지 않는다"
}
