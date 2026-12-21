package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.File
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

/**
 * v4.0 **차량 중앙 AR 안내** — 모드·차선변경 방향·스위치·적용 범위(도보/대중교통 도보 vs 버스·지하철 탑승) 테스트.
 */
class DriveArArrowPolicyV40Test {

    private class MemoryStore : KeyValueStore {
        val map = HashMap<String, String>()
        override fun getString(key: String, defaultValue: String?): String? = map[key] ?: defaultValue
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun keys(): Set<String> = map.toMap().keys
    }

    private fun compute(
        maneuver: String = "straight",
        dist: Double = 500.0,
        target: Float = 90f,
        heading: Float = 90f,
        driving: Boolean = true,
        switchOn: Boolean = true,
        indoor: Boolean = false,
        arrived: Boolean = false,
        hasFix: Boolean = true,
        speedKmh: Float = 40f
    ) = DriveArArrowPolicy.compute(
        driving = driving, navigating = true, switchOn = switchOn, indoorParking = indoor,
        arrived = arrived, hasFix = hasFix, maneuver = maneuver, distToTurnM = dist,
        targetBearingDeg = target, headingDeg = heading, speedKmh = speedKmh
    )

    @Test
    fun `직진 유지면 straight 모드이고 차선변경 방향은 0이다`() {
        val r = compute(maneuver = "straight", dist = 400.0)
        assertTrue(r.active)
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, r.mode)
        assertEquals(0, r.laneDir)
        assertEquals(0f, r.relativeBearingDeg, 1e-4f)
        assertTrue(DriveArArrowPolicy.isStraight(r.mode))
        // 안내 방향이 비어도 직진 셰브론
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, compute(maneuver = "", dist = -1.0).mode)
    }

    @Test
    fun `v5_9 속도별 탄력 거리 안에서만 turn_left turn_right 로 방향이 정해진다`() {
        assertEquals(60.0, DriveArArrowPolicy.TURN_ENTRY_RANGE_M, 1e-9)
        assertEquals(60.0, DriveArArrowPolicy.TURN_IMMINENT_RANGE_M, 1e-9)
        // v6.2: 40km/h → 7초 리드 = 77.8m 이나 최소 80m
        val range = com.rokid.hud.shared.guide.ElasticDisplayPolicy.turnRangeM(40.0)
        assertEquals(80.0, range, 1e-9)
        val pred40 = 40.0 / 3.6 * com.rokid.hud.shared.guide.ElasticDisplayPolicy.FORWARD_PREDICT_SEC
        // 우회전 경계 안(45m) → turn_right, laneDir +1 (교차로 회전은 turn_* 모드)
        val right = compute(maneuver = "right", dist = range - 5.0, target = 100f, heading = 90f)
        assertTrue(right.active)
        assertEquals(DriveArArrowPolicy.MODE_TURN_RIGHT, right.mode)
        assertEquals(1, right.laneDir)
        assertEquals(10f, right.relativeBearingDeg, 0.001f)
        assertFalse(DriveArArrowPolicy.isStraight(right.mode))
        assertTrue(DriveArArrowPolicy.isTurn(right.mode))
        // 좌회전 경계(50m) → turn_left, laneDir -1
        val left = compute(maneuver = "left", dist = range, target = 70f, heading = 90f)
        assertEquals(DriveArArrowPolicy.MODE_TURN_LEFT, left.mode)
        assertEquals(-1, left.laneDir)
        assertEquals(-20f, left.relativeBearingDeg, 0.001f)
        // 경계 밖이면 직진 화살표 유지
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, compute(maneuver = "right", dist = range + pred40 + 0.1).mode)
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, compute(maneuver = "right", dist = 150.0).mode)
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, compute(maneuver = "left", dist = 110.0).mode)
        // 완만한 꺾임·차선 유지는 9초 리드 거리(40km/h → 100m) 안에서 lane_* 유도
        val laneRange = com.rokid.hud.shared.guide.ElasticDisplayPolicy.laneChangeRangeM(40.0)
        assertEquals(100.0, laneRange, 1e-9)
        assertEquals(DriveArArrowPolicy.MODE_LANE_RIGHT, compute(maneuver = "slight right", dist = laneRange - 10.0).mode)
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, compute(maneuver = "slight right", dist = laneRange + 0.1).mode)
        // 유턴은 좌측 차로 → turn_left
        assertEquals(DriveArArrowPolicy.MODE_TURN_LEFT, compute(maneuver = "uturn", dist = 30.0).mode)
        assertEquals(-1, DriveArArrowPolicy.laneDirForManeuver("uturn"))
        // 완만한 꺾임(slight right)·차선 유지(keep left)는 차선변경 lane_* 유지
        assertEquals(DriveArArrowPolicy.MODE_LANE_RIGHT, compute(maneuver = "slight right", dist = 60.0).mode)
        assertEquals(DriveArArrowPolicy.MODE_LANE_LEFT, compute(maneuver = "keep left", dist = 60.0).mode)
        // 차선변경 방향을 직접 받으면 교차로 회전과 무관하게 lane_* 모드
        assertEquals(DriveArArrowPolicy.MODE_LANE_RIGHT, DriveArArrowPolicy.modeFor("straight", -1.0, laneChangeDir = 1))
        assertEquals(DriveArArrowPolicy.MODE_LANE_LEFT, DriveArArrowPolicy.modeFor("left", 80.0, laneChangeDir = -1))
    }

    @Test
    fun `회전이 멀거나 이미 지났으면 다시 직진 셰브론이다`() {
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, compute(maneuver = "right", dist = 120.0).mode)
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, compute(maneuver = "right", dist = 400.0).mode)
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, compute(maneuver = "right", dist = -1.0).mode)
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, compute(maneuver = "right", dist = -5.0).mode)
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, compute(maneuver = "arrive", dist = 10.0).mode)
        assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, compute(maneuver = "right", dist = Double.NaN).mode)
    }

    @Test
    fun `스위치 OFF · 주차장 건물 내 · 도착 · 차량 아님 · 위치 없음이면 비활성이다`() {
        assertFalse(compute(switchOn = false).active)
        assertFalse(compute(indoor = true).active)
        assertFalse(compute(arrived = true).active)
        assertFalse(compute(driving = false).active)
        assertFalse(compute(hasFix = false).active)
        assertTrue(compute().active)
        // 정차(3km/h 미만)는 직진 셰브론을 띄우지 않는다
        assertFalse(compute(speedKmh = 1.0f).active)
        assertTrue(compute(speedKmh = 3.0f).active)
        val off = compute(switchOn = false)
        assertEquals("", off.mode)
        assertEquals(0, off.laneDir)
        assertEquals(0f, off.relativeBearingDeg, 1e-5f)
    }

    @Test
    fun `차량 중앙 AR 안내 스위치는 기본 ON 이고 EncryptedSharedPreferences 저장소에 저장된다`() {
        val kv = MemoryStore()
        assertTrue(DriveArArrowSetting.load(kv))
        assertTrue(DriveArArrowSetting.DEFAULT_ON)
        DriveArArrowSetting.save(kv, false)
        assertFalse(DriveArArrowSetting.load(kv))
        assertTrue(kv.keys().contains(DriveArArrowSetting.KEY_DRIVE_AR_ARROW))
        DriveArArrowSetting.save(kv, true)
        assertTrue(DriveArArrowSetting.load(kv))
        kv.putString(DriveArArrowSetting.KEY_DRIVE_AR_ARROW, "garbage")
        assertTrue(DriveArArrowSetting.load(kv))
    }

    @Test
    fun `도보 모드와 대중교통 도보 구간은 도보 AR ON - 버스 지하철 탑승은 중앙 AR OFF`() {
        // ① 도보 모드
        assertTrue(ArScopePolicy.isWalkArScope("walking", "walking"))
        assertTrue(ArScopePolicy.isWalkArScope("walking", "walk"))
        // ② 대중교통의 도보 이동·환승 도보 구간 — 아이콘 walking/walk 또는 도보 안내
        assertTrue(ArScopePolicy.isWalkArScope("walking", "walking", walkingGuidance = true))
        assertTrue(ArScopePolicy.isWalkArScope("transit", "walking"))
        assertTrue(ArScopePolicy.isWalkArScope("transit", "walk"))
        assertTrue(ArScopePolicy.isWalkArScope("transit", "", walkingGuidance = true))
        // ③ 대중교통 버스·지하철 탑승/대기 — 중앙 AR OFF
        for (icon in listOf("bus", "subway", "train", "rail", "metro")) {
            val ride = ArScopePolicy.isTransitRide(icon)
            assertFalse("$icon: 도보 AR OFF", ArScopePolicy.isWalkArScope("transit", icon))
            assertFalse("$icon: 차량 AR OFF", ArScopePolicy.isDriveArScope("transit", icon))
            assertTrue(ride)
        }
        // ④ 차량 운전 모드 — 차량 AR ON, 도보 AR OFF
        assertTrue(ArScopePolicy.isDriveArScope("driving", "driving"))
        assertFalse(ArScopePolicy.isWalkArScope("driving", "driving"))
        assertFalse("도보 안내가 섞이면 차량 AR OFF", ArScopePolicy.isDriveArScope("driving", "walking", walkingGuidance = true))
        assertFalse(ArScopePolicy.isDriveArScope("walking", "walking"))
        assertFalse(ArScopePolicy.isDriveArScope("transit", "walking"))
        assertFalse(ArScopePolicy.isDriveArScope("", ""))
    }

    @Test
    fun `폰 설정 화면에 v4_0 AR 스위치 2개가 추가되고 서비스가 스위치대로 상태를 보낸다`() {
        val xml = repoFile("phone/src/main/res/layout/settings_panel_detail.xml").readText()
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }
        val root = factory.newDocumentBuilder().parse(InputSource(StringReader(xml))).documentElement
        val list = root.getElementsByTagName("Switch")
        val ids = HashSet<String>()
        for (i in 0 until list.length) {
            val el = list.item(i) as Element
            ids.add(el.getAttribute("android:id"))
        }
        assertTrue("차량 중앙 AR 스위치", ids.contains("@+id/switchDriveArArrow"))
        assertTrue("카메라 보조 AR 스위치", ids.contains("@+id/switchCameraArAssist"))
        assertTrue("도보 중앙 AR 스위치 유지", ids.contains("@+id/switchWalkArArrow"))
        assertTrue(xml.contains("차량 중앙 AR 안내"))
        assertTrue(xml.contains("카메라 보조 AR (코너 보정·실험)"))

        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        assertTrue(main.contains("findViewById(R.id.switchDriveArArrow)"))
        assertTrue(main.contains("DriveArArrowSetting.load(this)"))
        assertTrue(main.contains("DriveArArrowSetting.save(this, checked)"))
        assertTrue(main.contains("findViewById(R.id.switchCameraArAssist)"))
        assertTrue(main.contains("CameraAssistSetting.load(this)"))
        assertTrue(main.contains("CameraAssistSetting.save(this, checked)"))
        assertTrue(main.contains("Manifest.permission.CAMERA"))
        assertTrue(main.contains("RC_CAMERA_ASSIST"))
        assertTrue(main.contains("driveArArrow = try { DriveArArrowSetting.load(this)"))

        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("driveArArrow: Boolean = true"))
        assertTrue(svc.contains("private fun driveArStateFor("))
        assertTrue(svc.contains("private fun cameraAssistCorrection("))
        assertTrue(svc.contains("ArScopePolicy.isTransitRide("))
        assertTrue(svc.contains("ArScopePolicy.isWalkArScope("))
        assertTrue(svc.contains("ArScopePolicy.isDriveArScope("))
        assertTrue(svc.contains("driveArActive = driveAr.active"))
        assertTrue(svc.contains("driveArMode = driveAr.mode"))
        assertTrue(svc.contains("driveArLaneDir = driveAr.laneDir"))
        assertTrue(svc.contains("cameraAssistOffsetDeg = camAssist"))
        assertTrue(svc.contains("CornerCameraAssistPolicy.shouldAssist("))
        assertTrue(svc.contains("RoadVanishingEstimator.applyOffsetDeg("))

        val manifest = repoFile("phone/src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.permission.CAMERA"))
        assertTrue(manifest.contains("android.permission.FOREGROUND_SERVICE_CAMERA"))
        assertTrue(manifest.contains("camera"))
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
