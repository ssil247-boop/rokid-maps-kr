package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.ParsedMessage
import com.rokid.hud.shared.protocol.ProtocolCodec
import com.rokid.hud.shared.protocol.StateMessage
import com.rokid.hud.shared.protocol.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos

/**
 * v5.8 **E2E 시뮬레이션** — 실제 주행 흐름을 한 줄로 이어서 검증한다.
 *
 *  A. 도보 모의주행(실제 경로 + 카메라·어린이보호구역 위험요소) → 차량 전용 안내 차단 → 안경 프로토콜 왕복
 *  B. 교차로 접근(150m→10m) → AR 화살표 60m 전환 → 원터치 음성 "우회전으로 수정" → 즉시 방향 보정 → 프로토콜
 *  C. 제한속도 음성 정정 → 익명 큐(방향 포함) → 중계 JSON → 이슈 승인 → 승인 DB 자산 → SpeedLimitResolver 적용
 */
class V58E2ESimulationTest {

    // ── A. 도보 모의주행 차량 안내 차단 ──────────────────────────────────────

    @Test
    fun `A 도보 모의주행은 어린이보호구역·카메라·차선·차량 AR 을 모두 숨기고 도보 안내만 남긴다`() {
        val lat0 = 37.5000; val lng0 = 126.7000
        val cosLat = cos(Math.toRadians(lat0))
        fun wp(northM: Double, eastM: Double = 0.0) = Waypoint(
            lat0 + northM / 110_540.0, lng0 + eastM / (111_320.0 * cosLat)
        )
        val route = RouteResult(
            waypoints = listOf(wp(0.0), wp(120.0), wp(240.0, 30.0)),
            steps = listOf(
                NavigationStep("우회전 — 스타벅스", "right", 120.0, 60.0, wp(120.0).latitude, wp(120.0).longitude),
                NavigationStep("목적지 도착", "arrive", 0.0, 0.0, wp(240.0, 30.0).latitude, wp(240.0, 30.0).longitude)
            ),
            totalDistance = 260.0, totalDuration = 180.0, mode = "walking"
        )
        val hazards = listOf(
            RouteHazard(RouteHazard.KIND_CAMERA, 150.0, limitKmh = 50),
            RouteHazard(RouteHazard.KIND_SCHOOL_ZONE, 190.0, name = "효제초등학교", radiusM = 80)
        )
        val player = NavigationDemoPlayer(
            mode = TravelMode.WALKING, baseLat = wp(0.0).latitude, baseLng = wp(0.0).longitude,
            realRoute = route, hazards = hazards, destinationName = "스타벅스"
        )
        // 주행 중 어느 시각이든 도보 모의주행 상태는 차량 전용 필드가 모두 비어 있어야 한다
        var sawSchoolBeforeFilter = false
        for (t in 0 until player.finishMs step 500) {
            val f = player.frameAt(t)
            // 데모 플레이어 원본(필터 전)에는 실제 경로 위험요소가 실린다
            if (f.schoolZoneDistM >= 0 || f.inSchoolZone) sawSchoolBeforeFilter = true
            val raw = StateMessage(
                latitude = wp(0.0).latitude, longitude = wp(0.0).longitude, bearing = 0f, speed = f.speedKmh / 3.6f,
                accuracy = 5f, speedLimitKmh = f.speedLimitKmh, distToNextStep = f.distToNextStep,
                travelMode = f.mode.key, iconMode = f.iconMode,
                cameraDistM = f.cameraDistM, cameraLimitKmh = f.cameraLimitKmh,
                schoolZoneDistM = f.schoolZoneDistM, schoolZoneName = f.schoolZoneName, inSchoolZone = f.inSchoolZone,
                laneTurns = f.laneTurns, stateManeuver = if (f.mode == TravelMode.DRIVING) f.maneuver else "",
                structureKind = f.structureKind, structureName = f.structureName,
                cautionKind = f.cautionKind, cautionText = f.cautionText, cautionDistM = f.cautionDistM,
                destName = "스타벅스", walkArActive = true, walkArRelativeBearing = 10f
            )
            val out = WalkGuidanceFilter.suppressVehicleOnly(raw)
            assertEquals(-1, out.cameraDistM)
            assertEquals(-1, out.schoolZoneDistM)
            assertEquals("", out.schoolZoneName)
            assertFalse(out.inSchoolZone)
            assertEquals("", out.laneTurns)
            assertEquals("", out.stateManeuver)
            assertFalse(out.driveArActive)
            // 도보 안내는 그대로(안내 문구·회전 방향은 StepMessage 가 따로 나르므로 도보 AR·목적지·모드가 남는다)
            assertEquals("walking", out.travelMode)
            assertEquals("스타벅스", out.destName)
            assertTrue(out.walkArActive)
            // 도보 모의주행의 안내 문구 자체는 도보 안내다(차량 지시가 아니다)
            assertEquals(f.instruction, player.frameAt(t).instruction)
            // 프로토콜 왕복 후에도 차량 전용 필드가 비어 있다
            val decoded = (ProtocolCodec.decode(ProtocolCodec.encodeState(out)) as ParsedMessage.State).msg
            assertEquals(-1, decoded.schoolZoneDistM)
            assertEquals("", decoded.laneTurns)
            assertEquals("", decoded.stateManeuver)
            assertEquals("walking", decoded.travelMode)
        }
        assertTrue("경로 위 카메라·보호구역 위험요소는 데모 프레임에 실제로 들어 있었다(필터가 막는 것)", sawSchoolBeforeFilter)
    }

