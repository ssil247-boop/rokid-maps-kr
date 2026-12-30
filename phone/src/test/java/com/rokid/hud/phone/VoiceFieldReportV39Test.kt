package com.rokid.hud.phone

import com.rokid.hud.shared.guide.LaneGuidePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.xml.sax.InputSource
import java.io.File
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

/**
 * v3.9 **안경테 1회 터치 → 음성 제보·보정** 테스트.
 *
 * - `VoiceFieldReportParser`: 제한속도 수정/질의 · 이동식 카메라 · 어린이보호구역 등록/해제 · 차선 표시 보정 · 안내취소.
 * - `UserSchoolZoneOverrideStore` / `UserLaneOverrideStore`: 즉시 반영·중복 교체·우선 적용.
 * - 안경(HudActivity · TouchMenuState) → 폰(`voice_report_trigger`) → 서비스 → HUD `🎤 음성 제보 대기 중...` 배선.
 */
class VoiceFieldReportV39Test {

    // ── 1. 음성 제보 파서 ─────────────────────────────────────────────────

    @Test
    fun `제한속도 수정 문장은 kmh 와 함께 SetSpeedLimit 이 된다`() {
        assertEquals(FieldReportCommand.SetSpeedLimit(50), VoiceFieldReportParser.parse("현 지점 제한속도 50킬로로 수정"))
        assertEquals(FieldReportCommand.SetSpeedLimit(60), VoiceFieldReportParser.parse("제한속도 60으로 고쳐줘"))
        assertEquals(FieldReportCommand.SetSpeedLimit(30), VoiceFieldReportParser.parse("여기 제한속도 30"))
        assertEquals(FieldReportCommand.SetSpeedLimit(80), VoiceFieldReportParser.parse("현재 위치 제한속도 80킬로로 변경해줘"))
        // 한국어 수 인식
        assertEquals(FieldReportCommand.SetSpeedLimit(50), VoiceFieldReportParser.parse("제한속도 오십으로 고쳐줘"))
        assertEquals(FieldReportCommand.SetSpeedLimit(60), VoiceFieldReportParser.parse("제한속도 육십 킬로로 수정"))
    }

    @Test
    fun `제한속도 질의 문장은 QuerySpeedLimit 이 된다`() {
        assertEquals(FieldReportCommand.QuerySpeedLimit, VoiceFieldReportParser.parse("제한속도 얼마야"))
        assertEquals(FieldReportCommand.QuerySpeedLimit, VoiceFieldReportParser.parse("여기 몇키로야"))
        assertEquals(FieldReportCommand.QuerySpeedLimit, VoiceFieldReportParser.parse("지금 속도 제한 알려줘"))
    }

    @Test
    fun `이동식 카메라 제보 문장은 ReportMobileCamera 가 된다`() {
        assertEquals(FieldReportCommand.ReportMobileCamera, VoiceFieldReportParser.parse("이동식 카메라 있어"))
        assertEquals(FieldReportCommand.ReportMobileCamera, VoiceFieldReportParser.parse("여기 이동식 단속 카메라"))
        assertEquals(FieldReportCommand.ReportMobileCamera, VoiceFieldReportParser.parse("이동식 카메라 제보"))
    }

    @Test
    fun `어린이보호구역 등록과 해제를 구분한다`() {
        assertEquals(FieldReportCommand.SetSchoolZone(true), VoiceFieldReportParser.parse("여기 어린이보호구역이야"))
        assertEquals(FieldReportCommand.SetSchoolZone(true), VoiceFieldReportParser.parse("여기 어린이보호구역 등록해"))
        assertEquals(FieldReportCommand.SetSchoolZone(false), VoiceFieldReportParser.parse("여기 어린이보호구역 아냐"))
        assertEquals(FieldReportCommand.SetSchoolZone(false), VoiceFieldReportParser.parse("어린이보호구역 아니야"))
        assertEquals(FieldReportCommand.SetSchoolZone(false), VoiceFieldReportParser.parse("어린이보호구역 해제"))
        assertEquals(FieldReportCommand.SetSchoolZone(true), VoiceFieldReportParser.parse("스쿨존이야"))
    }

