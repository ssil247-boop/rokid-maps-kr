package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.19: 최근 검색(최대 10개) 로직 단위 테스트.
 * SharedPreferences 없이 [RecentSearchStore] 의 순수 로직만 검증한다.
 */
class RecentSearchesManagerTest {

    private fun item(
        query: String,
        name: String = query,
        lat: Double = 37.45,
        lng: Double = 126.70,
        at: Long = 0L
    ) = RecentSearch(query, name, lat, lng, at)

    @Test
    fun `최대 10개까지만 유지되고 최신 항목이 맨 위에 온다`() {
        var list: List<RecentSearch> = emptyList()
        for (i in 1..12) {
            // 좌표를 조금씩 다르게 해서 서로 다른 장소로 만든다
            list = RecentSearchStore.add(list, item("검색어$i", lat = 37.0 + i * 0.01, at = i.toLong()))
        }
        assertEquals(RecentSearchStore.MAX_ITEMS, list.size)
        assertEquals(10, list.size)
        assertEquals("검색어12", list.first().query)
        assertEquals("검색어3", list.last().query)
        // 1·2는 가장 오래되어 밀려난다
        assertFalse(list.any { it.query == "검색어1" })
        assertFalse(list.any { it.query == "검색어2" })
    }

    @Test
    fun `같은 장소를 다시 검색하면 중복 없이 맨 위로 올라간다`() {
        var list: List<RecentSearch> = emptyList()
        list = RecentSearchStore.add(list, item("스타벅스", "스타벅스 인천구월점", lat = 37.45, lng = 126.70, at = 1))
        list = RecentSearchStore.add(list, item("이마트", "이마트 구월점", lat = 37.46, lng = 126.71, at = 2))
        // 3m 떨어진 같은 장소를 다시 선택 (같은 검색어·같은 이름)
        list = RecentSearchStore.add(list, item("스타벅스", "스타벅스 인천구월점", lat = 37.45002, lng = 126.70001, at = 3))

        assertEquals(2, list.size)
        assertEquals("스타벅스 인천구월점", list.first().name)
        assertEquals(3L, list.first().searchedAt)
        assertEquals("이마트 구월점", list[1].name)
    }

    @Test
    fun `다른 장소는 이름이 같아도 50m 넘게 떨어져 있으면 따로 남는다`() {
        var list: List<RecentSearch> = emptyList()
        list = RecentSearchStore.add(list, item("스타벅스", "스타벅스", lat = 37.45, lng = 126.70, at = 1))
        list = RecentSearchStore.add(list, item("스타벅스", "스타벅스", lat = 37.46, lng = 126.71, at = 2))
        assertEquals(2, list.size)
    }

    @Test
    fun `한 기록만 삭제하고 나머지는 순서를 지킨다`() {
        var list: List<RecentSearch> = emptyList()
        val a = item("A", lat = 37.10, at = 1)
        val b = item("B", lat = 37.20, at = 2)
        val c = item("C", lat = 37.30, at = 3)
        list = RecentSearchStore.add(list, a)
        list = RecentSearchStore.add(list, b)
        list = RecentSearchStore.add(list, c)

        val afterDelete = RecentSearchStore.remove(list, b)
        assertEquals(listOf("C", "A"), afterDelete.map { it.query })
        // 같은 목록에서 다시 지워도 안전하다
        assertEquals(listOf("C", "A"), RecentSearchStore.remove(afterDelete, b).map { it.query })
    }

    @Test
    fun `저장 문자열로 인코딩했다가 그대로 복원된다`() {
        val list = listOf(
            item("인천 구월동 맛집", "육대장 구월점, 인천 남동구 예술로 100", lat = 37.4471, lng = 126.7012, at = 11),
            item("서울역", "서울역, 서울 용산구 한강대로 405", lat = 37.5547, lng = 126.9707, at = 12)
        )
        val restored = RecentSearchStore.decode(RecentSearchStore.encode(list))
        assertEquals(list, restored)
    }

    @Test
    fun `구분자가 섞인 텍스트도 깨지지 않는다`() {
        val odd = item("검색\u001F어", "이름\u001E줄바꿈\n포함", lat = 37.5, lng = 127.0, at = 7)
        val restored = RecentSearchStore.decode(RecentSearchStore.encode(listOf(odd)))
        assertEquals(1, restored.size)
        assertEquals(37.5, restored.first().lat, 0.0)
        assertEquals(7L, restored.first().searchedAt)
        assertTrue(restored.first().name.contains("줄바꿈"))
    }

    @Test
    fun `빈 저장값은 빈 목록이다`() {
        assertTrue(RecentSearchStore.decode(null).isEmpty())
        assertTrue(RecentSearchStore.decode("").isEmpty())
    }

    @Test
    fun `목록 문구는 검색어가 결과 이름에 포함되면 이름만 보여 준다`() {
        assertEquals("스타벅스 인천구월점", item("스타벅스", "스타벅스 인천구월점").displayName())
        assertEquals("마트 → 코스트코 구월점", item("마트", "코스트코 구월점").displayName())
        assertEquals("이마트 구월점", item("", "이마트 구월점").displayName())
    }
}
