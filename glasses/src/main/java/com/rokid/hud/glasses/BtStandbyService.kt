package com.rokid.hud.glasses

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.rokid.hud.shared.protocol.ProtocolConstants
import java.io.IOException
import java.util.UUID

/**
 * v5.7: **안경 상시 Bluetooth 대기 서비스** (`foregroundServiceType="connectedDevice"`, exported=false).
 *
 * 안경 전원이 켜지면 [BootReceiver] 가 설정 ON 일 때만 시작한다. 하는 일은 **하나뿐**이다 —
 * RFCOMM 서버 소켓 하나를 열고 `accept()` 로 조용히 기다린다. 폰에서 `ROKID 연결` 을 누르면
 * 폰이 이 대기 소켓으로 연결을 걸어 오고, 연결이 들어온 순간에만 [HudWakeController] 로
 * 2.5초 WakeLock 을 잡았다가 `finally` 에서 즉시 해제하고 `Balni 내비` HUD 를 띄운다.
 * 이후 HUD 앱의 [BluetoothClient] 가 평소처럼 폰 서버로 접속해 스트리밍이 시작된다.
 *
 * 배터리 안전장치(필수):
 * - 대기 중 **WakeLock 상시 점유 없음** — [wakeHud] 한 순간에만 2.5초 잡고 즉시 해제.
 * - 대기 중 **GPS · 카메라 · 화면 켜기 · 무한 재연결 루프 없음** — 블로킹 `accept()` 대기 하나.
 * - 설정 `안경 상시 대기 ON/OFF` 가 OFF 면 시작하지 않고, OFF 가 내려오면 스스로 멈춘다.
 * - Bluetooth 가 꺼졌다 켜지는 이벤트(ACTION_STATE_CHANGED)에만 대기 소켓을 다시 연다(폴링 없음).
 * - HUD 가 이미 떠 있는 중의 중복 연결은 깨우기 쿨다운([BaseWakeCooldownMs])으로 한 번만 처리한다.
 */
class BtStandbyService : Service() {

    companion object {
        private const val TAG = "BtStandbyService"
        private const val ACTION_STOP = "com.rokid.hud.glasses.action.STANDBY_STOP"
        /** v6.4.2: 폰 HudStreamingService 와 같은 전용 SPP UUID — 폰의 대기 깨우기 연결을 받는다. */
        private val SPP_UUID: UUID = ProtocolConstants.BALNI_NAV_UUID
        /** v6.4.2: 구버전(≤v6.4.1) 폰 호환용 공용 SPP UUID — 전용 UUID 와 병렬로 연다. */
        private val LEGACY_SPP_UUID: UUID = ProtocolConstants.LEGACY_SPP_UUID
        private const val SERVICE_NAME = "BalniStandby"
        /** 연결이 순간적으로 여러 번 들어와도 HUD 깨우기는 이 간격에 1회만. */
        private const val BaseWakeCooldownMs = 3_000L

        @Volatile private var running = false

        fun isRunning(): Boolean = running

        /** 상시 대기 서비스를 시작한다(설정 ON 은 호출부가 확인). 실패해도 조용히 로그만 남긴다. */
        fun start(context: Context) {
            try {
                val intent = Intent(context.applicationContext, BtStandbyService::class.java)
                ContextCompat.startForegroundService(context.applicationContext, intent)
            } catch (e: Exception) {
                Log.w(TAG, "상시 대기 서비스 시작 실패: ${e.message}")
            }
        }

        /** 상시 대기 서비스를 멈춘다(설정 OFF). */
        fun stop(context: Context) {
            try {
                val intent = Intent(context.applicationContext, BtStandbyService::class.java)
                    .setAction(ACTION_STOP)
                context.applicationContext.startService(intent)
            } catch (_: Exception) {
            }
            try { context.applicationContext.stopService(Intent(context.applicationContext, BtStandbyService::class.java)) } catch (_: Exception) {}
        }
    }

    @Volatile private var listening = false
    @Volatile private var lastWakeAtMs = 0L
    private val serverSockets = ArrayList<BluetoothServerSocket>()
    private var acceptThread: Thread? = null

    private val btStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
            val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
            when (state) {
                BluetoothAdapter.STATE_ON -> {
                    Log.i(TAG, "Bluetooth ON — 대기 소켓 다시 열기")
                    startListener()
                }
                BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> stopListener()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        createChannel()
        try {
            ContextCompat.registerReceiver(
                this,
                btStateReceiver,
                IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        } catch (e: Exception) {
            Log.w(TAG, "Bluetooth 상태 수신기 등록 실패: ${e.message}")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val stopRequested = intent?.action == ACTION_STOP
        if (stopRequested || StandbyPolicy.shouldStop(StandbySetting.isEnabled(this))) {
            Log.i(TAG, "상시 대기 OFF — 서비스 중지")
            stopListener()
            stopSelf()
            return START_NOT_STICKY
        }
        // v0.88 (GLASSES-FRESH-INSTALL-RV301-FIX-01): 전경 승격 실패(권한 0개·타입 없음 등)면 대기 소켓을 열지 않고 끝낸다
        if (!startInForeground()) {
            stopListener()
            return START_NOT_STICKY
        }
        startListener()
        return START_STICKY
    }

    /**
     * v0.88 (GLASSES-FRESH-INSTALL-RV301-FIX-01): Android 14+ 에서 타입 없는 `startForeground(id, notif)` 예외 폴백을 제거했다.
     * 전경 승격이 실패하면(예: 신규 설치·권한 0개) `stopSelf()` 로 안전 종료하고 false 를 돌려준다.
     */
    private fun startInForeground(): Boolean {
        val notification = buildNotification()
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    StandbyPolicy.NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                )
            } else {
                startForeground(StandbyPolicy.NOTIFICATION_ID, notification)
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "startForeground 실패 — 상시 대기 종료: ${e.message}")
            stopListener()
            stopSelf()
            false
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(StandbyPolicy.CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                StandbyPolicy.CHANNEL_ID,
                "안경 상시 대기",
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = "Bluetooth 연결을 기다리는 조용한 알림 (소리·진동 없음)"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        } catch (e: Exception) {
            Log.w(TAG, "알림 채널 생성 실패: ${e.message}")
        }
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, HudActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, StandbyPolicy.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Balni 내비 안경 상시 대기")
            .setContentText("폰에서 ROKID 연결을 누르면 HUD가 자동으로 켜집니다")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .setOngoing(true)
            .setContentIntent(open)
            .build()
    }

