package com.rokid.hud.phone

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale
import kotlin.math.roundToInt

@SuppressLint("MissingPermission")
class BluetoothAudioRouter(private val context: Context) : TextToSpeech.OnInitListener {

    companion object {
        private const val TAG = "BtAudioRouter"
        private const val PREFS_GLASSES = "rokid_glasses"
        /** v2.23: 안내 시작·종료 음성의 utterance id 접두사 — 끝났는지 알아내는 데 쓴다. */
        private const val NOTICE_ID_PREFIX = "guidance_notice_"
        /** v0.80 (VOICE-GUIDANCE-SILENT-FIX-01): 마지막 음성 진단 한 줄 — HudStreamingService 스냅샷·로그가 읽는다. */
        @Volatile var lastHealthLine: String = ""
        /** v0.99 (#10): 마지막 TTS 상세 진단 한 줄(준비·게이트·볼륨·BT 라우팅·마지막 speak 결과) — 피드백 JSON 용 */
        @Volatile var lastDiagnosticsLine: String = ""

        /** v0.92 (#1): 안경 오디오 우선 설정 값(기본 ON) — 차량 BT 연결 때도 안경 연결·안내음성 우선. */
        fun glassesPriorityEnabled(context: Context): Boolean = try {
            context.getSharedPreferences(PREFS_GLASSES, Context.MODE_PRIVATE)
                .getBoolean(
                    com.rokid.hud.shared.guide.BtGlassesPriorityPolicy.PREF_GLASSES_PRIORITY,
                    com.rokid.hud.shared.guide.BtGlassesPriorityPolicy.DEFAULT_GLASSES_PRIORITY
                )
        } catch (_: Exception) {
            com.rokid.hud.shared.guide.BtGlassesPriorityPolicy.DEFAULT_GLASSES_PRIORITY
        }

        fun setGlassesPriorityEnabled(context: Context, enabled: Boolean) {
            try {
                context.getSharedPreferences(PREFS_GLASSES, Context.MODE_PRIVATE).edit()
                    .putBoolean(com.rokid.hud.shared.guide.BtGlassesPriorityPolicy.PREF_GLASSES_PRIORITY, enabled).apply()
            } catch (_: Exception) {}
        }
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val handler = Handler(Looper.getMainLooper())

    private var a2dpProxy: BluetoothA2dp? = null
    private var headsetProxy: BluetoothHeadset? = null
    private var glassesDevice: BluetoothDevice? = null

    // ── v0.92 (#1 BT-GLASSES-PRIORITY-OVER-CAR-01): 차량 BT 연결 시 안경 우선 보호 ──
    /** 폰↔안경 SPP 세션이 살아 있는가 — 서비스가 연결 수 변화를 알려 준다. */
    @Volatile private var glassesSessionActive = false
    /** 차량 등 안경이 아닌 BT 기기가 붙어 있는가 */
    @Volatile var carBtConnected = false; private set
    @Volatile private var carDevice: BluetoothDevice? = null
    /** 차량 BT 가 붙는 순간 서비스가 안경으로 캐시 상태(경로·안내)를 다시 보내도록 알린다. */
    var onCarBtConnected: (() -> Unit)? = null
    /** API 31+ 에서 우리가 지정한 통신 장치(안경) — 해제 시 clearCommunicationDevice() */
    @Volatile private var preferredCommunicationDevice: android.media.AudioDeviceInfo? = null

    fun setGlassesSessionActive(active: Boolean) { glassesSessionActive = active }

    var tts: TextToSpeech? = null; private set
    var ttsReady = false; private set
    var a2dpConnected = false; private set
    var scoConnected = false; private set

    private var lastSpokenInstruction = ""
    /** v0.86 (VOICE-PREEMPT-AND-EXIT-ACK-01): 지금 회전 안내(`nav_step`)가 발화 중인지 · 그 문장이 임박 회전(≤150m·잠시 후)인지 */
    @Volatile private var navAnnouncementSpeaking = false
    @Volatile private var navImminentSpeaking = false

    /**
     * v0.86 (VOICE-PREEMPT-AND-EXIT-ACK-01): 발화 1건이 끝났을 때(onDone·onError·onStop) 알려 준다 —
     * 도착 종료 유예를 글자 수 추정 타이머가 아니라 **실제 발화 완료** 기준으로 넘기는 데 쓴다.
     * 콜백은 메인 스레드(handler)로 전달된다.
     */
    var onUtteranceFinished: ((String) -> Unit)? = null

    private fun notifyUtteranceFinished(utteranceId: String?) {
        val cb = onUtteranceFinished ?: return
        val id = utteranceId.orEmpty()
        try { handler.post { try { cb(id) } catch (_: Exception) {} } } catch (_: Exception) {}
    }

    /** v0.86: 경고(카메라·과속·보호구역 등) 발화의 큐 방식 — notice·임박 회전 안내를 끊지 않는다(도착 안내는 항상 FLUSH). */
    private fun alertQueueMode(text: String?): Int {
        if (GuidanceAudioPolicy.isArrivalVoice(text)) return TextToSpeech.QUEUE_FLUSH
        val notice = isGuidanceNoticePlaying() || pendingSpeech.hasPendingNotice()
        val imminent = speaking && navImminentSpeaking
        return when (GuidanceAudioPolicy.alertPreemptQueue(notice, imminent)) {
            GuidanceAudioPolicy.Queue.ADD -> TextToSpeech.QUEUE_ADD
            else -> TextToSpeech.QUEUE_FLUSH
        }
    }

    /** v2.23: "길안내를 시작하겠습니다." 같은 안내 음성을 읽는 중인지 — 그동안은 뒤따르는 안내를 끊지 않고 큐에 쌓는다. */
    @Volatile private var noticePlaying = false
    /** 위 콜백이 오지 않아도 이 시각이 지나면 플래그를 풀어 주는 안전장치. */
    @Volatile private var noticeUntilMs = 0L

    /** v6.1 N-18: 우리가 SCO/TTS 로 MODE_IN_COMMUNICATION 을 잡았는지 · 외부 VoIP 통화가 감지됐는지 */
    @Volatile private var ownCommunicationMode = false
    @Volatile private var externalVoipMode = false
    @Volatile private var applyingOwnMode = false

    // ── v0.80 (VOICE-GUIDANCE-SILENT-FIX-01): 간헐 무음 자가진단·복구 상태 ──
    /** TTS 엔진 오류 연속 횟수 — [com.rokid.hud.shared.guide.VoiceGuidanceHealthPolicy.ERROR_REINIT_THRESHOLD] 에 닿으면 엔진 재초기화 */
    @Volatile private var ttsErrorStreak = 0
    @Volatile private var lastTtsReinitMs = 0L
    // ── v0.85 (FIRST-RUN-AFTER-UPDATE-TTS-SILENT-FIX-01): 초기화 완료 전 발화 대기열 ──
    /** TextToSpeech init 을 요청한 시각(elapsedRealtime) — onInit 전까지 초기화 중으로 본다 */
    @Volatile private var ttsInitRequestedAtMs = 0L
    /** 초기화 중 들어온 발화를 버리지 않고 보관했다가 onInit 성공 뒤 순서대로 발화한다 */
    private val pendingSpeech = com.rokid.hud.shared.guide.PendingSpeechQueue()
    /** speaking=true 가 시작된 시각(ms, elapsedRealtime) — 멈춤 판정용 */
    @Volatile private var speakingSinceMs = 0L
    /** 볼륨 0 을 감지해 자동으로 올렸을 때의 원래 볼륨(복원용, -1 이면 올린 적 없음) */
    @Volatile private var volumeBoostedFrom = -1
    /** 마지막 발화 차단 이유 */
    @Volatile private var lastGateReason = "OK"
    @Volatile private var lastGateWhere = ""
    /** v0.99 (#10 `v0.99-VOICE-TTS-SILENT-DEBUG-01`): 마지막 TextToSpeech.speak() 반환값(0 SUCCESS · −1 ERROR) */
    @Volatile private var lastSpeakResult = Int.MIN_VALUE
    /** v0.99 (#10): 발화 실패 시 재시도 예약 횟수(진단) */
    @Volatile private var speakFailRetries = 0

    /** v0.99 (#10): TTS 파이프라인 진단 한 줄 — 피드백 JSON `ttsStatus` 필드에 그대로 싣는다(개인정보 없음). */
    fun ttsDiagnosticsLine(): String {
        val health = try { voiceHealthLine() } catch (_: Exception) { "voice=?" }
        return "$health lastSpeak=$lastSpeakResult speakRetries=$speakFailRetries gate=$lastGateReason@$lastGateWhere"
    }

    /**
     * v0.99 (#10): **발화 관문 + 결과 확인** — `tts?.speak` 가 null 이거나 ERROR 를 돌려주면 조용히 사라지던 문제를 막는다.
     *  - 엔진이 null 이면 재초기화를 요청하고 발화를 대기열에 넣는다(유실 0).
     *  - `speak()` 반환값이 SUCCESS 가 아니면 오류 누적·진단 기록 후 대기열에 넣고 엔진 재초기화를 시도한다.
     */
    private fun speakChecked(text: String, queueMode: Int, utteranceId: String, notice: Boolean = false): Boolean {
        val engine = tts
        if (engine == null) {
            Log.w(TAG, "TTS engine null — re-init for $utteranceId (${diagnosticsLine()})")
            ttsReady = false
            lastTtsReinitMs = 0L
            ttsInitRequestedAtMs = android.os.SystemClock.elapsedRealtime()
            ensureTtsAlive()
            lastGateReason = "TTS_NOT_READY"; lastGateWhere = "speak"
            deferIfInitializing(text, utteranceId, queueMode, notice)
            return false
        }
        val result = try {
            engine.speak(text, queueMode, null, utteranceId)
        } catch (e: Exception) {
            Log.w(TAG, "TTS speak threw: ${e.message}")
            TextToSpeech.ERROR
        }
        lastSpeakResult = result
        if (result != TextToSpeech.SUCCESS) {
            ttsErrorStreak++
            speakFailRetries++
            Log.w(TAG, "TTS speak ERROR($result) id=$utteranceId streak=$ttsErrorStreak (${diagnosticsLine()})")
            if (utteranceId == "nav_step") { navAnnouncementSpeaking = false; navImminentSpeaking = false }
            if (utteranceId == CAMERA_ALERT_ID) cameraAlertSpeaking = false
            if (utteranceId.startsWith(NOTICE_ID_PREFIX)) { noticePlaying = false; noticeUntilMs = 0L }
            // 실패한 발화를 버리지 않고 대기열에 넣는다(재초기화 onInit 뒤 flush)
            lastGateReason = "TTS_NOT_READY"; lastGateWhere = "speak"
            deferIfInitializing(text, utteranceId, queueMode, notice)
            if (com.rokid.hud.shared.guide.VoiceGuidanceHealthPolicy.needsReinit(ttsErrorStreak, Long.MAX_VALUE)) {
                ttsReady = false
                lastTtsReinitMs = 0L
                ensureTtsAlive()
            }
            return false
        }
        return true
    }

    /** v0.80: 지금 음성 파이프라인 상태 한 줄 — 로그·진단용(개인정보 없음). */
    fun voiceHealthLine(): String {
        val max = try { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) } catch (_: Exception) { -1 }
        val cur = try { audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) } catch (_: Exception) { -1 }
        val reason = try {
            com.rokid.hud.shared.guide.VoiceGuidanceHealthPolicy.silentReason(ttsReady, inCallOrRinging(), cur, max)
        } catch (_: Exception) { "OK" }
        val line = com.rokid.hud.shared.guide.VoiceGuidanceHealthPolicy.summary(
            reason, cur, max, ttsReady, speaking, isGuidanceNoticePlaying(), ttsErrorStreak, externalVoipMode
        )
        lastHealthLine = line
        return line
    }

    /**
     * v0.80 (VOICE-GUIDANCE-SILENT-FIX-01): 새 길안내(또는 모의주행) 시작 직전에 부른다 —
     * 이전 세션에서 굳은 VoIP 래치·발화 플래그·오류 누적을 초기화하고, TTS·볼륨이 살아 있는지 확인한다.
     * "내비 재작동 시 음성안내가 정상" 이던 간헐 무음을 세션 시작 시점마다 스스로 회복시킨다.
     */
    fun onNavigationSessionStart() {
        clearStaleVoipLatch()
        noticePlaying = false
        noticeUntilMs = 0L
        speaking = false
        speakingSinceMs = 0L
        ttsErrorStreak = 0
        lastSpokenInstruction = ""
        navAnnouncementSpeaking = false
        navImminentSpeaking = false
        pendingSpeech.clear()
        ensureTtsAlive()
        ensureAudibleVolume()
        Log.i(TAG, "voice session start (${voiceHealthLine()} | ${diagnosticsLine()})")
    }

    /** API 31+: 통화 모드 변화를 관찰해 외부 VoIP 통화(카카오톡·텔레그램 등)와 자체 라우팅을 구분한다. */
    private val modeChangedListener: Any? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        AudioManager.OnModeChangedListener { mode ->
            // v6.2: own 변경 직후 비동기로 도착한 지연 콜백(400ms 창)은 외부 VoIP 로 보지 않는다.
            //       세 모듈(VoiceNavigator·VoiceFieldReporter)의 own 모드도 OwnAudioModeGuard 로 공유한다.
            val now = android.os.SystemClock.elapsedRealtime()
            if (mode == AudioManager.MODE_NORMAL) {
                externalVoipMode = false
            } else if (OwnAudioModeGuard.isExternalVoipTransition(
                    mode, ownCommunicationMode || applyingOwnMode, now
                )
            ) {
                externalVoipMode = true
                Log.i(TAG, "audio route: external VoIP mode detected (${diagnosticsLine()})")
            }
        }
    } else null

    /** v6.2: 실기기 확정용 비식별 오디오 진단 한 줄(좌표·전화번호 없음). */
    fun diagnosticsLine(): String {
        val m = try { audioManager.mode } catch (_: Exception) { -1 }
        val sco = try { audioManager.isBluetoothScoOn } catch (_: Exception) { false }
        val music = try { audioManager.isMusicActive } catch (_: Exception) { false }
        val line = "mode=$m scoOn=$sco scoConnected=$scoConnected a2dp=$a2dpConnected music=$music " +
            "ownCommunication=$ownCommunicationMode voip=$externalVoipMode ownGuard=${OwnAudioModeGuard.heldCount()} " +
            "carBt=$carBtConnected glassesSession=$glassesSessionActive preferGlasses=${glassesPriorityEnabled(context)} " +
            "mirrorYield=false ttsReady=$ttsReady voiceGate=$lastGateReason@$lastGateWhere"
        lastDiagnosticsLine = line
        return line
    }

    /** v6.2 → v0.80: 발화가 막힌 이유 — `TTS_NOT_READY | CALL | VOLUME_ZERO | OK` (진단 로그용). */
    fun ttsGateReason(): String {
        val m = try { audioManager.mode } catch (_: Exception) { -1 }
        val cur = try { audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) } catch (_: Exception) { -1 }
        val max = try { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) } catch (_: Exception) { -1 }
        return when (com.rokid.hud.shared.guide.VoiceGuidanceHealthPolicy.silentReason(ttsReady, inCallOrRinging(), cur, max)) {
            com.rokid.hud.shared.guide.VoiceGuidanceHealthPolicy.TTS_NOT_READY -> "TTS_NOT_READY"
            com.rokid.hud.shared.guide.VoiceGuidanceHealthPolicy.IN_CALL -> "CALL(mode=$m,voip=$externalVoipMode)"
            com.rokid.hud.shared.guide.VoiceGuidanceHealthPolicy.VOLUME_ZERO -> "VOLUME_ZERO(cur=$cur,max=$max)"
            else -> "OK"
        }
    }

    // ── v0.80 (VOICE-GUIDANCE-SILENT-FIX-01): 발화 전 자가진단·복구 ──────────────────────────

    /** 굳은 VoIP 래치 해제 — NORMAL 인데 래치만 남았거나, 자체 SCO 가 아닌 스테일 통화모드가 남은 경우. */
    private fun clearStaleVoipLatch() {
        val m = try { audioManager.mode } catch (_: Exception) { AudioManager.MODE_NORMAL }
        val sco = try { audioManager.isBluetoothScoOn } catch (_: Exception) { false }
        if (com.rokid.hud.shared.guide.VoiceGuidanceHealthPolicy.shouldClearVoipLatch(
                externalVoipMode, m, ownCommunicationMode, sco
            )
        ) {
            externalVoipMode = false
            Log.i(TAG, "stale VoIP latch cleared (mode=$m sco=$sco own=$ownCommunicationMode)")
        }
    }

    /**
     * TTS 엔진이 죽었으면 다시 만든다 — 오류 누적·미준비 상태에서 쿨다운 간격으로 1회.
     * v0.85 (FIRST-RUN-AFTER-UPDATE-TTS-SILENT-FIX-01): **초기화 중(onInit 전 유예 안)에는 절대 재생성하지 않는다** —
     * 펌업 직후 첫 실행에서 아직 초기화 중인 엔진을 shutdown 해 무음이 되던 레이스를 막는다.
     */
    private fun ensureTtsAlive() {
        val now = android.os.SystemClock.elapsedRealtime()
        val initializing = com.rokid.hud.shared.guide.TtsInitQueuePolicy.isInitializing(
            ttsReady, ttsInitRequestedAtMs, now
        )
        val since = if (lastTtsReinitMs > 0L) now - lastTtsReinitMs else Long.MAX_VALUE
        if (!com.rokid.hud.shared.guide.TtsInitQueuePolicy.shouldReinit(ttsReady, initializing, ttsErrorStreak, since)) return
        lastTtsReinitMs = now
        ttsInitRequestedAtMs = now
        ttsErrorStreak = 0
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}
        ttsReady = false
        speaking = false
        try {
            tts = TextToSpeech(context, this)
            Log.i(TAG, "TTS engine re-init (attempt)")
        } catch (e: Exception) {
            ttsInitRequestedAtMs = 0L
            Log.w(TAG, "TTS engine re-init failed: ${e.message}")
        }
    }

    /** 미디어(안내) 볼륨이 0이면 들리게 올리고, 원래 값을 기억한다. */
    private fun ensureAudibleVolume() {
        try {
            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (com.rokid.hud.shared.guide.VoiceGuidanceHealthPolicy.needsVolumeFix(cur, max)) {
                val target = com.rokid.hud.shared.guide.VoiceGuidanceHealthPolicy.boostedVolume(cur, max)
                if (volumeBoostedFrom < 0) volumeBoostedFrom = cur
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                Log.i(TAG, "guidance volume 0 detected — boosted to $target/$max")
            }
        } catch (e: Exception) {
            Log.w(TAG, "guidance volume check failed: ${e.message}")
        }
    }

    /** v0.80: 자동으로 올린 볼륨을 원래(0)로 돌려놓는다 — 안내 종료·연결 해제 때. */
    fun restoreGuidanceVolume() {
        if (volumeBoostedFrom < 0) return
        try { audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, volumeBoostedFrom, 0) } catch (_: Exception) {}
        Log.i(TAG, "guidance volume restored to $volumeBoostedFrom")
        volumeBoostedFrom = -1
    }

    /**
     * v0.80: 발화 직전 공통 관문 — ① 굳은 VoIP 래치 해제 ② TTS 엔진 살아 있는지 확인(필요 시 재초기화)
     * ③ 통화 중이면 차단 ④ 볼륨 0 이면 올림. @return 발화해도 되면 true
     */
    private fun prepareSpeech(where: String): Boolean {
        clearStaleVoipLatch()
        // v0.80: speaking=true 가 25초 넘게 안 풀리면 엔진 멈춤으로 보고 재초기화 대상으로 표시
        val nowEl = android.os.SystemClock.elapsedRealtime()
        if (com.rokid.hud.shared.guide.VoiceGuidanceHealthPolicy.speakingStuck(speaking, speakingSinceMs, nowEl)) {
            Log.w(TAG, "TTS speaking stuck >25s — forcing engine re-init at $where")
            ttsErrorStreak = com.rokid.hud.shared.guide.VoiceGuidanceHealthPolicy.ERROR_REINIT_THRESHOLD
            ttsReady = false
            speaking = false
            speakingSinceMs = 0L
        }
        // v0.85 (FIRST-RUN-AFTER-UPDATE-TTS-SILENT-FIX-01): 초기화 완료 전이면 버리지 않고 대기열로 —
        //   호출부가 deferIfInitializing 으로 쌓아 두고 onInit 뒤 순서대로 발화한다.
        if (com.rokid.hud.shared.guide.TtsInitQueuePolicy.isInitializing(ttsReady, ttsInitRequestedAtMs, nowEl)) {
            lastGateReason = "TTS_INITIALIZING"; lastGateWhere = where
            return false
        }
        ensureTtsAlive()
        if (inCallOrRinging()) {
            lastGateReason = "CALL"; lastGateWhere = where
            logGateIfBlocked(where, "CALL")
            return false
        }
        ensureAudibleVolume()
        if (!ttsReady) {
            // v0.99 (#10): 방금 재초기화를 걸었으면 초기화 중으로 표시 — 발화는 대기열에 남겨 onInit 뒤 재생
            val initNow = com.rokid.hud.shared.guide.TtsInitQueuePolicy.isInitializing(
                ttsReady, ttsInitRequestedAtMs, android.os.SystemClock.elapsedRealtime()
            )
            lastGateReason = if (initNow) "TTS_INITIALIZING" else "TTS_NOT_READY"
            lastGateWhere = where
            logGateIfBlocked(where, lastGateReason)
            return false
        }
        lastGateReason = "OK"; lastGateWhere = where
        return true
    }

    /**
     * v0.85 (FIRST-RUN-AFTER-UPDATE-TTS-SILENT-FIX-01): TTS 가 아직 초기화 중이라 [prepareSpeech] 가 막은 경우,
     * 발화를 버리지 않고 대기열에 넣는다. 넣었으면 true.
     */
    private fun deferIfInitializing(text: String, utteranceId: String, queueMode: Int, notice: Boolean = false): Boolean {
        // v0.99 (#10): 초기화 중(TTS_INITIALIZING)뿐 아니라 엔진 미준비(TTS_NOT_READY)·speak ERROR 도 대기열에 넣어
        //   onInit 성공 뒤 순서대로 재생한다(조용히 사라지는 발화 0).
        if (lastGateReason != "TTS_INITIALIZING" && lastGateReason != "TTS_NOT_READY") return false
        if (text.isBlank()) return false
        val added = pendingSpeech.add(
            com.rokid.hud.shared.guide.TtsInitQueuePolicy.PendingUtterance(
                text = text, utteranceId = utteranceId, queueMode = queueMode,
                notice = notice, queuedAtMs = System.currentTimeMillis()
            )
        )
        if (added) Log.i(TAG, "TTS initializing — utterance queued id=$utteranceId (${pendingSpeech.size} pending)")
        return true
    }

    /** v0.85: onInit 성공 직후 대기열에 쌓인 발화를 순서대로 내보낸다(안내 시작 notice 가 먼저면 뒤따르는 안내는 QUEUE_ADD). */
    private fun flushPendingSpeech() {
        val nowMs = System.currentTimeMillis()
        val items = pendingSpeech.drainFresh(nowMs)
        if (items.isEmpty()) return
        Log.i(TAG, "TTS init complete — flushing ${items.size} queued utterance(s)")
        ensureAudibleVolume()
        ensureAudioRouted()
        var noticeActive = false
        for (u in items) {
            if (u.notice) {
                noticePlaying = true
                noticeUntilMs = nowMs + 900L + u.text.length * 220L
                noticeActive = true
            }
            if (u.utteranceId == CAMERA_ALERT_ID) cameraAlertSpeaking = true
            val queue = if (!u.notice && noticeActive) TextToSpeech.QUEUE_ADD else u.queueMode
            try {
                val r = tts?.speak(u.text, queue, null, u.utteranceId) ?: TextToSpeech.ERROR
                lastSpeakResult = r
                if (r != TextToSpeech.SUCCESS) Log.w(TAG, "TTS flush speak ERROR($r) id=${u.utteranceId}")
            } catch (e: Exception) {
                Log.w(TAG, "TTS flush speak threw: ${e.message}")
            }
        }
    }

    private var lastGateLogMs = 0L
    private fun logGateIfBlocked(where: String, reason: String) {
        if (reason == "OK") return
        val now = System.currentTimeMillis()
        if (now - lastGateLogMs < 1_000L) return
        lastGateLogMs = now
        Log.i(TAG, "TTS blocked at $where reason=$reason (${diagnosticsLine()})")
    }

    /**
     * v6.0 S6-02: 통화·벨소리 중인가 — 이 동안은 TTS 를 내보내지 않는다.
     * v6.1 N-18: VoIP 통화(MODE_IN_COMMUNICATION)도 통화로 보되, 자체 SCO/TTS 라우팅은 통화가 아니다.
     * v6.2: 우리가 잡지 않은 MODE_IN_COMMUNICATION(이전 프로세스 잔류·스테일)은 통화로 보지 않는다.
     *       외부 VoIP 래치(`externalVoipMode`)가 있을 때만 차단한다.
     */
    private fun inCallOrRinging(): Boolean {
        val m = try { audioManager.mode } catch (_: Exception) { AudioManager.MODE_NORMAL }
        val own = ownCommunicationMode && !externalVoipMode
        val stalePossible = !externalVoipMode && !OwnAudioModeGuard.isHeld()
        return ExternalCallAudioPolicy.isBlocked(
            m, ownCommunicationRoute = own, externalVoipSeen = externalVoipMode,
            treatUnownedCommunicationAsStale = stalePossible
        )
    }

    private val scoReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            // v6.0 A6-02/S6-05: A2DP 방송이 SCO 상태를 false 로 덮지 않게 SCO 액션만 처리한다
            if (intent.action != AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED) return
            val state = intent.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, -1)
            Log.i(TAG, "SCO state: $state")
            scoConnected = (state == AudioManager.SCO_AUDIO_STATE_CONNECTED)
        }
    }

    private val a2dpReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
            val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
            val name = try { device?.name } catch (_: Exception) { "?" }
            Log.i(TAG, "A2DP state change: $state device=$name")
            // v0.92 (#1): 안경 A2DP 가 아니면(차량 A2DP 등) `a2dpConnected` 를 덮지 않는다 —
            //   차량 A2DP 연결이 안경 A2DP 연결 상태로 오인되던 것 수정.
            val addr = try { device?.address } catch (_: Exception) { null }
            val glassesAddr = try { glassesDevice?.address } catch (_: Exception) { null }
            val isGlasses = addr == null || glassesAddr == null || addr.equals(glassesAddr, true)
            if (!isGlasses) {
                val connected = state == BluetoothProfile.STATE_CONNECTED
                carBtConnected = connected
                carDevice = if (connected) device else null
                if (connected) onCarOrOtherBtConnected(addr ?: name ?: "?")
                return
            }
            a2dpConnected = (state == BluetoothProfile.STATE_CONNECTED)
        }
    }

    /** v0.92 (#1): 차량/HFP 등 안경 외 BT 기기 연결 감지 — 안경 우선 라우팅 재적용 + 서비스에 캐시 재전송 알림. */
    private val carBtReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val action = intent.action ?: return
            if (!com.rokid.hud.shared.guide.BtGlassesPriorityPolicy.isCarBtEvent(action)) return
            val device = try { intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) } catch (_: Exception) { null }
            val addr = try { device?.address } catch (_: Exception) { null }
            val glassesAddr = try { glassesDevice?.address } catch (_: Exception) { null }
            val isGlasses = addr != null && glassesAddr != null && addr.equals(glassesAddr, true)
            val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
            val connected = when (action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> true
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> false
                BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED -> state == BluetoothAdapter.STATE_CONNECTED
                else -> state == BluetoothProfile.STATE_CONNECTED
            }
            if (isGlasses) {
                if (connected) ensureAudioRouted()
                return
            }
            Log.i(TAG, "car/other BT $action connected=$connected addr=$addr")
            if (connected) {
                carBtConnected = true
                carDevice = device
                onCarOrOtherBtConnected(addr ?: "?")
            } else {
                carBtConnected = false
                if (carDevice == device) carDevice = null
            }
        }
    }

    /**
     * v0.92 (#1): 차량 BT 가 붙었을 때 — ① 안경 오디오 우선이면 안경 라우팅을 다시 잡고
     * ② 서비스에 알려 안경 SPP 로 캐시 상태(경로·안내)를 즉시 재전송한다(SPP 데이터 링크는 끊지 않는다).
     * Android OS 정책상 차량 HFP 통화(SCO)는 OS 가 강제 전환할 수 있다(한계 — 미디어·TTS 만 우리가 선호).
     */
    private fun onCarOrOtherBtConnected(addr: String) {
        val prefer = glassesPriorityEnabled(context)
        Log.i(TAG, "car BT connected ($addr) — glassesSession=$glassesSessionActive preferGlasses=$prefer " + diagnosticsLine())
        if (com.rokid.hud.shared.guide.BtGlassesPriorityPolicy.shouldKeepGlassesAudio(glassesSessionActive, prefer)) {
            applyGlassesPriorityRouting()
        }
        if (com.rokid.hud.shared.guide.BtGlassesPriorityPolicy.shouldResendCachedState(glassesSessionActive)) {
            try { onCarBtConnected?.invoke() } catch (_: Exception) {}
        }
    }

    /**
     * v0.92 (#1): 안경 오디오 우선 라우팅 — 안경 A2DP 가 붙어 있으면 그대로, 없으면 API 31+ 통신 장치를 안경으로
     * 지정하거나 안경 A2DP 재연결을 시도한다. 설정 OFF·안경 세션 없음이면 아무 것도 하지 않는다(기존 차량 우선 유지).
     */
    private fun applyGlassesPriorityRouting() {
        val prefer = glassesPriorityEnabled(context)
        if (!com.rokid.hud.shared.guide.BtGlassesPriorityPolicy.shouldKeepGlassesAudio(glassesSessionActive, prefer)) return
        if (a2dpConnected) {
            Log.i(TAG, "glasses priority: keep glasses A2DP")
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val devices = audioManager.availableCommunicationDevices
                val pick = devices.firstOrNull {
                    it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                } ?: devices.firstOrNull {
                    it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                }
                if (pick != null) {
                    val ok = audioManager.setCommunicationDevice(pick)
                    preferredCommunicationDevice = pick
                    Log.i(TAG, "glasses priority: setCommunicationDevice type=${pick.type} ok=$ok")
                }
            } catch (e: Exception) {
                Log.w(TAG, "glasses priority: setCommunicationDevice failed: ${e.message}")
            }
        }
        // 안경 A2DP 가 끊겨 있으면 안경 기기로 다시 연결을 시도한다(차량으로 보내지 않는다).
        glassesDevice?.let { connectA2dp(it) }
    }

    fun init() {
        // v6.2: 이전 프로세스/업데이트 전에 남은 스테일 MODE_IN_COMMUNICATION 을 부팅 시 되돌린다
        //       (SCO 가 꺼져 있는데 통화 모드만 남아 있으면 v6.1 inCallOrRinging 이 모든 TTS 를 막았다).
        try {
            if (audioManager.mode == AudioManager.MODE_IN_COMMUNICATION && !audioManager.isBluetoothScoOn) {
                audioManager.mode = AudioManager.MODE_NORMAL
                externalVoipMode = false
                Log.i(TAG, "audio route: stale MODE_IN_COMMUNICATION reset to NORMAL on init")
            }
        } catch (e: Exception) {
            Log.w(TAG, "audio mode reset failed: ${e.message}")
        }
        ttsInitRequestedAtMs = android.os.SystemClock.elapsedRealtime()
        tts = TextToSpeech(context, this)
        Log.i(TAG, "audio route init (${diagnosticsLine()})")

        // v6.0 A6-02: SCO 리시버와 A2DP 리시버의 액션을 분리한다
        context.registerReceiver(scoReceiver, IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED))
        context.registerReceiver(a2dpReceiver, IntentFilter(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED))
        // v0.92 (#1): 차량 BT(ACL/HFP/어댑터 연결) 감지 — 안경 우선 라우팅·SPP 캐시 재전송
        try {
            val carFilter = IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
                addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            }
            context.registerReceiver(carBtReceiver, carFilter)
        } catch (e: Exception) {
            Log.w(TAG, "car BT receiver register failed: ${e.message}")
        }
        // v6.1 N-18: 외부 VoIP 통화 감지 리스너(API 31+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (modeChangedListener as? AudioManager.OnModeChangedListener)?.let {
                try { audioManager.addOnModeChangedListener(context.mainExecutor, it) } catch (_: Exception) {}
            }
        }

        resolveGlassesDevice()
        requestBluetoothProfiles()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            // Korean voice first (navigation instructions and overspeed warnings are Korean);
            // fall back to English if the phone has no Korean TTS voice installed.
            val ko = tts?.setLanguage(Locale.KOREAN)
            var ok = ko != TextToSpeech.LANG_MISSING_DATA && ko != TextToSpeech.LANG_NOT_SUPPORTED
            if (!ok) {
                val en = tts?.setLanguage(Locale.US)
                ok = en != TextToSpeech.LANG_MISSING_DATA && en != TextToSpeech.LANG_NOT_SUPPORTED
            }
            ttsReady = ok
            // v0.85 (FIRST-RUN-AFTER-UPDATE-TTS-SILENT-FIX-01): 초기화 완료 — 이후 ensureTtsAlive 가 재생성하지 않는다
            ttsInitRequestedAtMs = 0L
            ttsErrorStreak = 0
            speakFailRetries = 0
            lastSpeakResult = Int.MIN_VALUE
            // v6.3 10③: 사용자가 고른 목소리·속도·높낮이 반영
            try { applyVoiceSettings() } catch (_: Exception) {}
            // v6.3 N-P1-01: 폰 TTS 준비 결과를 서비스가 phoneTtsActive 로 안경에 알리게 한다.
            try { onTtsReadyChanged?.invoke(ok) } catch (_: Exception) {}
            Log.i(TAG, "TTS ready=$ttsReady")

            tts?.setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build())

            // v2.23: 안내 시작·종료 음성이 끝난 시점을 알아 "길안내를 시작하겠습니다"가 첫 안내에 끊기지 않게 한다.
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    speaking = true
                    speakingSinceMs = android.os.SystemClock.elapsedRealtime()
                }

                override fun onDone(utteranceId: String?) {
                    if (utteranceId?.startsWith(NOTICE_ID_PREFIX) == true) noticePlaying = false
                    if (utteranceId == CAMERA_ALERT_ID) cameraAlertSpeaking = false
                    if (utteranceId == null || utteranceId == "nav_step") { navAnnouncementSpeaking = false; navImminentSpeaking = false }
                    speaking = false
                    speakingSinceMs = 0L
                    if (ttsErrorStreak > 0) ttsErrorStreak = 0
                    notifyUtteranceFinished(utteranceId) // v0.86: 실제 발화 완료 통지(도착 종료 유예 onDone 기반)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId?.startsWith(NOTICE_ID_PREFIX) == true) noticePlaying = false
                    if (utteranceId == CAMERA_ALERT_ID) cameraAlertSpeaking = false
                    if (utteranceId == null || utteranceId == "nav_step") { navAnnouncementSpeaking = false; navImminentSpeaking = false }
                    speaking = false
                    speakingSinceMs = 0L
                    notifyUtteranceFinished(utteranceId) // v0.86: 오류로 끝나도 종료 유예를 막지 않는다
                    // v0.80 (VOICE-GUIDANCE-SILENT-FIX-01): 오류 누적 → 일정 횟수 넘으면 엔진 재초기화
                    ttsErrorStreak++
                    Log.w(TAG, "TTS utterance error (streak=$ttsErrorStreak id=$utteranceId)")
                    if (com.rokid.hud.shared.guide.VoiceGuidanceHealthPolicy.needsReinit(ttsErrorStreak, Long.MAX_VALUE)) {
                        ttsReady = false
                        ensureTtsAlive()
                    }
                }

                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    if (utteranceId?.startsWith(NOTICE_ID_PREFIX) == true) noticePlaying = false
                    if (utteranceId == CAMERA_ALERT_ID) cameraAlertSpeaking = false
                    if (utteranceId == null || utteranceId == "nav_step") { navAnnouncementSpeaking = false; navImminentSpeaking = false }
                    speaking = false
                    notifyUtteranceFinished(utteranceId) // v0.86: 중단도 완료로 통지
                    speakingSinceMs = 0L
                }
            })
            // v0.85 (FIRST-RUN-AFTER-UPDATE-TTS-SILENT-FIX-01): 초기화 전에 도착해 쌓아 둔 발화를 지금 순서대로 발화한다
            //   (첫 실행·길안내 시작 멘트 유실 방지). 소리 크기·BT 라우팅도 이 시점에 다시 맞춘다.
            if (ok) {
                ensureAudibleVolume()
                flushPendingSpeech()
            }
        } else {
            Log.w(TAG, "TTS init failed: $status")
            ttsInitRequestedAtMs = 0L
            // v0.99 (#10): 실패 뒤 60초 쿨다운에 갇혀 모든 안내가 무음이 되던 문제 — 다음 발화 시 즉시 재시도 가능하게
            lastTtsReinitMs = 0L
            try { onTtsReadyChanged?.invoke(false) } catch (_: Exception) {}
            // v0.85: 초기화 실패 — 대기 중인 발화가 있으면 1.2초 뒤 한 번 더 초기화를 시도한다
            if (pendingSpeech.size > 0) {
                handler.postDelayed({
                    try {
                        ttsInitRequestedAtMs = android.os.SystemClock.elapsedRealtime()
                        ensureTtsAlive()
                    } catch (_: Exception) {}
                }, 1_200L)
            }
        }
    }

    // ── v6.3 10③: 안내 목소리·속도 선택(폰 내장 TTS) ─────────────────────────
    /** v6.3: 폰 TTS 가 지금 발화 중인지 — 진단·안경 TTS 폴백 판정에 쓴다. */
    @Volatile var speaking: Boolean = false
        private set
    /** v6.3 N-P1-01: 폰 TTS 준비 상태가 바뀌면 알린다(서비스가 안경에 phoneTtsActive 재전송). */
    @Volatile var onTtsReadyChanged: ((Boolean) -> Unit)? = null

    /** v6.3 10③: 설정된 목소리(이름)·말하기 속도·높낮이를 TTS 에 적용한다. 비용 0원 — 기기 내장 TTS. */
    fun applyVoiceSettings() {
        val t = tts ?: return
        if (!ttsReady) return
        try {
            val prefs = context.getSharedPreferences(V63Settings.PREFS, Context.MODE_PRIVATE)
            val voiceName = prefs.getString(V63Settings.KEY_TTS_VOICE, "") ?: ""
            if (voiceName.isNotBlank()) {
                val match = t.voices?.firstOrNull { it.name == voiceName }
                if (match != null) t.voice = match
            } else {
                // 기본: 한국어 음성 중 품질 기본값
                t.setLanguage(Locale.KOREAN)
            }
            val rate = prefs.getFloat(V63Settings.KEY_TTS_RATE, 1.0f).coerceIn(V63Settings.MIN_RATE, V63Settings.MAX_RATE)
            val pitch = prefs.getFloat(V63Settings.KEY_TTS_PITCH, 1.0f).coerceIn(V63Settings.MIN_PITCH, V63Settings.MAX_PITCH)
            t.setSpeechRate(rate)
            t.setPitch(pitch)
            Log.i(TAG, "TTS voice=${t.voice?.name ?: "default"} rate=$rate pitch=$pitch")
        } catch (e: Exception) {
            Log.w(TAG, "TTS voice settings apply failed: ${e.message}")
        }
    }

    /** v6.3 10③: 고를 수 있는 한국어 음성 목록(이름·표시명). */
    fun availableVoices(): List<Pair<String, String>> = try {
        tts?.voices?.filter { it.locale.language == "ko" }?.map { it.name to (it.name + " (" + it.locale.toLanguageTag() + ")") }?.sortedBy { it.first }
            ?: emptyList()
    } catch (_: Exception) { emptyList() }

    fun connectAudio() {
        resolveGlassesDevice()
        val device = glassesDevice
        if (device == null) {
            Log.w(TAG, "No glasses device resolved — cannot connect audio")
            return
        }

        connectA2dp(device)
        connectHeadset(device)

        handler.postDelayed({
            if (!a2dpConnected) {
                Log.i(TAG, "A2DP not connected, trying SCO fallback")
                startSco()
            }
        }, 3000)
    }

    /**
     * v2.24: 차량 길안내 음성 — 폰이 만든 **완성 문장**을 그대로 읽는다.
     *
     * v2.23까지는 `speak(instruction, distance)` 가 `"우회전, 1.2킬로미터 후"` 처럼 거리를 뒤에 붙이고
     * `if (instruction == lastSpokenInstruction) return` 으로 한 스텝에 한 번만 막았다.
     * v2.24부터는 [StepVoiceTracker] 가 `"약 1.2킬로미터 앞, 만수사거리 방면 우회전입니다."` 처럼
     * 순서가 바른 문장을 스텝·거리 구간마다 만들어 넘긴다(중복 방지도 그쪽에서 한다).
     * 여기서 문장이 같다고 막으면 연속 두 번 같은 안내문구인 회전까지 사라지므로 막지 않는다.
     */
    fun speakDrivingAnnouncement(text: String) {
        // v0.80 (VOICE-GUIDANCE-SILENT-FIX-01): 굳은 VoIP 래치 해제 · TTS 재초기화 · 볼륨 0 복구를 거친다
        if (!prepareSpeech("speak")) {
            if (deferIfInitializing(text, "nav_step", followUpQueueMode())) return
            return
        }
        if (text.isBlank()) return
        lastSpokenInstruction = text
        // v0.92 (OPT-09): 큐 결정은 이전 발화 상태 기준으로 먼저 계산한다(새 문장 플래그로 덮기 전에).
        val queue = followUpQueueMode()
        // v0.86: 발화 중인 회전 안내가 임박(≤150m·잠시 후)이면 경고가 끊지 않는다
        navAnnouncementSpeaking = true
        navImminentSpeaking = GuidanceAudioPolicy.isImminentTurnAnnouncement(text)
        ensureAudioRouted()
        speakChecked(text, queue, "nav_step")
    }

    /**
     * Speaks an alert (e.g. overspeed warning or school zone).
     * v0.86 (VOICE-PREEMPT-AND-EXIT-ACK-01): notice 나 임박 회전 안내가 발화 중이면 `QUEUE_ADD` 로 이어 읽어
     * 회전 안내의 중간 절단·미재낭독을 막는다(도착 안내는 항상 FLUSH).
     */
    fun speakAlert(text: String) {
        // v0.80 (VOICE-GUIDANCE-SILENT-FIX-01): 굳은 VoIP 래치 해제 · TTS 재초기화 · 볼륨 0 복구를 거친다
        val queue = alertQueueMode(text)
        if (!prepareSpeech("speak")) {
            if (deferIfInitializing(text, "overspeed_alert", queue)) return
            return
        }
        ensureAudioRouted()
        cameraAlertSpeaking = false
        speakChecked(text, queue, "overspeed_alert")
    }

    /** v0.86: 도착 안내 전용 발화 — 항상 즉시 읽고(FLUSH), 발화 id 를 `arrival_voice` 로 남긴다. */
    fun speakArrivalAnnouncement(text: String) {
        if (!prepareSpeech("speak")) {
            if (deferIfInitializing(text, "arrival_voice", TextToSpeech.QUEUE_FLUSH)) return
            return
        }
        if (text.isBlank()) return
        ensureAudioRouted()
        cameraAlertSpeaking = false
        speakChecked(text, TextToSpeech.QUEUE_FLUSH, "arrival_voice")
    }

    /** v0.81: 카메라 경고 전용 발화 id — 통과 시 이 발화만 골라 중단한다 */
    val CAMERA_ALERT_ID = "camera_alert"
    /** v0.81: 카메라 경고 TTS 가 지금 재생 중인지 */
    @Volatile var cameraAlertSpeaking: Boolean = false
        private set

    /**
     * v0.81 (CAM-PASS-STOP-ALL-ALERT-01): **단속카메라 경고 전용 발화** — 지금 발화 중인 카메라 경고만 골라 끊을 수 있게
     * 별도 utterance id([CAMERA_ALERT_ID])로 읽는다. 카메라를 통과하면 [stopCameraAlertSpeech] 가 이 발화만 멈춘다.
     */
    fun speakCameraAlert(text: String) {
        // v0.86 (VOICE-PREEMPT-AND-EXIT-ACK-01): notice·임박 회전 안내 중이면 QUEUE_ADD(끝나고 이어 읽기), 아니면 FLUSH
        val queue = alertQueueMode(text)
        if (!prepareSpeech("speak")) {
            if (deferIfInitializing(text, CAMERA_ALERT_ID, queue)) return
            return
        }
        ensureAudioRouted()
        cameraAlertSpeaking = true
        if (!speakChecked(text, queue, CAMERA_ALERT_ID)) cameraAlertSpeaking = false
    }

    /** 지금 재생 중인 것이 카메라 경고 TTS 이면 즉시 멈춘다 — 다른 길안내 발화는 건드리지 않는다. */
    fun stopCameraAlertSpeech() {
        if (!cameraAlertSpeaking) return
        try { tts?.stop() } catch (_: Exception) {}
        cameraAlertSpeaking = false
    }

    /**
     * v2.23: 길안내 시작·종료 음성 안내 — "길안내를 시작하겠습니다." / "길안내를 마칩니다.".
     *
     * 시작 안내는 곧바로 이어지는 첫 안내 문장에 끊기면 안 되므로, 읽는 동안에는 뒤따르는 안내를
     * [TextToSpeech.QUEUE_ADD] 로 쌓아 순서대로 들려준다([isGuidanceNoticePlaying] 참고).
     * 도착 안내("목적지에 도착하였습니다.") 뒤에 오는 종료 안내는 [appendAfterCurrent] 로 이어 읽는다.
     */
    fun speakGuidanceNotice(text: String, appendAfterCurrent: Boolean = false) {
        speakNoticeWithId(text, appendAfterCurrent, NOTICE_ID_PREFIX + System.currentTimeMillis())
    }

    /**
     * v0.95 (#11 V95-ARRIVAL-EXIT-SETTING-ACK-TTS-01): **도착 종료 문구(`안내를 종료합니다.`) 전용 발화** —
     * 발화 id 를 `guidance_notice_arrival_end_…` 로 남겨, 도착 안내(`guidance_notice_…`)가 끝난 것과 구분한다.
     */
    fun speakArrivalEndNotice(text: String, appendAfterCurrent: Boolean = true) {
        speakNoticeWithId(text, appendAfterCurrent, ArrivalExitTimingPolicy.ARRIVAL_END_UTTERANCE_PREFIX + System.currentTimeMillis())
    }

    private fun speakNoticeWithId(text: String, appendAfterCurrent: Boolean, utteranceId: String) {
        val queue = if (appendAfterCurrent) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH
        // v0.80 (VOICE-GUIDANCE-SILENT-FIX-01): 굳은 VoIP 래치 해제 · TTS 재초기화 · 볼륨 0 복구를 거친다
        if (!prepareSpeech("speak")) {
            // v0.85: 초기화 완료 전 — 시작 멘트도 버리지 않고 대기열에 넣는다(notice 로 보관)
            if (deferIfInitializing(text, utteranceId, queue, notice = true)) return
            return
        }
        if (text.isBlank()) return
        ensureAudioRouted()
        noticePlaying = true
        // 콜백이 유실되더라도 1~2초 뒤에는 풀리는 안전장치(한국어 기준 대략 글자당 220ms).
        noticeUntilMs = System.currentTimeMillis() + 900L + text.length * 220L
        if (!speakChecked(text, queue, utteranceId, notice = true)) {
            noticePlaying = false
            noticeUntilMs = 0L
        }
    }

    /** v2.23: 지금 안내 시작·종료 음성을 읽는 중인지 — 경로 요약을 생략할지 판단할 때도 쓴다. */
    fun isGuidanceNoticePlaying(): Boolean =
        noticePlaying && System.currentTimeMillis() < noticeUntilMs

    /**
     * v3.6: 지금 읽고 있거나 큐에 쌓인 음성을 모두 멈추고 지운다 — 실제 길안내 ↔ 가상 테스트를 전환할 때
     * 섞인 음성이 겹치지 않게 한다.
     */
    fun stopSpeech() {
        val now = android.os.SystemClock.elapsedRealtime()
        val stuck = com.rokid.hud.shared.guide.VoiceGuidanceHealthPolicy.speakingStuck(speaking, speakingSinceMs, now)
        try { tts?.stop() } catch (_: Exception) {}
        speaking = false
        speakingSinceMs = 0L
        noticePlaying = false
        noticeUntilMs = 0L
        lastSpokenInstruction = ""
        cameraAlertSpeaking = false
        navAnnouncementSpeaking = false
        navImminentSpeaking = false
        // v0.99 (#10): TTS 초기화 중에는 대기열을 비우지 않는다 — 초기화 전에 들어온 시작 멘트·첫 안내가 사라지던 유실 방지
        if (!com.rokid.hud.shared.guide.TtsInitQueuePolicy.isInitializing(
                ttsReady, ttsInitRequestedAtMs, android.os.SystemClock.elapsedRealtime()
            )
        ) pendingSpeech.clear()
        // v0.80 (VOICE-GUIDANCE-SILENT-FIX-01): 발화가 비정상적으로 오래(≥25초) 멈춰 있었다면 다음 발화 전에 엔진을 재초기화한다
        if (stuck) {
            Log.w(TAG, "TTS speaking stuck >25s — scheduling engine re-init")
            ttsErrorStreak = com.rokid.hud.shared.guide.VoiceGuidanceHealthPolicy.ERROR_REINIT_THRESHOLD
            ttsReady = false
        }
    }

    /** v0.75 (VOICE-DUCK-01): 지금 TTS 가 말하고 있는지 — 원터치 음성 제보 덕킹 판단용. */
    fun isSpeakingNow(): Boolean = speaking || isGuidanceNoticePlaying()

    /** 안내 음성을 읽는 동안에는 앞 문장을 끊지 않고 큐에 쌓는다. */
    private fun followUpQueueMode(): Int =
        if (pendingSpeech.hasPendingNotice() ||
            GuidanceAudioPolicy.queueForFollowUp(isGuidanceNoticePlaying()) == GuidanceAudioPolicy.Queue.ADD ||
            // v0.92 (OPT-09): 임박 회전 안내가 발화 중이고 다음도 임박 안내면 ADD — 짧은 연속 회전 문장이 잘리지 않게
            GuidanceAudioPolicy.imminentGuidanceQueue(speaking, navAnnouncementSpeaking && navImminentSpeaking) == GuidanceAudioPolicy.Queue.ADD
        ) {
            TextToSpeech.QUEUE_ADD
        } else {
            TextToSpeech.QUEUE_FLUSH
        }

    /**
     * v2.21: 도보 음성 안내 — 폰이 만든 완성 문장을 그대로 읽는다.
     * "직진 80미터 후 우회전입니다" · "30미터 앞 좌회전입니다" · "지금 우회전하세요" 처럼 이미 다듬어진 문장이라
     * [speak] 처럼 거리 문구를 뒤에 붙이지 않는다. 도보 안내는 최신 문장이 중요하므로 앞 문장을 끊고 읽는다.
     */
    fun speakWalkAnnouncement(text: String) {
        // v0.80 (VOICE-GUIDANCE-SILENT-FIX-01): 굳은 VoIP 래치 해제 · TTS 재초기화 · 볼륨 0 복구를 거친다
        if (!prepareSpeech("speak")) {
            if (deferIfInitializing(text, "walk_step", followUpQueueMode())) return
            return
        }
        if (text.isBlank()) return
        // 중복 방지는 문장을 만든 쪽(WalkVoiceAnnouncer)이 스텝·단계별로 한다 —
        // 여기서 문장이 같다고 막으면 연속 두 번 우회전 같은 정당한 안내까지 사라진다.
        lastSpokenInstruction = text
        ensureAudioRouted()
        speakChecked(text, followUpQueueMode(), "walk_step")
    }

    /** Queues a summary announcement after the current instruction. */
    fun speakSummary(text: String) {
        // v0.80 (VOICE-GUIDANCE-SILENT-FIX-01): 굳은 VoIP 래치 해제 · TTS 재초기화 · 볼륨 0 복구를 거친다
        if (!prepareSpeech("speak")) {
            if (deferIfInitializing(text, "route_summary", TextToSpeech.QUEUE_ADD)) return
            return
        }
        ensureAudioRouted()
        speakChecked(text, TextToSpeech.QUEUE_ADD, "route_summary")
    }

    /**
     * 대중교통 정류장/역 안내. 정류장당 1회만 호출되며, 지금 들리는 안내를 끊고 즉시 읽는다.
     * v3.7: 자동 승차 확인 안내(`…탑승한 것으로 확인되어 안내를 시작합니다.`)는 앞 안내를 끊지 않고
     *       `GuidanceAudioPolicy.autoBoardingQueue()`(항상 `QUEUE_ADD`)로 이어 읽는다.
     */
    fun speakTransit(text: String) {
        // v0.80 (VOICE-GUIDANCE-SILENT-FIX-01): 굳은 VoIP 래치 해제 · TTS 재초기화 · 볼륨 0 복구를 거친다
        if (!prepareSpeech("speak")) {
            val q0 = if (GuidanceAudioPolicy.isAutoBoardingVoice(text)) TextToSpeech.QUEUE_ADD else followUpQueueMode()
            if (deferIfInitializing(text, "transit_stop", q0)) return
            return
        }
        if (text.isBlank()) return
        ensureAudioRouted()
        val queue = if (GuidanceAudioPolicy.isAutoBoardingVoice(text) &&
            GuidanceAudioPolicy.autoBoardingQueue() == GuidanceAudioPolicy.Queue.ADD
        ) {
            TextToSpeech.QUEUE_ADD
        } else if (GuidanceAudioPolicy.isTransitTransferVoice(text) &&
            GuidanceAudioPolicy.transitTransferQueue(speaking) == GuidanceAudioPolicy.Queue.ADD
        ) {
            // v0.90 (#8): 환승 도보 진입 안내는 앞서 읽던 하차 안내를 끊지 않고 이어 읽는다
            TextToSpeech.QUEUE_ADD
        } else {
            followUpQueueMode()
        }
        speakChecked(text, queue, "transit_stop")
    }

    /**
     * v3.5: 대중교통 **실시간 도착 예정** 안내 — `약 3분 후 72번 버스 도착 예정입니다.`
     * 바로 앞의 정류장 도착·승차 안내를 끊지 않도록 `GuidanceAudioPolicy.transitArrivalQueue()`
     * (= 항상 `QUEUE_ADD`) 로 이어 읽는다.
     */
    fun speakTransitArrival(text: String) {
        // v0.80 (VOICE-GUIDANCE-SILENT-FIX-01): 굳은 VoIP 래치 해제 · TTS 재초기화 · 볼륨 0 복구를 거친다
        if (!prepareSpeech("speak")) {
            if (deferIfInitializing(text, "transit_arrival", TextToSpeech.QUEUE_ADD)) return
            return
        }
        if (text.isBlank()) return
        ensureAudioRouted()
        val queue = if (GuidanceAudioPolicy.transitArrivalQueue() == GuidanceAudioPolicy.Queue.ADD) {
            TextToSpeech.QUEUE_ADD
        } else {
            TextToSpeech.QUEUE_FLUSH
        }
        speakChecked(text, queue, "transit_arrival")
    }

    /**
     * v2.17: 폰 앱에서 안경 연결을 끊을 때 블루투스 오디오 경로(A2DP·헤드셋)도 함께 닫는다.
     * TTS·브로드캐스트 수신기는 그대로 두어 '스트리밍 시작'으로 다시 연결할 수 있게 한다(release()와 다름).
     */
    fun disconnectAudio() {
        try { restoreGuidanceVolume() } catch (_: Exception) {}
        stopSco()
        val device = glassesDevice
        if (device == null) {
            Log.w(TAG, "No glasses device resolved — nothing to disconnect")
            return
        }
        // BluetoothHeadset/A2DP 의 connect·disconnect 는 SystemApi 라 정식 SDK에서 직접 부를 수 없어
        // connect 와 같은 방식(리플렉션)으로 부른다.
        disconnectProfile(headsetProxy, device, "Headset")
        disconnectProfile(a2dpProxy, device, "A2DP")
        a2dpConnected = false
        scoConnected = false
    }

    private fun disconnectProfile(proxy: BluetoothProfile?, device: BluetoothDevice, label: String) {
        if (proxy == null) return
        try {
            val m = proxy.javaClass.getMethod("disconnect", BluetoothDevice::class.java)
            Log.i(TAG, "$label disconnect(${device.name}): result=${m.invoke(proxy, device)}")
        } catch (e: Exception) {
            Log.w(TAG, "$label disconnect via reflection failed: ${e.message}")
        }
    }

    fun release() {
        // v0.80 (VOICE-GUIDANCE-SILENT-FIX-01): 자동으로 올린 볼륨을 원래대로 돌려놓는다
        try { restoreGuidanceVolume() } catch (_: Exception) {}
        try { context.unregisterReceiver(scoReceiver) } catch (_: Exception) {}
        try { context.unregisterReceiver(a2dpReceiver) } catch (_: Exception) {}
        // v6.1 N-18: 모드 리스너 해지
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (modeChangedListener as? AudioManager.OnModeChangedListener)?.let {
                try { audioManager.removeOnModeChangedListener(it) } catch (_: Exception) {}
            }
        }

        stopSco()

        val adapter = BluetoothAdapter.getDefaultAdapter()
        a2dpProxy?.let { adapter?.closeProfileProxy(BluetoothProfile.A2DP, it) }
        headsetProxy?.let { adapter?.closeProfileProxy(BluetoothProfile.HEADSET, it) }
        a2dpProxy = null
        headsetProxy = null

        tts?.stop()
        tts?.shutdown()
        tts = null
        // v0.92 (#1): 우리가 지정한 통신 장치(안경 우선) 해제
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try { if (preferredCommunicationDevice != null) audioManager.clearCommunicationDevice() } catch (_: Exception) {}
            preferredCommunicationDevice = null
        }
        pendingSpeech.clear()
        ttsInitRequestedAtMs = 0L
        noticePlaying = false
        noticeUntilMs = 0L
    }

    // ── Internal ──────────────────────────────────────────────

    private fun resolveGlassesDevice() {
        val prefs = context.getSharedPreferences(PREFS_GLASSES, Context.MODE_PRIVATE)
        val addr = prefs.getString("glasses_address", null)
        if (addr == null) {
            Log.w(TAG, "No saved glasses address")
            return
        }
        try {
            val adapter = BluetoothAdapter.getDefaultAdapter() ?: return
            glassesDevice = adapter.getRemoteDevice(addr)
            Log.i(TAG, "Glasses device: ${glassesDevice?.name} ($addr)")
        } catch (e: Exception) {
            Log.e(TAG, "Cannot resolve device $addr: ${e.message}")
        }
    }

    private fun requestBluetoothProfiles() {
        val adapter = BluetoothAdapter.getDefaultAdapter() ?: return

        adapter.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                when (profile) {
                    BluetoothProfile.A2DP -> {
                        a2dpProxy = proxy as BluetoothA2dp
                        Log.i(TAG, "A2DP proxy connected")
                        checkA2dpState()
                    }
                    BluetoothProfile.HEADSET -> {
                        headsetProxy = proxy as BluetoothHeadset
                        Log.i(TAG, "Headset proxy connected")
                    }
                }
            }
            override fun onServiceDisconnected(profile: Int) {
                when (profile) {
                    BluetoothProfile.A2DP -> { a2dpProxy = null; a2dpConnected = false }
                    BluetoothProfile.HEADSET -> { headsetProxy = null }
                }
            }
        }, BluetoothProfile.A2DP)

        adapter.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                if (profile == BluetoothProfile.HEADSET) {
                    headsetProxy = proxy as BluetoothHeadset
                    Log.i(TAG, "Headset proxy connected")
                }
            }
            override fun onServiceDisconnected(profile: Int) {
                if (profile == BluetoothProfile.HEADSET) headsetProxy = null
            }
        }, BluetoothProfile.HEADSET)
    }

    private fun checkA2dpState() {
        val proxy = a2dpProxy ?: return
        val device = glassesDevice ?: return
        val state = proxy.getConnectionState(device)
        a2dpConnected = (state == BluetoothProfile.STATE_CONNECTED)
        Log.i(TAG, "A2DP current state for ${device.name}: $state (connected=$a2dpConnected)")
        if (!a2dpConnected) {
            connectA2dp(device)
        }
    }

    private fun connectA2dp(device: BluetoothDevice) {
        val proxy = a2dpProxy ?: return
        try {
            val connect = proxy.javaClass.getMethod("connect", BluetoothDevice::class.java)
            val result = connect.invoke(proxy, device)
            Log.i(TAG, "A2DP connect(${device.name}): result=$result")
        } catch (e: Exception) {
            Log.w(TAG, "A2DP connect via reflection failed: ${e.message}")
        }
    }

    private fun connectHeadset(device: BluetoothDevice) {
        val proxy = headsetProxy ?: return
        try {
            val connect = proxy.javaClass.getMethod("connect", BluetoothDevice::class.java)
            val result = connect.invoke(proxy, device)
            Log.i(TAG, "Headset connect(${device.name}): result=$result")
        } catch (e: Exception) {
            Log.w(TAG, "Headset connect via reflection failed: ${e.message}")
        }
    }

    private fun ensureAudioRouted() {
        if (a2dpConnected) {
            Log.d(TAG, "Audio via A2DP")
            return
        }
        // v0.92 (#1): 안경 연동 중 · 안경 오디오 우선 설정 ON 이면 차량 SCO 대신 안경 라우팅을 다시 잡는다
        if (com.rokid.hud.shared.guide.BtGlassesPriorityPolicy.shouldKeepGlassesAudio(
                glassesSessionActive, glassesPriorityEnabled(context)
            )) {
            applyGlassesPriorityRouting()
            return
        }
        if (!scoConnected && audioManager.isBluetoothScoAvailableOffCall) {
            Log.i(TAG, "Starting SCO for TTS")
            startSco()
        }
    }

    private fun startSco() {
        // v5.5: 연동 ON 이면 MODE_IN_COMMUNICATION·SCO 를 절대 잡지 않는다
        // v6.1 N-18: 외부 VoIP 통화 중에는 우리가 통화 모드를 가로채지 않는다
        if (inCallOrRinging()) return
        // v6.3 N-P1-02: 이미 자체 SCO/통화 모드를 잡고 있으면 다시 acquire 하지 않는다(heldCount 누수 방지)
        if (ownCommunicationMode) return
        try {
            applyingOwnMode = true
            val now = android.os.SystemClock.elapsedRealtime()
            // v6.2: 이전 프로세스가 남긴 스테일 통화 모드는 회수하되, 실제 통화·벨소리(IN_CALL/RINGTONE)는 덮지 않는다.
            if (!OwnAudioModeGuard.canTakeCommunicationMode(audioManager.mode, externalVoipMode)) {
                Log.i(TAG, "SCO skipped — call/ringtone mode active (${diagnosticsLine()})")
                return
            }
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            OwnAudioModeGuard.acquire(now)
            ownCommunicationMode = true
            audioManager.startBluetoothSco()
            audioManager.isBluetoothScoOn = true
            Log.i(TAG, "SCO started (${diagnosticsLine()})")
        } catch (e: Exception) {
            Log.w(TAG, "SCO start failed: ${e.message}")
        } finally {
            applyingOwnMode = false
        }
    }

    private fun stopSco() {
        try {
            // v0.82 (#17 VOICE-REPORT-SCO-OWNERSHIP-01): 외부 VoIP 통화가 잡은 SCO·통화 모드는 절대 해제하지 않는다 —
            //   우리 소유 플래그(ownCommunicationMode)만 정리하고 반환.
            if (externalVoipMode) {
                if (ownCommunicationMode) {
                    ownCommunicationMode = false
                    OwnAudioModeGuard.release(android.os.SystemClock.elapsedRealtime())
                }
                Log.i(TAG, "SCO stop skipped — external VoIP owns audio")
                return
            }
            if (audioManager.isBluetoothScoOn) {
                audioManager.isBluetoothScoOn = false
                audioManager.stopBluetoothSco()
                Log.i(TAG, "SCO stopped")
            }
            // v4.4: SCO 플래그가 이미 꺼져 있어도 남아 있는 통화 모드(MODE_IN_COMMUNICATION)를
            //       반드시 되돌린다 — 재부팅이 필요했던 미디어 서버 꼬임 재발 방지.
            // v6.0 A6-01/S6-03: 통화(MODE_IN_CALL)·벨소리(RINGTONE) 중에는 절대 덮어쓰지 않는다
            // v6.1 N-18: 외부 VoIP 통화가 잡은 통화 모드도 덮어쓰지 않는다(자체 라우팅만 해제)
            if (audioManager.mode == AudioManager.MODE_IN_COMMUNICATION) {
                if (!externalVoipMode) {
                    applyingOwnMode = true
                    try { audioManager.mode = AudioManager.MODE_NORMAL } finally { applyingOwnMode = false }
                    Log.i(TAG, "Audio mode restored to NORMAL")
                }
            }
            if (ownCommunicationMode) {
                ownCommunicationMode = false
                OwnAudioModeGuard.release(android.os.SystemClock.elapsedRealtime())
            }
        } catch (e: Exception) {
            Log.w(TAG, "SCO stop failed: ${e.message}")
        }
    }
}