    // ── B. AR 화살표 임박 전환 + 음성 방향 수정 ───────────────────────────────

    @Test
    fun `B 교차로 60m 에서 좌회전 화살표로 전환되고 음성 한 마디로 우회전으로 즉시 바뀐다`() {
        val lat = 37.5; val lng = 126.7
        fun computeAt(dist: Double) = DriveArArrowPolicy.compute(
            driving = true, navigating = true, switchOn = true, indoorParking = false, arrived = false, hasFix = true,
            maneuver = "left", distToTurnM = dist, targetBearingDeg = 270f, headingDeg = 0f, speedKmh = 45f
        )
        // v6.2: 45km/h → 7초 리드 87.5m (+ 0.5초 전방 예측 6.25m)
        val range = com.rokid.hud.shared.guide.ElasticDisplayPolicy.turnRangeM(45.0)
        assertEquals(87.5, range, 1e-9)
        val pred45 = 45.0 / 3.6 * com.rokid.hud.shared.guide.ElasticDisplayPolicy.FORWARD_PREDICT_SEC
        // 150m → 10m 접근하며 처음 좌회전으로 바뀌는 거리 기록
        var firstTurnDist = -1.0
        var d = 150.0
        while (d >= 10.0) {
            val r = computeAt(d)
            if (!DriveArArrowPolicy.isStraight(r.mode)) {
                firstTurnDist = d
                break
            }
            d -= 0.25
        }
        assertTrue("처음 좌회전 전환 거리 $firstTurnDist 가 탄력 거리 $range 근처", kotlin.math.abs(firstTurnDist - range) <= 0.35)
        // 150m·100m·(탄력 거리+0.25m) 는 직진 화살표
        for (far in listOf(150.0, 100.0, range + pred45 + 0.25)) assertEquals(DriveArArrowPolicy.MODE_STRAIGHT, computeAt(far).mode)
        // 탄력 거리 이내(50m·30m·10m) 는 좌회전
        for (near in listOf(50.0, 30.0, 10.0)) assertEquals(DriveArArrowPolicy.MODE_TURN_LEFT, computeAt(near).mode)

        // 안경 원터치 + 음성: "우회전으로 수정" — 200m 밖이어도 즉시 우회전으로
        val cmd = VoiceFieldReportParser.parse("우회전으로 수정")
        assertEquals(FieldReportCommand.CorrectArDirection("right"), cmd)
        val dist = (cmd as FieldReportCommand.CorrectArDirection).direction
        val farMsg = StateMessage(
            latitude = lat, longitude = lng, bearing = 0f, speed = 12f, accuracy = 5f, distToNextStep = 200.0,
            travelMode = "driving", stateManeuver = "left", driveArActive = true, driveArMode = "straight"
        )
        val fixed = ArDirectionCorrection.apply(farMsg, dist)
        assertEquals("right", fixed.stateManeuver)
        assertEquals("turn_right", fixed.driveArMode)
        assertEquals("right", fixed.arDirectionOverride)
        val decoded = (ProtocolCodec.decode(ProtocolCodec.encodeState(fixed)) as ParsedMessage.State).msg
        assertEquals("right", decoded.arDirectionOverride)
        assertEquals("turn_right", decoded.driveArMode)
        assertEquals("right", decoded.stateManeuver)
        // 다음 스텝으로 넘어가면 수정값 자동 해제
        assertTrue(ArDirectionCorrection.isActive("right", 1_000L, 61_000L, "A|left", "A|left"))
        assertFalse(ArDirectionCorrection.isActive("right", 1_000L, 61_000L, "A|left", "B|right"))
        // 안경 HudRenderPolicy 와 같은 규칙(상수·분기)이 소스에 있다
        val glassesPolicy = repoFile("glasses/src/main/java/com/rokid/hud/glasses/HudRenderPolicy.kt").readText()
        assertTrue(glassesPolicy.contains("const val TURN_IMMINENT_RANGE_M = 60.0"))
        assertTrue(glassesPolicy.contains("\"left\", \"uturn\" -> return if (mode == DriveArMode.OFF) mode else DriveArMode.TURN_LEFT"))
    }

