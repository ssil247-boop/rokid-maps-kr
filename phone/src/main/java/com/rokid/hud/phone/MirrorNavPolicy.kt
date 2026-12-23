package com.rokid.hud.phone

import java.util.Locale

/**
 * v5.4: **순정 내비 알림 연동 정책** — 안드로이드에 의존하지 않는 순수 Kotlin 규칙.
 *
 * 1. **소리 중복 0건** — 연동 모드 ON 이면 자체 TTS·경고음 자동 음소거([muteSelfVoiceInMirrorMode]).
 * 2. **단속/제한속도 우선순위** — 순정 알림에 단속/제한속도가 있으면 1순위([topChip]),
 *    없을 때만 경찰청 31,073곳 단속카메라 DB + 로컬 `공사중`/`보호구역`/`음성 제보` DB로 보완.
 * 3. **회전 300m 이내 보조 차선 힌트** — 카카오 보조 조회 결과([MirrorLaneHintResult])가 있으면 4칸
 *    (`↑ ↑ ↱ ↱` + `우회전 3·4차선 (보조 참고)`), 없으면 안전한 단순 방향 힌트(`우회전 → 우측 차선`)로 폴백.
 *    직진 중이거나 300m 밖이거나 설정 OFF 면 빈 값 → 안경 가운데 60% 완전 비움.
 */
object MirrorNavPolicy {

    /**
     * v6.6: 알림이 끊긴 뒤에도 연동 HUD 를 유지하는 **안전 상한(6시간)**.
     *
     * - v6.5 의 90초 stale 해제는 정차·신호 대기 중 순정 앱이 알림을 새로 올리지 않으면
     *   `폰 대기 중`으로 되돌아가는 원인이었다(네이버 대중교통 1회 동작 후 해제).
     * - 이제 연동 상태는 `onNotificationRemoved` 가 같은 패키지의 **진행 중 내비 알림이 더 없다**고
     *   확인하거나 사용자가 `순정 내비 연동 OFF` 를 누를 때까지 유지한다. 6시간은 기기 꺼짐·앱 종료
     *   같은 비정상 종료에 대한 방어 상한일 뿐이다.
     */
    const val MIRROR_STALE_MS = 6L * 60L * 60L * 1000L // 21_600_000L — 6시간 안전 상한

    /** v6.6: 90초 stale 해제가 사라졌는지 확인하는 옛 상수 이름(참고용). */
    const val LEGACY_MIRROR_STALE_MS = 90_000L

    /** 보조 차선 힌트를 띄우는 최대 회전 거리(m). */
    const val LANE_HINT_RANGE_M = 300

    /** 보조 차선 초단순 4칸 수. */
    const val MIRROR_LANE_CELLS = 4

    /** 카카오 길찾기 응답에 차선 수 필드가 없을 때 쓰는 안전한 기본 차선 수(보조 참고). */
    const val DEFAULT_LANE_COUNT = 4

    /** 연동 모드 ON 일 때 자체 TTS·경고음을 음소거하는가 — 소리 중복 0건 보장. */
    fun muteSelfVoiceInMirrorMode(mirrorModeOn: Boolean): Boolean = mirrorModeOn

    /**
     * v5.5: **오디오 완전 양보** — 순정 내비 알림 연동 ON 인 동안 Balni 내비는
     * `MODE_IN_COMMUNICATION`·`requestAudioFocus` 를 어디에서도 잡지 않고, 이미 잡혀 있던 것은
     * 연동 ON 전환 즉시 해제한다([BluetoothAudioRouter], [VoiceNavigator], [VoiceFieldReporter],
     * [SpeedAlertChime]). → 진짜 순정 내비 음성·과속 경고음이 안경 블루투스/폰 스피커로 100% 깨끗하게 출력.
     */
    fun shouldReleaseAudioForMirror(mirrorOn: Boolean): Boolean = mirrorOn

    /** v5.5: `길안내 시작` 을 눌렀을 때 순정 내비로 원스톱 자동 연동할지 — 연동 ON + 목적지 있음. */
    fun shouldHandOffToNative(mirrorOn: Boolean, hasDestination: Boolean): Boolean = mirrorOn && hasDestination

    /** v5.5: 연동 ON 스위치를 켠 직후 목적지가 이미 있으면 지금 넘길지 물어본다. */
    fun shouldAskRelayOnEnable(mirrorOnJustEnabled: Boolean, hasDestination: Boolean): Boolean =
        mirrorOnJustEnabled && hasDestination