    @Test
    fun `차선 표시 보정 문장은 차선 번호와 허용 방향 코드가 된다`() {
        assertEquals(
            FieldReportCommand.CorrectLane(4, "SL"),
            VoiceFieldReportParser.parse("4차선 마지막 차선 직좌 표시로 변경해")
        )
        assertEquals(
            FieldReportCommand.CorrectLane(3, "SR"),
            VoiceFieldReportParser.parse("3차선 직진 우회전으로 바꿔")
        )
        assertEquals(
            FieldReportCommand.CorrectLane(-1, "L"),
            VoiceFieldReportParser.parse("마지막 차선 좌회전으로 변경해")
        )
        assertEquals(
            FieldReportCommand.CorrectLane(1, "S"),
            VoiceFieldReportParser.parse("첫 차선 직진으로 고쳐줘")
        )
        assertEquals(
            FieldReportCommand.CorrectLane(2, "U"),
            VoiceFieldReportParser.parse("2차로 유턴 표시로 바꿔줘")
        )
    }

    @Test
    fun `안내취소는 기존 1터치 음성처럼 취소로 처리하고 모르는 문장은 Unknown`() {
        assertEquals(FieldReportCommand.CancelNavigation, VoiceFieldReportParser.parse("안내취소"))
        assertEquals(FieldReportCommand.CancelNavigation, VoiceFieldReportParser.parse("내비취소"))
        assertEquals(FieldReportCommand.CancelNavigation, VoiceFieldReportParser.parse("길안내 종료"))
        assertTrue(VoiceFieldReportParser.parse("오늘 날씨 어때") is FieldReportCommand.Unknown)
        assertTrue(VoiceFieldReportParser.parse("") is FieldReportCommand.Unknown)
    }

    @Test
    fun `한국어 수 읽기`() {
        assertEquals(50, VoiceFieldReportParser.parseKoreanNumber("오십"))
        assertEquals(120, VoiceFieldReportParser.parseKoreanNumber("백이십"))
        assertEquals(35, VoiceFieldReportParser.parseKoreanNumber("삼십오"))
        assertEquals(100, VoiceFieldReportParser.parseKoreanNumber("백"))
        assertEquals(70, VoiceFieldReportParser.parseKoreanNumber("70"))
        assertNull(VoiceFieldReportParser.parseKoreanNumber("가나다"))
    }

    // ── 2. 어린이보호구역 오버라이드 ──────────────────────────────────────

    private class MemoryStore : KeyValueStore {
        val map = HashMap<String, String>()
        override fun getString(key: String, defaultValue: String?): String? = map[key] ?: defaultValue
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun keys(): Set<String> = map.keys.toSet()
    }

    @Test
    fun `어린이보호구역 등록은 현재 위치 150m 에 가짜 보호구역을 더하고 같은 자리는 교체한다`() {
        val kv = MemoryStore()
        val store = UserSchoolZoneOverrideStore(kv) { 1000L }
        val lat = 37.5
        val lng = 127.0
        // 내장 DB 에 아무것도 없는 자리
        assertTrue(store.effectiveNearby(lat, lng, emptyList()).isEmpty())

        val o = store.add(lat, lng, add = true)!!
        assertTrue(o.add)
        assertEquals(UserSchoolZoneOverrideStore.DEFAULT_RADIUS_M, o.radiusM, 1e-9)
        assertEquals(1, store.all().size)

        // 반경 안에서는 보호구역이 생긴다
        val eff = store.effectiveNearby(lat + 0.0005, lng, emptyList()) // 약 55m 북쪽
        assertEquals(1, eff.size)
        assertEquals(lat, eff[0].lat, 1e-9)
        assertEquals(150, eff[0].radiusM)
        assertTrue(eff[0].displayName.contains("어린이보호구역"))
        // 반경 밖(약 330m)에서는 생기지 않는다
        assertTrue(store.effectiveNearby(lat + 0.003, lng, emptyList()).isEmpty())

        // 같은 자리(40m)에 다시 등록하면 새로 쌓지 않고 교체
        store.add(lat + 0.0001, lng, add = true, nowMs = 2000L)
        assertEquals(1, store.all().size)

        // 새 저장소 인스턴스로 읽어도 유지(암호화 저장소 JSON)
        val reloaded = UserSchoolZoneOverrideStore(kv)
        assertEquals(1, reloaded.all().size)
    }

