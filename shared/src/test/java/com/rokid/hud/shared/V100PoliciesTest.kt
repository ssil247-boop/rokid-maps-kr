package com.rokid.hud.shared

import com.rokid.hud.shared.guide.PublicMapDataRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.00 (versionCode 106) 공용 정책·레지스트리 테스트.
 *  - #1 `v1.00-OPENFREEMAP-DUAL-ENGINE-01`: OpenFreeMap 벡터지도 출처 등록(ODbL 1.0 · 스타일 MIT)
 *  - #2 `v1.00-USER-KEY-PUBLIC-APIS-01`: 교통링크(15056674)·브이월드·건축물대장(15134735) 출처 등록(공공누리 1유형)
 *  - #3 `v1.00-NGII-HD-MAP-STUDY-01`: 정밀도로지도는 탑재하지 않고 연구 메모 링크만 남긴다(레지스트리 주석)
 */
class V100PoliciesTest {

    private fun repoFile(rel: String): java.io.File {
        var dir = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    @Test
    fun `V100_1 OpenFreeMap 벡터지도 출처가 ODbL 1_0 으로 등록되고 전체 라이선스 자가점검을 통과한다`() {
        val src = PublicMapDataRegistry.byKey(PublicMapDataRegistry.SRC_OPENFREEMAP_VECTOR)
        assertNotNull("openfreemap_vector 등록", src)
        assertTrue("ODbL 표기", src!!.license.contains("ODbL 1.0"))
        assertTrue("스타일 MIT 표기", src.license.contains("MIT"))
        assertTrue("출처 © OpenFreeMap 표기", src.usage.contains("OpenFreeMap") && src.usage.contains("OpenStreetMap"))
        assertTrue("3D 건물 render_height", src.usage.contains("render_height"))
        assertTrue("MapLibre OpenGL 13.9.0", src.usage.contains("MapLibre") && src.usage.contains("13.9.0"))
        assertTrue("듀얼 토글(기본 OSM)", src.usage.contains("기본 OSM"))
        assertTrue("오프라인 상한 안내(3,000타일·50MB)", src.usage.contains("3,000") && src.usage.contains("50MB"))
        assertTrue("레지스트리 전체 라이선스 허용", PublicMapDataRegistry.allLicensesAllowed())
    }

    @Test
    fun `V100_2 사용자 키 공공 API 3종이 공공누리로 등록되고 비면 미사용_캐시 금지가 명시된다`() {
        val tl = PublicMapDataRegistry.byKey(PublicMapDataRegistry.SRC_TRAFFIC_LINK_OPENAPI)
        val vw = PublicMapDataRegistry.byKey(PublicMapDataRegistry.SRC_VWORLD_OPENAPI)
        val bl = PublicMapDataRegistry.byKey(PublicMapDataRegistry.SRC_BUILDING_LEDGER)
        assertNotNull("교통링크", tl); assertNotNull("브이월드", vw); assertNotNull("건축물대장", bl)
        for (s in listOf(tl!!, vw!!, bl!!)) {
            assertTrue("공공누리 1유형: ${s.key}", s.license.contains("공공누리 1유형"))
            assertTrue("본인 키 입력 시에만: ${s.key}", s.usage.contains("본인 키"))
            assertTrue("비면 미사용: ${s.key}", s.usage.contains("비면 미사용"))
        }
        assertTrue((tl.name + tl.usage + tl.provider).contains("15056674"))
        assertTrue((bl.name + bl.usage + bl.provider).contains("15134735"))
        assertTrue("브이월드 저장·캐시 금지 명시", vw.usage.contains("저장·로컬 캐시 금지") || vw.usage.contains("저장"))
        assertTrue("vworldTileCachingAllowed() == false 명시", vw.usage.contains("vworldTileCachingAllowed() == false"))
        assertTrue(PublicMapDataRegistry.allLicensesAllowed())
    }

    @Test
    fun `V100_3 정밀도로지도 NGII HD Map 은 탑재하지 않고 연구 메모만 링크한다`() {
        val registry = repoFile("shared/src/main/java/com/rokid/hud/shared/guide/PublicMapDataRegistry.kt").readText()
        assertTrue("v1.00 #3 항목 ID", registry.contains("v1.00-NGII-HD-MAP-STUDY-01"))
        assertTrue("연구 메모 경로", registry.contains("notes/balni-navi-v100-ngii-hd-map-study.md"))
        assertTrue("통째 번들 금지 명시", registry.contains("탑재하지 않는다"))
        // 레지스트리에 정밀도로지도를 '사용 중' 출처로 등록하지 않는다
        assertEquals(null, PublicMapDataRegistry.byKey("ngii_hd_map"))
        assertFalse(PublicMapDataRegistry.all().any { it.key.contains("ngii") })
        val memo = repoFile("notes/balni-navi-v100-ngii-hd-map-study.md").readText()
        assertTrue("데이터 번호", memo.contains("15059912"))
        assertTrue("로그인 제약", memo.contains("로그인"))
        assertTrue("간행심사 제약", memo.contains("간행심사"))
        assertTrue("차선·정지선·신호기", memo.contains("차선") && memo.contains("정지선") && memo.contains("신호기"))
        assertTrue("공공누리 1유형", memo.contains("공공누리 1유형"))
        // 앱 assets 에 정밀도로지도 파일이 없다(통째 탑재 0건)
        val assetsDir = repoFile("phone/src/main/assets").let { java.io.File(it.parentFile, "assets") }
        val ngii = assetsDir.walkTopDown().filter { it.isFile && it.name.contains("ngii", ignoreCase = true) }.toList()
        assertTrue("NGII 자산 0건: $ngii", ngii.isEmpty())
    }
}