    @SuppressLint("MissingPermission")
    private fun startListener() {
        if (listening) return
        if (!StandbySetting.isEnabled(this)) return
        try {
            val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = btManager?.adapter
            if (adapter == null || !adapter.isEnabled) {
                Log.i(TAG, "Bluetooth 꺼짐/없음 — 대기 소켓을 열지 않고 다음 상태 변경을 기다린다")
                return
            }
            // v6.0 X4-01 → v6.4.2: 전용 UUID(BALNI_NAV_UUID) 대기 소켓 우선(secure→insecure) +
            // 구버전 폰 호환용 공용 UUID 도 병렬로 연다(둘 다 본드 기기만 처리).
            fun open(uuid: UUID, recordBase: String): BluetoothServerSocket? {
                try {
                    return adapter.listenUsingRfcommWithServiceRecord(recordBase + "_S", uuid)
                } catch (e: Exception) {
                    Log.w(TAG, "$recordBase secure 대기 소켓 실패: ${e.message}")
                    return try {
                        adapter.listenUsingInsecureRfcommWithServiceRecord(recordBase, uuid)
                    } catch (e2: Exception) {
                        Log.w(TAG, "$recordBase 대기 소켓 열기 실패: ${e2.message}")
                        null
                    }
                }
            }
            open(SPP_UUID, SERVICE_NAME)?.let { serverSockets.add(it) }
            open(LEGACY_SPP_UUID, SERVICE_NAME + "_Legacy")?.let { serverSockets.add(it) }
            if (serverSockets.isEmpty()) {
                Log.w(TAG, "대기 소켓을 하나도 열지 못했습니다")
                return
            }
            listening = true
            for ((idx, socket) in serverSockets.withIndex()) {
                Thread({ acceptLoop(socket) }, "bt-standby-accept-$idx").apply {
                    isDaemon = true
                    start()
                }
            }
            Log.i(TAG, "상시 대기 소켓 ${serverSockets.size}개 열림 — accept() 로 연결을 기다립니다")
        } catch (e: Exception) {
            Log.w(TAG, "대기 시작 실패: ${e.message}")
        }
    }

    private fun acceptLoop(socket: BluetoothServerSocket) {
        while (listening) {
            val accepted = try {
                socket.accept()
            } catch (e: IOException) {
                if (listening) Log.i(TAG, "대기 소켓 닫힘: ${e.message}")
                break
            } catch (e: Exception) {
                Log.w(TAG, "accept 실패: ${e.message}")
                break
            }
            // v6.0 X4-01: 본드(페어링)된 기기(폰)만 HUD 를 깨운다 — 근처 임의 기기의 반복 연결로 화면 깨짐 방지
            val bonded = try {
                accepted.remoteDevice?.bondState == android.bluetooth.BluetoothDevice.BOND_BONDED
            } catch (_: Exception) { false }
            try { accepted.close() } catch (_: Exception) {}
            if (!bonded) {
                Log.w(TAG, "대기 소켓 연결 거부 — 페어링되지 않은 기기")
                continue
            }
            onConnectionAccepted()
        }
    }

    /** 폰이 대기 소켓으로 연결을 걸어 왔다 — 설정 ON 이면 HUD 를 깨운다. */
    internal fun onConnectionAccepted() {
        if (!StandbyPolicy.shouldWakeHud(StandbySetting.isEnabled(this), connectionAccepted = true)) return
        val now = System.currentTimeMillis()
        if (now - lastWakeAtMs < BaseWakeCooldownMs) return
        lastWakeAtMs = now
        wakeHud()
    }

    /**
     * 연결이 들어온 순간에만 짧은 WakeLock(2.5초 타임아웃)을 잡았다가 `finally` 에서 즉시 해제하고
     * `Balni 내비` HUD 액티비티를 앞으로 가져온다. GPS·카메라·화면 켜기는 하지 않는다.
     */
    private fun wakeHud() {
        try {
            HudWakeController.wakeBrieflyForService(applicationContext)
            val hud = Intent(this, HudActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
                putExtra(HudWakeService.EXTRA_REASON, "standby_bt")
            }
            startActivity(hud)
            Log.i(TAG, "폰 연결 감지 — Balni 내비 HUD 깨우기 요청")
        } catch (e: Exception) {
            Log.w(TAG, "HUD 깨우기 실패: ${e.message}")
        }
    }

    private fun stopListener() {
        listening = false
        for (s in serverSockets) { try { s.close() } catch (_: Exception) {} }
        serverSockets.clear()
        acceptThread = null
    }

    override fun onDestroy() {
        running = false
        stopListener()
        try { unregisterReceiver(btStateReceiver) } catch (_: Exception) {}
        try { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
        super.onDestroy()
    }
}
