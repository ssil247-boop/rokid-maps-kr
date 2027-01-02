package com.rokid.hud.shared.guide

/**
 * v0.80 (MAP-DATA-PRECISION-01): **공개 정밀 지도·도로 데이터 출처 목록과 사용 규칙** — 순수 Kotlin.
 *
 * 발니님 요청(2026-12-26 09:18): *"지도 정교한 데이터 최대한 확보 반영할것"*
 * 원칙: 저작권·약관을 어기는 비공식 크롤링·샘플 키 하드코딩은 절대 하지 않고, **공개 라이선스 데이터만** 쓴다.
 *
 * 앱(Balni 내비)이 실제로 쓰는 데이터와 라이선스를 한 곳에 적어 두고
 *  - 지도 정밀도에 쓰는 순서([speedLimitRank] — 실측·공공 단속 기준이 추정값을 덮는다)
 *  - 사용자에게 보여 줄 출처 한 줄([provenanceLine])
 *  - 라이선스 안전성 검사([isAllowedLicense])
 * 를 제공한다.
 */
object PublicMapDataRegistry {

    data class Source(
        /** 데이터 키 — `police_camera_db` 등 */
        val key: String,
        /** 사람이 읽는 이름 */
        val name: String,
        /** 출처 기관·사이트 */
        val provider: String,
        /** 라이선스 표기 */
        val license: String,
        /** 앱에서 쓰는 곳 */
        val usage: String,
        /** 앱에 내장되어 있나(오프라인) */
        val bundled: Boolean
    )

    /** 허용 라이선스 키워드 — 공공누리·ODbL·CC BY 등 공개 라이선스만 인정한다. */
    private val ALLOWED_LICENSE_WORDS = listOf("공공누리", "이용허락범위 제한 없음", "제한 없음", "ODbL", "CC BY", "CC-BY", "공공데이터", "KOGL", "공식 API 이용약관", "본인 데이터")

    const val SRC_POLICE_CAMERA = "police_camera_db"
    const val SRC_SCHOOL_ZONE = "school_zone_db"
    const val SRC_HIGHWAY_LIMIT = "highway_speed_limit"
    const val SRC_REST_AREA = "rest_area"
    /** v0.99 (#3): 한국도로공사 고속도로 출입시설(IC/JC) 위치정보 525행 */
    const val SRC_EX_IC_JC = "ex_ic_jc"
    /** v0.99 (#6): 한국도로공사 영업소(톨게이트) 위치정보 398행 */
    const val SRC_EX_TOLLGATE = "ex_tollgate"
    /** v0.99 (#5): 국토교통부 표준노드링크 경량 인덱스 113,439링크 */
    const val SRC_NODELINK_HYBRID = "nodelink_hybrid_index"
    /** v0.99 (#7): 국토교통부 표준노드링크 회전제한(TURNINFO) 44,108행 */
    const val SRC_NODELINK_TURNINFO = "nodelink_turninfo"
    const val SRC_OSM_OVERPASS = "osm_overpass"
    const val SRC_OSM_TILES = "osm_tiles"
    /** v1.00 (#1 `v1.00-OPENFREEMAP-DUAL-ENGINE-01`): 폰 벡터지도(3D) — OpenFreeMap 벡터타일 + Balni-Day/Night 스타일 포크 */
    const val SRC_OPENFREEMAP_VECTOR = "openfreemap_vector"
    /** v1.00 (#2 `v1.00-USER-KEY-PUBLIC-APIS-01`): 교통링크 OpenAPI(15056674) — 사용자 본인 키 입력 시에만 */
    const val SRC_TRAFFIC_LINK_OPENAPI = "traffic_link_openapi"
    /** v1.00 (#2): 브이월드 오픈API — 사용자 본인 키 입력 시에만(결과 저장·캐시 금지) */
    const val SRC_VWORLD_OPENAPI = "vworld_openapi"
    /** v1.00 (#2): 건축HUB 건축물대장(15134735) — 사용자 본인 키 입력 시에만 */
    const val SRC_BUILDING_LEDGER = "building_ledger"
    /*
     * v1.00 (#3 `v1.00-NGII-HD-MAP-STUDY-01`): 국토지리정보원 정밀도로지도(15059912)는 대용량 SHP·로그인·전용 전송 S/W·
     * 판매/배포 시 간행심사(공간정보법 §15) 이슈로 **앱에 탑재하지 않는다**(통째 번들 금지 · 로그인/간행심사 우회 금지).
     * 차선·정지선·신호기 사전 추출 가능성과 제약은 `notes/balni-navi-v100-ngii-hd-map-study.md` 연구 메모 참고.
     */
    const val SRC_TMAP = "tmap_route"
    const val SRC_ODSAY = "odsay_transit"
    const val SRC_USER_REPORT = "user_report"

