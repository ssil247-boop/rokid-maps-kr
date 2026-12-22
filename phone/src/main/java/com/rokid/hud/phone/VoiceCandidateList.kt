package com.rokid.hud.phone

/**
 * 음성 목적지 검색 결과 후보 목록 (v2.22).
 *
 * 기존에는 첫 번째 결과만 확인하고 바로 안내를 시작했는데, 이제 최대 10곳을 담아 두고
 * 안경 터치패드 좌우 스와이프(또는 음성)로 넘겨 고를 수 있게 한다.
 * 안경 HUD 에는 "3 / 10" 처럼 위치를 함께 보여 준다.
 */
class VoiceCandidateList(private val maxItems: Int = 10) {

    private var items: List<SearchResult> = emptyList()
    var index: Int = 0
        private set

    val size: Int get() = items.size
    val isEmpty: Boolean get() = items.isEmpty()

    /** 검색 결과를 담는다(최대 [maxItems]곳). 첫 후보부터 보여 준다. */
    fun set(candidates: List<SearchResult>) {
        items = candidates.take(maxItems)
        index = 0
    }

    fun current(): SearchResult? = items.getOrNull(index)

    /** v6.3:	음성 "목적지인 ○○○" 처럼 이름으로 고른 후보 인덱스로 이동한다. */
    fun selectIndex(i: Int): SearchResult? {
        if (i !in items.indices) return null
        index = i
        return current()
    }

    fun all(): List<SearchResult> = items

    /** 다음 후보(끝이면 처음으로 돌아간다). */
    fun next(): SearchResult? {
        if (items.isEmpty()) return null
        index = (index + 1) % items.size
        return current()
    }

    /** 이전 후보(처음이면 끝으로 돌아간다). */
    fun previous(): SearchResult? {
        if (items.isEmpty()) return null
        index = (index - 1 + items.size) % items.size
        return current()
    }

    /** "3 / 10" — HUD·음성 표시용. */
    fun positionLabel(): String =
        if (items.isEmpty()) "" else "${index + 1} / ${items.size}"

    fun clear() {
        items = emptyList()
        index = 0
    }
}
