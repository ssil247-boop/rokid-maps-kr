package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * v3.6 자주 검색·도착하는 곳 이력([PlaceFrequencyStore]) 단위 테스트.
 *
 * 사용자 요청(2026-12-18): *"자주검색사고 도착하는곳 집 또는 회사로 저장저장"*
 */
class PlaceFrequencyStoreTest {

    private fun tempFile(): File = Files.createTempFile("place-freq", ".json").toFile().apply { delete() }

    @Test
    fun `검색 2회 또는 도착으로 점수가 쌓이고 후보가 된다`() {
        val store = PlaceFrequencyStore(tempFile())
        assertNull("이력 없음", store.topCandidate())
        // 검색 1회 = 1점 — 아직 후보(2점) 아님
        store.recordSearch("인천시청", 37.4560, 126.7050, nowMs = 1_000L)
        assertNull(store.topCandidate())
        assertTrue(store.frequentCandidates().isEmpty())
        // 검색 2회 = 2점 → 후보
        store.recordSearch("인천시청", 37.4560, 126.7050, nowMs = 2_000L)
        val top = store.topCandidate()
        assertNotNull(top)
        assertEquals("인천시청", top!!.name)
        assertEquals(2, top.searches)
        assertEquals(0, top.arrivals)
        assertEquals(2, top.score)
        // 도착 1회 추가(+2점)
        store.recordArrival("인천시청", 37.4560, 126.7050, nowMs = 3_000L)
        assertEquals(2, store.all().size.let { store.all()[0].searches })
        assertEquals(1, store.all()[0].arrivals)
        assertEquals(4, store.topCandidate()!!.score)
    }

    @Test
    fun `도착 1회만으로도 후보가 된다`() {
        val store = PlaceFrequencyStore(tempFile())
        store.recordArrival("집 근처 마트", 37.45, 126.70, nowMs = 5_000L)
        val top = store.topCandidate()
        assertEquals("집 근처 마트", top?.name)
        assertEquals(2, top?.score)
    }

    @Test
    fun `같은 장소는 이름이 같거나 120m 안이면 하나로 합산한다`() {
        val store = PlaceFrequencyStore(tempFile())
        store.recordSearch("인천시청", 37.4560, 126.7050, nowMs = 1_000L)
        // 조금 다른 표기·약 50m 옆 좌표 → 같은 곳
        store.recordSearch("인천시청 ", 37.4564, 126.7050, nowMs = 2_000L)
        assertEquals(1, store.all().size)
        assertEquals(2, store.all()[0].searches)
        // 500m 떨어진 같은 이름 — 이름 정규화가 같아 같은 곳으로 합산
        store.recordArrival("인천시청", 37.4600, 126.7050, nowMs = 3_000L)
        assertEquals(1, store.all().size)
        assertEquals(1, store.all()[0].arrivals)
        // 다른 이름 끼리는 따로
        store.recordSearch("인천역", 37.4760, 126.6170, nowMs = 4_000L)
        assertEquals(2, store.all().size)
    }

    @Test
    fun `후보는 점수 순으로 정렬되고 상위 몇 곳만 돌려준다`() {
        val store = PlaceFrequencyStore(tempFile())
        store.recordSearch("A", 37.40, 126.60, nowMs = 1)
        store.recordSearch("A", 37.40, 126.60, nowMs = 2)  // 2점
        store.recordSearch("B", 37.50, 126.70, nowMs = 3)
        store.recordArrival("B", 37.50, 126.70, nowMs = 4)  // 3점
        store.recordArrival("C", 37.60, 126.80, nowMs = 5)
        store.recordArrival("C", 37.60, 126.80, nowMs = 6)  // 4점
        val cands = store.frequentCandidates(limit = 2)
        assertEquals(listOf("C", "B"), cands.map { it.name })
        assertEquals("C", store.topCandidate()?.name)
    }

    @Test
    fun `빈 이름이나 없는 좌표는 저장하지 않는다`() {
        val store = PlaceFrequencyStore(tempFile())
        assertNull(store.recordSearch("  ", 37.4, 126.6))
        assertNull(store.recordSearch("어딘가", 0.0, 0.0))
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun `다시 열어도 이력이 유지된다`() {
        val file = tempFile()
        PlaceFrequencyStore(file).recordSearch("인천시청", 37.456, 126.705, nowMs = 10_000L)
        val reopened = PlaceFrequencyStore(file)
        assertEquals("인천시청", reopened.topCandidate()?.name ?: reopened.all().firstOrNull()?.name)
        assertEquals(1, reopened.all().size)
    }

    @Test
    fun `최대 개수를 넘으면 낮은 점수부터 버린다`() {
        val store = PlaceFrequencyStore(tempFile())
        for (i in 0 until PlaceFrequencyStore.MAX_ENTRIES + 5) {
            store.recordSearch("장소$i", 37.0 + i * 0.01, 126.0, nowMs = i.toLong())
        }
        assertEquals(PlaceFrequencyStore.MAX_ENTRIES, store.all().size)
    }
}
