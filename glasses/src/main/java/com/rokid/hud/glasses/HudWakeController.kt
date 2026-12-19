package com.rokid.hud.glasses

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.util.Log
import android.view.WindowManager

/**
 * v5.5 (#15640): **안경 HUD 화면 깨우기 유틸(안전 try-catch + 즉시 해제)**.
 *
 * - [applyWakeFlags] — API 27+ `setShowWhenLocked(true)` · `setTurnScreenOn(true)` +
 *   구형 폴백 `FLAG_SHOW_WHEN_LOCKED` / `FLAG_TURN_SCREEN_ON` / `FLAG_KEEP_SCREEN_ON`.
 * - [wakeOnConnect] — 폰의 `ROKID 연결`/`StateMessage` 를 받으면(블루투스 연결 성립) 디스플레이가 꺼져
 *   있는 대기 상태에서 깨우기를 시도한다: 짧은 타임아웃([WakeOnConnectPolicy.WAKE_LOCK_TIMEOUT_MS], 2.5초)
 *   의 `PowerManager.PARTIAL_WAKE_LOCK` + best-effort 화면 깨우기 — 잡은 즉시 finally 에서 해제한다.
 * - **정직한 제약**: 안경 전원 완전 OFF·블루투스 단절 상태에서는 깨울 수 없다. 배터리 최적화 제외와
 *   `다른 앱 위에 표시` 권한이 없으면 펌웨어가 깨우기를 막을 수 있다.
 */
object HudWakeController {

    private const val TAG = "HudWakeController"

    @Volatile private var lastAttemptAtMs: Long = 0L

    /** API 27+ 의 잠금화면 위 표시·화면 켜기 + 구형 폴백 플래그를 설정한다(실패해도 앱은 계속). */
    @Suppress("DEPRECATION")
    fun applyWakeFlags(activity: Activity) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                activity.setShowWhenLocked(true)
                activity.setTurnScreenOn(true)
            }
        } catch (e: Exception) {
            Log.w(TAG, "setShowWhenLocked/setTurnScreenOn 실패: ${e.message}")
        }
        try {
            activity.window?.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        } catch (e: Exception) {
            Log.w(TAG, "깨우기 플래그 설정 실패: ${e.message}")
        }
    }

    /** 디스플레이가 켜져 있는지(interactive). */
    fun isScreenOn(context: Context): Boolean = try {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.isInteractive == true
    } catch (_: Exception) {
        false
    }

    /**
     * 폰의 `ROKID 연결`/`StateMessage` 수신 시 호출 — 정책([WakeOnConnectPolicy.shouldAttempt])을 통과하면
     * 짧은 깨우기를 1회 시도하고 WakeLock 을 즉시 해제한다. 반환값은 깨우기 시도 여부.
     */
    fun wakeOnConnect(
        activity: Activity,
        btConnected: Boolean,
        connectionJustEstablished: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val screenOn = isScreenOn(activity)
        if (!WakeOnConnectPolicy.shouldAttempt(btConnected, screenOn, connectionJustEstablished, lastAttemptAtMs, nowMs)) {
            return false
        }
        lastAttemptAtMs = nowMs
        return wakeOnce(activity)
    }

    /**
     * 짧은 타임아웃의 `PARTIAL_WAKE_LOCK`(2.5초) + 화면 깨우기 best-effort — 안전 try-catch, finally 에서 즉시 해제.
     * 어느 단계가 실패해도 예외를 밖으로 던지지 않는다.
     */
    @Suppress("DEPRECATION")
    fun wakeOnce(activity: Activity): Boolean {
        var partial: PowerManager.WakeLock? = null
        var screen: PowerManager.WakeLock? = null
        var attempted = false
        try {
            applyWakeFlags(activity)
            val pm = activity.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
            // 1) CPU 를 잠깐 깨워 연결 처리·HUD 재그리기를 보장 — 2.5초 타임아웃
            partial = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BalniNavi:HudWake").apply { setReferenceCounted(false) }
            partial.acquire(WakeOnConnectPolicy.WAKE_LOCK_TIMEOUT_MS)
            attempted = true
            // 2) 화면 깨우기 best-effort — 일부 펌웨어에서만 동작(실패해도 무시), 1초 타임아웃 후 즉시 해제
            try {
                screen = pm.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                        PowerManager.ACQUIRE_CAUSES_WAKEUP or
                        PowerManager.ON_AFTER_RELEASE,
                    "BalniNavi:ScreenWake"
                ).apply { setReferenceCounted(false) }
                screen.acquire(WakeOnConnectPolicy.SCREEN_WAKE_TIMEOUT_MS)
            } catch (e: Exception) {
                Log.w(TAG, "화면 깨우기 WakeLock 실패(무시): ${e.message}")
            }
            // 3) 액티비티 창에 턴온 플래그 재적용
            try {
                activity.window?.addFlags(
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                )
            } catch (_: Exception) {}
            return true
        } catch (e: Exception) {
            Log.w(TAG, "HUD 깨우기 실패: ${e.message}")
            return attempted
        } finally {
            // 잡은 WakeLock 은 즉시 해제한다(짧은 타임아웃은 안전장치일 뿐)
            try {
                if (screen != null && WakeOnConnectPolicy.shouldRelease(screen != null, screen!!.isHeld)) screen!!.release()
            } catch (_: Exception) {}
            try {
                if (partial != null && WakeOnConnectPolicy.shouldRelease(partial != null, partial!!.isHeld)) partial!!.release()
            } catch (_: Exception) {}
        }
    }

    /**
     * v5.7: 서비스(안경 상시 대기 [BtStandbyService])에서 연결이 들어온 순간 호출 —
     * 2.5초 타임아웃의 `PARTIAL_WAKE_LOCK` 을 잡았다가 `finally` 에서 즉시 해제한다.
     * 대기 중에는 절대 잡지 않고, 이 순간에만 잡는다(배터리 광탈 방지).
     */
    @Suppress("DEPRECATION")
    fun wakeBrieflyForService(context: Context, tag: String = "BalniNavi:StandbyWake"): Boolean {
        var partial: PowerManager.WakeLock? = null
        return try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
            partial = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag).apply { setReferenceCounted(false) }
            partial.acquire(WakeOnConnectPolicy.WAKE_LOCK_TIMEOUT_MS)
            true
        } catch (e: Exception) {
            Log.w(TAG, "짧은 WakeLock 실패(무시): ${e.message}")
            false
        } finally {
            try {
                if (partial != null && WakeOnConnectPolicy.shouldRelease(partial != null, partial!!.isHeld)) {
                    partial!!.release()
                }
            } catch (_: Exception) {
            }
        }
    }

    /** 테스트·재연결용 초기화. */
    fun resetForTest() {
        lastAttemptAtMs = 0L
    }

    /** 진단용 — 마지막 깨우기 시도 시각. */
    fun lastAttemptAtMs(): Long = lastAttemptAtMs
}