    /** v5.5: 원스톱 자동 연동 3단계(화면·문서·테스트용). */
    val ONE_STOP_STEPS: List<String> = listOf(
        "ROKID 연결 자동 시작",
        "오디오 완전 양보 (MODE_NORMAL + abandonAudioFocus)",
        "공식 딥링크로 순정 내비 실행"
    )

    /** 받침이 있는지 — 조사 `로/으로`, `이/가`, `을/를` 선택용. */
    private fun hasBatchim(word: String): Boolean {
        val c = word.trim().lastOrNull() ?: return false
        return c in '가'..'힣' && ((c.code - 0xAC00) % 28) != 0
    }

    /** `티맵으로` · `네이버지도로` */
    fun appNameWithRo(app: PreferredMirrorApp): String =
        app.labelKo + if (hasBatchim(app.labelKo)) "으로" else "로"

    /** `티맵이` · `네이버지도가` */
    fun appNameWithIga(app: PreferredMirrorApp): String =
        app.labelKo + if (hasBatchim(app.labelKo)) "이" else "가"

    /** `티맵을` · `네이버지도를` */
    fun appNameWithObject(app: PreferredMirrorApp): String =
        app.labelKo + if (hasBatchim(app.labelKo)) "을" else "를"

    /** v5.5: 원스톱으로 목적지를 넘겼을 때 안내 문구. */
    fun oneStopToast(app: PreferredMirrorApp, destName: String): String {
        val name = destName.trim().ifEmpty { "목적지" }
        return "${appNameWithRo(app)} '$name' 길안내를 전달했습니다"
    }

    /** v5.5: 순정 내비 앱이 설치되어 있지 않을 때 안내 문구. */
    fun notInstalledMessage(app: PreferredMirrorApp): String =
        "${appNameWithIga(app)} 설치되어 있지 않습니다 — 플레이 스토어에서 설치한 뒤 다시 시도해 주세요"

    /** v5.5: 연동 ON 스위치를 켜자마자 목적지가 있을 때 띄우는 안내. */
    fun relayPromptMessage(app: PreferredMirrorApp, destName: String): String {
        val name = destName.trim().ifEmpty { "선택한 목적지" }
        return "이미 고른 목적지 '$name' ${appNameWithIga(app)} 있습니다.\n지금 ${appNameWithRo(app)} 길안내를 넘길까요?"
    }

    /** 마지막 순정 알림 시각이 아직 유효한가 — v6.6: 기본 상한 6시간(정차 중에는 절대 해제되지 않는다). */
    fun isFresh(notifiedAtMs: Long, nowMs: Long, ttlMs: Long = MIRROR_STALE_MS): Boolean =
        notifiedAtMs > 0L && nowMs >= notifiedAtMs && nowMs - notifiedAtMs <= ttlMs

    /**
     * v6.6.1: 파싱 실패한 순정 내비 패키지 알림이 기존 내비 상태·진단을 덮어쓰지 않아야 하는가.
     * - 진행 중이 아니면(`isOngoing=false`) 광고·일반 알림으로 보고 무시.
     * - 유효한 진행 중 내비 알림이 이미 떠 있으면 기존 진단 줄을 유지.
     * - 진행 중이고 유효한 내비 알림이 없을 때만 FAIL 진단을 기록한다(false).
     */
    fun shouldIgnoreNonNav(ongoing: Boolean, hasValidActiveNav: Boolean): Boolean = !ongoing || hasValidActiveNav

    /** v6.6.1: 파싱 실패 진단을 기록해도 되는가(= 진행 중 + 유효한 내비 알림 없음). */
    fun shouldRecordFailDiagnostic(ongoing: Boolean, hasValidActiveNav: Boolean): Boolean =
        !shouldIgnoreNonNav(ongoing, hasValidActiveNav)

    /** 앱 공통 maneuver 키를 연동 HUD 용으로 정규화한다. */
    fun normalizeManeuver(maneuver: String?): String {
        val m = maneuver?.trim()?.lowercase(Locale.ROOT)?.replace('-', '_')?.replace(' ', '_') ?: return ""
        return when {
            m.isEmpty() -> ""
            m.contains("uturn") || m.contains("u_turn") -> "uturn"
            m.contains("left") -> "left"
            m.contains("right") -> "right"
            m.contains("highway") || m.contains("ramp") -> "highway_enter"
            m.contains("ic_exit") || m == "exit" -> "ic_exit"
            m.contains("roundabout") || m.contains("rotary") -> "roundabout"
            m.contains("fork") -> "fork"
            m.contains("straight") || m.contains("continue") -> "straight"
            else -> m
        }
    }

