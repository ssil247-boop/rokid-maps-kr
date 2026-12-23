package com.rokid.hud.phone

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * v2.x 알림 미러링 + **v5.4 순정 내비 알림 연동**을 함께 담당하는 유일한 알림 리스너 서비스.
 *
 * - v5.4: 순정 내비 알림 연동 모드([MirrorNavSetting])가 ON 이면, 지원 패키지(네이버지도·티맵·
 *   카카오내비·카카오맵)의 진행 중 알림을 [ExternalNavNotificationParser] 로 해석해
 *   [HudStreamingService.onExternalNavNotification] 로 넘긴다(안경 하단 3분할 연동 HUD).
 *   해석되지 않는 일반 알림은 기존 알림 미러링 경로를 그대로 탄다.
 * - **접근성 서비스·화면 크롤링 없음** — 순수 `NotificationListenerService` 만 사용한다.
 * - 서비스는 하나만 등록한다(중복 서비스 등록 금지) — Manifest 에 이 서비스 하나만 선언돼 있다.
 */
class HudNotificationListenerService : NotificationListenerService() {

    companion object {
        private const val TAG = "HudNotifListener"
    }

    private var streamingService: HudStreamingService? = null
    private var bound = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            streamingService = (service as HudStreamingService.LocalBinder).getService()
            bound = true
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            streamingService = null
            bound = false
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        val intent = Intent(this, HudStreamingService::class.java)
        bindService(intent, connection, Context.BIND_AUTO_CREATE)
        Log.i(TAG, "Notification listener connected")
    }

    override fun onListenerDisconnected() {
        if (bound) {
            unbindService(connection)
            bound = false
        }
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.packageName == packageName) return

        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()

        // v6.5: 순정 내비 알림 연동 모드 — 지원 앱의 진행 중 알림을 해석해 연동 HUD 로 보낸다.
        //       (v5.4~v5.7 기능을 backup/v5.7-mirror-nav 에서 복원, 기본 OFF)
        if (MirrorNavSetting.loadCached(this) && ExternalNavNotificationParser.isSupportedPackage(sbn.packageName)) {
            // 도착·안내 종료 문구(`목적지 도착`, `도착`, `안내를 종료` 등) — 도착 후 자동 종료 트리거
            val combined = listOf(bigText, text, subText, title)
                .mapNotNull { it?.trim()?.takeIf { s -> s.isNotEmpty() } }
                .distinct()
                .joinToString(" ")
            if (AutoExitOnArrivalPolicy.isArrivalText(combined)) {
                streamingService?.onMirrorArrivalText(combined)
                Log.d(TAG, "External nav arrival text detected: ${combined.take(80)}")
                return
            }
            val parsed = ExternalNavNotificationParser.parse(sbn.packageName, title, text, subText, bigText)
            if (parsed != null) {
                streamingService?.onExternalNavNotification(parsed)
                Log.d(TAG, "External nav notification: ${parsed.source.key} mode=${parsed.mode}")
                return
            }
        }

        if (!getSharedPreferences("rokid_hud_prefs", Context.MODE_PRIVATE).getBoolean("stream_notifications", true)) return

        if (title.isNullOrBlank() && text.isNullOrBlank()) return

        // v3.3: 금융·인증(은행/카드/OTP/인증번호/본인확인 등) 알림은 안경으로 미러링하지 않는다.
        if (!NotificationMirrorFilter.shouldMirror(sbn.packageName, title, text)) {
            Log.d(TAG, "Notification from ${sbn.packageName} blocked by privacy filter")
            return
        }

        // v6.0 S4-03: 알림 제목·본문 평문 로그 제거(패키지·길이만)
        Log.d(TAG, "Notification from ${sbn.packageName}: title=${title?.length ?: 0} text=${text?.length ?: 0}")
        streamingService?.sendNotification(title, text, sbn.packageName)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.packageName == packageName) return
        // v6.5: 순정 내비 알림이 사라졌을 때 — 같은 앱의 진행 중 알림이 더 없으면 연동 상태를 해제한다.
        if (ExternalNavNotificationParser.isSupportedPackage(sbn.packageName)) {
            if (!hasOtherActiveNotification(sbn.packageName)) {
                streamingService?.onExternalNavNotificationRemoved(sbn.packageName)
            }
        }
        Log.d(TAG, "Notification removed: ${sbn.packageName}")
    }

    private fun hasOtherActiveNotification(pkg: String): Boolean {
        return try {
            activeNotifications?.any { it.packageName == pkg } == true
        } catch (_: Exception) {
            false
        }
    }
}
