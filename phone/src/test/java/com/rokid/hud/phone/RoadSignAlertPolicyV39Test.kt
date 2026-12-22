package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.9 **보행자 주의구간 등 도로표지판·위험구간 안내** 정책 테스트.
 */
class RoadSignAlertPolicyV39Test {

    @Test
    fun `OSM 태그를 위험구간 종류로 분류한다`() {
        assertEquals(RoadSignKind.PEDESTRIAN, RoadSignAlertPolicy.classify(mapOf("highway" to "crossing")))
        assertEquals(RoadSignKind.PEDESTRIAN, RoadSignAlertPolicy.classify(mapOf("crossing" to "zebra")))
        assertEquals(RoadSignKind.PEDESTRIAN, RoadSignAlertPolicy.classify(mapOf("crossing" to "marked")))
        assertEquals(RoadSignKind.PEDESTRIAN, RoadSignAlertPolicy.classify(mapOf("traffic_sign" to "KR:pedestrian")))
        assertEquals(RoadSignKind.SHARP_CURVE, RoadSignAlertPolicy.classify(mapOf("sharp_curve" to "yes")))
        assertEquals(RoadSignKind.SHARP_CURVE, RoadSignAlertPolicy.classify(mapOf("traffic_sign" to "sharp_curve")))
        assertEquals(RoadSignKind.ICY_ROAD, RoadSignAlertPolicy.classify(mapOf("icy_road" to "yes")))
        assertEquals(RoadSignKind.ICY_ROAD, RoadSignAlertPolicy.classify(mapOf("hazard" to "ice")))
        assertEquals(RoadSignKind.FALLING_ROCKS, RoadSignAlertPolicy.classify(mapOf("falling_rocks" to "yes")))
        assertEquals(RoadSignKind.FALLING_ROCKS, RoadSignAlertPolicy.classify(mapOf("hazard" to "rockfall")))
        assertEquals(RoadSignKind.STEEP_INCLINE, RoadSignAlertPolicy.classify(mapOf("steep_incline" to "yes")))
        assertEquals(RoadSignKind.SCHOOL_ZONE, RoadSignAlertPolicy.classify(mapOf("school_zone" to "yes")))
        assertEquals(RoadSignKind.SCHOOL_ZONE, RoadSignAlertPolicy.classify(mapOf("traffic_sign" to "KR:school_zone")))
        // 해당 없는 태그
        assertNull(RoadSignAlertPolicy.classify(mapOf("highway" to "residential")))
        assertNull(RoadSignAlertPolicy.classify(emptyMap()))
    }

    @Test
    fun `주의구간 TTS 문장과 HUD 문구`() {
        assertEquals("전방 보행자 주의구간입니다.", RoadSignKind.PEDESTRIAN.speech)
        assertEquals("전방 급커브 주의구간입니다.", RoadSignKind.SHARP_CURVE.speech)
        assertEquals("전방 결빙 주의구간입니다.", RoadSignKind.ICY_ROAD.speech)
        assertEquals("전방 낙석 주의구간입니다.", RoadSignKind.FALLING_ROCKS.speech)
        assertEquals("전방 급경사 주의구간입니다.", RoadSignKind.STEEP_INCLINE.speech)
        assertEquals("보행자 주의구간 180m", RoadSignAlertPolicy.displayText(RoadSignKind.PEDESTRIAN, 180))
        assertEquals("효제초등학교 120m", RoadSignAlertPolicy.displayText(RoadSignKind.SCHOOL_ZONE, 120, "효제초등학교"))
    }

    @Test
    fun `250m 안 전방 표지는 한 번만 안내하고 지나간 표지와 반대 방향은 무시한다`() {
        val t = RoadSignAlertPolicy.Tracker()
        val cross = RoadSignFeature("n1", RoadSignKind.PEDESTRIAN, 37.5010, 127.0)
        // 남쪽 37.5000 에서 북쪽(0°)으로 접근 — 표지는 111m 앞
        var alert = t.onLocation(37.5000, 127.0, 0f, listOf(cross), 1000L)
        assertNotNull(alert)
        assertEquals(RoadSignKind.PEDESTRIAN, alert!!.feature.kind)
        assertEquals("전방 보행자 주의구간입니다.", alert.speech)
        // 같은 표지는 다시 안내하지 않는다
        assertNull(t.onLocation(37.5002, 127.0, 0f, listOf(cross), 2000L))
        // 남쪽을 보고 있으면(표지가 뒤) 전방이 아니다
        t.reset()
        assertNull(t.onLocation(37.5000, 127.0, 180f, listOf(cross), 3000L))
        // 250m 밖이면 아직 안내하지 않는다
        val far = RoadSignFeature("n2", RoadSignKind.SHARP_CURVE, 37.5030, 127.0) // 약 333m
        assertNull(t.onLocation(37.5000, 127.0, 0f, listOf(far), 4000L))
        // 가까워지면 안내
        alert = t.onLocation(37.5018, 127.0, 0f, listOf(far), 5000L)
        assertNotNull(alert)
        assertEquals("전방 급커브 주의구간입니다.", alert!!.speech)
        // v6.4.2: reset 뒤에는 다시 안내하되, 같은 표지는 반복하지 않는다(재조회·GPS 흔들림 반복 방지)
        assertNull(t.onLocation(37.5000, 127.0, 0f, emptyList(), 6000L))
        assertNotNull(t.onLocation(37.5000, 127.0, 0f, listOf(cross), 7000L))
        assertNull(t.onLocation(37.5000, 127.0, 0f, listOf(cross), 8000L))
        // 표지에서 600m 넘게 멀어졌다가 같은 종류 쿨다운(60초)이 지나 다시 오면 다시 안내한다
        assertNull(t.onLocation(37.4940, 127.0, 0f, emptyList(), 9000L))
        assertNotNull(t.onLocation(37.5000, 127.0, 0f, listOf(cross), 7000L + RoadSignAlertPolicy.KIND_COOLDOWN_MS))
    }

    @Test
    fun `어린이보호구역 내장 DB 표지는 HUD 에 띄우되 기존 보호구역 음성과 겹치지 않는다`() {
        val t = RoadSignAlertPolicy.Tracker()
        val zone = RoadSignFeature("school_zone:1", RoadSignKind.SCHOOL_ZONE, 37.5008, 127.0, "효제초등학교")
        // 기본(speakSchoolZones=false)에서는 음성 안내를 내지 않는다
        assertNull(t.onLocation(37.5000, 127.0, 0f, listOf(zone), 1000L))
        // HUD 용 전방 표지에는 포함된다
        val near = t.nearestAhead(37.5000, 127.0, 0f, listOf(zone))
        assertNotNull(near)
        assertEquals(RoadSignKind.SCHOOL_ZONE, near!!.first.kind)
        // 다른 OSM 표지와 합쳐도 가장 가까운 전방 표지를 고른다
        val cross = RoadSignFeature("n1", RoadSignKind.PEDESTRIAN, 37.5015, 127.0) // 167m
        val best = t.nearestAhead(37.5000, 127.0, 0f, listOf(cross, zone))
        assertEquals(RoadSignKind.SCHOOL_ZONE, best!!.first.kind)
        // 명시하면 어린이보호구역도 음성으로 안내할 수 있다
        assertNotNull(t.onLocation(37.5000, 127.0, 0f, listOf(zone), 2000L, speakSchoolZones = true))
    }
}
