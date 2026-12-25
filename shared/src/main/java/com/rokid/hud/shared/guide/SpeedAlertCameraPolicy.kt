package com.rokid.hud.shared.guide

/**
 * v0.77 (SPEED-ALERT-CAM-ONLY-01): **지도에 유효한 단속 카메라가 없으면 제한속도를 초과해도 과속 경고음을 울리지 않는다**.
 *
 * 발니님 요청(2026-12-25): `"내비 운행 중 제한 속도 초과 시에도 카메라가 지도에 없는 경우에 경고음 울리지 말 것."`
 *
 *  - 경고음(띵동~·경고 차임)은 **전방 300m 안에 삭제·억제되지 않은 유효한 과속 단속 카메라**가 있을 때만 울린다.
 *  - 카메라가 없을 때(또는 삭제 억제된 카메라뿐일 때)는 제한속도를 초과해도 무음이다.
 *  - 화면의 현재 속도·제한속도 표시는 그대로 정직하게 보낸다(이 정책은 소리 판정만 한다).
 */
object SpeedAlertCameraPolicy {

    /** 경고음 알림 거리(m) — [SpeedCameraRangePolicy.ALERT_RANGE_M] 와 같은 300m */
    const val ALERT_RANGE_M = SpeedCameraRangePolicy.ALERT_RANGE_M

    /** 전방에 유효한 단속 카메라가 경고 범위 안에 있는가. */
    fun cameraInAlertRange(cameraAhead: Boolean, cameraDistM: Double): Boolean =
        cameraAhead && !cameraDistM.isNaN() && cameraDistM >= 0.0 && cameraDistM <= ALERT_RANGE_M

    /**
     * 지금 과속 경고음·과속 안내를 울려야 하는가.
     * @param overSpeed 제한속도(+허용 마진) 초과 여부 — 카메라와 무관한 도로 제한속도 기준
     * @param cameraZoneSpeeding 전방 카메라 제한 기준 과속 중인지
     * @param cameraAhead 전방에 유효 카메라(삭제·억제 제외)가 있는지
     * @param cameraDistM 전방 카메라까지 거리(m, 모르면 -1)
     */
    fun shouldWarn(
        overSpeed: Boolean,
        cameraZoneSpeeding: Boolean,
        cameraAhead: Boolean,
        cameraDistM: Double
    ): Boolean = cameraZoneSpeeding || (overSpeed && cameraInAlertRange(cameraAhead, cameraDistM))

    /** 무음 이유(진단 로그용) — 경고해야 하면 빈 문자열. */
    fun silentReason(
        overSpeed: Boolean,
        cameraZoneSpeeding: Boolean,
        cameraAhead: Boolean,
        cameraDistM: Double
    ): String = when {
        shouldWarn(overSpeed, cameraZoneSpeeding, cameraAhead, cameraDistM) -> ""
        overSpeed -> if (cameraAhead) "camera_out_of_range" else "no_camera"
        else -> "not_overspeed"
    }
}
