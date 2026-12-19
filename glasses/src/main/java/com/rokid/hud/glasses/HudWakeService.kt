package com.rokid.hud.glasses

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import android.util.Log

/**
 * v5.5 (#15640): **안경 HUD 깨우기 백그라운드 서비스** — 폰의 `ROKID 연결`/`StateMessage` 수신 등
 * 백그라운드에서 안경 HUD 액티비티를 띄울 때, 짧은 타임아웃(2.5초 이하)의 `PARTIAL_WAKE_LOCK` 으로
 * 디스플레이가 꺼진 대기 상태에서 [HudActivity] 를 앞으로 가져와 화면 깨우기 플래그를 적용한다.
 *
 * - 안전 try-catch — 어떤 예외에도 앱이 죽지 않는다. WakeLock 은 잡은 즉시 finally 에서 해제한다.
 * - **정직한 제약**: 안경 전원 완전 OFF·블루투스 단절 상태에서는 깨울 수 없다. 일부 펌웨어는
 *   백그라운드 액티비티 시작을 막으므로 `배터리 최적화 제외`·`다른 앱 위에 표시` 허용을 권장한다.
 */
class HudWakeService : Service() {

    companion object {
        private const val TAG = "HudWakeService"
        const val ACTION_WAKE_HUD = "com.rokid.hud.glasses.action.WAKE_HUD"
        const val EXTRA_REASON = "reason"

        /** 이 서비스에 HUD 깨우기를 요청한다(실패해도 조용히 무시). */
        fun requestWake(context: Context, reason: String) {
            try {
                val intent = Intent(context, HudWakeService::class.java)
                    .setAction(ACTION_WAKE_HUD)
                    .putExtra(EXTRA_REASON, reason)
                context.startService(intent)
            } catch (e: Exception) {
                Log.w(TAG, "깨우기 서비스 시작 실패: ${e.message}")
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_WAKE_HUD) {
            wakeHud(intent.getStringExtra(EXTRA_REASON).orEmpty())
        }
        stopSelf(startId)
        return START_NOT_STICKY
    }

    private fun wakeHud(reason: String) {
        var lock: PowerManager.WakeLock? = null
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            lock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BalniNavi:HudWakeService")?.apply {
                setReferenceCounted(false)
            }
            lock?.acquire(WakeOnConnectPolicy.WAKE_LOCK_TIMEOUT_MS)
            val hud = Intent(this, HudActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
                putExtra(EXTRA_REASON, reason)
            }
            startActivity(hud)
            Log.i(TAG, "HUD 깨우기 요청 — reason=$reason")
        } catch (e: Exception) {
            Log.w(TAG, "HUD 깨우기 실패: ${e.message}")
        } finally {
            try {
                if (lock != null && WakeOnConnectPolicy.shouldRelease(lock != null, lock!!.isHeld)) lock!!.release()
            } catch (_: Exception) {}
        }
    }
}
