package com.rokid.hud.phone

/**
 * v6.8 (C-4 · C-5): **도보·자전거 안내 원칙** — 순수 Kotlin(JVM 테스트 대상).
 *
 * - 도보: 인도와 횡단보도로 안내한다. 무단횡단(차도 직선 가로지르기)은 안내하지 않는다.
 *   경로는 OSRM `routed-foot`(OpenStreetMap 보행자 프로필: `highway=footway/path/steps`, `foot=yes`,
 *   횡단보도 `highway=crossing`/`footway=crossing`)으로 계산한다 — 차량용 도로를 직선으로 가로지르는
 *   임의 경로를 만들지 않는다(직선 점프 폴백 없음).
 * - 자전거: 자전거도로를 우선 안내하고(`routed-bike` 프로필: `highway=cycleway`·`bicycle=designated` 우선),
 *   자전거도로가 없는 구간은 일반도로로 안내한다.
 *
 * 실제 OSM 데이터 품질(인도·횡단보도 태그 누락)에 따라 세부 경로는 달라질 수 있으며,
 * 이 정책은 안내 문구·금지 원칙만 담는다.
 */
object WalkSafetyPolicy {

    const val WALKING_START_NOTICE = "인도와 횡단보도로 안내합니다. 무단횡단은 안내하지 않습니다."
    const val BICYCLE_START_NOTICE = "자전거도로를 우선 안내합니다. 자전거도로가 없으면 일반도로로 안내합니다."

    /** 도보 경로 안내에 무단횡단 안내가 섞이지 않았는지(금지 문구 가드). */
    fun isJaywalkInstruction(instruction: String?): Boolean {
        val t = instruction?.trim().orEmpty()
        if (t.isEmpty()) return false
        // 명시적 무단횡단 안내 문구만 잡는다(일반 "횡단보도" 안내는 통과)
        return t.contains("무단횡단으로") || t.contains("무단 횡단으로") || t.contains("차도로 바로 가로질러")
    }

    /** 도보·자전거 모드에서 차량 전용 안내(고속도로·단속카메라 등)를 내보내지 않을지. */
    fun suppressesVehicleGuidance(travelMode: String?): Boolean {
        val m = travelMode?.trim()?.lowercase().orEmpty()
        return m == "walking" || m == "bicycle"
    }

    /** 도보 안내 문구가 인도/횡단보도 계열인지 — 정책 점검용. */
    fun isSidewalkOrCrossingName(name: String?): Boolean {
        val t = name?.trim()?.lowercase().orEmpty()
        if (t.isEmpty()) return false
        return t.contains("인도") || t.contains("보도") || t.contains("횡단보도") || t.contains("육교") ||
            t.contains("지하보도") || t.contains("footway") || t.contains("sidewalk") || t.contains("crossing")
    }
}
