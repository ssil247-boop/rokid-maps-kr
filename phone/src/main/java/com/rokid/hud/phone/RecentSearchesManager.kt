package com.rokid.hud.phone

import android.content.Context
import java.util.Locale

/**
 * 최근 검색 한 건 — 사용자가 검색해서 **선택한** 목적지다.
 *
 * @param query 사용자가 검색창에 넣은 검색어 (저장된 장소 이름으로 검색한 경우 그 이름)
 * @param name  선택한 결과의 표시 이름 (예: "스타벅스 인천구월점, 인천 남동구 …")
 * @param lat   선택한 결과의 위도
 * @param lng   선택한 결과의 경도
 * @param searchedAt 선택한 시각 (최근 순 정렬 기준)
 */
data class RecentSearch(
    val query: String,
    val name: String,
    val lat: Double,
    val lng: Double,
    val searchedAt: Long = System.currentTimeMillis()
) {
    /** 목록에 보여 줄 한 줄 — 검색어와 결과 이름이 사실상 같으면 결과 이름만, 아니면 "검색어 → 결과". */
    fun displayName(): String {
        val q = query.trim()
        val n = name.trim().ifBlank { q }
        return when {
            q.isBlank() -> n
            n.isBlank() -> q
            n.contains(q, ignoreCase = true) -> n
            else -> "$q → $n"
        }
    }

    /** 같은 장소인지 비교할 때 쓰는 좌표 문자열 (약 11m 격자). */
    fun coordKey(): String = String.format(Locale.ROOT, "%.4f,%.4f", lat, lng)
}

/**
 * 최근 검색 목록의 **순수 로직** — 안드로이드·SharedPreferences 와 분리해 단위 테스트한다.
 *
 * 규칙
 * - 최신 항목이 항상 맨 위.
 * - 같은 장소(이름 또는 검색어가 같고 좌표가 50m 안)는 하나만 남기고 새 항목이 맨 위로 올라간다.
 * - 최대 [MAX_ITEMS] (10)개만 유지한다.
 */
object RecentSearchStore {

    /** 최근 검색 목록 최대 개수 (v2.19 사용자 요청: 최근 10개) */
    const val MAX_ITEMS = 10

    private const val FIELD_SEP = "\u001F"
    private const val RECORD_SEP = "\u001E"

    fun normalize(value: String): String =
        value.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

    /** 같은 장소로 볼지: 이름이나 검색어가 같으면서 좌표가 50m 안(또는 좌표가 같음). */
    fun isSamePlace(a: RecentSearch, b: RecentSearch): Boolean {
        if (a.lat == b.lat && a.lng == b.lng) return true
        val sameName = a.name.isNotBlank() && b.name.isNotBlank() &&
            normalize(a.name) == normalize(b.name)
        val sameQuery = a.query.isNotBlank() && b.query.isNotBlank() &&
            normalize(a.query) == normalize(b.query)
        if (!sameName && !sameQuery) return false
        return distanceMeters(a.lat, a.lng, b.lat, b.lng) <= 50.0
    }

    /** 새 검색을 맨 위에 넣고, 같은 장소의 옛 기록은 지운 뒤 최대 [max]개만 남긴다. */
    fun add(existing: List<RecentSearch>, item: RecentSearch, max: Int = MAX_ITEMS): List<RecentSearch> {
        val updated = existing.filterNot { isSamePlace(it, item) }.toMutableList()
        updated.add(0, item)
        return if (updated.size > max) updated.subList(0, max).toList() else updated.toList()
    }

    /** 한 기록 삭제 (좌표·검색어·시각까지 같은 항목만). */
    fun remove(existing: List<RecentSearch>, target: RecentSearch): List<RecentSearch> =
        existing.filterNot { it == target }

    fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371000.0
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = Math.toRadians(lat2 - lat1)
        val dl = Math.toRadians(lng2 - lng1)
        val a = Math.sin(dp / 2) * Math.sin(dp / 2) +
            Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2)
        return r * 2 * Math.asin(Math.sqrt(a))
    }

    /** SharedPreferences 에 넣을 문자열로 만든다 (필드 구분자·줄 구분자를 값에서 제거). */
    fun encode(list: List<RecentSearch>): String = list.joinToString(RECORD_SEP) { item ->
        listOf(
            clean(item.query),
            clean(item.name),
            item.lat.toString(),
            item.lng.toString(),
            item.searchedAt.toString()
        ).joinToString(FIELD_SEP)
    }

    fun decode(raw: String?): List<RecentSearch> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(RECORD_SEP).mapNotNull { record ->
            val f = record.split(FIELD_SEP)
            if (f.size < 5) return@mapNotNull null
            val lat = f[2].toDoubleOrNull() ?: return@mapNotNull null
            val lng = f[3].toDoubleOrNull() ?: return@mapNotNull null
            RecentSearch(
                query = f[0],
                name = f[1],
                lat = lat,
                lng = lng,
                searchedAt = f[4].toLongOrNull() ?: 0L
            )
        }
    }

    private fun clean(value: String): String =
        value.replace(FIELD_SEP, " ").replace(RECORD_SEP, " ").replace('\n', ' ').trim()
}

/**
 * 최근 검색 목록을 SharedPreferences `rokid_hud_prefs` 키 `recent_searches_v1` 에 저장한다.
 * (우리집·회사 저장 위치와 같은 저장소를 쓰되 키는 따로 둔다.)
 */
class RecentSearchesManager(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    companion object {
        const val PREFS = "rokid_hud_prefs"
        const val KEY = "recent_searches_v1"
    }

    /** 최신 순 최대 10개. */
    fun getAll(): List<RecentSearch> = RecentSearchStore.decode(prefs.getString(KEY, null))

    /** 새 검색을 맨 위에 저장하고 갱신된 목록을 돌려준다. */
    fun add(item: RecentSearch): List<RecentSearch> {
        val updated = RecentSearchStore.add(getAll(), item)
        prefs.edit().putString(KEY, RecentSearchStore.encode(updated)).apply()
        return updated
    }

    fun remove(item: RecentSearch): List<RecentSearch> {
        val updated = RecentSearchStore.remove(getAll(), item)
        prefs.edit().putString(KEY, RecentSearchStore.encode(updated)).apply()
        return updated
    }

    fun clear() {
        prefs.edit().remove(KEY).apply()
    }
}
