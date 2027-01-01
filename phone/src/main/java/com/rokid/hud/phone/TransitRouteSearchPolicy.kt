package com.rokid.hud.phone

/**
 * v0.91 (#4 TRANSIT-SUBWAY-ONLY-ODSAY-PRIORITY-01): **대중교통 필터별 엔진 시도 순서·결과 검증 정책**.
 *
 * `지하철만`(searchPathType=1)·`버스만`(2) 필터에서 TMAP 을 먼저 불러 TMAP 의 혼합 경로만 돌아와
 * ODsay 공식 `searchPathType` 이 아예 호출되지 않던 버그를 고친다.
 *  - searchPathType 이 1·2 이고 ODsay 키가 있으면 **ODsay(searchPathType) 1순위**.
 *  - ODsay 결과에 요청 수단이 없으면 로컬 필터로 걸러낸다(SUBWAY_ONLY → 지하철만, BUS_ONLY → 버스만).
 *  - 걸러낸 결과가 비면(ODsay 자체가 빈 결과) **혼합 경로 폴백** — 결과 옵션에 `혼합 경로 포함` 배지를 붙여
 *    도보→역/정류장→탑승→도보 구조의 다른 수단 포함 경로임을 숨기지 않는다.
 */
object TransitRouteSearchPolicy {

    const val BADGE_MIXED_FALLBACK = "혼합 경로 포함"

    /** 시도 엔진 순서 — ODsay 우선 조건이 있으면 ODsay 를 맨 앞으로 올린다. */
    fun engineOrder(
        effectiveProvider: RoutingProvider,
        hasTmap: Boolean,
        hasOdsay: Boolean,
        hasGoogle: Boolean,
        searchPathType: Int
    ): List<RoutingProvider> {
        val explicit = when (effectiveProvider) {
            RoutingProvider.TMAP -> if (hasTmap) listOf(RoutingProvider.TMAP) else emptyList()
            RoutingProvider.ODSAY -> if (hasOdsay) listOf(RoutingProvider.ODSAY) else emptyList()
            RoutingProvider.GOOGLE -> if (hasGoogle) listOf(RoutingProvider.GOOGLE) else emptyList()
            else -> emptyList()
        }
        val auto = buildList {
            // v0.95 (#6 PERSONAL-API-KEY-NOTICE-AND-ODSAY-FIRST-01): ODsay(일 1,000건)를 SK TMAP 대중교통(일 10건)보다 먼저 부른다.
            if (hasOdsay) add(RoutingProvider.ODSAY)
            if (hasTmap) add(RoutingProvider.TMAP)
            if (hasGoogle) add(RoutingProvider.GOOGLE)
        }
        val base = (explicit + auto).distinct()
        // v0.91: 지하철만·버스만 필터에서는 ODsay 공식 searchPathType 을 지원하는 ODsay 를 1순위로.
        if (searchPathType in 1..2 && hasOdsay) {
            return listOf(RoutingProvider.ODSAY) + base.filter { it != RoutingProvider.ODSAY }
        }
        return base
    }

    /** searchPathType(1=지하철만, 2=버스만) → 요청한 TransitRouteOption.modeCategory. 그 밖은 null. */
    fun requiredCategory(searchPathType: Int): String? = when (searchPathType) {
        1 -> "SUBWAY"
        2 -> "BUS"
        else -> null
    }

    /** 요청 수단만 있는 옵션(엄격 일치). 비면 빈 목록. */
    fun strictOnly(options: List<TransitRouteOption>, searchPathType: Int): List<TransitRouteOption> {
        val cat = requiredCategory(searchPathType) ?: return options
        return options.filter { it.modeCategory.equals(cat, ignoreCase = true) }
    }

    /**
     * v0.91: 필터 결과 확정 — 요청 수단만 있는 옵션이 있으면 그것만, 없으면 혼합 폴백으로 배지를 붙여 돌려준다.
     * @return (옵션 목록, 혼합 폴백 여부). 필터가 없으면(0) 입력 그대로.
     */
    fun finalize(options: List<TransitRouteOption>, searchPathType: Int): Pair<List<TransitRouteOption>, Boolean> {
        if (searchPathType !in 1..2) return Pair(options, false)
        val strict = strictOnly(options, searchPathType)
        if (strict.isNotEmpty()) return Pair(strict, false)
        val mixed = options.map { o ->
            if (o.badges.contains(BADGE_MIXED_FALLBACK)) o else o.copy(badges = o.badges + BADGE_MIXED_FALLBACK)
        }
        return Pair(mixed, true)
    }
}
