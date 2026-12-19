package com.rokid.hud.phone

import java.net.URLEncoder
import kotlin.math.roundToInt

/**
 * v5.3 — **목적지 검색 → 장소 목록 먼저 → 장소 선택 → 바텀시트(`출발`/`도착`/`공유`) → `도착` → 이동수단 선택**.
 *
 * 사용자 요청(2026-12-19, 네이버지도 스크린샷 2·3 벤치마킹):
 *  1. 검색하면 대중교통 경로로 바로 넘어가지 않고 **장소 목록을 먼저** 보여 준다.
 *  2. 목록에서 장소를 누르면 **장소 핀 + 하단 카드**(이름 · 유형 · 거리 · `출발` / `도착` / `공유`)가 뜬다.
 *  3. `도착`을 누른 그때서야 **이동수단 선택(대중교통 · 차량 · 도보 · 자전거)** 화면으로 넘어간다.
 *
 * 안드로이드에 의존하지 않는 순수 규칙이라 JVM 단위 테스트(`V53PlaceFlowTest`)로 검증한다.
 */
enum class PlaceSheetAction(val key: String, val labelKo: String) {
    ORIGIN("origin", "출발"),
    DESTINATION("destination", "도착"),
    SHARE("share", "공유")
}

/** 화면 흐름 단계 — 검색 → (장소 시트) → (이동수단 선택) */
enum class PlaceFlowStage(val key: String) {
    SEARCH("search"),
    PLACE_SHEET("place_sheet"),
    MODE_SELECT("mode_select")
}

/** 장소 카드에 표시할 값 한 벌. */
data class PlaceSheetUi(
    val title: String,
    /** `아파트` · `지하철역` · `편의점` · `장소` … — 이름에서 추정, 모르면 `장소` */
    val typeLabel: String,
    /** `84km` · `350m` · 모르면 빈 문자열 */
    val distanceText: String,
    /** `도착` 버튼 라벨(선택 강조용) */
    val primaryAction: PlaceSheetAction = PlaceSheetAction.DESTINATION,
    val actions: List<PlaceSheetAction> = listOf(
        PlaceSheetAction.ORIGIN, PlaceSheetAction.DESTINATION, PlaceSheetAction.SHARE
    )
)

object V53PlaceFlowPolicy {

    /** 검색 결과를 누르면 바로 경로로 넘어가지 않고 장소 시트를 먼저 띄운다. */
    fun stageAfterSearchResultTap(): PlaceFlowStage = PlaceFlowStage.PLACE_SHEET

    /** `도착`을 누르면 이동수단 선택 화면으로 간다(대중교통 목록은 이때 불러온다). */
    fun stageAfterDestinationConfirmed(): PlaceFlowStage = PlaceFlowStage.MODE_SELECT

    /** `출발`·`공유`는 장소 시트에 머문다(출발지 설정 / 공유 시트). */
    fun stageAfter(action: PlaceSheetAction): PlaceFlowStage = when (action) {
        PlaceSheetAction.DESTINATION -> PlaceFlowStage.MODE_SELECT
        else -> PlaceFlowStage.PLACE_SHEET
    }

    /** 시트를 닫으면 검색 목록이 남아 있다. */
    fun stageAfterDismiss(): PlaceFlowStage = PlaceFlowStage.SEARCH

    /** 검색 결과 목록을 먼저 보여 주는가(대중교통 경로를 검색 즉시 불러오지 않는다). */
    fun loadsTransitOnSearch(): Boolean = false

    /** 이동수단 칩 순서 — 네이버지도 스크린샷과 같은 `대중교통 · 차량 · 도보 · 자전거`. */
    val MODE_CHIP_ORDER: List<TravelMode> = listOf(
        TravelMode.TRANSIT, TravelMode.DRIVING, TravelMode.WALKING, TravelMode.BICYCLE
    )

    /** 거리 문구 — 1km 미만은 `350m`, 이상은 `1.5km`·`84km`. 모르면(음수·NaN) 빈 문자열. */
    fun distanceText(meters: Double?): String {
        if (meters == null || !meters.isFinite() || meters < 0.0) return ""
        if (meters >= 1000.0) {
            val km = meters / 1000.0
            return if (km >= 10.0) "${km.roundToInt()}km"
            else String.format(java.util.Locale.US, "%.1fkm", km)
        }
        return "${meters.roundToInt()}m"
    }

