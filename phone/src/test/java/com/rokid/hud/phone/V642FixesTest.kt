package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v6.4.2 테스트.
 *  1) “전방 보행자 주의구간입니다.” 반복 원인 수정 — 같은 Feature ID 유지(재조회 반복 차단),
 *     같은 종류 60초/150m 쿨다운, 같은 종류 100m 근접 표지 억제, 정차(<1.0m/s) 보호.
 *  2) 폰 전용 UUID 서버(전용UUID + 구버전 공용UUID 병렬) · 수락/거부 카운터 · 0대 진단 문구.
 *  3) 신뢰 판정 — 저장 MAC 일치 OR Rokid/로키드/Glasses 이름 허용(새 MAC 저장).
 */
class V642FixesTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val c = File(dir, relative)
            if (c.exists()) return c
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative")
    }

    private fun cross(id: String, lat: Double, lng: Double = 127.0) =
        RoadSignFeature(id, RoadSignKind.PEDESTRIAN, lat, lng)

    @Test
    fun `V642_1 정차 중에는 위험구간 TTS 를 내지 않고 출발하면 1회만 안내한다`() {
        val t = RoadSignAlertPolicy.Tracker()
        val f = cross("n1", 37.5010) // 111m 앞
        // 정차(0 m/s) 5틱 — 반복 발화 0
        for (i in 0 until 5) {
            assertNull(t.onLocation(37.5000, 127.0, 0f, listOf(f), 1_000L + i * 1_000L, speedMps = 0f))
        }
        // 저속 0.9 m/s(3.2km/h)도 정차로 본다
        assertNull(t.onLocation(37.5000, 127.0, 0f, listOf(f), 10_000L, speedMps = 0.9f))
        // 1.0 m/s 부터 안내 1회
        val alert = t.onLocation(37.5000, 127.0, 0f, listOf(f), 11_000L, speedMps = 1.0f)
        assertNotNull(alert)
        assertEquals("전방 보행자 주의구간입니다.", alert!!.speech)
        // 같은 표지는 다음 틱에도 반복하지 않는다
        assertNull(t.onLocation(37.5000, 127.0, 0f, listOf(f), 12_000L, speedMps = 5f))
        // 속도를 모르면(null) 정차 보호를 적용하지 않는다 — 다만 같은 Feature ID 는 여전히 1회
        val t2 = RoadSignAlertPolicy.Tracker()
        assertNotNull(t2.onLocation(37.5000, 127.0, 0f, listOf(f), 1_000L, speedMps = null))
        assertNull(t2.onLocation(37.5000, 127.0, 0f, listOf(f), 2_000L, speedMps = null))
    }

    @Test
    fun `V642_2 Overpass 재조회로 features 목록에서 빠졌다 돌아와도 같은 표지는 다시 발화하지 않는다`() {
        val t = RoadSignAlertPolicy.Tracker()
        val f = cross("n1", 37.5010)
        assertNotNull(t.onLocation(37.5000, 127.0, 0f, listOf(f), 10_000L, speedMps = 8f))
        // 20틱 동안 목록에서 사라졌다 다시 나타나기를 반복 — 한 번도 다시 발화하지 않는다
        for (i in 0 until 20) {
            assertNull(t.onLocation(37.5000, 127.0, 0f, emptyList(), 11_000L + i * 2_000L, speedMps = 8f))
            assertNull(t.onLocation(37.5000, 127.0, 0f, listOf(f), 12_000L + i * 2_000L, speedMps = 8f))
        }
        assertTrue(t.announcedKeys().contains("n1"))
        // 표지에서 600m 넘게 멀어지면 기억을 잊는다
        assertNull(t.onLocation(37.4940, 127.0, 0f, emptyList(), 100_000L, speedMps = 8f))
        assertTrue(t.announcedKeys().isEmpty())
    }

    @Test
    fun `V642_3 같은 종류 횡단보도가 근처에 여러 개여도 60초 또는 150m 이동 전에는 다시 안내하지 않는다`() {
        val t = RoadSignAlertPolicy.Tracker()
        val a = cross("n1", 37.5010) // 111m 앞
        val b = cross("n2", 37.5020) // 222m 앞 (a 와 111m 거리)
        // 가장 가까운 a 먼저 1회
        val first = t.onLocation(37.5000, 127.0, 0f, listOf(a, b), 1_000L, speedMps = 8f)
        assertNotNull(first)
        assertEquals("n1", first!!.feature.key)
        // 같은 틱 다음 — 다른 횡단보도 b 는 같은 종류 쿨다운으로 막힌다
        assertNull(t.onLocation(37.5000, 127.0, 0f, listOf(a, b), 2_000L, speedMps = 8f))
        // 30m 이동(0.00027°)만으로는 쿨다운이 풀리지 않는다
        assertNull(t.onLocation(37.50027, 127.0, 0f, listOf(b), 3_000L, speedMps = 8f))
        // 59초 뒤에도 이동이 150m 미만이면 막힌다
        assertNull(t.onLocation(37.50027, 127.0, 0f, listOf(b), 60_000L, speedMps = 8f))
        // 60초가 지나면 b 를 안내한다
        val second = t.onLocation(37.50027, 127.0, 0f, listOf(b), 61_000L, speedMps = 8f)
        assertNotNull(second)
        assertEquals("n2", second!!.feature.key)
        assertEquals(61_000L, t.lastAnnouncedKindAtMs(RoadSignKind.PEDESTRIAN))
    }

    @Test
    fun `V642_4 60초 전이라도 같은 종류에서 150m 이상 이동하면 다시 안내하고 100m 안 근접 표지는 억제한다`() {
        val t = RoadSignAlertPolicy.Tracker()
        val a = cross("n1", 37.5010)
        val b = cross("n2", 37.5030) // a 와 222m, 시작점에서 333m(범위 밖)
        val near = cross("n3", 37.5013) // a 와 33m (근접 중복 표지)
        assertNotNull(t.onLocation(37.5000, 127.0, 0f, listOf(a, near), 1_000L, speedMps = 10f))
        // 150m 북쪽으로 이동 (37.50135) → b 는 183m 앞, 2초 뒤지만 이동 150m 이상 → 허용
        val moved = t.onLocation(37.50135, 127.0, 0f, listOf(b), 3_000L, speedMps = 10f)
        assertNotNull(moved)
        assertEquals("n2", moved!!.feature.key)
        // 같은 종류 100m 안 근접 표지는 시간이 지나도 다시 안내하지 않는다 (a 와 33m 거리)
        val t2 = RoadSignAlertPolicy.Tracker()
        assertNotNull(t2.onLocation(37.5000, 127.0, 0f, listOf(a), 1_000L, speedMps = 8f))
        assertNull(t2.onLocation(37.5000, 127.0, 0f, listOf(near), 100_000L, speedMps = 8f))
    }

    @Test
    fun `V642_5 다른 종류의 위험구간은 같은 시각에도 안내한다`() {
        val t = RoadSignAlertPolicy.Tracker()
        val ped = cross("n1", 37.5010)
        val icy = RoadSignFeature("n2", RoadSignKind.ICY_ROAD, 37.5012, 127.0)
        val first = t.onLocation(37.5000, 127.0, 0f, listOf(ped, icy), 1_000L, speedMps = 8f)
        assertNotNull(first)
        assertEquals(RoadSignKind.PEDESTRIAN, first!!.feature.kind)
        val second = t.onLocation(37.5000, 127.0, 0f, listOf(ped, icy), 2_000L, speedMps = 8f)
        assertNotNull(second)
        assertEquals(RoadSignKind.ICY_ROAD, second!!.feature.kind)
    }

    @Test
    fun `V642_6 폰 서버는 전용UUID 를 반드시 열고 구버전 공용UUID 를 병렬로 열며 수락_거부 진단을 노출한다`() {
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        // 전용 UUID 상수
        assertTrue(svc.contains("ProtocolConstants.BALNI_NAV_UUID"))
        assertTrue(svc.contains("ProtocolConstants.LEGACY_SPP_UUID"))
        // 전용 UUID 서버 먼저, 구버전 공용 서버 병렬
        val iDed = svc.indexOf("val dedicated = openServer(SPP_UUID, SERVICE_NAME, \"전용UUID\")")
        val iLeg = svc.indexOf("val legacy = openServer(LEGACY_SPP_UUID, SERVICE_NAME + \"_Legacy\", \"공용UUID\")")
        assertTrue("전용UUID 서버 호출", iDed >= 0)
        assertTrue("공용UUID 병렬 서버 호출", iLeg > iDed)
        assertTrue(svc.contains("sppDedicatedListening = dedicated != null"))
        assertTrue(svc.contains("sppLegacyListening = legacy != null"))
        // secure 실패 시 insecure 로 폴백하는 openServer
        assertTrue(svc.contains("listenUsingRfcommWithServiceRecord(recordBase + \"_S\", uuid)"))
        assertTrue(svc.contains("listenUsingInsecureRfcommWithServiceRecord(recordBase, uuid)"))
        // 진단 카운터
        assertTrue(svc.contains("private var sppAcceptCount"))
        assertTrue(svc.contains("private var sppRejectCount"))
        assertTrue(svc.contains("private var sppLastRejectReason"))
        assertTrue(svc.contains("sppAcceptCount++"))
        assertTrue(svc.contains("sppRejectCount++"))
        assertTrue(svc.contains("sppLastRejectReason = decision.rejectLabel"))
        // 0대일 때 진단 문구 노출
        val label = svc.substringAfter("fun glassesLinkLabel(): String {").substringBefore("/** 대중교통 경로의 도보 구간")
        assertTrue(label.contains("SppLinkPolicy.linkDiagnostics("))
        assertTrue(label.contains("안경전송 0대 · \$stage · \$diag"))
        // 신뢰 판정은 공유 정책 — 저장 MAC 일치 OR Rokid 이름 허용 + 새 MAC 저장
        assertTrue(svc.contains("private fun trustDecisionFor("))
        assertTrue(svc.contains("SppLinkPolicy.trust("))
        assertTrue(svc.contains("SppLinkPolicy.Trust.ALLOW_ROKID_NAME"))
        assertTrue(svc.contains("GlassesStandbySetting.saveGlassesMac(applicationContext, addr)"))
        // 도로표지 트래커에 속도 전달
        assertTrue(svc.contains("speedMps = speedMpsForRoadSign"))
        assertTrue(svc.contains("val speedMpsForRoadSign: Float?"))
    }

    @Test
    fun `V642_7 버전은 6_4_2 versionCode 65 이고 알려진 0 하드코딩 비밀값이 없다`() {
        val phoneGradle = repoFile("phone/build.gradle.kts").readText()
        val glassesGradle = repoFile("glasses/build.gradle.kts").readText()
        assertTrue(phoneGradle.contains("versionCode = 76"))
        assertTrue(phoneGradle.contains("versionName = \"0.71.2\""))
        assertTrue(glassesGradle.contains("versionCode = 76"))
        assertTrue(glassesGradle.contains("versionName = \"0.71.2\""))
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(!svc.contains("ghp_") && !svc.contains("github_pat_"))
    }
}
