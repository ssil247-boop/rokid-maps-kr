package com.rokid.hud.phone

import com.rokid.hud.shared.guide.ApartmentLabelShortener
import com.rokid.hud.shared.guide.ApartmentPoiPolicy
import com.rokid.hud.shared.protocol.LandmarkItem
import kotlin.math.*

/**
 * 주요 지점 후보 한 곳 — 조회한 이름·좌표·종류와 현재 위치에서의 거리.
 * (`MajorLandmarkClient` 가 OSM Overpass·위키백과에서 모아 온다)
 */
data class LandmarkCandidate(
    val name: String,
    val lat: Double,
    val lng: Double,
    val kind: String,
    val distanceM: Double = 0.0
)

/**
 * 후보 중 **안경 지도에 표시할 4~5곳만** 고른다 (v2.16).
 *
 * 사용자 요청: "건물을 전부 표출하려 하지 마. 주요 건물만 표시해도 위치 파악하고 길 안내 따라가기 편하잖아."
 * 그래서 화면을 어지럽히지 않도록
 *  - 관공서(경찰서·소방서·구청/시청)·역/터미널·주요 교차로·유명 지점에 높은 점수를 주고,
 *  - 현재 위치에서 멀수록 점수를 깎으며,
 *  - 이름이 사실상 같은(60m 안에서 서로 포함) 후보는 하나만 남기고,
 *  - 안경 한 줄에 들어가도록 이름을 12자로 줄인다.
 *
 * Android 의존성이 없어 단위 테스트(`MajorLandmarkRankerTest`)로 검증한다.
 */
object MajorLandmarkRanker {

    /** 한 번에 보여 줄 최대 지점 수 — 화면 단순화 유지 */
    const val MAX_LANDMARKS = 5

    /** 이보다 가까운 같은 이름 계열 후보는 하나만 남긴다(m). */
    private const val MIN_GAP_M = 60.0

    /** 같은 장소로 볼 수 있는 최대 거리(m) — 이보다 멀면 이름이 비슷해도 다른 곳으로 본다. */
    private const val SAME_PLACE_MAX_M = 240.0

    /** 안경 HUD 이름 최대 글자 수 */
    private const val NAME_MAX_CHARS = 12

    /** v0.97 (#3 `v0.97-MAP-LANDMARK-APARTMENT-ICON-01`): 지도·HUD 에 함께 보낼 주요 아파트 최대 개수 */
    const val MAX_APARTMENTS = 4

    /** 거리 100m 마다 깎는 점수 */
    private const val DISTANCE_PENALTY_PER_100M = 2.0

    fun rank(
        candidates: List<LandmarkCandidate>,
        max: Int = MAX_LANDMARKS,
        /** v0.98 (#1): 목적지 주변 아파트 우선 가점 — 도착지 좌표(모르면 0,0) */
        destLat: Double = 0.0,
        destLng: Double = 0.0
    ): List<LandmarkItem> {
        if (candidates.isEmpty()) return emptyList()
        val valid = candidates.filter {
            it.name.isNotBlank() && (it.lat != 0.0 || it.lng != 0.0)
        }
        // v0.97 (#3): 아파트는 주요 지점(최대 5)과 별도로 가까운 순 최대 4곳을 골라 뒤에 붙인다.
        // v0.98 (#1 + A2): 동 번호 이름 제외 · 같은 단지명 중복 병합 · 목적지 주변 우선 가점(세대수 미표시).
        val major = valid.filter { it.kind.lowercase() != "apartment" }
        val apartments = valid.filter {
            it.kind.lowercase() == "apartment" && !ApartmentPoiPolicy.isNumericDongName(it.name)
        }
        val chosen = pickMajor(major, max)
        val out = chosen.map { LandmarkItem(it.lat, it.lng, it.name, it.kind) }.toMutableList()
        if (apartments.isNotEmpty()) {
            val hasDest = destLat != 0.0 || destLng != 0.0
            val ranked = apartments.sortedBy { c ->
                if (hasDest) ApartmentPoiPolicy.rankDistanceM(c.distanceM, c.lat, c.lng, destLat, destLng) else c.distanceM
            }
            val aptChosen = ArrayList<LandmarkCandidate>()
            for (c in ranked) {
                if (aptChosen.size >= MAX_APARTMENTS) break
                if (aptChosen.any { sameComplex(it, c) || samePlace(it, c) }) continue
                if (chosen.any { samePlace(it, c) }) continue
                aptChosen.add(c)
            }
            for (c in aptChosen) {
                val label = ApartmentLabelShortener.shorten(c.name)
                if (label.isBlank()) continue
                out.add(LandmarkItem(c.lat, c.lng, label, "apartment"))
            }
        }
        return out
    }

