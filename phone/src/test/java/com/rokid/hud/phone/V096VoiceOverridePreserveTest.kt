package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.96 (#3 `v0.96-PRESERVE-VOICE-OVERRIDES-01`) — **음성제보 수정 데이터 펌업 보존 검증**.
 *
 * 발니님 지시(2027-01-01 14:35): *"음성제보로 제한속도 수정,과속카메라 설치 등 수정한곳은 펌업시 임의로 수정하지 말것"*.
 *  - 펌업(버전 상승·저장소 재적재) 전후로 사용자 음성제보 오버라이드(제한속도·학교존·차선·이동식 카메라·삭제 억제·도로알림)가
 *    **키 이름·스키마 그대로** 보존되고 삭제·초기화되지 않는다.
 *  - **음성제보 오버라이드 > 공식 CSV/카메라 DB/OSM 기본값** 우선순위가 지켜진다.
 */
class V096VoiceOverridePreserveTest {

    private class MemoryStore(val data: HashMap<String, String> = HashMap()) : KeyValueStore {
        override fun getString(key: String, defaultValue: String?): String? = data[key] ?: defaultValue
        override fun contains(key: String): Boolean = data.containsKey(key)
        override fun putString(key: String, value: String) { data[key] = value }
        override fun remove(key: String) { data.remove(key) }
        override fun keys(): Set<String> = data.keys.toSet()
    }

    private class MemAlertStorage(var v: String? = null) : RoadAlertStorage {
        override fun load(): String? = v
        override fun save(value: String) { v = value }
    }

    private fun repoFile(rel: String): File {
        var dir = File("").absoluteFile
        while (dir != null) {
            val f = File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val lat = 37.5313
    private val lng = 126.7337

    // ── 저장소 키·스키마 보존 ────────────────────────────────────────────────

    @Test
    fun `V096_3 제한속도 음성제보 오버라이드는 펌업(재적재) 전후 그대로 보존된다`() {
        // v1 키 이름 유지(v0.96 에서 키/필드 이름을 바꾸지 않는다)
        assertEquals("speed_limit_overrides_v1", SpeedLimitOverrideStore.KEY_OVERRIDES)
        val kv = MemoryStore()
        val before = SpeedLimitOverrideStore(kv) { 1_000L }
        before.add(lat, lng, 40, roadName = "봉오대로", cameraKey = "cam-1", nowMs = 1_000L)
        val rawBefore = kv.data[SpeedLimitOverrideStore.KEY_OVERRIDES]
        assertNotNull(rawBefore)
        // 스키마 필드 이름 그대로(lat · lng · kmh · radius · road · cam · at)
        for (f in listOf("\"lat\"", "\"lng\"", "\"kmh\":40", "\"radius\"", "\"road\":\"봉오대로\"", "\"cam\":\"cam-1\"", "\"at\":1000")) {
            assertTrue("스키마 $f", rawBefore!!.contains(f))
        }
        // 펌업 = 새 버전이 같은 저장소를 다시 연다(재적재) — 지우거나 다시 쓰지 않는다
        val after = SpeedLimitOverrideStore(kv) { 2_000L }
        val found = after.find(lat, lng, "봉오대로")
        assertNotNull(found)
        assertEquals(40, found!!.limitKmh)
        assertEquals("cam-1", found.cameraKey)
        assertEquals("읽기만 하고 저장소를 바꾸지 않는다", rawBefore, kv.data[SpeedLimitOverrideStore.KEY_OVERRIDES])
        assertTrue("다른 키도 그대로", kv.keys().contains(SpeedLimitOverrideStore.KEY_OVERRIDES))
        // 오버라이드는 공식·기본값보다 우선한다 — OSM 60 · TMAP 50 · 공식 고속 CSV 100 · 노드링크 60 · 전방카메라 70
        val choice = SpeedLimitResolver().resolve(
            SpeedLimitInputs(
                inSchoolZone = false, sectionActive = false, sectionLimitKmh = -1,
                cameraAheadLimitKmh = 70, osmLimitKmh = 60, tmapLimitKmh = 50, tmapRoadCategory = 2,
                userOverrideKmh = 40, nodeLinkLimitKmh = 60, officialHighwayLimitKmh = 100,
                highwayRoadClass = true, lanesPerDirection = 2
            )
        )
        assertEquals(40, choice.limitKmh)
        assertEquals(SpeedLimitSource.USER_OVERRIDE, choice.source)
    }

    @Test
    fun `V096_3 어린이보호구역·차선 보정 오버라이드도 펌업 전후 보존된다`() {
        assertEquals("user_school_zone_overrides_v1", UserSchoolZoneOverrideStore.KEY_OVERRIDES)
        assertEquals("user_lane_overrides_v1", UserLaneOverrideStore.KEY_OVERRIDES)
        val kv = MemoryStore()
        val szBefore = UserSchoolZoneOverrideStore(kv) { 1_000L }
        szBefore.add(lat, lng, add = true, nowMs = 1_000L)
        val laneBefore = UserLaneOverrideStore(kv) { 1_000L }
        laneBefore.add(lat, lng, 1, "L", nowMs = 1_000L, stepKey = "37.53130,126.73370", maneuver = "left")
        val szRaw = kv.data[UserSchoolZoneOverrideStore.KEY_OVERRIDES]
        val laneRaw = kv.data[UserLaneOverrideStore.KEY_OVERRIDES]
        // 펌업: 새 인스턴스로 다시 읽는다
        val szAfter = UserSchoolZoneOverrideStore(kv) { 2_000L }
        val laneAfter = UserLaneOverrideStore(kv) { 2_000L }
        assertEquals(1, szAfter.all().size)
        assertEquals(true, szAfter.find(lat, lng)?.add)
        assertEquals(1, laneAfter.all().size)
        assertEquals("L", laneAfter.all().first().code)
        assertEquals("37.53130,126.73370", laneAfter.all().first().stepKey)
        assertEquals(szRaw, kv.data[UserSchoolZoneOverrideStore.KEY_OVERRIDES])
        assertEquals(laneRaw, kv.data[UserLaneOverrideStore.KEY_OVERRIDES])
    }

    @Test
    fun `V096_3 음성으로 추가한 카메라·삭제 억제·이동식 카메라는 파일에 남아 펌업 뒤에도 유지된다`() {
        val dir = File(System.getProperty("java.io.tmpdir"), "v096_ovr_" + System.nanoTime()).apply { mkdirs() }
        // ① 이동식 카메라 — filesDir/mobile_camera_reports.json
        val mobileFile = File(dir, MobileCameraStore.FILE_NAME)
        MobileCameraStore(mobileFile) { 1_000L }.add(lat, lng, nowMs = 1_000L, headingDeg = 90f, limitKmh = 50)
        assertTrue(mobileFile.exists())
        val mobileAfter = MobileCameraStore(mobileFile) { 2_000L }.active(2_000L)
        assertEquals(1, mobileAfter.size)
        assertEquals(50, mobileAfter.first().limitKmh)
        // ② 삭제 억제(공공 DB 카메라 블랙리스트) — filesDir/suppressed_cameras.json
        val supFile = File(dir, SuppressedCameraStore.FILE_NAME)
        SuppressedCameraStore(supFile) { 1_000L }.add(lat, lng, key = "k-1", note = "음성 삭제", nowMs = 1_000L)
        val supAfter = SuppressedCameraStore(supFile) { 2_000L }
        assertTrue(supAfter.isSuppressedAt(lat, lng, 2_000L))
        assertTrue(supAfter.count(2_000L) >= 1)
        // ③ 도로 알림·음성 등록 고정/신호 카메라 — rokid_hud_prefs `road_alerts_v1`
        val storage = MemAlertStorage()
        val alertBefore = RoadAlertStore(storage) { 1_000L }
        assertNotNull(alertBefore.add("fixed_camera", lat, lng, text = "고정 단속 카메라", nowMs = 1_000L))
        val raw = storage.v
        assertNotNull(raw)
        val alertAfter = RoadAlertStore(storage) { 2_000L }
        assertEquals(1, alertAfter.active(2_000L).size)
        assertEquals("fixed_camera", alertAfter.active(2_000L).first().kind)
        assertEquals("읽기만 하고 저장소를 바꾸지 않는다", raw, storage.v)
        dir.deleteRecursively()
    }

    // ── 우선순위(오버라이드 > 공식/OSM) · 삭제·초기화 로직 없음 ────────────────

    @Test
    fun `V096_3 코드는 음성제보 오버라이드를 공식 데이터보다 우선 적용하고 펌업시 지우지 않는다`() {
        val phoneDir = repoFile("phone/src/main/java/com/rokid/hud/phone")
        val svc = File(phoneDir, "HudStreamingService.kt").readText()
        val main = File(phoneDir, "MainActivity.kt").readText()
        // ① 제한속도 — 사용자 제보가 최우선, 공용 승인 DB 는 내 제보가 없을 때만
        assertTrue(svc.contains("speedLimitOverrideStore.find(lat, lng, roadName, nearestCameraKey)"))
        assertTrue(svc.contains("userOverrideKmh = override?.limitKmh ?: approved?.limitKmh ?: -1"))
        assertTrue(svc.contains("val approved = if (override == null) {"))
        // ② 카메라 — 삭제 억제(음성 삭제)는 공공 DB 카메라를 빼고, 음성 추가 카메라·이동식은 항상 합친다
        assertTrue(svc.contains("!suppressedCameraStore.isSuppressed(cam)"))
        assertTrue(svc.contains("addAll(reportedCameras)"))
        assertTrue(svc.contains("for (a in roadAlertStore.active(now)) {"))
        // ③ 펌업·재적재·앱 시작에서 이 저장소들을 지우는 코드가 없다
        for (src in listOf("HudStreamingService.kt", "MainActivity.kt", "NavigationManager.kt", "VoiceFieldReporter.kt", "FeedbackUploadWorker.kt")) {
            val t = File(phoneDir, src).readText()
            assertFalse("$src deleteSharedPreferences 금지", t.contains("deleteSharedPreferences"))
            assertFalse("$src clearApplicationUserData 금지", t.contains("clearApplicationUserData"))
            for (store in listOf("speedLimitOverrideStore", "mobileCameraStore", "suppressedCameraStore", "roadAlertStore", "userSchoolZoneStore",
                "SpeedLimitOverridePrefs", "UserLaneOverridePrefs", "MobileCameraStore", "SuppressedCameraPrefs", "RoadAlertStore")) {
                // 저장소 전체를 비우는 clear()·초기화 호출이 펌업·앱 시작 경로에 없다
                // (사용자가 음성으로 지시한 항목 하나 삭제 — 예: "이동식 카메라 없어졌어" → mobileCameraStore.remove(nearest) — 는 사용자 명령이라 제외)
                assertFalse("$src $store.clear() 금지", t.contains("$store.clear()"))
            }
        }
        // 저장소 키 이름(스키마 버전)은 v0.95 와 같다 — 바뀌면 기존 제보가 끊긴다
        val sl = File(phoneDir, "SpeedLimitOverrideStore.kt").readText()
        val sz = File(phoneDir, "UserSchoolZoneOverrideStore.kt").readText()
        val lane = File(phoneDir, "UserLaneOverrideStore.kt").readText()
        assertTrue(sl.contains("const val KEY_OVERRIDES = \"speed_limit_overrides_v1\""))
        assertTrue(sz.contains("const val KEY_OVERRIDES = \"user_school_zone_overrides_v1\""))
        assertTrue(lane.contains("const val KEY_OVERRIDES = \"user_lane_overrides_v1\""))
        // 저장 파일 이름도 그대로
        assertTrue(File(phoneDir, "MobileCameraStore.kt").readText().contains("FILE_NAME = \"mobile_camera_reports.json\""))
        assertTrue(File(phoneDir, "SuppressedCameraStore.kt").readText().contains("FILE_NAME = \"suppressed_cameras.json\""))
        assertTrue(File(phoneDir, "RoadAlertStore.kt").readText().contains("\"road_alerts_v1\""))
        // MainActivity 는 저장된 오버라이드를 읽어 목록으로 보여 줄 뿐 지우지 않는다
        assertTrue(main.contains("SpeedLimitOverridePrefs.get(this).all()"))
        assertTrue(main.contains("UserSchoolZoneOverridePrefs.get(this).all()"))
        assertTrue(main.contains("UserLaneOverridePrefs.get(this).all()"))
    }
}