    @Test
    fun `어린이보호구역 해제는 기존 DB 보호구역을 반경 안에서 제외한다`() {
        val kv = MemoryStore()
        val store = UserSchoolZoneOverrideStore(kv) { 1000L }
        val lat = 37.5
        val lng = 127.0
        val dbZone = SchoolZone(lat, lng, "효제초등학교", SchoolZone.KIND_ELEMENTARY, 150)
        // 해제 전에는 내장 DB 보호구역이 그대로 보인다
        assertEquals(1, store.effectiveNearby(lat, lng, listOf(dbZone)).size)
        store.add(lat, lng, add = false)
        assertTrue(store.find(lat, lng)!!.add.not())
        // 해제 후에는 빠진다
        assertTrue(store.effectiveNearby(lat, lng, listOf(dbZone)).isEmpty())
        // 먼 곳의 보호구역은 영향 없다
        val farZone = SchoolZone(lat + 0.01, lng, "먼학교", SchoolZone.KIND_ELEMENTARY, 150)
        assertEquals(1, store.effectiveNearby(lat, lng, listOf(farZone)).size)
        // 등록으로 바꾸면 다시 보인다
        store.add(lat, lng, add = true, nowMs = 3000L)
        assertTrue(store.effectiveNearby(lat, lng, listOf(dbZone)).isNotEmpty())
    }

    // ── 3. 차선 표시 보정 오버라이드 ──────────────────────────────────────

    @Test
    fun `4차선 마지막 차선 직좌 보정은 기본 우회전 차선을 SL 로 바꾼다`() {
        val kv = MemoryStore()
        val store = UserLaneOverrideStore(kv) { 1000L }
        val lat = 37.5
        val lng = 127.0
        // 우회전 기본값 — 끝차선 하나만 R
        val base = LaneGuidePolicy.laneCells("right", emptyList())
        assertEquals(listOf("-", "-", "-", "R"), base)

        val saved = store.add(lat, lng, laneNumber = 4, code = "SL")!!
        assertEquals("SL", saved.code)
        assertEquals(4, saved.laneNumber)
        val overrides = store.find(lat, lng)
        assertEquals(1, overrides.size)
        val cells = UserLaneOverrideStore.apply(base, 4, overrides)
        assertEquals(listOf("-", "-", "-", "SL"), cells)
        assertEquals("↑↰", LaneGuidePolicy.glyph(cells[3]))

        // 같은 차선을 다시 보정하면 교체
        store.add(lat, lng, laneNumber = 4, code = "SR", nowMs = 2000L)
        assertEquals(1, store.all().size)
        assertEquals(listOf("-", "-", "-", "SR"), UserLaneOverrideStore.apply(base, 4, store.find(lat, lng)))

        // 다른 차선을 함께 보정하면 둘 다 적용
        store.add(lat, lng, laneNumber = 3, code = "S", nowMs = 3000L)
        assertEquals(listOf("-", "-", "S", "SR"), UserLaneOverrideStore.apply(base, 4, store.find(lat, lng)))
    }

    @Test
    fun `마지막 차선(-1) 보정과 빈 기본 차선 - 여러 차선 보정 처리`() {
        val kv = MemoryStore()
        val store = UserLaneOverrideStore(kv) { 1000L }
        val lat = 37.5
        val lng = 127.0
        store.add(lat, lng, laneNumber = -1, code = "SL")
        assertEquals(listOf("-", "-", "-", "SL"), UserLaneOverrideStore.apply(emptyList(), 4, store.find(lat, lng)))
        // 3차선 보정만 있으면 3칸까지 만든다
        store.clear()
        store.add(lat, lng, laneNumber = 3, code = "SR")
        assertEquals(listOf("-", "-", "SR"), UserLaneOverrideStore.apply(emptyList(), 0, store.find(lat, lng)))
        // 잘못된 코드는 저장하지 않는다
        assertNull(store.add(lat, lng, laneNumber = 2, code = "-"))
        // 80m 밖에서는 적용되지 않는다
        assertTrue(store.find(lat + 0.002, lng).isEmpty())
    }

    @Test
    fun `차선 보정은 NavigationManager 의 laneTurnsAt 에서 기본 차선보다 우선 적용된다`() {
        val nav = repoFile("phone/src/main/java/com/rokid/hud/phone/NavigationManager.kt").readText()
        assertTrue(nav.contains("laneOverridesAt(lat, lng, turn)"))
        assertTrue(nav.contains("UserLaneOverridePrefs.get(context).find(lat, lng, key, tLat, tLng)"))
        assertTrue(nav.contains("UserLaneOverrideStore.apply(baseCells"))
        assertTrue(nav.contains("LaneGuidePolicy.encode(UserLaneOverrideStore.apply"))
    }

