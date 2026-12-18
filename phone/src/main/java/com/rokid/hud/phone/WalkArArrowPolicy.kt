package com.rokid.hud.phone

import android.content.Context
import kotlin.math.abs

/**
 * v3.9: **도보 중앙 3D AR 화살표** — 나침반 방위(heading)와 목표 방향(targetBearing)의 상대 각도.
 *
 * 사용자 요청(2026-12-18): *"🎯 v3.9에 바로 넣기 (도보 중앙 AR 화살표 스위치 추가)"*
 *
 * - 폰의 `TYPE_ROTATION_VECTOR` 나침반 방위와 다음 웨이포인트/회전 목표 방위의 차이
 *   (`relativeBearing = targetBearing - heading`, -180~180도, 양수 = 오른쪽)를 계산해
 *   `StateMessage.walkArRelativeBearing` 으로 안경에 보낸다.
 * - 안경은 이 각도로 중앙 AR 화살표를 좌우로 회전하고, ±15° 안이면 정면 전진을 강조한다.
 */
object WalkArArrowPolicy {

    /** 정면 전진으로 강조하는 상대 각도(±도) */
    const val STRAIGHT_TOLERANCE_DEG = 15f

    /**
     * 상대 방위(도) = 목표 방위 − 진행 방위. 결과는 -180..180 (양수 = 오른쪽, 음수 = 왼쪽).
     * 각도가 유한하지 않으면 0.
     */
    fun relativeBearingDeg(targetBearingDeg: Float, headingDeg: Float): Float {
        if (!targetBearingDeg.isFinite() || !headingDeg.isFinite()) return 0f
        val raw = (targetBearingDeg - headingDeg) % 360f
        val wrapped = ((raw + 540f) % 360f) - 180f
        return if (wrapped <= -180f) 180f else wrapped
    }

    /** 정면(±15°)인가 — 안경이 화살표를 밝게 강조한다. */
    fun isStraight(relativeBearingDeg: Float, toleranceDeg: Float = STRAIGHT_TOLERANCE_DEG): Boolean =
        relativeBearingDeg.isFinite() && abs(relativeBearingDeg) <= toleranceDeg

    /** 좌/우 방향 — -1 왼쪽, 0 정면, +1 오른쪽. */
    fun side(relativeBearingDeg: Float, toleranceDeg: Float = STRAIGHT_TOLERANCE_DEG): Int = when {
        !relativeBearingDeg.isFinite() || abs(relativeBearingDeg) <= toleranceDeg -> 0
        relativeBearingDeg > 0f -> 1
        else -> -1
    }
}

/**
 * v3.9: `도보 중앙 AR 화살표` 설정 — `EncryptedSharedPreferences`(v3.3 [SecurePrefsFactory])에 저장한다.
 * 기본값은 **ON**.
 */
object WalkArArrowSetting {
    const val KEY_WALK_AR_ARROW = "walk_ar_arrow"
    const val DEFAULT_ON = true

    fun load(store: KeyValueStore): Boolean {
        val raw = store.getString(KEY_WALK_AR_ARROW, null)?.trim()?.lowercase()
        return when (raw) {
            null, "" -> DEFAULT_ON
            "false", "0", "off", "no" -> false
            else -> true
        }
    }

    fun save(store: KeyValueStore, on: Boolean) {
        store.putString(KEY_WALK_AR_ARROW, if (on) "true" else "false")
    }

    fun load(context: Context): Boolean = load(SecurePrefsFactory.getOrCreate(context))

    fun save(context: Context, on: Boolean) = save(SecurePrefsFactory.getOrCreate(context), on)
}
