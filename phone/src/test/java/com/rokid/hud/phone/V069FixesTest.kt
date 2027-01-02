package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import com.rokid.hud.shared.guide.PlaceOutlineCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.69 폰 테스트 — ①중앙 화살표 탄력 거리(폰 stateManeuver) ②ODsay -99 수정 + 헤더/칩 UI
 * ④고가도로 진입/옆길 구분 ⑥현재 위치/도로명 ⑧출발·도착 상세·건물 외곽선.
 */
class V069FixesTest {

    private fun repoFile(rel: String): java.io.File {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val svc by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText() }
    private val odsay by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/OdsayTransitClient.kt").readText() }
    private val activityMain by lazy { repoFile("phone/src/main/res/layout/activity_main.xml").readText() }

    @Test
    fun `V069_1 ODsay 는 도시내 기본 조회로 돌아가고 SearchType1 searchDttm 를 보내지 않는다`() {
        val url = OdsayTransitClient.buildRequestUrl(37.5235, 126.6779, 37.57, 126.72, "KEY+1")
        assertTrue(url.contains("SX=126.6779&SY=37.5235&EX=126.72&EY=37.57"))
        assertTrue(url.contains("OPT=0"))
        assertTrue(url.contains("apiKey=KEY%2B1"))
        assertFalse(url.contains("SearchType"))
        assertFalse(url.contains("searchDttm"))
        assertFalse("v6.8 의 SearchType=1&searchDttm 제거", odsay.contains("SearchType=1"))
        assertFalse(odsay.contains("searchDttm="))
        assertTrue(odsay.contains("buildRequestUrl(fromLat, fromLng, toLat, toLng, key)"))
    }

    @Test
    fun `V069_2 헤더 제목은 1줄이고 이동수단 칩은 2줄로 말줄임 없이 표시한다`() {
        val titleBlock = activityMain.substringAfter("android:text=\"Balni 내비\"").substringBefore("/>")
        assertTrue("제목 1줄", titleBlock.contains("android:maxLines=\"1\"") || activityMain.substringBefore("android:text=\"Balni 내비\"").takeLast(400).contains("android:maxLines=\"1\""))
        val group = activityMain.substringAfter("android:id=\"@+id/travelModeGroup\"").substringBefore("</RadioGroup>")
        assertEquals("4개 칩 2줄 허용", 4, Regex("android:maxLines=\"2\"").findAll(group).count())
        assertFalse("singleLine 제거", group.contains("android:singleLine=\"true\""))
        assertEquals("4개 칩 11sp", 4, Regex("android:textSize=\"11sp\"").findAll(group).count())
        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(main.contains("applyModeChipLabels"))
        assertTrue(main.contains("\\n\${V53TransitOptionPolicy.headline(sec)}"))
    }

    @Test
    fun `V069_3 고가도로 진입과 옆길을 turnType 과 문구로 구분한다`() {
        assertEquals(StructureKind.OVERPASS, StructureAdvancePolicy.kindOf("고가도로 진입"))
        assertEquals(StructureKind.OVERPASS, StructureAdvancePolicy.kindOf("직진", "가정로", 120))
        assertEquals(StructureKind.OVERPASS_SIDE, StructureAdvancePolicy.kindOf("", "", 124))
        assertEquals(StructureKind.OVERPASS_SIDE, StructureAdvancePolicy.kindOf("고가도로 옆길"))
        assertEquals(StructureKind.OVERPASS_SIDE, StructureAdvancePolicy.kindOf("고가 옆 측도"))
        assertEquals(StructureKind.OVERPASS_SIDE, StructureAdvancePolicy.kindOf("고가도로옆"))
        assertEquals(StructureKind.OVERPASS, StructureAdvancePolicy.kindOf("고가도로 진입"))
        // 지하차도 판정은 그대로
        assertEquals(StructureKind.UNDERPASS, StructureAdvancePolicy.kindOf("문학지하차도 진입"))
        assertEquals(StructureKind.TUNNEL, StructureAdvancePolicy.kindOf("원이시루 터널 진입"))
        // 옆길 예고 문장
        val txt = StructureAdvancePolicy.advanceText(StructureKind.OVERPASS_SIDE, "", 300.0)
        assertTrue(txt.contains("고가도로 옆길"))
        // NavigationManager 가 turnType 도 넘긴다
        val nav = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText()
        assertTrue(nav.contains("StructureAdvancePolicy.kindOf(step.instruction, step.roadName, step.turnType, step.facilityKind)"))
    }

