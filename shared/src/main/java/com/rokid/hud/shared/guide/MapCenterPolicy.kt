package com.rokid.hud.shared.guide

/**
 * v0.80 (MAP-CENTER-ON-CAR-01): **안경 미니맵 카메라 중심 = 내 차** 정책 — 순수 Kotlin(JVM 테스트 대상).
 *
 * 음성제보(`feedback_1798249114134.json`, 경명대로): *"내 차 중심으로 지도를 표시할 것"*
 *
 * v0.79 까지는 권장 차선에 따라 **내 차 화살표를 좌우로 옮겨** 그렸다(차선 위치 표현). 그러면 화면(지도)의
 * 중심은 도로 중앙에 남고 내 차가 옆으로 비켜 보였다. v0.80 부터는 **내 차 화살표를 미니맵 정중앙에 고정**하고,
 * 차선 이동분만큼 **지도(타일·경로·표식)를 반대 방향으로 옮겨** 카메라 중심이 항상 내 차를 따라간다.
 */
object MapCenterPolicy {

    /**
     * 카메라(지도) 중심에 더할 가로 이동(px) — 내 차 화살표를 화면 중앙에 고정하기 위해
     * 차선 이동분([carLaneShiftPx])의 반대로 지도를 옮긴다.
     */
    fun cameraShiftX(carLaneShiftPx: Float): Float {
        if (!carLaneShiftPx.isFinite()) return 0f
        // 지도가 화면 밖으로 과하게 밀리지 않도록 이동 폭을 제한한다(최대 ±14px).
        return (-carLaneShiftPx).coerceIn(-MAX_SHIFT_PX, MAX_SHIFT_PX)
    }

    /** 내 차 화살표를 그릴 x 좌표 — 항상 미니맵 정중앙. */
    fun carAnchorX(centerX: Float, carLaneShiftPx: Float): Float = centerX

    /** 카메라 중심이 내 차 위치에서 벗어난 거리(px) — 0.5px 이내면 중앙 정렬로 본다. */
    fun offCenterPx(carX: Float, centerX: Float): Float =
        if (carX.isFinite() && centerX.isFinite()) kotlin.math.abs(carX - centerX) else Float.NaN

    /** 카메라 중심이 내 차 위에 있는가(허용 오차 [tolPx]). */
    fun isCenteredOnCar(carX: Float, centerX: Float, tolPx: Float = 0.5f): Boolean {
        val d = offCenterPx(carX, centerX)
        return d.isFinite() && d <= tolPx
    }

    const val MAX_SHIFT_PX = 14f
}