    /** 두 좌표 사이 거리(m) — 하버사인. 어느 한쪽이 (0,0) 이면 null. */
    fun distanceMeters(fromLat: Double, fromLng: Double, toLat: Double, toLng: Double): Double? {
        if ((fromLat == 0.0 && fromLng == 0.0) || (toLat == 0.0 && toLng == 0.0)) return null
        val r = 6371000.0
        val dLat = Math.toRadians(toLat - fromLat)
        val dLng = Math.toRadians(toLng - fromLng)
        val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.cos(Math.toRadians(fromLat)) * Math.cos(Math.toRadians(toLat)) *
            Math.sin(dLng / 2) * Math.sin(dLng / 2)
        return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a))
    }

    private val TYPE_RULES: List<Pair<String, String>> = listOf(
        "아파트" to "아파트",
        "빌라" to "빌라",
        "오피스텔" to "오피스텔",
        "주차장" to "주차장",
        "역" to "지하철역",
        "터미널" to "버스터미널",
        "병원" to "병원",
        "약국" to "약국",
        "학교" to "학교",
        "대학교" to "대학교",
        "공원" to "공원",
        "편의점" to "편의점",
        "GS25" to "편의점",
        "CU " to "편의점",
        "세븐일레븐" to "편의점",
        "마트" to "마트",
        "은행" to "은행",
        "카페" to "카페",
        "주유소" to "주유소",
        "충전소" to "충전소",
        "호텔" to "호텔",
        "시청" to "관공서",
        "구청" to "관공서",
        "주민센터" to "관공서",
        "경찰서" to "관공서",
        "소방서" to "관공서",
        "우체국" to "관공서"
    )

    /** 장소 이름에서 유형을 추정한다(네이버지도 카드의 `아파트`·`지하철역` 자리). 모르면 `장소`. */
    fun typeOf(displayName: String): String {
        val name = displayName.substringBefore(",").trim()
        if (name.isBlank()) return "장소"
        // TMAP·OSM 주소형 이름은 콤마 뒤 주소가 붙는다 — 이름 부분에서만 찾는다.
        for ((token, label) in TYPE_RULES) {
            if (token == "역") {
                // `역` 은 `역삼`·`역곡` 같은 지명과 겹치므로 이름이 `역`으로 끝날 때만 지하철역으로 본다.
                if (name.endsWith("역")) return label
            } else if (name.contains(token)) {
                return label
            }
        }
        return "장소"
    }

    /** 시트에 표시할 값 한 벌. [distanceMeters] 는 현재 위치(또는 출발지)에서 장소까지 거리. */
    fun sheet(place: SearchResult, distanceMeters: Double?): PlaceSheetUi = PlaceSheetUi(
        title = place.displayName.substringBefore(",").trim().ifBlank { place.displayName },
        // v5.3: 카카오 로컬 등이 분류(`category`, 예: 아파트)를 주면 그것을 우선 쓰고, 없으면 이름으로 추정한다.
        typeLabel = place.category.trim().ifBlank { typeOf(place.displayName) },
        distanceText = distanceText(distanceMeters)
    )

    /** 카드 둘째 줄 — `아파트 · 84km` (거리 모르면 `아파트`). */
    fun subtitle(ui: PlaceSheetUi): String =
        if (ui.distanceText.isBlank()) ui.typeLabel else "${ui.typeLabel} · ${ui.distanceText}"

    /** 주소가 있으면(`이름, 주소` 형태) 주소 부분만 뽑는다. */
    fun addressOf(displayName: String): String {
        val idx = displayName.indexOf(",")
        return if (idx >= 0) displayName.substring(idx + 1).trim() else ""
    }

    /**
     * `공유` 버튼 문구 — 장소 이름 + 공식 카카오맵 장소 링크(`https://map.kakao.com/link/map/이름,위도,경도`).
     * 개인정보·앱 키 없이 누구나 여는 공개 지도 링크만 쓴다.
     */
    fun shareText(place: SearchResult): String {
        val name = place.displayName.substringBefore(",").trim().ifBlank { place.displayName }
        val encoded = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
        val link = String.format(
            java.util.Locale.US,
            "https://map.kakao.com/link/map/%s,%.6f,%.6f", encoded, place.lat, place.lng
        )
        val addr = addressOf(place.displayName)
        return buildString {
            append(name)
            if (addr.isNotBlank()) append("\n").append(addr)
            append("\n").append(link)
        }
    }

    /** `출발` 버튼 — 이 장소를 출발지로 삼는다(경로 미리보기·경로 검색 기준). */
    fun asOrigin(place: SearchResult): SearchResult = place

    /**
     * 실제 길안내 출발 좌표 — 현재 GPS 위치가 우선이다(안내 중 위치 추적은 기기 GPS 기준).
     * 사용자가 고른 출발지가 현재 위치에서 이 거리(m) 이상 떨어져 있으면 안내 시작 전에 알려 준다.
     */
    const val CUSTOM_ORIGIN_WARN_M = 300.0

    fun shouldWarnCustomOrigin(customOrigin: SearchResult?, currentLat: Double, currentLng: Double): Boolean {
        val o = customOrigin ?: return false
        val d = distanceMeters(currentLat, currentLng, o.lat, o.lng) ?: return false
        return d >= CUSTOM_ORIGIN_WARN_M
    }
}

/**
 * v5.3: 장소 바텀시트 문구 진입점 — [V53PlaceFlowPolicy.sheet] 의 얇은 별칭(화면 코드 가독성용).
 */
object V53PlaceSheetPolicy {
    fun sheet(place: SearchResult, distanceMeters: Double?): PlaceSheetUi =
        V53PlaceFlowPolicy.sheet(place, distanceMeters)
}