    /** v0.98 (#1): 같은 단지(동 단위 이름·단지명 변형) 병합 — 240m 안에서 축약 전 이름이 같으면 한 곳만 남긴다. */
    private fun sameComplex(a: LandmarkCandidate, b: LandmarkCandidate): Boolean {
        val d = haversineM(a.lat, a.lng, b.lat, b.lng)
        if (d > SAME_PLACE_MAX_M) return false
        val la = ApartmentLabelShortener.shorten(a.name)
        val lb = ApartmentLabelShortener.shorten(b.name)
        if (la.isNotBlank() && la == lb) return true
        val na = baseComplexName(a.name)
        val nb = baseComplexName(b.name)
        return na.isNotBlank() && na == nb
    }

    /** 단지명에서 `N단지`·`아파트`·`주공` 같은 꼬리표를 떼어 비교용 기본 이름으로 만든다. */
    internal fun baseComplexName(raw: String): String {
        var t = raw.trim()
        t = t.replace(Regex("\\([^)]*\\)"), "").trim()
        t = t.replace(Regex("\\s*\\d+\\s*(단지|차)"), "").trim()
        for (suf in listOf("아파트단지", "아파트", "단지", "주공아파트")) t = t.removeSuffix(suf).trim()
        return t.replace(Regex("[\\s]"), "")
    }

    private fun pickMajor(major: List<LandmarkCandidate>, max: Int): List<LandmarkCandidate> {
        if (major.isEmpty()) return emptyList()
        val scored = major
            .map { it.copy(name = shortName(it.name)) to score(it) }
            .filter { it.first.name.isNotBlank() }
            .sortedWith(
                compareByDescending<Pair<LandmarkCandidate, Double>> { it.second }
                    .thenBy { it.first.distanceM }
            )
        val chosen = ArrayList<LandmarkCandidate>()
        for ((candidate, _) in scored) {
            if (chosen.size >= max) break
            if (chosen.any { samePlace(it, candidate) }) continue
            chosen.add(candidate)
        }
        return chosen
    }

    /** 종류별 중요도 − 거리 감점. */
    fun score(candidate: LandmarkCandidate): Double =
        priority(candidate.kind) - candidate.distanceM / 100.0 * DISTANCE_PENALTY_PER_100M

    /** 종류별 중요도 — 관공서 > 역/터미널 > 교차로 > 유명 지점 순. */
    fun priority(kind: String): Double = when (kind.lowercase()) {
        "police" -> 100.0
        "fire" -> 96.0
        "townhall" -> 92.0
        "government" -> 88.0
        "station" -> 86.0
        "terminal" -> 80.0
        "courthouse" -> 78.0
        "hospital" -> 72.0
        "university" -> 66.0
        "junction" -> 62.0
        "famous" -> 58.0
        "mall" -> 52.0
        else -> 40.0
    }

    /**
     * 안경 한 줄에 들어가는 짧은 이름.
     * "인천광역시 서구청(본관)" → "서구청", "성심당 본점" → "성심당 본점" 처럼 상세 표기만 떼고 12자로 자른다.
     */
    fun shortName(raw: String): String {
        var t = raw.trim()
        if (t.isEmpty()) return ""
        t = t.substringBefore("(").substringBefore("（").trim()
        // "서해구청역[인천2호선]" 처럼 붙는 노선·시설 꾸리표도 린다.
        t = t.substringBefore("[").trim()
        t = t.substringBefore(",").trim()
        // 꼬리표(주차장·정문·후문 등)가 이름을 다 먹지 않을 때만 뗀다.
        for (tail in listOf(" 주차장", " 정문", " 후문")) {
            if (t.endsWith(tail) && t.length > tail.length + 2) {
                t = t.dropLast(tail.length).trim()
                break
            }
        }
        // 광역시 이름은 **공백 뒤에 올 때만** 떼어 낸다("인천광역시청"은 그대로 둔다).
        t = t.replace(
            Regex("^(인천광역시|서울특별시|부산광역시|대전광역시|대구광역시|광주광역시|울산광역시|세종특별자치시)\\s+"),
            ""
        ).trim()
        if (t.length > NAME_MAX_CHARS) t = t.take(NAME_MAX_CHARS)
        return t
    }

    private fun samePlace(a: LandmarkCandidate, b: LandmarkCandidate): Boolean {
        val d = haversineM(a.lat, a.lng, b.lat, b.lng)
        if (d > SAME_PLACE_MAX_M) return false
        val an = normalizeName(a.name)
        val bn = normalizeName(b.name)
        if (an == bn) return true
        return d <= MIN_GAP_M && (an.contains(bn) || bn.contains(an))
    }

    private fun normalizeName(name: String): String =
        name.lowercase().replace(Regex("[\\s()\\[\\]·.,'-]"), "")

    fun haversineM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371000.0
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = Math.toRadians(lat2 - lat1)
        val dl = Math.toRadians(lng2 - lng1)
        val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return r * 2 * asin(sqrt(a))
    }
}
