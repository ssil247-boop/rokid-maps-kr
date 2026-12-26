package com.rokid.hud.shared.guide

/**
 * v0.80 (SIGNAL-SPEED-CAM-ICON-01 · VOICE-SIGNAL-CAM-CRUD-01): **전방 단속카메라 종류 판정·그림 키 정책** — 순수 Kotlin.
 *
 * 발니님 요청(2026-12-26 10:58): *"신호위반 단속 카메라도 정보확보해 그림표시 및 안내할것.(과속단속카메라도 그림만들기)"*
 *
 * 경찰청 「전국무인교통단속카메라표준데이터」의 단속구분(`regltSe`) 비트마스크([TYPE_SPEED]·[TYPE_SIGNAL]·[TYPE_SECTION])와
 * 이동식 여부로 카메라 종류 키를 만든다. 이 키는
 *  - 안경 HUD 그림 아이콘 선택(과속 단속카메라 / 신호위반 단속카메라 / 신호·과속 동시단속카메라)
 *  - 안내 문구·음성 문장
 *  - 음성제보 `camera_crud` 피드백 기록의 종류
 * 에서 같은 값을 공유한다.
 */
object CameraKindPolicy {

    /** 과속 단속카메라(속도만 단속) */
    const val SPEED = "speed"
    /** 신호·과속 동시단속카메라(신호 + 속도) */
    const val SIGNAL_SPEED = "signal_speed"
    /** 신호위반 단속카메라(신호만 단속) */
    const val SIGNAL_ONLY = "signal_only"
    /** 구간단속 카메라 */
    const val SECTION = "section"
    /** 사용자 제보 이동식 단속카메라 */
    const val MOBILE = "mobile"

    /** SpeedCamera.typeMask 비트(phone 모듈 KoreaSpeedCameraDb 와 같은 값). */
    const val TYPE_SPEED = 1
    const val TYPE_SIGNAL = 2
    const val TYPE_SECTION = 4

    /**
     * 실제 단속 비트·구간 위치·이동식 여부로 종류 키를 만든다.
     * 이동식 > 구간단속 > 신호+과속 > 신호전용 > 과속 순으로 판정한다.
     */
    fun of(typeMask: Int, sectionPos: Int = 0, mobile: Boolean = false): String {
        if (mobile) return MOBILE
        if ((typeMask and TYPE_SECTION) != 0 || sectionPos != 0) return SECTION
        val speed = (typeMask and TYPE_SPEED) != 0
        val signal = (typeMask and TYPE_SIGNAL) != 0
        return when {
            signal && speed -> SIGNAL_SPEED
            signal -> SIGNAL_ONLY
            else -> SPEED
        }
    }

    /** 정규화 — 모르는 값은 빈 문자열. */
    fun normalize(raw: String?): String = when (raw?.trim()?.lowercase()) {
        SPEED, SIGNAL_SPEED, SIGNAL_ONLY, SECTION, MOBILE -> raw.trim().lowercase()
        else -> ""
    }

    /** 신호 단속(신호위반 또는 신호·과속 동시) 카메라인가 — 그림 아이콘이 신호위반 카메라 모양이다. */
    fun hasSignalEnforcement(kind: String?): Boolean =
        normalize(kind) == SIGNAL_ONLY || normalize(kind) == SIGNAL_SPEED

    /** 과속 단속(과속·신호과속·구간·이동식) 카메라인가 — 속도 단속 기준을 쓰는 카메라. */
    fun hasSpeedEnforcement(kind: String?): Boolean = when (normalize(kind)) {
        SPEED, SIGNAL_SPEED, SECTION, MOBILE -> true
        else -> false
    }

    /** 사람이 읽는 이름 — 안내 문구·음성·피드백에 쓴다. */
    fun label(kind: String?): String = when (normalize(kind)) {
        SPEED -> "과속 단속카메라"
        SIGNAL_SPEED -> "신호·과속 동시단속카메라"
        SIGNAL_ONLY -> "신호위반 단속카메라"
        SECTION -> "구간단속 카메라"
        MOBILE -> "이동식 단속카메라"
        else -> "단속카메라"
    }

    /** 안경 HUD 배지에 들어가는 짧은 이름(글자 수 제한). */
    fun badgeLabel(kind: String?): String = when (normalize(kind)) {
        SPEED -> "과속카메라"
        SIGNAL_SPEED -> "신호과속카메라"
        SIGNAL_ONLY -> "신호위반카메라"
        SECTION -> "구간단속"
        MOBILE -> "이동식카메라"
        else -> ""
    }

    /**
     * 안경 HUD 에 그릴 그림 종류 — `signal_cam`(신호위반 단속카메라: 신호등 + 카메라 몸체),
     * `speed_cam`(과속 단속카메라: 카메라 몸체 + 속도 표시). 종류를 모르면 `speed_cam`.
     */
    fun iconKind(kind: String?): String =
        if (hasSignalEnforcement(kind)) "signal_cam" else "speed_cam"

    /** 음성제보 등록 종류 키 — `signal_speed`(신호·과속 동시) / `signal_only`(신호위반). 모르면 빈 문자열. */
    fun fromVoiceKind(raw: String?): String = when (raw?.trim()?.lowercase()) {
        SIGNAL_SPEED, "signal_speed_camera", "signalspeed" -> SIGNAL_SPEED
        SIGNAL_ONLY, "signal_camera", "signal", "signalonly", "signal_violation" -> SIGNAL_ONLY
        else -> ""
    }

    /** 음성제보로 등록·삭제할 때 `camera_crud` 피드백에 남기는 종류 이름. */
    fun feedbackKind(kind: String?): String = when (normalize(kind)) {
        SIGNAL_SPEED -> "signal_speed"
        SIGNAL_ONLY -> "signal_only"
        SECTION -> "section"
        MOBILE -> "mobile"
        else -> "fixed"
    }
}
