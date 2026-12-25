package com.rokid.hud.shared.guide

/**
 * v0.77 (SPEED-ALERT-CAM-ONLY-01): **지도에 유효한 단속 카메라가 없으면 제한속도를 초과해도 과속 경고음을 울리지 않는다**.
 *
 * 발니님 요청(2026-12-25): `"내비 운행 중 제한 속도 초과 시에도 카메라가 지도에 없는 경우에 경고음 울리지 말 것."`
 *
 *  - 경고음(띵동~·경고 차임)은 **전방 300m 안에 삭제·억제되지 않은 유효한 과속 단속 카메라**가 있을 때만 울린다.
 *  - 카메라가 없을 때(또는 삭제 억제된 카메라뿐일 때)는 제한속도를 초과해도 무음이다.
 *  - 화면의 현재 속도·제한속도 표시는 그대로 정직하게 보낸다(이 정책은 소리 판정만 한다).
 *
 * v0.79 (SPEED-DIAG-LIMIT10-RANGE-01 · 실주행 진단 `feedback_1798200051550.json`):
 *  - ① `cameraDistM=785m` 에서 `chime` 이 울렸다 — 카메라존 과속(`cameraZoneSpeeding`)이 300m 알림 범위 밖
 *    카메라의 제한속도로도 계산돼 발화했다. 이제 **카메라존 과속도 300m 안 카메라일 때만** 인정한다.
 *  - ② `limitKmh=10`(주차장·이면도로 저속 오버라이드/OSM 저속값)이 본선 카메라 제한 60km/h 를 덮어
 *    `speed=17` 에 `chime` 이 울렸다. 전방 300m 안 유효 카메라의 본선 제한(≥30km/h)이 있으면
 *    저속(1~29km/h) 도로 제한값은 카메라 제한으로 보정한다([guardLowSpeedLimit]).
 */
object SpeedAlertCameraPolicy {

    /** 경고음 알림 거리(m) — [SpeedCameraRangePolicy.ALERT_RANGE_M] 와 같은 300m */
    const val ALERT_RANGE_M = SpeedCameraRangePolicy.ALERT_RANGE_M

    /** v0.79: 이 아래(1~29km/h)는 주차장·단지·이면도로 저속값으로 보고 본선 카메라 제한을 덮지 않는다. */
    const val LOW_SPEED_FLOOR_KMH = 30

    /** 전방에 유효한 단속 카메라가 경고 범위 안에 있는가. */
    fun cameraInAlertRange(cameraAhead: Boolean, cameraDistM: Double): Boolean =
        cameraAhead && !cameraDistM.isNaN() && cameraDistM >= 0.0 && cameraDistM <= ALERT_RANGE_M

    /**
     * v0.79: 카메라존 과속(제한 기준 초과)으로 경고할 수 있는가 — 300m 안 카메라일 때만.
     * 785m 밖 카메라의 제한속도로 `chime` 이 울리던 오류를 막는다.
     */
    fun cameraZoneSpeedingInRange(
        cameraZoneSpeeding: Boolean,
        cameraAhead: Boolean,
        cameraDistM: Double
    ): Boolean = cameraZoneSpeeding && cameraInAlertRange(cameraAhead, cameraDistM)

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
    ): Boolean = cameraInAlertRange(cameraAhead, cameraDistM) &&
        (cameraZoneSpeeding || overSpeed)

    /**
     * v0.79: 도로 제한속도에 **전방 카메라 본선 제한 보정**을 적용한다.
     *  - 전방 300m 안 유효 카메라의 제한([cameraLimitKmh])이 30km/h 이상이고,
     *    지금 도로 제한([roadLimitKmh])이 1~29km/h(주차장·이면도로 저속값) 이면 카메라 제한을 쓴다.
     *  - 그 밖에는 도로 제한을 그대로 둔다(정상 30 이상 제한·어린이보호구역 30·오버라이드 60 유지).
     */
    fun guardLowSpeedLimit(
        roadLimitKmh: Int,
        cameraAhead: Boolean,
        cameraDistM: Double,
        cameraLimitKmh: Int
    ): Int {
        if (!cameraInAlertRange(cameraAhead, cameraDistM)) return roadLimitKmh
        if (cameraLimitKmh < LOW_SPEED_FLOOR_KMH) return roadLimitKmh
        if (roadLimitKmh in 1 until LOW_SPEED_FLOOR_KMH) return cameraLimitKmh
        return roadLimitKmh
    }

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