    /** 앱에 내장된(오프라인 즉시 조회) 공개 데이터. */
    val bundledSources: List<Source> = listOf(
        Source(
            SRC_POLICE_CAMERA, "전국무인교통단속카메라표준데이터",
            "경찰청·지방자치단체 (data.go.kr 15028200)", "이용허락범위 제한 없음",
            "과속·신호위반·신호과속·구간단속 카메라 위치·제한속도 (내장 DB)", bundled = true
        ),
        Source(
            SRC_SCHOOL_ZONE, "전국 어린이보호구역 표준데이터",
            "경찰청·교육부 (data.go.kr)", "이용허락범위 제한 없음",
            "어린이보호구역 위치·구간 (내장 DB)", bundled = true
        ),
        Source(
            SRC_HIGHWAY_LIMIT, "고속도로 제한속도 공개 데이터",
            "한국도로공사·국토교통부 (data.go.kr 15085958)", "이용허락범위 제한 없음",
            "고속도로 노선별 제한속도 보정", bundled = true
        ),
        Source(
            SRC_REST_AREA, "전국 휴게소 정보",
            "한국도로공사 (data.go.kr 15025446)", "이용허락범위 제한 없음",
            "고속도로 휴게소 사전 안내", bundled = true
        ),
        Source(
            SRC_EX_IC_JC, "고속도로 출입시설(IC/JC) 위치정보 (2026.11)",
            "한국도로공사 (data.ex.co.kr / data.go.kr 15112762)", "이용허락범위 제한 없음",
            "공식 IC/JC 명칭·노선·좌표 525행 — IC/JC 중앙 확장 출구명 보강·방면 안내 보조(내장 CSV)", bundled = true
        ),
        Source(
            SRC_EX_TOLLGATE, "고속도로 영업소(톨게이트) 위치정보",
            "한국도로공사 (data.ex.co.kr 영업소 현황)", "이용허락범위 제한 없음",
            "공식 영업소 398곳 좌표 — 톨게이트 접근 안내·중앙 확장 보조(내장 CSV · 민자 운영사 영업소 미포함)", bundled = true
        ),
        Source(
            SRC_NODELINK_HYBRID, "표준노드링크 경량 인덱스(고속·도시고속+인천 수도권)",
            "국토교통부 표준노드링크 (NODELINKDATA_20261217)", "공공누리 1유형",
            "고유 113,439링크 — 제한속도·도로등급·높이/중량 제한 보강(링크 중점 1점/링크, 적응 반경 매칭 · 내장 CSV)", bundled = true
        ),
        Source(
            SRC_NODELINK_TURNINFO, "표준노드링크 회전제한(TURNINFO)",
            "국토교통부 표준노드링크 (NODELINKDATA_20261217)", "공공누리 1유형",
            "회전제한 44,108행(40,380교차로 ≈ 전국 4.5%) — 공식 보조 경고만(미수록=허용 아님, 시간제·조건부 분리 · 내장 CSV)", bundled = true
        )
    )