    @Test
    fun `V069_4 NAVER 역지오코딩과 OSM Overpass 파서가 상세 명칭과 건물 윤곽을 만든다`() {
        val naver = """{"status":"OK","results":[{"name":"roadaddr","region":{"area1":{"name":"인천광역시"},"area2":{"name":"서구"},"area3":{"name":"가정동"}},"land":{"name":"가정로","number1":"123","addition0":{"value":"인천경찰청"}}}]}"""
        val info = PlaceDetailClient.parseNaverReverse(naver)
        assertEquals("인천경찰청", info.name)
        assertEquals("인천 서구 가정동", info.adminLabel)
        assertEquals("가정로 123", info.roadName)
        val overpass = """{"elements":[{"type":"way","id":1,"geometry":[
            {"lat":37.523500,"lon":126.677900},{"lat":37.523600,"lon":126.677900},
            {"lat":37.523600,"lon":126.678100},{"lat":37.523500,"lon":126.678100},
            {"lat":37.523500,"lon":126.677900}]}]}"""
        val pts = PlaceDetailClient.parseOverpassOutline(overpass, 37.52355, 126.6780)
        assertEquals(5, pts.size)
        val enc = PlaceOutlineCodec.encode(pts)
        assertTrue(enc.contains("37.523500,126.677900"))
        assertEquals(5, PlaceOutlineCodec.decode(enc).size)
        // 데이터가 없으면 빈 목록 — 지어내지 않는다
        assertTrue(PlaceDetailClient.parseOverpassOutline("""{"elements":[]}""", 37.5, 126.6).isEmpty())
        assertTrue(PlaceDetailClient.parseOverpassOutline("not json", 37.5, 126.6).isEmpty())
        // 공개 OSM Overpass(무료·키 불필요)의 building 만 조회
        val src = repoFile("phone/src/main/java/com/rokid/hud/phone/PlaceDetailClient.kt").readText()
        assertTrue(src.contains("way(around:") && src.contains("building"))
        // v0.98 (A1): 공용 OverpassEndpoints(1순위 private.coffee → 폴백 overpass-api.de) 사용
        assertTrue(src.contains("OverpassEndpoints.ENDPOINTS"))
        assertTrue(src.contains("/map-reversegeocode/v2/gc?coords="))
        // 토큰류 하드코딩 없음
        assertFalse(src.contains("ghp_"))
        assertFalse(src.contains("Authorization"))
    }

    @Test
    fun `V069_5 상태 메시지에 현재 위치와 출발 도착 상세 건물 윤곽이 실린다`() {
        assertTrue(svc.contains("private fun computeLocationLabel("))
        assertTrue(svc.contains("private fun loadPlaceDetailsAsync(destLat: Double, destLng: Double)"))
        assertTrue(svc.contains("locationLabel = locationLabel,"))
        assertTrue(svc.contains("originDetail = originDetail,"))
        assertTrue(svc.contains("destDetail = destDetail,"))
        // v0.70 (opt P1-4): 외곽선은 전송 예산 안에서만 싣는다(outlineBudgetPair)
        assertTrue(svc.contains("originOutline = outlinePair.first,"))
        assertTrue(svc.contains("destOutline = outlinePair.second"))
        assertTrue(svc.contains("loadPlaceDetailsAsync(destLat, destLng)"))
        assertTrue(svc.contains("PlaceDetailPolicy.enrichSummary(result.summaryPoints, originDetail, destDetail)"))
        // v0.98 (A4): 역지오코딩 공란이면 OSM 동 이름 폴백
        assertTrue(svc.contains("LocationLabelPolicy.locationLabelFor(roadClass, roadName, admin, guideText)"))
        // 프로토콜 왕복
        val msg = StateMessage(
            37.5, 126.6, 0f, 0f, 5f,
            locationLabel = "경부고속도로",
            originDetail = "인천 서구 가정동 · ○○아파트",
            destDetail = "인천경찰청 · 인천 서구 가정동",
            originOutline = "37.500000,126.600000;37.500100,126.600000;37.500100,126.600100;37.500000,126.600000",
            destOutline = "37.523500,126.677900;37.523600,126.677900;37.523600,126.678100;37.523500,126.677900"
        )
        val decoded = (ProtocolCodec.decode(ProtocolCodec.encodeState(msg)) as com.rokid.hud.shared.protocol.ParsedMessage.State).msg
        assertEquals("경부고속도로", decoded.locationLabel)
        assertEquals("인천 서구 가정동 · ○○아파트", decoded.originDetail)
        assertEquals("인천경찰청 · 인천 서구 가정동", decoded.destDetail)
        assertTrue(decoded.originOutline.contains("37.500000,126.600000"))
        assertTrue(decoded.destOutline.contains("37.523500,126.677900"))
        // 구버전(필드 없음)은 빈 문자열
        val plain = (ProtocolCodec.decode("""{"t":"state","lat":37.5,"lng":126.6,"bearing":0,"speed":0,"accuracy":5}""") as com.rokid.hud.shared.protocol.ParsedMessage.State).msg
        assertEquals("", plain.locationLabel)
        assertEquals("", plain.destDetail)
    }

    @Test
    fun `V069_6 버전 72 와 0_69 그리고 보존 항목이 남아 있다`() {
        val phoneGradle = repoFile("phone/build.gradle.kts").readText()
        val glassesGradle = repoFile("glasses/build.gradle.kts").readText()
        assertTrue(phoneGradle.contains("versionCode = 106"))
        assertTrue(phoneGradle.contains("versionName = \"1.00\""))
        assertTrue(glassesGradle.contains("versionCode = 106"))
        assertTrue(glassesGradle.contains("versionName = \"1.00\""))
        // 절대 보존: BT SPP UUID·비공개 저장소 기본값·토큰 0
        val spp = repoFile("shared/src/main/java/com/rokid/hud/shared/protocol/ProtocolConstants.kt").readText()
        val sppPolicy = repoFile("shared/src/main/java/com/rokid/hud/shared/guide/SppLinkPolicy.kt").readText()
        assertTrue(spp.contains("e7a1c4f0-4b2e-4f8a-9c1d-b0a1714a7101") || sppPolicy.contains("e7a1c4f0-4b2e-4f8a-9c1d-b0a1714a7101"))
        val fb = repoFile("phone/src/main/java/com/rokid/hud/phone/VoiceFeedback.kt").readText()
        assertTrue(fb.contains("ssil247-boop/Balni-navi-feedback-"))
        // 공식 고속도로 제한속도 CSV 유지
        assertTrue(repoFile("phone/src/main/assets/highway_speed_limits_15085958.csv").exists())
    }
}
