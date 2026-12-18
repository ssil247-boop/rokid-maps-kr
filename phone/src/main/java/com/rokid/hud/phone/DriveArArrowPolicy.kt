package com.rokid.hud.phone

import android.content.Context
import kotlin.math.abs

/**
 * v4.0: **차량 중앙 AR 안내** — 안경 3분할 HUD 중앙(y 180~330)에 띄우는 차량용 AR 화살표 정책.
 *
 * 사용자 요청(2026-12-18): *"차량 주행 중 안경 디스플레이 중앙에 직진 유지 시 앞으로 흐르는 3중 셰브론,
 * 차선 변경·회전 진입 시 목표 차로 방향으로 스르륵 미끄러지며 기울어지는 AR 차선변경 유도 화살표"*.
 *
 * - 차량 안내 중 · 설정 스위치 ON · 주차장/건물 내 아님 · 도착 아님일 때만 활성.
 * - 직진 유지: 모드 `straight` (앞으로 흐르는 얇은 원근 3중 셰브론).
 * - 회전·차선 변경 진입: [TURN_ENTRY_RANGE_M] 150m 안에서 방향에 따라 `lane_left` / `lane_right`,
 *   차선변경 방향 `laneDir`(-1 왼쪽 · +1 오른쪽)과 회전 지점까지의 상대 각도(±180, +오른쪽)를 함께 보낸다.
 * - 안경은 이 값으로 목표 차로 쪽으로 미끄러지며 기울어진 유도 화살표를 그린다.
 */
object DriveArArrowPolicy {

    const val MODE_STRAIGHT = "straight"
    const val MODE_LANE_LEFT = "lane_left"
    const val MODE_LANE_RIGHT = "lane_right"

    /** 회전·차선 변경 진입으로 보고 유도 화살표를 띄우는 거리(m) */
    const val TURN_ENTRY_RANGE_M = 150.0

    /** 직진 셰브론을 띄우기 위한 최소 속도(km/h) — 정차·주차 중에는 띄우지 않는다(선택적 안전장치) */
    const val MIN_SPEED_KMH = 3.0

    /** 차량 AR 상태 한 벌. active=false 면 mode 는 빈 문자열, laneDir=0, 상대각=0. */
    data class Result(
        val active: Boolean = false,
        val mode: String = "",
        val laneDir: Int = 0,
        val relativeBearingDeg: Float = 0f
    ) {
        companion object {
            val INACTIVE = Result()
        }
    }

    /** 차량 AR 을 표시할 조건 — 차량 안내 중 · 스위치 ON · 주차장/건물 내 아님 · 도착 아님 · 위치 있음. */
    fun active(
        driving: Boolean,
        navigating: Boolean,
        switchOn: Boolean,
        indoorParking: Boolean,
        arrived: Boolean,
        hasFix: Boolean
    ): Boolean = driving && navigating && switchOn && !indoorParking && !arrived && hasFix

    /**
     * 안내 방향 표기 → 차선변경 방향. 왼쪽·유턴·회전교차로 = -1, 오른쪽 = +1, 직진·그 밖 = 0.
     * (한국 도로에서 유턴은 좌측 차로에서 돈다.)
     */
    fun laneDirForManeuver(maneuver: String): Int {
        val m = maneuver.trim().lowercase().replace('_', ' ').replace('-', ' ')
        if (m.isEmpty()) return 0
        if (m.contains("arrive") || m.contains("depart") || m.contains("start") ||
            m.contains("straight") || m.contains("continue")
        ) return 0
        return when {
            m.contains("uturn") || m.contains("u turn") || m.contains("roundabout") || m.contains("rotary") -> -1
            m.contains("left") -> -1
            m.contains("right") -> 1
            else -> 0
        }
    }

