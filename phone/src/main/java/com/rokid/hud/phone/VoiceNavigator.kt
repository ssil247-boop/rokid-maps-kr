package com.rokid.hud.phone

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.rokid.hud.shared.protocol.VoicePromptMessage
import java.util.Locale

/**
 * 안경에서 시작하는 **음성 목적지 안내**.
 *
 *   1) 안경이 `voice_start` 를 보내면 → 목적지를 듣고(ko-KR)
 *   2) 인식된 이름을 기존 검색 엔진(네이버 주소 검색 → Nominatim)으로 찾아
 *   3) "○○○ 찾았습니다. 안내를 시작할까요? 차량, 대중교통, 도보 중 말씀해 주세요." 라고 묻고
 *   4) "차량/대중교통/도보/시작/취소" 를 다시 들어 해당 모드로 내비를 시작한다.
 *
 * 안경 마이크는 블루투스 SCO 로, 연결이 없으면 폰 마이크로 듣는다. 모든 상태는 [Listener]를 통해
 * 안경 HUD(`voice_prompt`)와 폰 서비스로 전달된다.
 */
/**
 * v2.25: 안경 음성 명령 문구 판정 — **띄어쓰기 유무와 상관없이** 알아듣는 순수 규칙.
 *
 * 사용자 요청(2026-12-17): *"내비실행시 안경한번 터치후에 음성명령(안내취소, 내비취소 등)하면 실행되게도 해줘"*
 *
 * 안내 중 안경을 한 번 터치하면 바로 음성 명령을 듣고([VoiceNavigator.startOrRetry]), 아래 표현을 모두
 * 같은 "안내 종료"로 처리한다.
 *
 *  - 안내취소 · 안내 취소 · 내비취소 · 내비 취소 · 내비게이션 취소
 *  - 길안내 취소 · 길안내 종료 · 안내 종료 · 안내 중지 · 내비 종료 · 내비 중지
 *  - 경로 취소 · 경로 종료 · 그만
 *
 * 안드로이드에 의존하지 않아 JVM 단위 테스트(`VoiceNavigatorTest`)에서 그대로 검증한다.
 */
object VoiceCommands {

    /** 안내를 멈추는 말 — 띄어쓰기를 지운 형태로 비교한다. */
    val CANCEL_PHRASES = listOf(
        "안내취소", "내비취소", "내비게이션취소", "길안내취소",
        "길안내종료", "안내종료", "안내중지", "내비종료", "내비중지",
        "경로취소", "경로종료", "안내마칩니다", "그만"
    )

    /** 목적지를 다시 고르는 말 */
    val RESEARCH_PHRASES = listOf("재검색", "다시검색", "목적지검색", "다시찾아")

    /** 비교용 정규화 — 공백 제거 + 소문자. */
    fun normalize(text: String): String = text.replace(" ", "").trim().lowercase()

    /** "안내취소·내비취소·길안내 종료 …" 계열인가. */
    fun isCancel(text: String): Boolean {
        val t = normalize(text)
        if (t.isEmpty()) return false
        if (CANCEL_PHRASES.any { t.contains(it) }) return true
        // 문구 목록에 없는 표현도 "취소·종료·중지·그만"이 들어 있으면 안내 종료로 본다.
        return t.contains("취소") || t.contains("종료") || t.contains("중지") || t.contains("그만")
    }

    /** "재검색" 계열인가. */
    fun isResearch(text: String): Boolean {
        val t = normalize(text)
        if (t.isEmpty()) return false
        return RESEARCH_PHRASES.any { t.contains(it) }
    }
}

