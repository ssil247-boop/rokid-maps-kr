package com.rokid.hud.phone

import com.rokid.hud.shared.protocol.SummaryPoint
import com.rokid.hud.shared.protocol.Waypoint
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * v2.25: **내비안내 테스트(가상 주행/주행 체험)** 재생기 — 실제 GPS 이동 없이도 실제와 똑같은 흐름을
 * 25초 안에 체험한다.
 *
 * 사용자 요청(2026-12-17): *"내비안내 테스트 버튼을 만들어서 실사용전 체험하게 만들어져"* ·
 * *"차량/대중교통/도보 모두 가상실행 가능하게"*
 *
 * 안드로이드에 의존하지 않는 **순수 시퀀스/엔진**이라 JVM 단위 테스트에서 그대로 검증한다
 * (`NavigationDemoTest`). 서비스([HudStreamingService])가 250ms 마다 [frameAt] 을 불러 안경 State/Step
 * 메시지·폰 화면·음성을 갱신한다.
 *
 * 공통 규칙
 *  - 0초: `"길안내를 시작합니다."` ([GuidanceVoice.START_TEXT])
 *  - 도착: `"목적지에 도착하였습니다."` ([GuidanceVoice.ARRIVAL_TEXT]) → **4초 뒤**
 *    `"안내를 종료합니다."`([GuidanceVoice.ARRIVAL_END_TEXT]) 와 함께 자동 종료([finishMs])
 *  - 구간([DemoSegment])이 바뀔 때 그 구간의 [DemoSegment.voice] 를 **한 번만** 읽는다
 *  - 거리·속도는 구간 안에서 선형으로 이어져 HUD·지도가 끊기지 않는다
 *
 * 모드별 시나리오
 *  - **차량**: 우회전 접근 `450m → 300m → 120m → 40m`(150m 안이면 안경 교차로 집중 지도가 자동 전환)
 *    → 어린이보호구역(30km/h) + 전방 단속카메라 + 일시적 38km/h 과속 경고음(`삐-비-빅!`) → 도착
 *  - **대중교통**: 정류장까지 도보 → 72번 버스 승차 → 하차까지 5·4·3·2·1정거장 카운트다운 →
 *    하차 후 목적지까지 도보 → 도착
 *  - **도보**: 도보 확대 지도 + 1m 단위 거리 안내(`직진 130미터 후 스타벅스 앞에서 우회전입니다` →
 *    `45미터 앞 우회전입니다` → `지금 우회전하세요`) → 도착
 */
enum class DemoChime {
    /** 경고음 없음 */ NONE,
    /** 과속 카메라 + 과속 — 티맵식 상승 3연음 `삐-비-빅!` */
    OVERSPEED_WARNING,
    /** 일반 과속 주의 — 2음 `띠-링!` */
    OVERSPEED_NOTICE
}

/** 가상 주행 한 구간 — 시간 ranges + 시작/끝 값(선형 보간). */
data class DemoSegment(
    val key: String,
    val startMs: Int,
    val endMs: Int,
    val instruction: String,
    val maneuver: String,
    val distStartM: Double,
    val distEndM: Double,
    val speedStartKmh: Float,
    val speedEndKmh: Float,
    val speedLimitKmh: Int = -1,
    val cameraDistStartM: Int = -1,
    val cameraDistEndM: Int = -1,
    val cameraLimitKmh: Int = -1,
    val inSchoolZone: Boolean = false,
    val schoolZoneDistStartM: Int = -1,
    val schoolZoneDistEndM: Int = -1,
    val schoolZoneName: String = "",
    val transitStopInfo: String = "",
    /** 이 구간에 들어설 때 한 번 읽는 문장(없으면 null) */
    val voice: String? = null,
    /** 이 구간에 들어설 때 울리는 경고음 */
    val chime: DemoChime = DemoChime.NONE,
    /** 도착 구간인가 */
    val arrived: Boolean = false
) {
    /** 구간 안 진행률 0.0~1.0 (시각이 구간 밖이면 0 또는 1). */
    fun progress(elapsedMs: Int): Float {
        val span = (endMs - startMs).coerceAtLeast(1)
        return ((elapsedMs - startMs).toFloat() / span).coerceIn(0f, 1f)
    }

    fun distAt(elapsedMs: Int): Double = lerp(distStartM, distEndM, progress(elapsedMs))

    fun speedAt(elapsedMs: Int): Float {
        val t = progress(elapsedMs)
        return speedStartKmh + (speedEndKmh - speedStartKmh) * t
    }

    fun cameraDistAt(elapsedMs: Int): Int = lerpInt(cameraDistStartM, cameraDistEndM, progress(elapsedMs))

    fun schoolZoneDistAt(elapsedMs: Int): Int =
        lerpInt(schoolZoneDistStartM, schoolZoneDistEndM, progress(elapsedMs))

    private fun lerp(a: Double, b: Double, t: Float): Double = a + (b - a) * t

    private fun lerpInt(a: Int, b: Int, t: Float): Int {
        if (a < 0 || b < 0) {
            // -1 은 "없음" — 구간 끝에서만 사라진다(중간에 -1 로 깜빡이지 않게).
            return if (t >= 1f) b else a
        }
        return (a + (b - a) * t).roundToInt()
    }
}

