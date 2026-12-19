package com.rokid.hud.glasses

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * v5.7: **안경 부팅 자동 시작** — 안경 전원이 켜지면(`BOOT_COMPLETED`) 설정이 ON 일 때만
 * [BtStandbyService] 를 시작한다. 앱 업데이트 직후(`MY_PACKAGE_REPLACED`)에도 같은 경로로 시작한다.
 *
 * - 설정 `안경 상시 대기 ON/OFF` 가 OFF 면 아무것도 시작하지 않는다.
 * - 여기서는 서비스 시작만 한다 — GPS·카메라·화면·WakeLock 없음.
 */
class BootReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "BootReceiver"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_LOCKED_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return
        val enabled = StandbySetting.isEnabled(context)
        if (!StandbyPolicy.shouldStartOnBoot(enabled)) {
            Log.i(TAG, "$action — 상시 대기 OFF 라 시작하지 않음")
            return
        }
        Log.i(TAG, "$action — 안경 상시 대기 서비스 시작")
        BtStandbyService.start(context)
    }
}