    /** 회전 방향(좌회전·우회전·유턴 계열)인가 — 보조 차선 힌트 대상. */
    fun isTurnForLaneHint(maneuver: String?): Boolean {
        val m = maneuver?.trim()?.lowercase(Locale.ROOT) ?: return false
        if (m.isEmpty()) return false
        return m.contains("left") || m.contains("right") || m.contains("uturn") || m.contains("u_turn") ||
            m.contains("유턴") || m.contains("좌회전") || m.contains("우회전")
    }

    /**
     * 지금 보조 차선 힌트를 띄워야 하는가:
     * 설정 ON + 회전 방향 + 남은 거리 300m 이내(0~300m). 직진·거리 없음(-1)·300m 밖은 false → 가운데 비움.
     */
    fun needsLaneHint(maneuver: String?, distanceM: Int, hintEnabled: Boolean): Boolean {
        if (!hintEnabled) return false
        if (!isTurnForLaneHint(maneuver)) return false
        return distanceM in 0..LANE_HINT_RANGE_M
    }

    /**
     * 키 없음·실패·불일치·차선 수 미확인 시 폴백 — 안전한 단순 방향 힌트만.
     * v5.7: 차선 수를 모르는데 4칸(`S,S,S,R`·`L,S,S,S`)을 지어내지 않는다 — 칸 코드는 빈 문자열.
     */
    fun fallbackLaneHint(maneuver: String?): MirrorLaneHintResult {
        return when (directionFamily(maneuver)) {
            "left" -> MirrorLaneHintResult("", "좌회전 → 좌측 차선")
            "right" -> MirrorLaneHintResult("", "우회전 → 우측 차선")
            "uturn" -> MirrorLaneHintResult("", "유턴 → 좌측 차선")
            else -> MirrorLaneHintResult()
        }
    }

    /**
     * 카카오 보조 조회 성공 시 힌트 — 초단순 4칸 + `우회전 3·4차선 (보조 참고)`.
     *
     * v5.7: [laneCount] 가 2~5 범위의 **실제 차선 수**일 때만 숫자 4칸을 만들고,
     *   미확인(기본값 -1)이면 [fallbackLaneHint] 의 단순 방향 힌트(`우회전 → 우측 차선`)를 돌려준다.
     *   (카카오모빌리티 길찾기 응답에는 차선 수 필드가 없다 — 2026-12-19 실측.)
     */
    fun kakaoLaneHint(maneuver: String?, laneCount: Int = -1): MirrorLaneHintResult {
        val family = directionFamily(maneuver)
        if (family.isEmpty()) return MirrorLaneHintResult()
        if (laneCount !in 2..5) return fallbackLaneHint(maneuver)
        val n = laneCount.coerceIn(2, 5)
        val highlight = if (n <= 2) 1 else 2
        val cells = MutableList(MIRROR_LANE_CELLS) { "S" }
        val label: String
        when (family) {
            "right" -> {
                val first = n - highlight + 1
                for (lane in first..n) {
                    // 4칸 표시에서 오른쪽부터 채운다
                    val idx = MIRROR_LANE_CELLS - (n - lane + 1)
                    if (idx in cells.indices) cells[idx] = "R"
                }
                label = "우회전 ${laneRange(first, n)}차선 (보조 참고)"
                // 차선 수가 4 미만이어도 초단순 표시는 오른쪽 2칸을 회전으로 보여 준다
                if (highlight == 2) {
                    cells[MIRROR_LANE_CELLS - 1] = "R"
                    cells[MIRROR_LANE_CELLS - 2] = "R"
                }
            }
            "left" -> {
                for (lane in 1..highlight) {
                    val idx = lane - 1
                    if (idx in cells.indices) cells[idx] = "L"
                }
                label = "좌회전 ${laneRange(1, highlight)}차선 (보조 참고)"
            }
            else -> {
                cells[0] = "U"
                label = "유턴 1차선 (보조 참고)"
            }
        }
        return MirrorLaneHintResult(cells.joinToString(","), label, fromKakao = true)
    }

    /** maneuver 키의 방향 계열 — `left` | `right` | `uturn` | "" (회전 아님). */
    fun directionFamilyOf(maneuver: String?): String {
        val m = normalizeManeuver(maneuver)
        return when {
            m.contains("uturn") || m.contains("유턴") -> "uturn"
            m.contains("left") || m.contains("좌회전") -> "left"
            m.contains("right") || m.contains("우회전") -> "right"
            else -> ""
        }
    }

    private fun laneRange(from: Int, to: Int): String = if (from == to) "$from" else "$from·$to"

    private fun directionFamily(maneuver: String?): String = directionFamilyOf(maneuver)

