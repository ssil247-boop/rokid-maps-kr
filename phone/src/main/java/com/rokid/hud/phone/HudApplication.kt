package com.rokid.hud.phone

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.util.Log
import org.osmdroid.config.Configuration

class HudApplication : Application() {

    companion object {
        const val TAG = "RokidHud"
        const val CHANNEL_ID = "hud_streaming"
    }

    override fun onCreate() {
        super.onCreate()
        // v4.4: 자체 크래시 기록기 — 예외로 죽기 전에 원인을 filesDir/crash_log.txt 에 남긴다
        CrashRecorder.install(this)
        Configuration.getInstance().load(this, getSharedPreferences("osmdroid", MODE_PRIVATE))
        // v5.1: OSM 타일 서버 정책상 앱을 식별하는 User-Agent 가 필요하다(기본값 osmdroid 는 차단될 수 있다).
        if (Configuration.getInstance().userAgentValue.isNullOrBlank() ||
            Configuration.getInstance().userAgentValue == "osmdroid"
        ) {
            Configuration.getInstance().userAgentValue = packageName
        }
        createNotificationChannel()
        initRokidCxrSdk()
        // v0.77 (FEEDBACK-LOCAL-SYNC-01): 지난번 내비 종료 때 못 올린 피드백이 남아 있으면 앱 시작에서 자동 재시도
        try { FeedbackUploadScheduler.enqueueIfPending(this) } catch (_: Throwable) {}
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "HUD Streaming",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Streams GPS and navigation data to Rokid glasses"
            }
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun initRokidCxrSdk() {
        val clientSecret = BuildConfig.ROKID_CLIENT_SECRET

        if (clientSecret.isBlank()) {
            Log.w(TAG, "Rokid credentials not configured — SDK features disabled")
            return
        }

        try {
            Class.forName("com.rokid.cxr.client.extend.CxrApi")
            Log.i(TAG, "Rokid CXR SDK loaded (client-m). Credentials ready.")
            Log.i(TAG, "  Client ID: ${BuildConfig.ROKID_CLIENT_ID.take(8)}...")
            Log.i(TAG, "  BLE scanning and SDK pairing available.")
        } catch (e: Throwable) {
            Log.w(TAG, "Rokid CXR SDK not available: ${e.message}")
        }
    }
}
