package com.rokid.hud.phone

/**
 * v0.95 (#10 `V95-DEMO-FROMROUTE-STRUCTURE-PARITY-01`): **fromRoute 모의주행의 구조물 분류를 실주행과 같은 SSOT 로** — 순수 정책.
 *
 * 기존 `NavigationDemoPlayer.routeSegments` 는 고가 옆길 판정을 `UnderpassClassifier`(지하차도 분류기)로 해서
 * TMAP `turnType 124`(고가도로옆)가 옆길로 잡히지 않고 `overpass`(진입)로 둔갑했다. 지하차도 옆길도
 * turnType 만으로는 우측(`side`) 고정이라 실주행의 좌/우 보정이 빠졌다.
 *
 * 이제 실주행과 같은 [StructureAdvancePolicy.kindOf] 로 구조물을 가르고, 지하차도 옆길은
 * 진행 방위·OSM 지하차도 후보([RoadFeatureClient.underpassSide])로 좌/우를 보정한다.
 */
object DemoStructureParityPolicy {

    data class Fields(
        val structureKind: String = "",
        val structureName: String = "",
        val underpass: String = "",
        val underpassName: String = ""
    )

    /**
     * @param step 경로 스텝(턴 유형·시설물 종류 포함)
     * @param travelBearingDeg 이 구간의 진행 방위(도). 모르면 NaN
     * @param feature 회전 지점의 OSM 구조물 캐시(없으면 null)
     */
    fun fields(step: NavigationStep?, travelBearingDeg: Double = Double.NaN, feature: RoadFeature? = null): Fields {
        if (step == null) return Fields()
        val kind = StructureAdvancePolicy.kindOf(step.instruction, step.roadName, step.turnType, step.facilityKind)
        val structureKind = when (kind) {
            StructureKind.TUNNEL -> "tunnel"
            StructureKind.OVERPASS -> "overpass"
            StructureKind.OVERPASS_SIDE -> "overpass_side"
            else -> ""
        }
        val structureName = if (structureKind.isNotEmpty()) {
            StructureAdvancePolicy.nameOf(kind, step.instruction, step.facilityName, step.roadName)
        } else ""
        var up = UnderpassClassifier.classifyStep(step)
        if (up == UnderpassState.SIDE && feature != null && travelBearingDeg.isFinite()) {
            up = RoadFeatureClient.underpassSide(feature, travelBearingDeg)
        }
        return Fields(structureKind, structureName, up.key, UnderpassClassifier.underpassName(step))
    }
}