    /**
     * 방향 표기와 회전 지점까지 남은 거리(m)로 모드를 정한다.
     * - 회전/차선 변경 방향이 있고 거리가 0..[TURN_ENTRY_RANGE_M] 이면 `lane_left`/`lane_right`.
     * - 그 밖(직진 유지, 회전이 멀거나 이미 지남, 도착)은 `straight`.
     */
    fun modeFor(maneuver: String, distToTurnM: Double): String {
        val dir = laneDirForManeuver(maneuver)
        if (dir == 0) return MODE_STRAIGHT
        if (!distToTurnM.isFinite() || distToTurnM < 0.0 || distToTurnM > TURN_ENTRY_RANGE_M) return MODE_STRAIGHT
        return if (dir < 0) MODE_LANE_LEFT else MODE_LANE_RIGHT
    }

    /** 모드 문자열 → 차선변경 방향(-1/+1/0). */
    fun laneDirForMode(mode: String, fallbackLaneDir: Int = 0): Int = when (mode) {
        MODE_LANE_LEFT -> -1
        MODE_LANE_RIGHT -> 1
        else -> fallbackLaneDir.coerceIn(-1, 1)
    }

    /** 목표 방위 − 진행 방위(-180~180도, 양수 = 오른쪽). [WalkArArrowPolicy] 와 같은 규칙. */
    fun relativeBearingDeg(targetBearingDeg: Float, headingDeg: Float): Float =
        WalkArArrowPolicy.relativeBearingDeg(targetBearingDeg, headingDeg)

    /**
     * 한 번에 계산한 차량 AR 상태.
     *
     * @param maneuver 다음 회전 방향 표기
     * @param distToTurnM 다음 회전 지점까지 남은 거리(m) — 모르면 -1
     * @param targetBearingDeg 회전 지점까지의 방위(도) — 모르면 0
     * @param headingDeg 지금 진행 방위(도)
     */
    fun compute(
        driving: Boolean,
        navigating: Boolean,
        switchOn: Boolean,
        indoorParking: Boolean,
        arrived: Boolean,
        hasFix: Boolean,
        maneuver: String,
        distToTurnM: Double,
        targetBearingDeg: Float,
        headingDeg: Float,
        speedKmh: Float = Float.MAX_VALUE
    ): Result {
        if (!active(driving, navigating, switchOn, indoorParking, arrived, hasFix)) return Result.INACTIVE
        if (speedKmh.isFinite() && speedKmh < MIN_SPEED_KMH) return Result.INACTIVE
        val mode = modeFor(maneuver, distToTurnM)
        val laneDir = laneDirForMode(mode)
        val rel = if (mode == MODE_STRAIGHT) 0f else relativeBearingDeg(targetBearingDeg, headingDeg)
        return Result(active = true, mode = mode, laneDir = laneDir, relativeBearingDeg = rel)
    }

    /** 회전 지점이 아직 먼 직진 유지 — 차선변경 유도 없이 직진 셰브론만. */
    fun isStraight(mode: String): Boolean = mode != MODE_LANE_LEFT && mode != MODE_LANE_RIGHT

    /** 좌우 판정(±15° 안이면 0). */
    fun side(relativeBearingDeg: Float, toleranceDeg: Float = 15f): Int = when {
        !relativeBearingDeg.isFinite() || abs(relativeBearingDeg) <= toleranceDeg -> 0
        relativeBearingDeg > 0f -> 1
        else -> -1
    }
}

/**
 * v4.0: `차량 중앙 AR 안내` 설정 — `EncryptedSharedPreferences`(v3.3 [SecurePrefsFactory])에 저장한다.
 * 기본값은 **ON**.
 */
object DriveArArrowSetting {
    const val KEY_DRIVE_AR_ARROW = "drive_ar_arrow"
    const val DEFAULT_ON = true

    fun load(store: KeyValueStore): Boolean {
        val raw = store.getString(KEY_DRIVE_AR_ARROW, null)?.trim()?.lowercase()
        return when (raw) {
            null, "" -> DEFAULT_ON
            "false", "0", "off", "no" -> false
            else -> true
        }
    }

    fun save(store: KeyValueStore, on: Boolean) {
        store.putString(KEY_DRIVE_AR_ARROW, if (on) "true" else "false")
    }

    fun load(context: Context): Boolean = load(SecurePrefsFactory.getOrCreate(context))

    fun save(context: Context, on: Boolean) = save(SecurePrefsFactory.getOrCreate(context), on)
}
