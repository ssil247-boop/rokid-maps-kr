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
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val handler = Handler(Looper.getMainLooper())

    private var a2dpProxy: BluetoothA2dp? = null
    private var headsetProxy: BluetoothHeadset? = null
    private var glassesDevice: BluetoothDevice? = null

    var tts: TextToSpeech? = null; private set
    var ttsReady = false; private set
    var a2dpConnected = false; private set
    var scoConnected = false; private set

    private var lastSpokenInstruction = ""

    /** v2.23: "길안내를 시작하겠습니다." 같은 안내 음성을 읽는 중인지 — 그동안은 뒤따르는 안내를 끊지 않고 큐에 쌓는다. */
    @Volatile private var noticePlaying = false
    /** 위 콜백이 오지 않아도 이 시각이 지나면 플래그를 풀어 주는 안전장치. */
    @Volatile private var noticeUntilMs = 0L

    /** v6.1 N-18: 우리가 SCO/TTS 로 MODE_IN_COMMUNICATION 을 잡았는지 · 외부 VoIP 통화가 감지됐는지 */
    @Volatile private var ownCommunicationMode = false
    @Volatile private var externalVoipMode = false
    @Volatile private var applyingOwnMode = false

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
        return "mode=$m scoOn=$sco scoConnected=$scoConnected a2dp=$a2dpConnected music=$music " +
            "ownCommunication=$ownCommunicationMode voip=$externalVoipMode ownGuard=${OwnAudioModeGuard.heldCount()} " +
            "mirrorYield=false ttsReady=$ttsReady"
    }

    /** v6.2: 발화가 막힌 이유 — `MIRROR | TTS_NOT_READY | CALL | OK` (진단 로그용). */
    fun ttsGateReason(): String = when {
        mirrorAudioYielded() -> "MIRROR"
        !ttsReady -> "TTS_NOT_READY"
        inCallOrRinging() -> "CALL(mode=${try { audioManager.mode } catch (_: Exception) { -1 }},voip=$externalVoipMode)"
        else -> "OK"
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
            a2dpConnected = (state == BluetoothProfile.STATE_CONNECTED)
        }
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
        tts = TextToSpeech(context, this)
        Log.i(TAG, "audio route init (${diagnosticsLine()})")

        // v6.0 A6-02: SCO 리시버와 A2DP 리시버의 액션을 분리한다
        context.registerReceiver(scoReceiver, IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED))
        context.registerReceiver(a2dpReceiver, IntentFilter(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED))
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
                override fun onStart(utteranceId: String?) { speaking = true }

                override fun onDone(utteranceId: String?) {
                    if (utteranceId?.startsWith(NOTICE_ID_PREFIX) == true) noticePlaying = false
                    speaking = false
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId?.startsWith(NOTICE_ID_PREFIX) == true) noticePlaying = false
                    speaking = false
                }

                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    if (utteranceId?.startsWith(NOTICE_ID_PREFIX) == true) noticePlaying = false
                    speaking = false
                }
            })
        } else {
            Log.w(TAG, "TTS init failed: $status")
            try { onTtsReadyChanged?.invoke(false) } catch (_: Exception) {}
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

    /**
     * v5.5: **오디오 완전 양보** — 순정 내비 알림 연동 ON 이면 Balni 내비는 SCO·통화 모드를 잡지 않는다.
     * v6.5: 순정 내비 알림 연동(v5.4~v5.7) 복원 — `MirrorNavPolicy.shouldReleaseAudioForMirror` 가 유일한 판단 기준이다.
     */
    private fun mirrorAudioYielded(): Boolean = MirrorNavPolicy.shouldReleaseAudioForMirror(
        try { MirrorNavSetting.loadCached(context) } catch (_: Exception) { false }
    )

    /**
     * v5.5: 연동 ON 전환 즉시 호출 — 읽던 TTS 를 멈추고 SCO·`MODE_IN_COMMUNICATION` 을
     * `MODE_NORMAL` 로 되돌린다(이미 잡혀 있던 통화 모드도 반드시 해제).
     */
    fun releaseForMirror() {
        stopSpeech()
        stopSco()
    }

    fun connectAudio() {
        // v5.5: 연동 ON 이면 안경 오디오 라우팅(SCO·통화 모드)을 아예 잡지 않는다 — 순정 내비가 100% 사용
        if (mirrorAudioYielded()) {
            stopSco()
            Log.i(TAG, "Mirror nav ON — Bluetooth audio routing yielded to native nav")
            return
        }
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
        if (mirrorAudioYielded()) { logGateIfBlocked("speak", "MIRROR"); return }
        if (!ttsReady) { logGateIfBlocked("speak", "TTS_NOT_READY"); return }
        if (inCallOrRinging()) { logGateIfBlocked("speak", "CALL"); return } // v6.0 S6-02 + v6.2 진단 로그
        if (text.isBlank()) return
        lastSpokenInstruction = text
        ensureAudioRouted()
        tts?.speak(text, followUpQueueMode(), null, "nav_step")
    }

    /** Speaks an alert (e.g. overspeed warning) immediately, interrupting the previous utterance. */
    fun speakAlert(text: String) {
        if (mirrorAudioYielded()) { logGateIfBlocked("speak", "MIRROR"); return }
        if (!ttsReady) { logGateIfBlocked("speak", "TTS_NOT_READY"); return }
        if (inCallOrRinging()) { logGateIfBlocked("speak", "CALL"); return } // v6.0 S6-02 + v6.2 진단 로그
        ensureAudioRouted()
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "overspeed_alert")
    }

    /**
     * v2.23: 길안내 시작·종료 음성 안내 — "길안내를 시작하겠습니다." / "길안내를 마칩니다.".
     *
     * 시작 안내는 곧바로 이어지는 첫 안내 문장에 끊기면 안 되므로, 읽는 동안에는 뒤따르는 안내를
     * [TextToSpeech.QUEUE_ADD] 로 쌓아 순서대로 들려준다([isGuidanceNoticePlaying] 참고).
     * 도착 안내("목적지에 도착하였습니다.") 뒤에 오는 종료 안내는 [appendAfterCurrent] 로 이어 읽는다.
     */
    fun speakGuidanceNotice(text: String, appendAfterCurrent: Boolean = false) {
        if (mirrorAudioYielded()) { logGateIfBlocked("speak", "MIRROR"); return }
        if (!ttsReady) { logGateIfBlocked("speak", "TTS_NOT_READY"); return }
        if (inCallOrRinging()) { logGateIfBlocked("speak", "CALL"); return } // v6.0 S6-02 + v6.2 진단 로그
        if (text.isBlank()) return
        ensureAudioRouted()
        noticePlaying = true
        // 콜백이 유실되더라도 1~2초 뒤에는 풀리는 안전장치(한국어 기준 대략 글자당 220ms).
        noticeUntilMs = System.currentTimeMillis() + 900L + text.length * 220L
        val queue = if (appendAfterCurrent) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH
        tts?.speak(text, queue, null, NOTICE_ID_PREFIX + System.currentTimeMillis())
    }

    /** v2.23: 지금 안내 시작·종료 음성을 읽는 중인지 — 경로 요약을 생략할지 판단할 때도 쓴다. */
    fun isGuidanceNoticePlaying(): Boolean =
        noticePlaying && System.currentTimeMillis() < noticeUntilMs

    /**
     * v3.6: 지금 읽고 있거나 큐에 쌓인 음성을 모두 멈추고 지운다 — 실제 길안내 ↔ 가상 테스트를 전환할 때
     * 섞인 음성이 겹치지 않게 한다.
     */
    fun stopSpeech() {
        try { tts?.stop() } catch (_: Exception) {}
        noticePlaying = false
        noticeUntilMs = 0L
        lastSpokenInstruction = ""
    }

    /** 안내 음성을 읽는 동안에는 앞 문장을 끊지 않고 큐에 쌓는다. */
    private fun followUpQueueMode(): Int =
        if (GuidanceAudioPolicy.queueForFollowUp(isGuidanceNoticePlaying()) == GuidanceAudioPolicy.Queue.ADD) {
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
        if (mirrorAudioYielded()) { logGateIfBlocked("speak", "MIRROR"); return }
        if (!ttsReady) { logGateIfBlocked("speak", "TTS_NOT_READY"); return }
        if (inCallOrRinging()) { logGateIfBlocked("speak", "CALL"); return } // v6.0 S6-02 + v6.2 진단 로그
        if (text.isBlank()) return
        // 중복 방지는 문장을 만든 쪽(WalkVoiceAnnouncer)이 스텝·단계별로 한다 —
        // 여기서 문장이 같다고 막으면 연속 두 번 우회전 같은 정당한 안내까지 사라진다.
        lastSpokenInstruction = text
        ensureAudioRouted()
        tts?.speak(text, followUpQueueMode(), null, "walk_step")
    }

    /** Queues a summary announcement after the current instruction. */
    fun speakSummary(text: String) {
        if (mirrorAudioYielded()) { logGateIfBlocked("speak", "MIRROR"); return }
        if (!ttsReady) { logGateIfBlocked("speak", "TTS_NOT_READY"); return }
        if (inCallOrRinging()) { logGateIfBlocked("speak", "CALL"); return } // v6.0 S6-02 + v6.2 진단 로그
        ensureAudioRouted()
        tts?.speak(text, TextToSpeech.QUEUE_ADD, null, "route_summary")
    }

    /**
     * 대중교통 정류장/역 안내. 정류장당 1회만 호출되며, 지금 들리는 안내를 끊고 즉시 읽는다.
     * v3.7: 자동 승차 확인 안내(`…탑승한 것으로 확인되어 안내를 시작합니다.`)는 앞 안내를 끊지 않고
     *       `GuidanceAudioPolicy.autoBoardingQueue()`(항상 `QUEUE_ADD`)로 이어 읽는다.
     */
    fun speakTransit(text: String) {
        if (mirrorAudioYielded()) { logGateIfBlocked("speak", "MIRROR"); return }
        if (!ttsReady) { logGateIfBlocked("speak", "TTS_NOT_READY"); return }
        if (inCallOrRinging()) { logGateIfBlocked("speak", "CALL"); return } // v6.0 S6-02 + v6.2 진단 로그
        if (text.isBlank()) return
        ensureAudioRouted()
        val queue = if (GuidanceAudioPolicy.isAutoBoardingVoice(text) &&
            GuidanceAudioPolicy.autoBoardingQueue() == GuidanceAudioPolicy.Queue.ADD
        ) {
            TextToSpeech.QUEUE_ADD
        } else {
            followUpQueueMode()
        }
        tts?.speak(text, queue, null, "transit_stop")
    }

    /**
     * v3.5: 대중교통 **실시간 도착 예정** 안내 — `약 3분 후 72번 버스 도착 예정입니다.`
     * 바로 앞의 정류장 도착·승차 안내를 끊지 않도록 `GuidanceAudioPolicy.transitArrivalQueue()`
     * (= 항상 `QUEUE_ADD`) 로 이어 읽는다.
     */
    fun speakTransitArrival(text: String) {
        if (mirrorAudioYielded()) { logGateIfBlocked("speak", "MIRROR"); return }
        if (!ttsReady) { logGateIfBlocked("speak", "TTS_NOT_READY"); return }
        if (inCallOrRinging()) { logGateIfBlocked("speak", "CALL"); return } // v6.0 S6-02 + v6.2 진단 로그
        if (text.isBlank()) return
        ensureAudioRouted()
        val queue = if (GuidanceAudioPolicy.transitArrivalQueue() == GuidanceAudioPolicy.Queue.ADD) {
            TextToSpeech.QUEUE_ADD
        } else {
            TextToSpeech.QUEUE_FLUSH
        }
        tts?.speak(text, queue, null, "transit_arrival")
    }

    /**
     * v2.17: 폰 앱에서 안경 연결을 끊을 때 블루투스 오디오 경로(A2DP·헤드셋)도 함께 닫는다.
     * TTS·브로드캐스트 수신기는 그대로 두어 '스트리밍 시작'으로 다시 연결할 수 있게 한다(release()와 다름).
     */
    fun disconnectAudio() {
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
        if (mirrorAudioYielded()) return
        if (a2dpConnected) {
            Log.d(TAG, "Audio via A2DP")
            return
        }

        if (!scoConnected && audioManager.isBluetoothScoAvailableOffCall) {
            Log.i(TAG, "Starting SCO for TTS")
            startSco()
        }
    }

    private fun startSco() {
        // v5.5: 연동 ON 이면 MODE_IN_COMMUNICATION·SCO 를 절대 잡지 않는다
        if (mirrorAudioYielded()) return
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