    /** 실행 중 공개 API 로 조회하는 데이터(약관 준수: 공식 API·공개 데이터만). */
    val liveSources: List<Source> = listOf(
        Source(
            SRC_OSM_OVERPASS, "OpenStreetMap Overpass API",
            "OpenStreetMap contributors", "ODbL 1.0",
            "회전 지점 차선(turn:lanes)·랜드마크·지하차도/램프 구조물·주변 POI·아파트 relation 단지/동 번호 제외·주변 대형 건물 높이(height/building:levels) 외곽선·동 지명(place=suburb/quarter/neighbourhood) 폴백", bundled = false
        ),
        Source(
            SRC_OSM_TILES, "OpenStreetMap 타일",
            "OpenStreetMap contributors", "ODbL 1.0",
            "안경 미니맵·폰 지도 타일 (온라인 조회, 출처 표기)", bundled = false
        ),
        Source(
            SRC_OPENFREEMAP_VECTOR, "OpenFreeMap 벡터지도(3D) · Balni-Day/Balni-Night 스타일",
            "OpenFreeMap · OpenMapTiles · OpenStreetMap contributors", "ODbL 1.0 (스타일 MIT)",
            "폰 전용 벡터지도(3D 건물 render_height) — MapLibre Native Android OpenGL 13.9.0 · 기존 OSM 듀얼 토글(기본 OSM) · 출처 © OpenFreeMap © OpenStreetMap 항상 표시 · 오프라인은 사용자가 시작하는 다운로드만(1건 ≤3,000타일·≤50MB·고유 UA)", bundled = false
        ),
        Source(
            SRC_TRAFFIC_LINK_OPENAPI, "국토교통부 교통링크 OpenAPI (15056674)",
            "국토교통부 국가공간정보센터 (data.go.kr)", "공공누리 1유형",
            "사용자 본인 키를 입력한 경우에만 실시간 링크 속성 보조(비면 미사용 — 기존 무료 흐름 그대로)", bundled = false
        ),
        Source(
            SRC_VWORLD_OPENAPI, "브이월드 오픈API (역지오코딩)",
            "국토교통부 공간정보 오픈플랫폼 (vworld.kr)", "공공누리 1유형",
            "사용자 본인 키를 입력한 경우에만 행정동 역지오코딩 보조(비면 미사용 — 기존 무료 흐름 그대로) — 약관상 결과 저장·로컬 캐시 금지(vworldTileCachingAllowed() == false · 공간정보 국외 반출 금지)", bundled = false
        ),
        Source(
            SRC_BUILDING_LEDGER, "국토교통부 건축HUB 건축물대장 (15134735)",
            "국토교통부 건축문화경관과 (data.go.kr)", "공공누리 1유형",
            "사용자 본인 키를 입력한 경우에만 OSM 높이 누락 건물의 표제부 높이(heit) 보조(비면 미사용)", bundled = false
        ),
        Source(
            SRC_TMAP, "TMAP 경로·교통 정보",
            "SK텔레콤", "공식 API 이용약관 (사용자 본인 API 키)",
            "경로·회전 안내·차선·실시간 교통·도로 제한속도", bundled = false
        ),
        Source(
            SRC_ODSAY, "ODsay 대중교통 경로",
            "ODsay", "공식 API 이용약관 (사용자 본인 API 키)",
            "대중교통 경로·정류장·역·도착 정보", bundled = false
        ),
        Source(
            SRC_USER_REPORT, "사용자 음성 제보·보정",
            "Balni 내비 사용자", "사용자 본인 데이터",
            "제한속도 정정·카메라 등록/삭제·차선 보정·도로 알림", bundled = false
        )
    )

    fun all(): List<Source> = bundledSources + liveSources

    fun byKey(key: String): Source? = all().firstOrNull { it.key == key }

    /** 공개 라이선스인가 — 비공식 크롤링·약관 위반 출처는 쓰지 않는다. */
    fun isAllowedLicense(license: String?): Boolean =
        ALLOWED_LICENSE_WORDS.any { license?.contains(it, ignoreCase = true) == true }

    /**
     * 제한속도 후보의 신뢰 순위(작을수록 우선) — 정밀 지도 데이터 결합 규칙.
     *  1. 사용자 실측 제보(override)
     *  2. 공공 단속카메라 제한속도(경찰청 표준데이터)
     *  3. 경로 API(TMAP) 제한속도
     *  4. 고속도로 공개 제한속도
     *  5. OSM maxspeed
     *  6. 도로 등급 추정
     */
    fun speedLimitRank(source: String?): Int = when (source?.trim()?.lowercase()) {
        "override", "user", "user_report" -> 1
        "camera", "police_camera_db", "police" -> 2
        "tmap", "tmap_route" -> 3
        "highway_speed_limit", "highway" -> 4
        "osm", "osm_overpass" -> 5
        else -> 6
    }

    /** 더 신뢰할 수 있는 출처가 [candidate] 인가(같으면 기존 유지). */
    fun overrides(candidate: String?, current: String?): Boolean =
        speedLimitRank(candidate) < speedLimitRank(current)

    /** 설정·정보 화면·진단 로그에 보여 줄 출처 한 줄(좌표·개인정보 없음). */
    fun provenanceLine(): String {
        val bundledNames = bundledSources.joinToString(" · ") { it.name }
        val liveNames = liveSources.joinToString(" · ") { it.name }
        return "공개 데이터 출처 — 내장: $bundledNames | 온라인: $liveNames"
    }

    /** 라이선스 안전성 자체 점검 — 모든 출처가 허용 라이선스인가. */
    fun allLicensesAllowed(): Boolean = all().all { isAllowedLicense(it.license) }
}