    // ── 4. 안경 1회 터치 → 폰 음성 제보 배선 ─────────────────────────────

    @Test
    fun `안경 1회 터치는 voice_report_trigger 를 보내고 HUD 에 음성 제보 대기 문구를 띄운다`() {
        val touch = repoFile("glasses/src/main/java/com/rokid/hud/glasses/TouchMenuState.kt").readText()
        assertTrue(touch.contains("ACTION_VOICE_REPORT = \"voice_report_trigger\""))
        val act = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudActivity.kt").readText()
        assertTrue(act.contains("ACTION_VOICE_REPORT"))
        assertTrue("1회 터치 → voice_report_trigger 전송", act.contains("btClient.sendHudAction(ACTION_VOICE_REPORT)"))
        assertTrue("DPAD_CENTER/ENTER 1회 터치 처리", act.contains("KEYCODE_DPAD_CENTER"))
        val policy = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText()
        assertTrue(policy.contains("🎤 음성 제보 대기 중..."))

        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("\"voice_report_trigger\" -> startVoiceFieldReport()"))
        assertTrue(svc.contains("VoicePromptMessage("))
        assertTrue(svc.contains("🎤 음성 제보 대기 중..."))
        assertTrue(svc.contains("현재 위치 제한속도를 \${cmd.kmh}킬로로 반영했습니다."))
        assertTrue(svc.contains("현재 제한속도는 \${limit}킬로입니다."))
        // v6.7 (2): 이동식 카메라 즉시 안내 + 안경 그림 표시 문구로 확장
        assertTrue(svc.contains("이동식 단속 카메라를 등록했습니다. 안경에 이동식 카메라 그림을 표시합니다."))
        assertTrue(svc.contains("차선 표시 보정을 반영했습니다."))
        assertTrue(svc.contains("userSchoolZoneStore.effectiveNearby"))
    }

    @Test
    fun `전면 지도 위에 음성 제보 버튼이 있고 서비스의 음성 제보를 호출한다`() {
        val xml = repoFile("phone/src/main/res/layout/activity_main.xml").readText()
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }
        val root = factory.newDocumentBuilder().parse(InputSource(StringReader(xml))).documentElement
        fun find(id: String): List<org.w3c.dom.Element> {
            val list = root.getElementsByTagName("*")
            val out = ArrayList<org.w3c.dom.Element>()
            for (i in 0 until list.length) {
                val el = list.item(i) as org.w3c.dom.Element
                if (el.getAttribute("android:id") == "@+id/$id") out.add(el)
            }
            return out
        }
        val overlay = find("navOverlay").single()
        val voice = find("btnOverlayVoiceReport")
        assertEquals(1, voice.size)
        assertEquals("🎤 음성 제보", voice[0].getAttribute("android:text"))
        var p = voice[0].parentNode
        var inside = false
        while (p != null) { if (p === overlay) { inside = true; break }; p = p.parentNode }
        assertTrue("btnOverlayVoiceReport 는 navOverlay 안", inside)

        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(main.contains("findViewById(R.id.btnOverlayVoiceReport)"))
        assertTrue(main.contains("btnOverlayVoiceReport.setOnClickListener { v -> startVoiceFieldReportFromUi(v as? Button) }"))
        assertTrue(main.contains("svc.startVoiceFieldReport()"))
    }

    @Test
    fun `도보 3분할 HUD 목적지 줄 - 폰이 목적지 이름과 남은 거리를 보낸다`() {
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("destName = destinationName"))
        assertTrue(svc.contains("remainingDestDistM = remainingDestinationDistM("))
        assertTrue(svc.contains("fun remainingDestinationDistM("))
        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(main.contains("destName = dest.displayName.substringBefore"))
        val view = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudView.kt").readText()
        assertTrue(view.contains("HudRenderPolicy.tripleWalkingDestinationLabel(state.destName, state.remainingDestDistM)"))
        assertTrue(view.contains("HudRenderPolicy.tripleWalkingTurnLabel(activeManeuver(), effectiveStepDistance())"))
        assertTrue(view.contains("drawTripleVoiceReportBanner"))
        val policy = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText()
        assertTrue(policy.contains("fun tripleWalkingDestinationLabel("))
        assertTrue(policy.contains("fun tripleWalkingTurnLabel("))
    }

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative (cwd=${File("").absolutePath})")
    }
}