    /** 로컬 DB·경찰청 DB 보완 입력. */
    data class DbFallback(
        val cameraDistM: Int = -1,
        val cameraLimitKmh: Int = -1,
        val cameraIsMobile: Boolean = false,
        val roadAlertKind: String = "",
        val roadAlertText: String = "",
        val roadAlertDistM: Int = -1,
        val schoolZoneDistM: Int = -1,
        val schoolZoneName: String = "",
        val inSchoolZone: Boolean = false,
        val sectionRemainingM: Int = -1,
        val speedLimitKmh: Int = -1
    )

    data class Chip(val text: String, val kind: String)

    private fun distanceText(meters: Int): String =
        if (meters >= 1000) String.format(Locale.US, "%.1fkm", meters / 1000.0) else "${meters}m"

    /**
     * 상단 중앙 단속/공사 칩 — **순정 알림 1순위** → 없을 때만 로컬·경찰청 DB 보완.
     * 반환 null 이면 칩을 그리지 않는다(상단 중앙 비움).
     */
    fun topChip(noti: MirrorNavState, db: DbFallback): Chip? {
        // 1순위: 순정 내비 알림의 단속/제한속도
        if (noti.cameraText.isNotBlank()) return Chip(noti.cameraText, "camera_noti")
        if (noti.speedLimitKmh > 0) return Chip("단속 (${noti.speedLimitKmh}km/h)", "camera_noti")

        // 2순위: 로컬 DB(공사중·사고·음성 제보 등) + 경찰청 31,073곳 단속카메라 DB + 보호구역/구간단속
        data class Candidate(val chip: Chip, val dist: Int, val order: Int)
        val candidates = ArrayList<Candidate>(4)
        if (db.roadAlertKind.isNotBlank()) {
            val label = localAlertLabel(db.roadAlertKind, db.roadAlertText)
            val dist = db.roadAlertDistM
            val text = if (dist >= 0) "$label ${distanceText(dist)}" else label
            candidates.add(Candidate(Chip(text, localChipKind(db.roadAlertKind)), if (dist >= 0) dist else 500, 0))
        }
        if (db.cameraDistM in 1..500) {
            val limit = if (db.cameraLimitKmh > 0) " (${db.cameraLimitKmh}km/h)" else ""
            val what = if (db.cameraIsMobile) "이동식 단속" else "단속"
            candidates.add(Candidate(Chip("$what ${distanceText(db.cameraDistM)}$limit", if (db.cameraIsMobile) "mobile" else "camera_db"), db.cameraDistM, 1))
        }
        if (db.inSchoolZone) {
            val name = db.schoolZoneName.ifBlank { "어린이보호구역" }
            candidates.add(Candidate(Chip(name, "school"), 0, 2))
        } else if (db.schoolZoneDistM in 1..300) {
            candidates.add(Candidate(Chip("어린이보호구역 ${distanceText(db.schoolZoneDistM)}", "school"), db.schoolZoneDistM, 2))
        }
        if (db.sectionRemainingM >= 0) {
            candidates.add(Candidate(Chip("구간단속 ${distanceText(db.sectionRemainingM)}", "section"), db.sectionRemainingM, 3))
        }
        val best = candidates.sortedWith(compareBy({ it.dist }, { it.order })).firstOrNull() ?: return null
        return best.chip
    }

    private fun localAlertLabel(kind: String, text: String): String {
        val base = when (kind.trim().lowercase(Locale.ROOT)) {
            "construction", "roadwork" -> "공사중"
            "accident" -> "사고"
            "congestion", "traffic" -> "정체"
            "hazard", "obstacle", "danger" -> "위험물"
            "closure", "blocked", "closed" -> "차단"
            "elderly_zone", "elderly" -> "노인보호구역"
            "school_zone" -> "어린이보호구역"
            "cam_mobile", "mobile_camera" -> "이동식 단속"
            "cam_fixed", "fixed_camera" -> "고정 단속"
            "speed_limit" -> "제한속도"
            else -> kind.trim()
        }
        val t = text.trim()
        if (t.isEmpty()) return base
        return when {
            t.contains(base) || base.contains(t) -> t
            else -> "$t $base"
        }
    }

    private fun localChipKind(kind: String): String = when (kind.trim().lowercase(Locale.ROOT)) {
        "construction", "roadwork" -> "construction"
        "school_zone", "elderly_zone", "elderly" -> "school"
        "cam_mobile", "mobile_camera" -> "mobile"
        "cam_fixed", "fixed_camera" -> "camera_db"
        else -> "caution"
    }