/** 어느 시각의 가상 주행 상태 한 장면. */
data class DemoFrame(
    val elapsedMs: Int,
    val mode: TravelMode,
    val segmentKey: String,
    val speedKmh: Float,
    val speedLimitKmh: Int,
    val instruction: String,
    val maneuver: String,
    val distToNextStep: Double,
    val cameraDistM: Int,
    val cameraLimitKmh: Int,
    val inSchoolZone: Boolean,
    val schoolZoneDistM: Int,
    val schoolZoneName: String,
    val transitStopInfo: String,
    val arrived: Boolean,
    /** 도착 4초 뒤 — 재생이 끝나 자동 종료해야 한다. */
    val finished: Boolean
) {
    /** 폰·안경 과속 판정과 같은 식(제한속도 + 허용). */
    fun overSpeed(toleranceKmh: Int = 3): Boolean =
        speedLimitKmh > 0 && speedKmh > speedLimitKmh + toleranceKmh
}

class NavigationDemoPlayer(
    val mode: TravelMode,
    /** 지도 시작 좌표(현재 위치). 실내처럼 위치가 없으면 기본 인천 좌표를 쓴다. */
    baseLat: Double = DEFAULT_BASE_LAT,
    baseLng: Double = DEFAULT_BASE_LNG
) {

    companion object {
        /** 도착 후 자동 종료까지 기다리는 시간(ms) — 실제 안내(v2.24)와 같은 4초. */
        const val ARRIVAL_HOLD_MS = 4_000
        /** 체험 전체 길이(ms) — 약 22~25초. */
        const val MIN_TOTAL_MS = 20_000
        /** 위치를 못 잡았을 때 쓰는 기본 좌표(인천시청 앞). */
        const val DEFAULT_BASE_LAT = 37.4563
        const val DEFAULT_BASE_LNG = 126.7052
        /** 안내 교차로(우회전) 지점까지 거리(m) — 차량 시나리오 시작값. */
        const val TURN_DISTANCE_M = 450.0
        private const val METERS_PER_DEG_LAT = 111_320.0
    }

    /** 위치를 한 번도 못 잡았으면(0, 0) 기본 인천 좌표로 대체한다. */
    val baseLat: Double = if (baseLat == 0.0 && baseLng == 0.0) DEFAULT_BASE_LAT else baseLat
    val baseLng: Double = if (baseLat == 0.0 && baseLng == 0.0) DEFAULT_BASE_LNG else baseLng

    /** 이번 모드의 전체 시나리오 — 시간 순서대로 촘촘히 이어진다. */
    val segments: List<DemoSegment> = when (mode) {
        TravelMode.DRIVING -> drivingSegments()
        TravelMode.TRANSIT -> transitSegments()
        TravelMode.WALKING -> walkingSegments()
    }

    /** 목적지 도착 시각(ms). */
    val arriveMs: Int = segments.firstOrNull { it.arrived }?.startMs
        ?: segments.last().endMs

    /** 자동 종료 시각(ms) = 도착 + 4초. */
    val finishMs: Int = arriveMs + ARRIVAL_HOLD_MS

    /** 시각 → 구간 번호. 구간 사이 빈틈이 없으므로 항상 0..size-1. */
    fun segmentIndexAt(elapsedMs: Int): Int {
        if (elapsedMs <= segments.first().startMs) return 0
        for (i in segments.indices) {
            if (elapsedMs < segments[i].endMs) return i
        }
        return segments.size - 1
    }

    fun segmentAt(elapsedMs: Int): DemoSegment = segments[segmentIndexAt(elapsedMs)]

    /** 그 시각의 화면·음성 상태. 재생이 끝난 뒤에는 마지막(도착) 상태를 유지한다. */
    fun frameAt(elapsedMs: Int): DemoFrame {
        val t = elapsedMs.coerceAtLeast(0)
        val index = segmentIndexAt(t)
        val seg = segments[index]
        val inSeg = t.coerceAtMost(seg.endMs - 1)
        val finished = t >= finishMs
        val arrivedNow = seg.arrived || finished
        return DemoFrame(
            elapsedMs = t,
            mode = mode,
            segmentKey = seg.key,
            speedKmh = if (finished) 0f else seg.speedAt(inSeg),
            speedLimitKmh = seg.speedLimitKmh,
            instruction = seg.instruction,
            maneuver = seg.maneuver,
            distToNextStep = if (seg.arrived) 0.0 else seg.distAt(inSeg),
            cameraDistM = if (seg.arrived) -1 else seg.cameraDistAt(inSeg),
            cameraLimitKmh = seg.cameraLimitKmh,
            inSchoolZone = seg.inSchoolZone && !finished,
            schoolZoneDistM = if (finished) -1 else seg.schoolZoneDistAt(inSeg),
            schoolZoneName = seg.schoolZoneName,
            transitStopInfo = if (finished) "" else seg.transitStopInfo,
            arrived = arrivedNow,
            finished = finished
        )
    }

    /** 안경·폰에 보낼 다음 안내 스텝(회전 지점 좌표 포함). */
    fun stepFor(elapsedMs: Int): NavigationStep {
        val seg = segmentAt(elapsedMs)
        val turn = turnPoint()
        return NavigationStep(
            instruction = seg.instruction,
            maneuver = seg.maneuver,
            distance = if (seg.arrived) 0.0 else seg.distAt(elapsedMs.coerceAtMost(seg.endMs - 1)),
            duration = 0.0,
            locationLat = turn.latitude,
            locationLng = turn.longitude,
            transitType = if (mode == TravelMode.TRANSIT) "bus" else "",
            transitLine = if (mode == TravelMode.TRANSIT) "72" else "",
            boardStop = if (mode == TravelMode.TRANSIT) "시청앞" else "",
            alightStop = if (mode == TravelMode.TRANSIT) "남동구청" else "",
            stopCount = transitStopCountAt(elapsedMs),
            landmark = if (mode == TravelMode.DRIVING) "만수사거리" else ""
        )
    }

    /** 대중교통 하차까지 남은 정거장(모르면 0). */
    fun transitStopCountAt(elapsedMs: Int): Int {
        val info = segmentAt(elapsedMs).transitStopInfo
        val m = Regex("하차까지 (\\d+)정거장").find(info) ?: return 0
        return m.groupValues[1].toIntOrNull() ?: 0
    }

    /** 안내 교차로(또는 도보 회전) 지점 좌표 — 안경 교차로 집중 지도 중심. */
    fun turnPoint(): Waypoint = when (mode) {
        TravelMode.DRIVING -> offset(baseLat, baseLng, northM = TURN_DISTANCE_M, eastM = 0.0)
        TravelMode.TRANSIT -> offset(baseLat, baseLng, northM = 120.0, eastM = 0.0)
        TravelMode.WALKING -> offset(baseLat, baseLng, northM = 240.0, eastM = 0.0)
    }

    /** 안경에 보낼 가상 경로선 — 실제 주행과 같은 두께의 경로선을 그린다. */
    fun routeResult(): RouteResult = when (mode) {
        TravelMode.DRIVING -> RouteResult(
            waypoints = listOf(
                Waypoint(baseLat, baseLng),
                offset(baseLat, baseLng, 150.0, 0.0),
                offset(baseLat, baseLng, 300.0, 0.0),
                offset(baseLat, baseLng, 450.0, 0.0),
                offset(baseLat, baseLng, 450.0, 120.0),
                offset(baseLat, baseLng, 450.0, 250.0),
                offset(baseLat, baseLng, 570.0, 250.0)
            ),
            steps = listOf(stepFor(0)),
            totalDistance = 760.0,
            totalDuration = 110.0,
            mode = TravelMode.DRIVING.key,
            summaryPoints = listOf(
                SummaryPoint("depart", "출발지", "가상 주행 테스트", 0.0),
                SummaryPoint("turn", "만수사거리", "우회전 · 어린이보호구역", TURN_DISTANCE_M),
                SummaryPoint("arrive", "목적지", "가상 도착 지점", 760.0)
            )
        )
        TravelMode.TRANSIT -> RouteResult(
            waypoints = listOf(
                Waypoint(baseLat, baseLng),
                offset(baseLat, baseLng, 120.0, 0.0),
                offset(baseLat, baseLng, 700.0, 0.0),
                offset(baseLat, baseLng, 1350.0, 0.0),
                offset(baseLat, baseLng, 1350.0, 150.0)
            ),
            steps = listOf(stepFor(0)),
            totalDistance = 1_500.0,
            totalDuration = 840.0,
            mode = TravelMode.TRANSIT.key,
            fareWon = 1_500,
            summaryPoints = listOf(
                SummaryPoint("depart", "출발지", "가상 대중교통 테스트", 0.0),
                SummaryPoint("ride", "시청앞", "72번 버스 승차 · 5정거장", 120.0),
                SummaryPoint("transfer", "남동구청", "하차 후 도보 150m", 1_350.0),
                SummaryPoint("arrive", "목적지", "가상 도착 지점", 1_500.0)
            )
        )
        TravelMode.WALKING -> RouteResult(
            waypoints = listOf(
                Waypoint(baseLat, baseLng),
                offset(baseLat, baseLng, 120.0, 0.0),
                offset(baseLat, baseLng, 240.0, 0.0),
                offset(baseLat, baseLng, 240.0, 130.0),
                offset(baseLat, baseLng, 330.0, 130.0)
            ),
            steps = listOf(stepFor(0)),
            totalDistance = 370.0,
            totalDuration = 300.0,
            mode = TravelMode.WALKING.key,
            summaryPoints = listOf(
                SummaryPoint("depart", "출발지", "가상 도보 테스트", 0.0),
                SummaryPoint("turn", "스타벅스 앞", "우회전", 240.0),
                SummaryPoint("arrive", "목적지", "가상 도착 지점", 370.0)
            )
        )
    }

    // ── 모드별 시나리오 ───────────────────────────────────────────────────

    /** 차량 — 우회전 접근 → 어린이보호구역·단속카메라·과속 → 도착. */
    private fun drivingSegments(): List<DemoSegment> {
        val turnInstruction = "우회전 — 만수사거리"
        return listOf(
            DemoSegment(
                key = "start", startMs = 0, endMs = 3_000,
                instruction = "직진 — 만수사거리 방면", maneuver = "straight",
                distStartM = 470.0, distEndM = TURN_DISTANCE_M,
                speedStartKmh = 38f, speedEndKmh = 45f, speedLimitKmh = 50,
                voice = GuidanceVoice.START_TEXT
            ),
            DemoSegment(
                key = "turn_500", startMs = 3_000, endMs = 6_000,
                instruction = turnInstruction, maneuver = "right",
                distStartM = 450.0, distEndM = 300.0,
                speedStartKmh = 45f, speedEndKmh = 45f, speedLimitKmh = 50,
                cameraDistStartM = 480, cameraDistEndM = 470, cameraLimitKmh = 50,
                voice = StepVoiceRules.announcement(
                    StepVoiceRules.Band.NEAR_500, turnInstruction, "right",
                    landmark = "만수사거리", distM = 450.0
                )
            ),
            DemoSegment(
                key = "turn_300", startMs = 6_000, endMs = 8_500,
                instruction = turnInstruction, maneuver = "right",
                distStartM = 300.0, distEndM = 120.0,
                speedStartKmh = 45f, speedEndKmh = 35f, speedLimitKmh = 50,
                cameraDistStartM = 300, cameraDistEndM = 260, cameraLimitKmh = 50,
                voice = StepVoiceRules.announcement(
                    StepVoiceRules.Band.NEAR_300, turnInstruction, "right",
                    landmark = "만수사거리", distM = 300.0
                )
            ),
            DemoSegment(
                key = "turn_100", startMs = 8_500, endMs = 11_000,
                instruction = turnInstruction, maneuver = "right",
                distStartM = 120.0, distEndM = 40.0,
                speedStartKmh = 35f, speedEndKmh = 25f, speedLimitKmh = 50,
                cameraDistStartM = 200, cameraDistEndM = 160, cameraLimitKmh = 50,
                voice = StepVoiceRules.announcement(
                    StepVoiceRules.Band.NEAR_100, turnInstruction, "right",
                    landmark = "만수사거리", distM = 120.0
                )
            ),
            DemoSegment(
                key = "turn_now", startMs = 11_000, endMs = 13_000,
                instruction = turnInstruction, maneuver = "right",
                distStartM = 40.0, distEndM = 0.0,
                speedStartKmh = 25f, speedEndKmh = 25f, speedLimitKmh = 50,
                cameraDistStartM = 150, cameraDistEndM = 140, cameraLimitKmh = 50,
                voice = StepVoiceRules.announcement(
                    StepVoiceRules.Band.IMMINENT, turnInstruction, "right",
                    landmark = "만수사거리", distM = 40.0
                )
            ),
            DemoSegment(
                key = "zone_ahead", startMs = 13_000, endMs = 16_000,
                instruction = "직진 — 어린이보호구역", maneuver = "straight",
                distStartM = 80.0, distEndM = 40.0,
                speedStartKmh = 25f, speedEndKmh = 30f, speedLimitKmh = 30,
                cameraDistStartM = 140, cameraDistEndM = 120, cameraLimitKmh = 30,
                schoolZoneDistStartM = 60, schoolZoneDistEndM = 0,
                schoolZoneName = "효제초등학교",
                voice = "60미터 앞 어린이보호구역, 서행하세요."
            ),
            DemoSegment(
                key = "zone_inside", startMs = 16_000, endMs = 19_000,
                instruction = "직진 — 어린이보호구역 안", maneuver = "straight",
                distStartM = 40.0, distEndM = 30.0,
                speedStartKmh = 30f, speedEndKmh = 38f, speedLimitKmh = 30,
                cameraDistStartM = 120, cameraDistEndM = 70, cameraLimitKmh = 30,
                inSchoolZone = true, schoolZoneDistStartM = 0, schoolZoneDistEndM = 0,
                schoolZoneName = "효제초등학교",
                voice = "어린이보호구역입니다. 시속 30킬로미터 이하로 서행하세요."
            ),
            DemoSegment(
                key = "overspeed", startMs = 19_000, endMs = 21_000,
                instruction = "직진 — 전방 단속카메라", maneuver = "straight",
                distStartM = 30.0, distEndM = 10.0,
                speedStartKmh = 38f, speedEndKmh = 38f, speedLimitKmh = 30,
                cameraDistStartM = 70, cameraDistEndM = 10, cameraLimitKmh = 30,
                inSchoolZone = true, schoolZoneDistStartM = 0, schoolZoneDistEndM = 0,
                schoolZoneName = "효제초등학교",
                voice = "전방 50미터 과속 단속 카메라가 있습니다. 제한속도 30킬로미터입니다.",
                chime = DemoChime.OVERSPEED_WARNING
            ),
            DemoSegment(
                key = "arrive", startMs = 21_000, endMs = 25_000,
                instruction = "목적지 도착", maneuver = "arrive",
                distStartM = 0.0, distEndM = 0.0,
                speedStartKmh = 38f, speedEndKmh = 0f, speedLimitKmh = 30,
                voice = GuidanceVoice.ARRIVAL_TEXT,
                arrived = true
            )
        )
    }

    /** 대중교통 — 정류장까지 도보 → 버스 승차·정거장 카운트다운 → 하차 후 도보 → 도착. */
    private fun transitSegments(): List<DemoSegment> {
        return listOf(
            DemoSegment(
                key = "walk_to_stop", startMs = 0, endMs = 4_000,
                instruction = "직진 — 시청앞 정류장", maneuver = "straight",
                distStartM = 120.0, distEndM = 40.0,
                speedStartKmh = 4.5f, speedEndKmh = 4.5f,
                voice = GuidanceVoice.START_TEXT
            ),
            DemoSegment(
                key = "walk_stop_near", startMs = 4_000, endMs = 7_000,
                instruction = "직진 — 시청앞 정류장", maneuver = "straight",
                distStartM = 40.0, distEndM = 0.0,
                speedStartKmh = 4.5f, speedEndKmh = 2.0f,
                voice = "버스 정류장까지 40미터 남았습니다. 직진하세요."
            ),
            DemoSegment(
                key = "board", startMs = 7_000, endMs = 9_000,
                instruction = "72번 버스 승차 — 시청앞", maneuver = "depart",
                distStartM = 0.0, distEndM = 0.0,
                speedStartKmh = 2.0f, speedEndKmh = 15f,
                transitStopInfo = "72번 버스 승차 · 하차까지 5정거장",
                voice = "72번 버스에 탑승하세요. 하차까지 5정거장입니다."
            ),
            DemoSegment(
                key = "ride_4", startMs = 9_000, endMs = 11_000,
                instruction = "72번 버스 이동 중", maneuver = "straight",
                distStartM = 0.0, distEndM = 0.0,
                speedStartKmh = 15f, speedEndKmh = 30f,
                transitStopInfo = "이번 정류장: 남동구청 · 하차까지 4정거장",
                voice = "하차까지 4정거장 남았습니다."
            ),
            DemoSegment(
                key = "ride_3", startMs = 11_000, endMs = 13_000,
                instruction = "72번 버스 이동 중", maneuver = "straight",
                distStartM = 0.0, distEndM = 0.0,
                speedStartKmh = 30f, speedEndKmh = 30f,
                transitStopInfo = "이번 정류장: 만수동 · 하차까지 3정거장",
                voice = "하차까지 3정거장 남았습니다."
            ),
            DemoSegment(
                key = "ride_2", startMs = 13_000, endMs = 15_000,
                instruction = "72번 버스 이동 중", maneuver = "straight",
                distStartM = 0.0, distEndM = 0.0,
                speedStartKmh = 30f, speedEndKmh = 25f,
                transitStopInfo = "이번 정류장: 인천대공원입구 · 하차까지 2정거장",
                voice = "하차까지 2정거장 남았습니다."
            ),
            DemoSegment(
                key = "ride_1", startMs = 15_000, endMs = 17_000,
                instruction = "72번 버스 이동 중", maneuver = "straight",
                distStartM = 0.0, distEndM = 0.0,
                speedStartKmh = 25f, speedEndKmh = 5f,
                transitStopInfo = "이번 정류장: 송내역 · 하차까지 1정거장",
                voice = "하차까지 1정거장입니다. 다음 정류장에서 내리세요."
            ),
            DemoSegment(
                key = "walk_after_ride", startMs = 17_000, endMs = 20_000,
                instruction = "직진 — 목적지까지", maneuver = "straight",
                distStartM = 150.0, distEndM = 60.0,
                speedStartKmh = 5.0f, speedEndKmh = 4.5f,
                voice = "내렸습니다. 목적지까지 도보 150미터입니다."
            ),
            DemoSegment(
                key = "arrive", startMs = 20_000, endMs = 24_000,
                instruction = "목적지 도착", maneuver = "arrive",
                distStartM = 0.0, distEndM = 0.0,
                speedStartKmh = 4.5f, speedEndKmh = 0f,
                voice = GuidanceVoice.ARRIVAL_TEXT,
                arrived = true
            )
        )
    }

    /** 도보 — 확대 지도 + 1m 단위 도보 음성 → 도착. */
    private fun walkingSegments(): List<DemoSegment> {
        val turnInstruction = "우회전 — 스타벅스"
        return listOf(
            DemoSegment(
                key = "start", startMs = 0, endMs = 3_000,
                instruction = "직진 — 인천시청 방면", maneuver = "straight",
                distStartM = 240.0, distEndM = 220.0,
                speedStartKmh = 4.5f, speedEndKmh = 4.5f,
                voice = GuidanceVoice.START_TEXT
            ),
            DemoSegment(
                key = "walk_far", startMs = 3_000, endMs = 6_000,
                instruction = turnInstruction, maneuver = "right",
                distStartM = 220.0, distEndM = 120.0,
                speedStartKmh = 4.5f, speedEndKmh = 4.5f,
                voice = WalkVoiceRules.farText("right", 120.0, landmark = "스타벅스")
            ),
            DemoSegment(
                key = "walk_near", startMs = 6_000, endMs = 9_000,
                instruction = turnInstruction, maneuver = "right",
                distStartM = 120.0, distEndM = 45.0,
                speedStartKmh = 4.5f, speedEndKmh = 4.5f,
                voice = WalkVoiceRules.nearText("right", 45.0)
            ),
            DemoSegment(
                key = "walk_now", startMs = 9_000, endMs = 11_000,
                instruction = turnInstruction, maneuver = "right",
                distStartM = 45.0, distEndM = 12.0,
                speedStartKmh = 4.5f, speedEndKmh = 4.5f,
                voice = WalkVoiceRules.nowText("right")
            ),
            DemoSegment(
                key = "walk_straight", startMs = 11_000, endMs = 15_000,
                instruction = "직진 — 목적지까지", maneuver = "straight",
                distStartM = 130.0, distEndM = 70.0,
                speedStartKmh = 4.5f, speedEndKmh = 4.5f,
                voice = WalkVoiceRules.straightText(70.0, first = false)
            ),
            DemoSegment(
                key = "walk_arrive_near", startMs = 15_000, endMs = 18_000,
                instruction = "직진 — 목적지까지", maneuver = "straight",
                distStartM = 70.0, distEndM = 35.0,
                speedStartKmh = 4.5f, speedEndKmh = 4.5f,
                voice = WalkVoiceRules.arriveText(40.0)
            ),
            DemoSegment(
                key = "arrive", startMs = 18_000, endMs = 22_000,
                instruction = "목적지 도착", maneuver = "arrive",
                distStartM = 0.0, distEndM = 0.0,
                speedStartKmh = 4.5f, speedEndKmh = 0f,
                voice = GuidanceVoice.ARRIVAL_TEXT,
                arrived = true
            )
        )
    }

    /**
     * 그 시각의 차량·도보 위치(경로선 위) — 안경 지도 화살표가 실제로 움직이는 것처럼 보이게 한다.
     * 경로선을 따라 전체 시간에 비례해 이동한다(도착 뒤에는 마지막 점).
     */
    fun positionAt(elapsedMs: Int): Waypoint {
        val points = routeResult().waypoints
        if (points.size < 2) return points.firstOrNull() ?: Waypoint(baseLat, baseLng)
        val fraction = (elapsedMs.toFloat() / finishMs.coerceAtLeast(1)).coerceIn(0f, 1f)
        val legs = ArrayList<Double>(points.size - 1)
        var total = 0.0
        for (i in 0 until points.size - 1) {
            val d = distanceM(points[i].latitude, points[i].longitude, points[i + 1].latitude, points[i + 1].longitude)
            legs.add(d)
            total += d
        }
        if (total <= 0.0) return points.first()
        var remain = total * fraction
        for (i in legs.indices) {
            if (remain <= legs[i] || i == legs.size - 1) {
                val t = (remain / legs[i].coerceAtLeast(0.001)).coerceIn(0.0, 1.0)
                return Waypoint(
                    points[i].latitude + (points[i + 1].latitude - points[i].latitude) * t,
                    points[i].longitude + (points[i + 1].longitude - points[i].longitude) * t
                )
            }
            remain -= legs[i]
        }
        return points.last()
    }

    /** 두 좌표 사이 거리(m) — 위경도 근사. */
    fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = (lat2 - lat1) * METERS_PER_DEG_LAT
        val dLng = (lng2 - lng1) * METERS_PER_DEG_LAT * cos(Math.toRadians((lat1 + lat2) / 2.0))
        return kotlin.math.sqrt(dLat * dLat + dLng * dLng)
    }

    /** 시작 좌표에서 북쪽/동쪽으로 오프셋한 좌표(위경도). */
    private fun offset(lat: Double, lng: Double, northM: Double, eastM: Double): Waypoint {
        val dLat = northM / METERS_PER_DEG_LAT
        val dLng = eastM / (METERS_PER_DEG_LAT * cos(Math.toRadians(lat)))
        return Waypoint(lat + dLat, lng + dLng)
    }
}