class VoiceNavigator(
    private val context: Context,
    private val listener: Listener,
    /** 현재 위치(위도, 경도) 제공자 — 근처 장소를 먼저 찾도록 TMAP POI 검색에 넘긴다. */
    private val locationProvider: () -> Pair<Double, Double> = { Pair(0.0, 0.0) }
) : TextToSpeech.OnInitListener {

    interface Listener {
        /** 안경 HUD에 표시할 상태가 바뀌었다. */
        fun onPrompt(prompt: VoicePromptMessage)
        /** 사용자가 목적지·수단을 확정했다. */
        fun onStartNavigation(destination: SearchResult, mode: TravelMode)
        /** 음성 대화가 시작/종료되었다(폰 화면 표시용). */
        fun onActiveChanged(active: Boolean) {}
        /** 지금 내비게이션이 진행 중인지 — 음성 "경로 취소"/"재검색" 처리에 쓴다. */
        fun isNavigating(): Boolean = false
        /** 음성 "경로 취소" 등으로 진행 중인 내비게이션을 중단해 달라는 요청. */
        fun onCancelNavigation(announce: Boolean = true) {}
        /**
         * v2.22: 음성 "경유지 ○○" — 안내 중 경유지를 추가해 달라는 요청.
         * @return 추가했으면 true(최대 3곳을 넘거나 안내 중이 아니면 false)
         */
        fun onAddWaypoint(destination: SearchResult): Boolean = false
        /** v2.22: 지금 등록된 경유지 수(안내 문구에 쓴다). */
        fun waypointCount(): Int = 0
        /** v6.3 (지시 11②): 음성 "모의주행" — 목적지로 가상주행을 시작해 달라는 요청. 시작했으면 true */
        fun onStartDemo(destination: SearchResult): Boolean = false
    }

    companion object {
        private const val TAG = "VoiceNavigator"
        private const val LISTEN_TIMEOUT_HINT_MS = 12_000L
        private const val MAX_ERROR_RETRIES = 2
        private val MODES = listOf(TravelMode.DRIVING, TravelMode.TRANSIT, TravelMode.WALKING, TravelMode.BICYCLE)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var recognizer: SpeechRecognizer? = null

    /** 지금 무엇을 듣고 있는지: "dest" | "command" */
    private var listeningStage = "dest"
    /** v6.3 (지시 11②): 원터치 음성 대화 단계 — DEST → PICK → ACTION → MODE → READY */
    private var dialogStage = VoiceDialogPolicy.Stage.DEST
    private var listening = false
    private var errorRetries = 0
    private var active = false
    /** 음성 대화 세션 번호 — 취소/새 시작 뒤에 늦게 도착한 검색 결과를 버리기 위한 것. */
    private var session = 0
    /** v0.71.2 (VOICE-01): 인식 시도 토큰 — 취소(cancelSilent)·재시작 뒤 늦게 오는 onError/onResults 를 버린다. */
    private var listeningToken = 0

    private var destination: SearchResult? = null
    private var selectedMode: TravelMode = TravelMode.DRIVING
    /** v2.22: 음성 검색 결과 최대 10곳 — 안경 스와이프로 넘겨 고른다. */
    private val candidates = VoiceCandidateList(10)
    /** "경유지 ○○" 명령 처리 중인지(검색 결과를 경유지로 추가한다). */
    private var waypointMode = false

    // TTS가 끝난 뒤 이어서 들을지 여부
    private var listenAfterSpeech = false

    init {
        tts = TextToSpeech(context.applicationContext, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val res = tts?.setLanguage(Locale.KOREAN)
            ttsReady = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
            if (!ttsReady) {
                val en = tts?.setLanguage(Locale.US)
                ttsReady = en != TextToSpeech.LANG_MISSING_DATA && en != TextToSpeech.LANG_NOT_SUPPORTED
            }
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    if (listenAfterSpeech) {
                        listenAfterSpeech = false
                        mainHandler.post { beginListening() }
                    }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (listenAfterSpeech) {
                        listenAfterSpeech = false
                        mainHandler.post { beginListening() }
                    }
                }
            })
            if (!ttsReady) Log.w(TAG, "한국어 TTS를 사용할 수 없습니다 — 화면 안내만 제공")
        } else {
            Log.w(TAG, "TTS 초기화 실패: $status")
        }
    }

    // ── 외부 진입점 ──────────────────────────────────────────────────────

    /** 안경을 탭해 음성 검색을 요청했다(안경에서만 — 앱 실행 시 자동 시작 없음). */
    fun startOrRetry() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { startOrRetry() }
            return
        }
        if (listening) return
        active = true
        session++
        errorRetries = 0
        destination = null
        candidates.clear()
        waypointMode = false
        selectedMode = currentModeFromPrefs()
        listener.onActiveChanged(true)
        if (listener.isNavigating()) {
            // 내비 중 안경 탭: 새 목적지뿐 아니라 "경로 취소"·"재검색"도 말할 수 있다.
            listenForDestination(
                message = "안내취소 · 내비취소 · 재검색 · 새 목적지를 말씀하세요",
                spoken = "안내취소, 내비취소, 재검색, 또는 새 목적지를 말씀하세요."
            )
        } else {
            listenForDestination(
                message = VoiceDialogPolicy.promptFor(VoiceDialogPolicy.Stage.DEST),
                spoken = "목적지를 말씀하세요. 예를 들어 목적지 강남역 검색이라고 말씀하세요."
            )
        }
    }

    /**
     * v6.8 (A-05): 음성 제보 STT가 알아들은 문장이 **목적지 검색** 의도면 기존 목적지 음성 대화로 넘긴다.
     *  - `"목적지 강남역 검색"` · `"강남역 찾아줘"` · `"목적지 우리집"` 같은 발화만 해당한다.
     *  - 그 밖의 문장(제한속도·이동식 카메라·오류 보고)은 false 를 돌려 제보 파이프라인이 처리한다.
     */
    fun onRecognizedText(text: String): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { onRecognizedText(text) }
            return true
        }
        if (!isDestinationIntent(text)) return false
        if (listening) stopListening()
        active = true
        session++
        destination = null
        candidates.clear()
        waypointMode = false
        selectedMode = currentModeFromPrefs()
        listener.onActiveChanged(true)
        handleDestinationText(text)
        return true
    }

    private fun isDestinationIntent(text: String): Boolean {
        val c = text.replace(" ", "")
        if (VoiceDialogPolicy.parseDestinationQuery(text) != null) return true
        if (c.startsWith("목적지") || c.startsWith("도착지")) return true
        if (c.contains("경유지") || c.contains("경유") || c.contains("재검색")) return true
        return false
    }

    /** 안경 탭/제스처 또는 폰 UI에서 온 동작. */
    fun onGlassesAction(action: String, mode: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { onGlassesAction(action, mode) }
            return
        }
        when (action) {
            "cancel" -> cancel()
            "retry" -> startOrRetry()
            // v2.22: 안경 터치패드 좌우 스와이프 = 검색 결과 넘기기
            "result_next" -> {
                if (candidates.size > 1) {
                    candidates.next()?.let { pickCandidate(it) }
                }
            }
            "result_prev" -> {
                if (candidates.size > 1) {
                    candidates.previous()?.let { pickCandidate(it) }
                }
            }
            "cycle" -> {
                if (destination == null) {
                    startOrRetry()
                } else {
                    selectedMode = nextMode(mode.ifBlank { selectedMode.key })
                    announceMode()
                    sendConfirmPrompt()
                }
            }
            "start" -> {
                val dest = destination
                if (dest == null) {
                    startOrRetry()
                } else {
                    if (mode.isNotBlank()) selectedMode = TravelMode.fromKey(mode)
                    confirmAndStart()
                }
            }
        }
    }

    fun cancel() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { cancel() }
            return
        }
        session++
        stopListening()
        listenAfterSpeech = false
        stopSco()
        // v2.22: 안경 재터치 취소 — 읽고 있던 안내 음성도 바로 끊는다.
        try { tts?.stop() } catch (_: Exception) {}
        listener.onPrompt(VoicePromptMessage(state = "idle", message = ""))
        listener.onActiveChanged(false)
        active = false
        destination = null
        candidates.clear()
        waypointMode = false
    }

    /**
     * 폰에서 내비가 시작됐을 때처럼 음성 대화를 조용히 정리한다(음성 안내 없이).
     * 듣기·예약된 자동 듣기를 멈추고 안경 HUD에 idle을 보내 "목적지를 말씀하세요" 오버레이를 지운다.
     */
    fun cancelSilent() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { cancelSilent() }
            return
        }
        stopListening()
        listenAfterSpeech = false
        stopSco()
        try { tts?.stop() } catch (_: Exception) {}
        session++
        val wasActive = active
        active = false
        destination = null
        candidates.clear()
        waypointMode = false
        if (wasActive) listener.onActiveChanged(false)
        listener.onPrompt(VoicePromptMessage(state = "idle", message = ""))
    }

    fun release() {
        stopListening()
        mainHandler.removeCallbacksAndMessages(null)
        try {
            recognizer?.destroy()
        } catch (_: Exception) {}
        recognizer = null
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {}
        tts = null
        ttsReady = false
        stopSco()
    }

    // ── 1단계: 목적지 듣기 ───────────────────────────────────────────────

    private fun listenForDestination(
        message: String = VoiceDialogPolicy.promptFor(VoiceDialogPolicy.Stage.DEST),
        spoken: String = "목적지를 말씀하세요."
    ) {
        listeningStage = "dest"
        dialogStage = VoiceDialogPolicy.Stage.DEST
        destination = null
        candidates.clear()
        waypointMode = false
        listener.onPrompt(
            VoicePromptMessage(
                state = "listening",
                destination = "",
                mode = selectedMode.key,
                message = message
            )
        )
        speakThenListen(spoken)
    }

    /** "목적지 재검색" 계열 명령: 확인 단계·내비 중 어디서든 목적지 음성 검색으로 돌아간다. */
    private fun isResearchCommand(t: String): Boolean = VoiceCommands.isResearch(t)

    /**
     * "안내 취소" 계열 명령 — 판정 규칙은 [VoiceCommands] 한 곳에 모아 단위 테스트한다(v2.25).
     * 경로 취소 / 안내 취소 / 내비 취소 / 내비게이션 취소 / 길안내 취소·종료 / 안내 종료·중지 /
     * 내비 종료·중지 — 띄어쓰기 유무와 상관없이 모두 같은 동작(안내 종료)이다.
     */
    private fun isCancelCommand(t: String): Boolean = VoiceCommands.isCancel(t)

    private fun researchDestination() {
        listenForDestination(
            message = "새로운 목적지를 말씀해 주세요.",
            spoken = "새로운 목적지를 말씀해 주세요."
        )
    }

    /** 내비 중 "경로 취소" — 진행 중인 안내를 즉시 멈추고 안내했음을 음성으로 알린다. */
    private fun cancelNavigationByVoice() {
        stopListening()
        listenAfterSpeech = false
        stopSco()
        // v2.23: 종료 안내("길안내를 마칩니다.")는 폰 내비 TTS와 이 목소리가 겹치지 않도록 이쪽에서 한 번만 읽는다.
        listener.onCancelNavigation(announce = false)
        listener.onPrompt(VoicePromptMessage(state = "idle", message = ""))
        listener.onActiveChanged(false)
        active = false
        destination = null
        speak(GuidanceVoice.END_TEXT)
    }

    private fun handleDestinationText(text: String) {
        val cmd = text.replace(" ", "")
        if (isResearchCommand(cmd)) {
            researchDestination()
            return
        }
        if (isCancelCommand(cmd)) {
            if (listener.isNavigating()) cancelNavigationByVoice() else cancel()
            return
        }
        // v2.22: "경유지 ○○" — 목적지가 아니라 경유지를 추가한다(최대 3곳).
        extractWaypointQuery(text)?.let { wpQuery ->
            handleWaypointQuery(wpQuery)
            return
        }
        // v6.3 11②: "목적지 ○○○ 검색" — 검색 명령이면 목적지 단어를 빼고 검색어만 쓴다
        val query = VoiceDialogPolicy.parseDestinationQuery(text) ?: cleanDestination(text)
        if (query.isBlank()) {
            askAgain("다시 한 번 목적지를 말씀해 주세요.")
            return
        }
        // v2.16: "집/우리집/집으로/회사/회사로"는 장소 검색 대신 폰에 저장된 좌표를 바로 쓴다.
        val homeWorkSlot = HomeWorkVoiceMatcher.slotForPhrase(query)
            ?: HomeWorkVoiceMatcher.slotForPhrase(text)
        if (homeWorkSlot != null) {
            handleHomeWorkSlot(homeWorkSlot)
            return
        }
        listener.onPrompt(
            VoicePromptMessage(
                state = "searching",
                destination = query,
                mode = selectedMode.key,
                message = "'$query' 찾는 중..."
            )
        )
        val mySession = session
        Thread {
            val found = try {
                searchDestination(query)
            } catch (e: Exception) {
                Log.w(TAG, "목적지 검색 실패: ${e.message}")
                emptyList()
            }
            mainHandler.post {
                if (mySession != session) return@post
                val list = found.take(10)
                val best = list.firstOrNull()
                if (best == null) {
                    askAgain("'$query' 를 찾지 못했습니다. 다른 이름으로 말씀해 주세요.")
                } else {
                    candidates.set(list)
                    destination = best
                    // v6.3 11②: 검색 결과 중 "목적지인 ○○○" 선택 발화를 받는 단계
                    enterPickStage(list)
                }
            }
        }.start()
    }

    /** "경유지 ○○" 류의 발화에서 경유지 이름을 뽑아낸다. 경유지 명령이 아니면 null. */
    fun extractWaypointQuery(text: String): String? {
        val compact = text.replace(" ", "")
        if (!compact.contains("경유지") && !compact.contains("경유") && !compact.contains("들렸다") && !compact.contains("들러")) {
            return null
        }
        var q = text.trim()
            .replace(Regex("^(경유지|경유)"), "")
            .replace(Regex("^(로|으로|를|을)"), "")
            .trim()
        q = q.replace(Regex("(추가해줘|추가|넣어줘|넣어|들렸다가|들러서|들러|지나서|경유)$"), "").trim()
        q = q.replace(Regex("^(로|으로|를|을)"), "").trim()
        return q.ifBlank { null }
    }

    /** "경유지 ○○" — 검색해 첫 결과를 경유지로 추가한다. */
    private fun handleWaypointQuery(query: String) {
        if (!listener.isNavigating()) {
            listener.onPrompt(
                VoicePromptMessage(
                    state = "error",
                    message = "경유지는 안내 중에만 추가할 수 있습니다. 먼저 목적지를 말씀해 주세요"
                )
            )
            speakThenListen("경유지는 안내 중에만 추가할 수 있습니다. 목적지를 말씀해 주세요.")
            return
        }
        if (listener.waypointCount() >= 3) {
            listener.onPrompt(
                VoicePromptMessage(
                    state = "error",
                    message = "경유지는 최대 3곳까지 추가할 수 있습니다"
                )
            )
            speakThenListen("경유지는 최대 세 곳까지 추가할 수 있습니다. 다른 명령을 말씀해 주세요.")
            return
        }
        listener.onPrompt(
            VoicePromptMessage(state = "searching", destination = query, message = "'$query' 경유지 찾는 중...")
        )
        val mySession = session
        Thread {
            val found = try {
                searchDestination(query)
            } catch (e: Exception) {
                Log.w(TAG, "경유지 검색 실패: ${e.message}")
                emptyList()
            }
            mainHandler.post {
                if (mySession != session) return@post
                val best = found.firstOrNull()
                if (best == null) {
                    askAgain("'$query' 경유지를 찾지 못했습니다. 다른 이름으로 말씀해 주세요.")
                    return@post
                }
                val added = listener.onAddWaypoint(best)
                if (added) {
                    speakThenListen("${spokenName(best)} 경유지로 추가했습니다. 다음 명령을 말씀해 주세요.")
                    listener.onPrompt(VoicePromptMessage(state = "idle", message = ""))
                    active = false
                    listener.onActiveChanged(false)
                } else {
                    askAgain("경유지를 추가하지 못했습니다. 다시 말씀해 주세요.")
                }
            }
        }.start()
    }

    /** 스와이프로 고른 후보를 확인 단계의 목적지로 삼는다. */
    private fun pickCandidate(newDest: SearchResult) {
        destination = newDest
        val pos = candidates.positionLabel()
        dialogStage = VoiceDialogPolicy.Stage.PICK
        listeningStage = "command"
        listener.onPrompt(
            VoicePromptMessage(
                state = "confirm",
                destination = newDest.displayName,
                mode = selectedMode.key,
                message = "$pos · ${VoiceDialogPolicy.promptFor(VoiceDialogPolicy.Stage.PICK, spokenName(newDest), candidatePosition = pos)}"
            )
        )
    }

    // ── v6.3 (지시 11②): 단계별 대화 처리 ─────────────────────────────

    private fun promptState(): String = when (dialogStage) {
        VoiceDialogPolicy.Stage.DEST -> "listening"
        VoiceDialogPolicy.Stage.PICK -> "confirm"
        VoiceDialogPolicy.Stage.ACTION -> "confirm"
        VoiceDialogPolicy.Stage.MODE -> "confirm"
        VoiceDialogPolicy.Stage.READY -> "confirm"
    }

    private fun emitPrompt(message: String) {
        listener.onPrompt(
            VoicePromptMessage(
                state = promptState(),
                destination = destination?.displayName ?: "",
                mode = selectedMode.key,
                message = message
            )
        )
    }

    /** 검색 결과 도착 — `목적지인 ○○○` 선택 단계. */
    private fun enterPickStage(list: List<SearchResult>) {
        dialogStage = VoiceDialogPolicy.Stage.PICK
        listeningStage = "command"
        val best = list.firstOrNull() ?: return
        val pos = candidates.positionLabel()
        val countText = if (list.size > 1) "${list.size}곳 중 첫 번째, " else ""
        val msg = VoiceDialogPolicy.promptFor(VoiceDialogPolicy.Stage.PICK, spokenName(best), candidatePosition = pos)
        emitPrompt(msg)
        speakThenListen("$countText${spokenName(best)} 찾았습니다. 목적지인 ${spokenName(best)} 맞나요?")
    }

    /** PICK 단계: `목적지인 ○○○` / `도착` / `다음`·`이전` / `아니` */
    private fun handlePickText(text: String) {
        val names = candidates.all().map { it.displayName }
        if (VoiceDialogPolicy.isCancel(text)) {
            if (listener.isNavigating()) cancelNavigationByVoice() else cancel()
            return
        }
        if (isResearchCommand(text)) { researchDestination(); return }
        val intent = VoiceDialogPolicy.pickIntent(text)
        when (intent) {
            "next" -> { candidates.next()?.let { pickCandidate(it) }; speak("${spokenName(destination ?: return)}. 목적지인 ${spokenName(destination ?: return)} 맞나요?") }
            "prev" -> { candidates.previous()?.let { pickCandidate(it) }; speak("${spokenName(destination ?: return)}. 목적지인 ${spokenName(destination ?: return)} 맞나요?") }
            "reject" -> { listenForDestination("다른 목적지를 말씀해 주세요.", "다른 목적지를 말씀해 주세요.") }
            else -> {
                val idx = VoiceDialogPolicy.matchCandidate(text, names)
                if (idx >= 0) {
                    candidates.selectIndex(idx)?.let { destination = it }
                    enterActionStage()
                } else if (intent == "confirm_first") {
                    enterActionStage()
                } else {
                    askAgain("목적지인 ○○○ 라고 말씀해 주세요.")
                }
            }
        }
    }

    /** ACTION 단계: `도착` 또는 `모의주행` */
    private fun enterActionStage() {
        val dest = destination ?: return
        dialogStage = VoiceDialogPolicy.Stage.ACTION
        listeningStage = "command"
        val msg = VoiceDialogPolicy.promptFor(VoiceDialogPolicy.Stage.ACTION, spokenName(dest))
        emitPrompt(msg)
        speakThenListen("${spokenName(dest)} 목적지입니다. 도착이라고 말씀해 주세요.")
    }

    private fun handleActionText(text: String) {
        if (VoiceDialogPolicy.isCancel(text)) {
            if (listener.isNavigating()) cancelNavigationByVoice() else cancel()
            return
        }
        if (isResearchCommand(text)) { researchDestination(); return }
        when (VoiceDialogPolicy.parseAction(text)) {
            "dest" -> enterModeStage()
            "demo" -> {
                val dest = destination ?: return
                val started = listener.onStartDemo(dest)
                if (started) {
                    emitPrompt("")
                    stopListening(); listenAfterSpeech = false; stopSco()
                    listener.onPrompt(VoicePromptMessage(state = "starting", destination = dest.displayName, message = "모의주행을 시작합니다"))
                    active = false; destination = null; dialogStage = VoiceDialogPolicy.Stage.DEST
                    listener.onActiveChanged(false)
                    speak("모의주행을 시작합니다.")
                } else {
                    askAgain("모의주행은 폰 화면에서 고를 수 있습니다. 도착이라고 말씀해 주세요.")
                }
            }
            else -> {
                val mode = VoiceDialogPolicy.parseMode(text)
                if (mode != null) { selectedMode = mode; enterReadyStage() }
                else askAgain("도착이라고 말씀해 주세요. 모의주행을 원하시면 모의주행이라고 말씀하세요.")
            }
        }
    }

    /** MODE 단계: 차량·도보·대중교통·자전거 */
    private fun enterModeStage() {
        dialogStage = VoiceDialogPolicy.Stage.MODE
        listeningStage = "command"
        val msg = VoiceDialogPolicy.promptFor(VoiceDialogPolicy.Stage.MODE)
        emitPrompt(msg)
        speakThenListen("이동 수단을 말씀하세요. 차량, 도보, 대중교통, 자전거.")
    }

    private fun handleModeText(text: String) {
        if (VoiceDialogPolicy.isCancel(text)) {
            if (listener.isNavigating()) cancelNavigationByVoice() else cancel()
            return
        }
        if (isResearchCommand(text)) { researchDestination(); return }
        val mode = VoiceDialogPolicy.parseMode(text)
        when {
            mode != null -> { selectedMode = mode; enterReadyStage() }
            VoiceDialogPolicy.isStartCommand(text) -> confirmAndStart()
            VoiceDialogPolicy.parseAction(text) == "dest" -> enterModeStage()
            else -> askAgain("차량, 도보, 대중교통, 자전거 중 하나를 말씀해 주세요.")
        }
    }

    /** READY 단계: `안내시작` 발화 시 출발 */
    private fun enterReadyStage() {
        dialogStage = VoiceDialogPolicy.Stage.READY
        listeningStage = "command"
        val msg = VoiceDialogPolicy.promptFor(VoiceDialogPolicy.Stage.READY, destination?.let { spokenName(it) } ?: "", selectedMode)
        emitPrompt(msg)
        speakThenListen("${VoiceDialogPolicy.modeKo(selectedMode)} 선택. 안내시작이라고 말씀하시면 길안내를 시작하겠습니다.")
    }

    private fun handleReadyText(text: String) {
        if (VoiceDialogPolicy.isCancel(text)) {
            if (listener.isNavigating()) cancelNavigationByVoice() else cancel()
            return
        }
        if (isResearchCommand(text)) { researchDestination(); return }
        val mode = VoiceDialogPolicy.parseMode(text)
        when {
            VoiceDialogPolicy.isStartCommand(text) -> confirmAndStart()
            mode != null -> { selectedMode = mode; enterReadyStage() }
            VoiceDialogPolicy.parseAction(text) == "dest" -> enterModeStage()
            else -> askAgain("'안내시작'이라고 말씀해 주세요.")
        }
    }

    private fun searchDestination(query: String): List<SearchResult> {
        val keys = RouteApiSettings.load(context)
        val loc = try {
            locationProvider()
        } catch (_: Exception) {
            Pair(0.0, 0.0)
        }
        val hasCenter = loc.first != 0.0 || loc.second != 0.0
        val centerLat = if (hasCenter) loc.first else 0.0
        val centerLon = if (hasCenter) loc.second else 0.0
        // 1) TMAP POI 통합검색 우선 — 상호·식당·역명 같은 한국 장소 이름 (폰 검색과 동일)
        // v2.22: 최대 10곳을 받아 안경 스와이프로 넘겨 고를 수 있게 한다.
        if (keys.hasTmap) {
            try {
                val poi = TmapClient.searchPoi(query, keys.tmapKey, centerLat, centerLon, count = 10)
                if (poi.isNotEmpty()) return poi
            } catch (e: Exception) {
                Log.w(TAG, "TMAP 장소 검색 실패: ${e.message}")
            }
        }
        // 2) 네이버 주소 검색(Geocoding)
        if (keys.hasNaver) {
            try {
                val naver = NaverGeocodeClient.search(query, keys.naverClientId, keys.naverClientSecret, 5)
                if (naver.isNotEmpty()) return naver
            } catch (e: Exception) {
                Log.w(TAG, "네이버 주소 검색 실패: ${e.message}")
            }
        }
        // 3) 마지막으로 무료 Nominatim(OpenStreetMap)
        return NominatimClient.search(query)
    }

    // ── 2단계: 수단 확인 ─────────────────────────────────────────────────

    private fun sendConfirmPrompt() {
        val dest = destination ?: return
        listeningStage = "command"
        val pos = candidates.positionLabel()
        listener.onPrompt(
            VoicePromptMessage(
                state = "confirm",
                destination = dest.displayName,
                mode = selectedMode.key,
                message = if (pos.isBlank()) "안내를 시작할까요?" else "$pos · 안내를 시작할까요? (좌우 넘김)"
            )
        )
    }

    private fun announceMode() {
        speak(modeKo(selectedMode) + " 선택")
    }

    private fun confirmAndStart() {
        val dest = destination ?: return
        stopListening()
        listenAfterSpeech = false
        listener.onPrompt(
            VoicePromptMessage(
                state = "starting",
                destination = dest.displayName,
                mode = selectedMode.key,
                message = "길안내를 시작하겠습니다"
            )
        )
        active = false
        destination = null
        dialogStage = VoiceDialogPolicy.Stage.DEST
        listener.onActiveChanged(false)
        // 서비스가 내비를 시작하면서 voiceNavigator.cancelSilent()로 안경의 음성 오버레이를 idle로 정리하고,
        // 길안내 시작 안내(GuidanceVoice.START_TEXT = "길안내를 시작하겠습니다.")가 폰 TTS로 한 번 낭독된다(v6.3).
        listener.onStartNavigation(dest, selectedMode)
    }

    /** v6.3 11②: 단계별로 목적지 선택 → 도착 → 이동수단 → 안내시작 발화를 처리한다. */
    private fun handleCommandText(text: String) {
        val t = text.replace(" ", "")
        // v2.22: 확인 단계에서도 "경유지 ○○" 를 받아 준다.
        extractWaypointQuery(text)?.let { wpQuery ->
            if (!isResearchCommand(t) && !isCancelCommand(t)) {
                handleWaypointQuery(wpQuery)
                return
            }
        }
        // v2.16: 확인 단계에서 "집"·"회사"를 다시 말하면 저장된 위치로 목적지를 바꾼다.
        val homeWorkSlot = HomeWorkVoiceMatcher.slotForPhrase(t)
        if (homeWorkSlot != null && !isResearchCommand(t) && !isCancelCommand(t)) {
            handleHomeWorkSlot(homeWorkSlot)
            return
        }
        when (dialogStage) {
            VoiceDialogPolicy.Stage.PICK -> handlePickText(text)
            VoiceDialogPolicy.Stage.ACTION -> handleActionText(text)
            VoiceDialogPolicy.Stage.MODE -> handleModeText(text)
            VoiceDialogPolicy.Stage.READY -> handleReadyText(text)
            VoiceDialogPolicy.Stage.DEST -> handleDestinationText(text)
        }
    }

    /**
     * v2.16: "집"·"우리집"·"집으로"·"회사"·"회사로"를 **저장된 좌표**로 바꾼다.
     * 저장된 위치가 없으면 지어내지 않고 폰 앱에서 먼저 저장해 달라고 안내한다.
     */
    private fun handleHomeWorkSlot(slot: HomeWorkSlot) {
        val saved = HomeWorkPlaces.load(context, slot)
        if (saved == null) {
            listener.onPrompt(
                VoicePromptMessage(
                    state = "error",
                    destination = "",
                    mode = selectedMode.key,
                    message = "${slot.defaultLabel} 위치가 저장되어 있지 않습니다. 폰 앱에서 먼저 저장해 주세요"
                )
            )
            speakThenListen("${slot.defaultLabel} 위치가 저장되어 있지 않습니다. 폰 앱에서 먼저 저장해 주세요. 다른 목적지를 말씀해 주세요.")
            return
        }
        destination = SearchResult(saved.label, saved.lat, saved.lng)
        candidates.clear()
        // v6.3: 집·회사는 검색 결과 선택(PICK) 없이 바로 `도착` 확인으로 — 감자·식선도 4지선다 → 안내시작
        enterActionStage()
        speakThenListen("${saved.label}, 저장된 위치입니다. 도착이라고 말씀해 주세요.")
    }

    private fun isDrivingWord(t: String) =
        t.contains("차량") || t.contains("자동차") || t.contains("운전") || t.contains("드라이브") || t.contains("차로")

    private fun isTransitWord(t: String) =
        t.contains("대중교통") || t.contains("버스") || t.contains("지하철") || t.contains("기차") || t.contains("전철") || t.contains("대중")

    private fun isWalkingWord(t: String) =
        t.contains("도보") || t.contains("걷기") || t.contains("걸어") || t.contains("산책") || t.contains("뚜벅")

    private fun isStartWord(t: String) =
        t.contains("시작") || t.contains("출발") || t.contains("안내") || t == "네" || t.contains("네,") ||
            t.contains("응") || t.contains("예") || t.contains("좋아") || t.contains("가자") || t.contains("오케이") ||
            t.contains("ok")

    private fun askAgain(message: String) {
        listener.onPrompt(
            VoicePromptMessage(
                state = "listening",
                destination = destination?.displayName ?: "",
                mode = selectedMode.key,
                message = message
            )
        )
        speakThenListen(message)
    }

    // ── 음성 인식 ────────────────────────────────────────────────────────

    private fun speakThenListen(text: String) {
        if (ttsReady) {
            listenAfterSpeech = true
            speak(text)
            // TTS 콜백이 오지 않는 기기를 위해 안전장치
            mainHandler.postDelayed({
                if (listenAfterSpeech) {
                    listenAfterSpeech = false
                    beginListening()
                }
            }, 6000)
        } else {
            speak(text)
            mainHandler.postDelayed({ beginListening() }, 400)
        }
    }

    private fun speak(text: String) {
        if (!ttsReady) return
        stopScoForSpeech()
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "voice_prompt")
    }

    private fun beginListening() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { beginListening() }
            return
        }
        if (listening) return
        val sr = ensureRecognizer() ?: run {
            listener.onPrompt(
                VoicePromptMessage(
                    state = "error",
                    destination = destination?.displayName ?: "",
                    mode = selectedMode.key,
                    message = "음성 인식을 사용할 수 없습니다 (탭하여 다시 시도)"
                )
            )
            return
        }
        listening = true
        val token = ++listeningToken
        sr.setRecognitionListener(recognitionListenerFor(token))
        startScoForRecognition()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ko-KR")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
        }
        try {
            sr.startListening(intent)
        } catch (e: Exception) {
            listening = false
            Log.w(TAG, "음성 인식 시작 실패: ${e.message}")
            stopSco()
            listener.onPrompt(
                VoicePromptMessage(
                    state = "error",
                    destination = destination?.displayName ?: "",
                    mode = selectedMode.key,
                    message = "음성 인식을 시작하지 못했습니다 (탭하여 다시 시도)"
                )
            )
        }
        mainHandler.postDelayed(noSpeechRunnable, LISTEN_TIMEOUT_HINT_MS)
    }

    private val noSpeechRunnable = Runnable {
        if (!listening) return@Runnable
        stopListening()
        if (errorRetries < MAX_ERROR_RETRIES) {
            errorRetries++
            askAgain("잘 듣지 못했습니다. 다시 말씀해 주세요.")
        } else {
            listener.onPrompt(
                VoicePromptMessage(
                    state = "error",
                    destination = destination?.displayName ?: "",
                    mode = selectedMode.key,
                    message = "음성을 듣지 못했습니다. 탭하여 다시 말씀해 주세요"
                )
            )
        }
    }

    private fun stopListening() {
        mainHandler.removeCallbacks(noSpeechRunnable)
        if (!listening) return
        listening = false
        listeningToken++   // v0.71.2 (VOICE-01): 취소 뒤 늦게 도착하는 콜백 무효화
        try {
            recognizer?.cancel()
        } catch (_: Exception) {}
    }

    /** v0.72 (V072-VOICE-02): 오류 뒤 새 인스턴스로 교체 — 옛 인스턴스의 늦은 콜백은 토큰으로 버린다. */
    private fun recreateRecognizer() {
        val old = recognizer
        recognizer = null
        try { old?.cancel() } catch (_: Exception) {}
        try { old?.destroy() } catch (_: Exception) {}
    }

    private fun ensureRecognizer(): SpeechRecognizer? {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return null
        if (recognizer == null) {
            recognizer = try {
                SpeechRecognizer.createSpeechRecognizer(context.applicationContext).also {
                    it.setRecognitionListener(recognitionListenerFor(0))
                }
            } catch (e: Exception) {
                Log.w(TAG, "SpeechRecognizer 생성 실패: ${e.message}")
                null
            }
        }
        return recognizer
    }

    /** v0.71.2 (VOICE-01): 토큰이 붙은 리스너 — 취소·재시작 뒤 옛 세션의 늦은 오류로 TTS·재청취가 튀지 않는다. */
    private fun recognitionListenerFor(token: Int): RecognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            mainHandler.post {
                // v0.71.2 (VOICE-01): 취소·다른 세션 뒤 늦게 온 오류는 무시한다(askAgain·재청취로 마이크를 다시 잡지 않는다)
                if (token != listeningToken || !listening) return@post
                listening = false
                mainHandler.removeCallbacks(noSpeechRunnable)
                stopSco()
                Log.w(TAG, "인식 오류 code=$error")
                // v0.72 (V072-VOICE-02): 서버 연결 끊김(error=11)·일시 네트워크 오류는 recognizer 를 새로 만들어 재시도
                if (error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED ||
                    error == SpeechRecognizer.ERROR_NETWORK ||
                    error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                ) {
                    recreateRecognizer()
                }
                if (errorRetries < MAX_ERROR_RETRIES && error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    errorRetries++
                    askAgain(if (error == SpeechRecognizer.ERROR_NO_MATCH) "다시 말씀해 주세요." else "잘 듣지 못했습니다. 다시 말씀해 주세요.")
                } else {
                    listener.onPrompt(
                        VoicePromptMessage(
                            state = "error",
                            destination = destination?.displayName ?: "",
                            mode = selectedMode.key,
                            message = if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
                                "마이크 권한이 필요합니다. 폰 앱에서 권한을 허용해 주세요"
                            else "음성을 듣지 못했습니다. 탭하여 다시 말씀해 주세요"
                        )
                    )
                }
            }
        }

        override fun onResults(results: Bundle?) {
            mainHandler.post {
                if (token != listeningToken || !listening) return@post
                listening = false
                mainHandler.removeCallbacks(noSpeechRunnable)
                stopSco()
                val texts = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: arrayListOf()
                val best = texts.firstOrNull().orEmpty()
                if (best.isBlank()) {
                    askAgain("다시 말씀해 주세요.")
                    return@post
                }
                Log.i(TAG, "인식: $best")
                errorRetries = 0
                if (listeningStage == "dest") handleDestinationText(best) else handleCommandText(best)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    // ── SCO / 오디오 ─────────────────────────────────────────────────────

    private var ownSco = false

    private fun startScoForRecognition() {
        // v6.3 N-P1-02: 이미 자체 SCO 를 잡고 있으면 중복 acquire/startBluetoothSco 를 하지 않는다
        if (ownSco) return
        //       자체 SCO 는 OwnAudioModeGuard 로 공유해 라우터가 외부 VoIP 통화로 오인하지 않게 한다.
        val am = audioManager ?: return
        try {
            if (am.isBluetoothScoAvailableOffCall) {
                if (!OwnAudioModeGuard.canTakeCommunicationMode(am.mode)) {
                    Log.i(TAG, "SCO skipped — call/ringtone mode (mode=${am.mode})")
                    return
                }
                am.mode = AudioManager.MODE_IN_COMMUNICATION
                OwnAudioModeGuard.acquire(android.os.SystemClock.elapsedRealtime())
                ownSco = true
                am.startBluetoothSco()
                am.isBluetoothScoOn = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "SCO 시작 실패: ${e.message}")
        }
    }

    /** v5.5: 오디오 완전 양보 — 잡혀 있던 SCO·통화 모드를 즉시 `MODE_NORMAL` 로 해제한다. */
    fun yieldAudio() = stopScoForSpeech()

    /** v0.75 (VOICE-DUCK-01): 지금 목적지 안내 TTS 가 말하고 있는지 — 원터치 음성 제보 덕킹 판단용. */
    fun isSpeakingNow(): Boolean = try { tts?.isSpeaking == true } catch (_: Exception) { false }

    /** v0.75 (VOICE-DUCK-01): 읽고 있던 TTS 를 즉시 멈추고 SCO·통화 모드를 정리한다. */
    fun stopSpeechNow() {
        try { tts?.stop() } catch (_: Exception) {}
        stopScoForSpeech()
    }

    private fun stopScoForSpeech() {
        val am = audioManager ?: return
        // v0.83 (VOICE-NAV-SCO-OWNERSHIP-01): 우리가 잡은 SCO(ownSco)일 때만 해제한다.
        //   BluetoothAudioRouter·TTS 라우터가 소유한 SCO/통화모드는 절대 건드리지 않는다.
        if (!ownSco) return
        try {
            if (am.isBluetoothScoOn) {
                am.isBluetoothScoOn = false
                am.stopBluetoothSco()
            }
            // v6.0 A6-01: 통화(MODE_IN_CALL)·벨소리 모드 파괴 방지 — MODE_IN_COMMUNICATION 만 되돌린다
            if (am.mode == AudioManager.MODE_IN_COMMUNICATION) am.mode = AudioManager.MODE_NORMAL
        } catch (_: Exception) {
        } finally {
            ownSco = false
            OwnAudioModeGuard.release(android.os.SystemClock.elapsedRealtime())
        }
    }

    private fun stopSco() = stopScoForSpeech()

    // ── 유틸 ─────────────────────────────────────────────────────────────

    private fun currentModeFromPrefs(): TravelMode {
        val prefs = context.getSharedPreferences("rokid_hud_prefs", Context.MODE_PRIVATE)
        return TravelMode.fromKey(prefs.getString("travel_mode", TravelMode.DRIVING.key))
    }

    private fun nextMode(currentKey: String): TravelMode {
        val idx = MODES.indexOfFirst { it.key == currentKey }.let { if (it < 0) 0 else it }
        return MODES[(idx + 1) % MODES.size]
    }

    private fun modeKo(mode: TravelMode): String = when (mode) {
        TravelMode.DRIVING -> "차량"
        TravelMode.TRANSIT -> "대중교통"
        TravelMode.WALKING -> "도보"
        TravelMode.BICYCLE -> "자전거"
    }

    private fun spokenName(dest: SearchResult): String {
        val first = dest.displayName.split(",").firstOrNull()?.trim().orEmpty()
        return first.ifBlank { dest.displayName }
    }

    /** "강남역으로 가줘" 처럼 붙은 조사/요청 표현을 떼어낸다. */
    fun cleanDestination(raw: String): String {
        var t = raw.trim()
        val suffixes = listOf("으로 가줘", "로 가줘", "으로 가자", "로 가자", "까지", "으로", "로", "에", "좀")
        for (s in suffixes) {
            if (t.endsWith(s) && t.length > s.length + 1) {
                t = t.dropLast(s.length).trim()
                break
            }
        }
        t = t.replace(Regex("^(내비게이션|내비|길안내)\\s*"), "").trim()
        t = t.replace(Regex("(가줘|가자|안내해줘|찾아줘|검색해줘)$"), "").trim()
        return t
    }
}