    /** 순정 알림 연동 StateMessage 덮어쓰기 결과(순수 데이터). */
    data class HudOverlay(
        val mirrorSource: String,
        val mirrorEtaText: String,
        val mirrorRemainText: String,
        val mirrorLaneHint: String,
        val mirrorLaneCodes: String,
        val mirrorChipText: String,
        val mirrorChipKind: String,
        val maneuver: String,
        val distanceM: Int,
        val roadName: String,
        val travelMode: String,
        val iconMode: String,
        val transitText: String,
        val speedLimitKmh: Int,
        val overSpeed: Boolean,
        // v5.6: 연동 모드 Heading-Up 미니맵 ON/OFF · 교차로/고속도로 분기 상세 박스
        val mirrorMiniMap: Boolean = true,
        val mirrorBoxKind: String = "",
        val mirrorBoxVariant: String = "",
        val mirrorBoxTitle: String = "",
        val mirrorBoxSubtitle: String = "",
        val mirrorBoxLaneHint: String = "",
        val mirrorBoxLaneCodes: String = "",
        val mirrorBoxDistM: Int = -1
    )

    /**
     * 순정 알림 + GPS 속도 + 자체 DB 보완값을 합쳐 안경 연동 HUD 값을 만든다.
     *
     * @param laneHint 카카오 보조 조회 결과(있으면). null·빈 라벨이면 폴백 힌트.
     * @param miniMapEnabled v5.6: 연동 모드 미니맵 ON/OFF(기본 ON) — 안경 오른쪽 Heading-Up 미니맵.
     * @param junctionBoxEnabled v5.6: 연동 모드 분기 박스 ON/OFF(기본 ON) — 가운데 상세 분기 박스.
     */
    fun overlay(
        noti: MirrorNavState,
        db: DbFallback,
        laneHintEnabled: Boolean,
        laneHint: MirrorLaneHintResult? = null,
        speedMps: Float = 0f,
        toleranceKmh: Int = 3,
        miniMapEnabled: Boolean = true,
        junctionBoxEnabled: Boolean = true
    ): HudOverlay {
        val speedLimit = if (noti.speedLimitKmh > 0) noti.speedLimitKmh else db.speedLimitKmh
        val speedKmh = speedMps.coerceAtLeast(0f) * 3.6f
        val over = speedLimit > 0 && speedKmh > speedLimit + toleranceKmh
        val hint = if (needsLaneHint(noti.maneuver, noti.distanceM, laneHintEnabled)) {
            if (laneHint != null && laneHint.label.isNotBlank()) laneHint else fallbackLaneHint(noti.maneuver)
        } else MirrorLaneHintResult()
        val box = MirrorJunctionBoxPolicy.build(
            noti = noti,
            laneHint = laneHint,
            boxEnabled = junctionBoxEnabled,
            laneHintEnabled = laneHintEnabled
        )
        val chip = topChip(noti, db)
        val mode = noti.mode.ifBlank { "driving" }
        val icon = when (mode) {
            "transit" -> when {
                noti.transitLine.contains("호선") -> "subway"
                else -> "bus"
            }
            "walking" -> "walking"
            "bicycle" -> "bicycle"
            else -> "driving"
        }
        return HudOverlay(
            mirrorSource = noti.source.key,
            mirrorEtaText = noti.etaText,
            mirrorRemainText = noti.remainText,
            mirrorLaneHint = hint.label,
            mirrorLaneCodes = hint.codes,
            mirrorChipText = chip?.text.orEmpty(),
            mirrorChipKind = chip?.kind.orEmpty(),
            maneuver = noti.maneuver,
            distanceM = noti.distanceM,
            roadName = noti.roadName,
            travelMode = mode,
            iconMode = icon,
            transitText = noti.transitText,
            speedLimitKmh = speedLimit,
            overSpeed = over,
            mirrorMiniMap = miniMapEnabled,
            mirrorBoxKind = box?.kind.orEmpty(),
            mirrorBoxVariant = box?.variant.orEmpty(),
            mirrorBoxTitle = box?.title.orEmpty(),
            mirrorBoxSubtitle = box?.subtitle.orEmpty(),
            mirrorBoxLaneHint = box?.laneHint.orEmpty(),
            mirrorBoxLaneCodes = box?.laneCodes.orEmpty(),
            mirrorBoxDistM = box?.distM ?: -1
        )
    }
}

/**
 * v5.4: 보조 차선 힌트 결과 — 4칸 코드(`S,S,R,R`)와 문구.
 * [fromKakao] false 면 키 없음·실패·불일치로 단순 방향 힌트로 폴백한 것이다.
 */
data class MirrorLaneHintResult(
    val codes: String = "",
    val label: String = "",
    val fromKakao: Boolean = false
)