    // ── C. 제한속도 정정 → GitHub 자동 적재 → 펌업 반영 ───────────────────────

    @Test
    fun `C 제한속도 정정이 익명 큐에서 중계 JSON 을 거쳐 승인 DB 로 펌업에 반영된다`() {
        // 1) 주행 중 음성 정정: "현재 제한속도 60킬로로 수정"
        val cmd = VoiceFieldReportParser.parse("현재 제한속도 60킬로로 수정")
        assertEquals(FieldReportCommand.SetSpeedLimit(60), cmd)
        val kmh = (cmd as FieldReportCommand.SetSpeedLimit).kmh
        val headingDeg = 50f
        val direction = RoadReportPrivacyFilter.compassDirection(headingDeg)
        assertEquals("NE", direction)

        // 2) 로컬 즉시 적용(내 기기 제보) + 익명 큐 적재
        val report = RoadReport(
            id = "", category = "speed_limit", value = kmh.toString(),
            lat = 37.456312, lng = 126.705198, roadName = "만수로", appVersion = "5.8",
            createdAtMs = 1_766_200_000_000L, direction = direction
        )
        val safe = RoadReportPrivacyFilter.sanitize(report, emptyList())!!
        val queue = RoadReportQueue(MemoryRoadReportStore())
        assertTrue(queue.enqueue(safe, 1_766_200_000_000L))
        // 3) 중계 미배포(URL 없음) — 큐 유지
        val uploader = RoadReportUploader(queue, RoadReportTransport { _, _ -> 200 })
        assertEquals("no_relay", uploader.uploadPending(true, "").skippedReason)
        assertEquals(1, queue.size())
        // 4) 중계 배포 후 전송 → Worker 가 만드는 JSON(개인정보 없음·방향 포함)
        val payload = RoadReportIssueFormatter.toJson(queue.pending().first())
        assertTrue(payload.contains("\"direction\":\"NE\""))
        assertTrue(payload.contains("\"category\":\"speed_limit\""))
        assertTrue(payload.contains("\"value\":\"60\""))
        assertFalse(payload.contains("봉오대로"))
        assertEquals(1, uploader.uploadPending(true, "https://relay.example.workers.dev/report").succeeded)
        assertEquals(0, queue.size())

        // 5) 승인된 이슈 본문(RoadReportIssueFormatter 포맷) → 파이프라인 스크립트와 같은 규칙으로 자산 생성
        val draft = RoadReportIssueFormatter.format(safe)
        val body = draft.body
        val kmhBack = Regex("""수정값\s*[:：]\s*`?\s*(\d{2,3})""").find(body)!!.groupValues[1].toInt()
        val coord = Regex("""도로\s*위치\s*[:：]\s*`?\s*(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)""").find(body)!!
        val dirBack = Regex("""방향\s*[:：]\s*([A-Za-z]{1,2})\b""").find(body)!!.groupValues[1]
        val roadBack = Regex("""도로명\s*[:：]\s*(.+?)\s*$""", RegexOption.MULTILINE).find(body)!!.groupValues[1]
        assertEquals(60, kmhBack)
        assertEquals("NE", dirBack)
        assertEquals("만수로", roadBack)
        val assetJson = """
            {"version":1,"entries":[{"lat":${coord.groupValues[1]},"lng":${coord.groupValues[2]},
            "kmh":$kmhBack,"radius":150,"road":"$roadBack","direction":"$dirBack","issue":42,"approvedAt":"2026-12-20"}]}
        """.trimIndent()

        // 6) 다음 펌업: 모든 사용자 앱이 자산을 읽고, 그 위치에서 승인 제한속도를 적용한다
        val entries = ApprovedSpeedLimitDb.parse(assetJson)
        assertEquals(1, entries.size)
        val at = ApprovedSpeedLimitDb.find(entries, 37.45635, 126.70525, "만수로")
        assertNotNull(at)
        assertEquals(60, at!!.limitKmh)
        val resolver = SpeedLimitResolver()
        // 내 기기 제보가 없는 다른 사용자: 승인 DB 값이 우선 적용된다
        val other = resolver.resolve(SpeedLimitInputs(
            osmLimitKmh = 50, tmapLimitKmh = 50, tmapRoadCategory = 5,
            userOverrideKmh = at.limitKmh
        ))
        assertEquals(60, other.limitKmh)
        assertEquals(SpeedLimitSource.USER_OVERRIDE, other.source)
        // 내 기기 제보가 있으면 그 값이 우선
        val local = resolver.resolve(SpeedLimitInputs(
            osmLimitKmh = 50, tmapLimitKmh = 50, tmapRoadCategory = 5,
            userOverrideKmh = 70
        ))
        assertEquals(70, local.limitKmh)
    }

    private fun repoFile(rel: String): java.io.File {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }
}
