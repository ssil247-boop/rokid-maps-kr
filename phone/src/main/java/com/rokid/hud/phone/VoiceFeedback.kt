package com.rokid.hud.phone

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import java.util.concurrent.Executors

/**
 * v6.2 (사용자 지시 3): **원터치 음성 개선사항 피드백 파이프라인**.
 *
 * - 즉시 반영할 수 있는 교정(제한속도·카메라·화살표·차선 등)은 기존처럼 [VoiceFieldReportParser] 가 바로 반영한다.
 * - 그와 무관하게 **모든 원터치 음성 시도**를 로컬에 보관한다:
 *     `filesDir/fieldreports/feedback_{epoch}.m4a`(있으면) + `feedback_{epoch}.json`
 *     (STT 텍스트 · 좌표 · 속도 · 제한속도 · 도로명 · 안내 상태 · 파서 결과 · 최근 CrashRecorder/주행 로그).
 * - 설정(⚙️ → API 키·피드백)에 **비공개 GitHub 저장소 `owner/repo` 와 토큰**을 넣으면
 *     GitHub Contents API 로 `feedback/` 폴더에 자동 업로드한다.
 *     · 토큰은 저장소에 하드코딩하지 않는다(사용자가 기기 설정에 입력, EncryptedSharedPreferences 저장).
 *     · 업로드 전 GET /repos/{owner}/{repo} 로 `private == true` 를 확인한다 — **공개 저장소에는 절대 올리지 않는다**.
 *     · 토큰은 로그·JSON 어디에도 남기지 않는다.
 * - 위치·음성이 포함되므로 로컬 보관은 최근 50건/20MB 로 롤링한다.
 */
data class VoiceFeedbackMeta(
    val epochMs: Long,
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val speedKmh: Double = -1.0,
    val speedLimitKmh: Int = -1,
    val roadName: String = "",
    val maneuver: String = "",
    val distToNextM: Double = -1.0,
    val travelMode: String = "",
    val sttText: String = "",
    val command: String = "",
    val applied: Boolean = false,
    val note: String = "",
    val appVersion: String = "",
    /** v0.71 (FB-05): 위치가 0,0 이라 직전 유효 좌표로 폴백했는지 */
    val latFallback: Boolean = false,
    /** v0.71 (FB-05): 직전 유효 fix 가 얼마나 오래됐는지(ms, -1 모름) */
    val fixAgeMs: Long = -1L,
    /** v0.71 (FB-02): crash_log 에 남은 가장 최근 크래시의 발생 버전 (구버전 스택 구분용) */
    val crashAppVersion: String = "",
    /** v0.72 (V072-LIMITBTN-01): 제보 경로 — `voice`(안경 원터치 음성) / `phone_button`(폰 제보 버튼) */
    val source: String = "voice",
    /** v0.72: 폰 제보 버튼 종류 — `speed_limit` · `mobile_camera` · `voice` … */
    val reportType: String = "",
    /** v0.72: 제보 시점 진행 방위(도, -1 모름) */
    val headingDeg: Double = -1.0,
    /** v0.72: 제보 시점 진행 방향(`북`·`북동` … 모르면 빈 문자열) */
    val direction: String = ""
)

object VoiceFeedbackPolicy {
    const val DIR_NAME = "fieldreports"
    const val FEEDBACK_FOLDER = "feedback"
    const val MAX_LOCAL_FILES = 100 // json + m4a ≈ 50건
    const val MAX_LOCAL_BYTES = 20L * 1024 * 1024

    /** `owner/repo` 형식 검증(공백·경로문자 금지). */
    fun isValidRepoSlug(slug: String?): Boolean {
        val s = slug?.trim().orEmpty()
        if (s.isEmpty()) return false
        val parts = s.split("/")
        if (parts.size != 2) return false
        val re = Regex("^[A-Za-z0-9_.-]{1,100}$")
        return re.matches(parts[0]) && re.matches(parts[1])
    }

    fun fileNameOf(epochMs: Long, ext: String): String = "feedback_${epochMs}.$ext"

    /** 피드백 JSON — 토큰 등 비밀값은 절대 넣지 않는다. */
    fun buildJson(meta: VoiceFeedbackMeta, hasAudio: Boolean, extraLogTail: String = ""): String {
        val o = JSONObject()
        o.put("ts", meta.epochMs)
        o.put("appVersion", meta.appVersion)
        // v0.71 (FB-02/05): 크래시 발생 버전 · 마지막 유효 fix 나이 · 좌표 폴백 여부
        if (meta.crashAppVersion.isNotBlank()) o.put("crashAppVersion", meta.crashAppVersion)
        o.put("latFallback", meta.latFallback)
        o.put("lastFixAgeMs", meta.fixAgeMs)
        // v0.72 (V072-LIMITBTN-01): 제보 출처·종류·방위 — 폰 버튼 제보도 음성 제보와 같은 형식으로 올라간다
        o.put("source", meta.source)
        if (meta.reportType.isNotBlank()) o.put("reportType", meta.reportType)
        o.put("headingDeg", meta.headingDeg)
        if (meta.direction.isNotBlank()) o.put("direction", meta.direction)
        o.put("sttText", meta.sttText)
        o.put("command", meta.command)
        o.put("applied", meta.applied)
        o.put("note", meta.note)
        o.put("hasAudio", hasAudio)
        o.put("lat", meta.lat)
        o.put("lng", meta.lng)
        o.put("speedKmh", meta.speedKmh)
        o.put("speedLimitKmh", meta.speedLimitKmh)
        o.put("roadName", meta.roadName)
        o.put("maneuver", meta.maneuver)
        o.put("distToNextM", meta.distToNextM)
        o.put("travelMode", meta.travelMode)
        if (extraLogTail.isNotBlank()) o.put("logTail", extraLogTail.takeLast(4000))
        return o.toString()
    }

    /** 로컬 보관 상한(건수·용량)으로 오래된 것부터 정리한다. 남긴 파일 목록 반환. */
    fun pruneLocal(dir: File, maxFiles: Int = MAX_LOCAL_FILES, maxBytes: Long = MAX_LOCAL_BYTES): List<File> {
        val files = dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() } ?: return emptyList()
        val kept = ArrayList<File>()
        var total = 0L
        for (f in files) {
            total += f.length()
            if (kept.size < maxFiles && total <= maxBytes) kept.add(f) else {
                try { f.delete() } catch (_: Exception) {}
            }
        }
        return kept
    }

    /** 저장 + 업로드가 가능한 설정인지. */
    fun isConfigured(repo: String?, token: String?): Boolean =
        isValidRepoSlug(repo) && !token.isNullOrBlank()
}

/**
 * v0.72 (V072-LIMITBTN-01): **폰 제보 버튼(제한속도·이동식 카메라 등) → 비공개 피드백 큐**.
 *
 * 사용자 지시(2026-12-24 21:15): `"앞으로 폰에서 제보해도 깃허브에 같이올려서 펌업전분석후 반영되도록해"`.
 * - 음성 제보와 **같은 로컬 큐**(`filesDir/fieldreports/feedback_{epoch}.json`, `hasAudio=false`)에 적재한다.
 * - 업로드는 기존 [FeedbackUploadScheduler] / [FeedbackUploadWorker] 가 비공개 저장소(`private==true` 확인)로 올린다.
 * - 토큰은 기존 설정값만 쓰고 여기저장하지 않는다.
 */
object PhoneReportFeedback {
    private const val TAG = "PhoneReportFeedback"
    const val SOURCE = "phone_button"

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "phone-report-feedback").apply { isDaemon = true }
    }

    /** 백그라운드에서 JSON 을 적재하고 업로드 작업을 예약한다(실패는 로그만). */
    fun queueAsync(context: Context, meta: VoiceFeedbackMeta, logTail: String = "") {
        try {
            executor.execute {
                try {
                    queueNow(context, meta, logTail)
                } catch (e: Exception) {
                    Log.w(TAG, "폰 제보 피드백 적재 실패: ${e.javaClass.simpleName}")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "폰 제보 피드백 예약 실패: ${e.javaClass.simpleName}")
        }
    }

    /** JSON 적재 + 일괄 업로드 예약(동기). 적재된 파일을 돌려준다. */
    fun queueNow(context: Context, meta: VoiceFeedbackMeta, logTail: String = ""): File {
        val dir = File(context.filesDir, VoiceFeedbackPolicy.DIR_NAME).apply { mkdirs() }
        val epoch = meta.epochMs.takeIf { it > 0 } ?: System.currentTimeMillis()
        val json = VoiceFeedbackPolicy.buildJson(
            meta.copy(epochMs = epoch, source = SOURCE),
            hasAudio = false,
            extraLogTail = logTail
        )
        val file = File(dir, VoiceFeedbackPolicy.fileNameOf(epoch, "json"))
        file.writeText(json, Charsets.UTF_8)
        VoiceFeedbackPolicy.pruneLocal(dir)
        try { FeedbackUploadScheduler.enqueue(context) } catch (_: Exception) {}
        return file
    }
}

/** ⚙️ 설정에 저장하는 피드백 저장소(비공개 GitHub) — EncryptedSharedPreferences. */
object FeedbackSettings {
    const val KEY_FEEDBACK_REPO = "feedback_github_repo"
    const val KEY_FEEDBACK_TOKEN = "feedback_github_token"
    /**
     * v6.4.1: 발니님 기본 비공개 피드백 저장소 — 저장소 입력란이 비어 있을 때 이 이름을 쓴다.
     * 토큰은 절대 기본값·하드코딩 없음(발니님이 1회 입력). 업로드 전 항상 `private==true` 를 확인한다.
     * (2026-12-23 확인: 실제 비공개 저장소 `ssil247-boop/Balni-navi-feedback-` 존재 · feedback/ 업로드 확인)
     */
    const val DEFAULT_FEEDBACK_REPO = "ssil247-boop/Balni-navi-feedback-"

    fun loadRepo(store: KeyValueStore): String = store.getString(KEY_FEEDBACK_REPO, "")?.trim().orEmpty()
    fun loadToken(store: KeyValueStore): String = store.getString(KEY_FEEDBACK_TOKEN, "")?.trim().orEmpty()
    fun save(store: KeyValueStore, repo: String, token: String) {
        store.putString(KEY_FEEDBACK_REPO, repo.trim())
        store.putString(KEY_FEEDBACK_TOKEN, token.trim())
    }
    fun loadRepo(context: Context): String = loadRepo(SecurePrefsFactory.getOrCreate(context))
    fun loadToken(context: Context): String = loadToken(SecurePrefsFactory.getOrCreate(context))

    /** v6.4.1: 저장소 입력란이 비어 있으면 기본 비공개 저장소를 쓴다(토큰이 있을 때만 업로드됨은 그대로). */
    fun effectiveRepo(store: KeyValueStore): String =
        loadRepo(store).ifBlank { DEFAULT_FEEDBACK_REPO }
    fun effectiveRepo(context: Context): String =
        loadRepo(context).ifBlank { DEFAULT_FEEDBACK_REPO }
}

/**
 * 비공개 GitHub 저장소 `feedback/` 폴더 자동 업로더.
 * - 토큰이 없거나 저장소 설정이 없으면 아무 것도 하지 않는다.
 * - 업로드 전 저장소가 `private:true` 인지 확인한다(공개 저장소 금지).
 */
class VoiceFeedbackUploader(private val context: Context) {
    private val executor = Executors.newSingleThreadExecutor()
    @Volatile var lastStatus: String = ""
        private set

    fun uploadAsync(epochMs: Long, json: String, audioFile: File?) {
        val repo = FeedbackSettings.effectiveRepo(context)
        val token = FeedbackSettings.loadToken(context)
        if (!VoiceFeedbackPolicy.isConfigured(repo, token)) {
            lastStatus = "저장소 미설정 — 로컬 보관만"
            return
        }
        executor.execute {
            try {
                if (!isPrivateRepo(repo, token)) {
                    lastStatus = "공개 저장소는 업로드 금지 — 로컬 보관만"
                    Log.w(TAG, "feedback upload skipped: repo not private")
                    return@execute
                }
                val base = VoiceFeedbackPolicy.fileNameOf(epochMs, "json")
                putContents(repo, token, "feedback/$base", json.toByteArray(Charsets.UTF_8), "Add voice feedback $base")
                if (audioFile != null && audioFile.exists()) {
                    val aName = VoiceFeedbackPolicy.fileNameOf(epochMs, "m4a")
                    putContents(repo, token, "feedback/$aName", audioFile.readBytes(), "Add voice feedback audio $aName")
                }
                lastStatus = "업로드 완료"
                Log.i(TAG, "feedback uploaded to private repo feedback/")
            } catch (e: Exception) {
                lastStatus = "업로드 실패: ${e.javaClass.simpleName}"
                Log.w(TAG, "feedback upload failed: ${e.javaClass.simpleName}")
            }
        }
    }

    fun shutdown() {
        try { executor.shutdown() } catch (_: Exception) {}
    }

    /**
     * v6.4 지시 3: **로컬 대기 피드백 일괄 업로드**(동기, WorkManager 작업자에서 호출).
     *  - `filesDir/fieldreports/feedback_*.json` 을 오래된 것부터 올린다(같은 epoch 의 `.m4a` 가 있으면 함께).
     *  - 저장소가 비공개(`private=true`)인지 한 번 확인한다 — 공개 저장소면 아무 것도 올리지 않고 되돌린다.
     *  - 항목 하나가 성공하면 로컬 json(+m4a)을 지워 다시 올리지 않는다. 실패는 로컬에 보존한다.
     *  - 토큰은 로그·파일 어디에도 남기지 않는다.
     */
    fun uploadPendingBatch(repo: String, token: String): FeedbackBatchPolicy.BatchResult {
        val dir = File(context.filesDir, VoiceFeedbackPolicy.DIR_NAME)
        val names = dir.listFiles()?.filter { it.isFile }?.map { it.name } ?: emptyList()
        val pending = FeedbackBatchPolicy.pendingJsonNames(names)
        if (pending.isEmpty()) {
            lastStatus = "올릴 피드백 없음"
            return FeedbackBatchPolicy.BatchResult(0, 0, 0, retry = false)
        }
        if (!isPrivateRepo(repo, token)) {
            lastStatus = "공개 저장소는 업로드 금지 — 로컬 보관만"
            Log.w(TAG, "feedback batch skipped: repo not private")
            return FeedbackBatchPolicy.BatchResult(0, 0, pending.size, retry = false)
        }
        var uploaded = 0
        var failed = 0
        for (name in pending) {
            val jsonFile = File(dir, name)
            try {
                val json = jsonFile.readText(Charsets.UTF_8)
                val hasAudio = try { JSONObject(json).optBoolean("hasAudio", false) } catch (_: Exception) { false }
                putContents(repo, token, "${VoiceFeedbackPolicy.FEEDBACK_FOLDER}/$name", json.toByteArray(Charsets.UTF_8), "Add voice feedback $name")
                val audioName = FeedbackBatchPolicy.audioNameFor(name, hasAudio)
                val audioFile = audioName?.let { File(dir, it) }
                if (audioName != null && audioFile != null && audioFile.exists()) {
                    putContents(repo, token, "${VoiceFeedbackPolicy.FEEDBACK_FOLDER}/$audioName", audioFile.readBytes(), "Add voice feedback audio $audioName")
                }
                // 업로드 성공 — 로컬에서 지운다(실패하면 남아서 다음 실행에 재시도)
                try { jsonFile.delete() } catch (_: Exception) {}
                try { if (audioFile != null && audioFile.exists()) audioFile.delete() } catch (_: Exception) {}
                uploaded++
            } catch (e: Exception) {
                failed++
                Log.w(TAG, "feedback batch item failed: ${e.javaClass.simpleName}")
            }
        }
        val remaining = pending.size - uploaded
        lastStatus = if (failed == 0) "업로드 완료 ${uploaded}건" else "업로드 실패 ${failed}건 — 로컬 보존"
        return FeedbackBatchPolicy.BatchResult(uploaded = uploaded, failed = failed, remaining = remaining)
    }

    private fun isPrivateRepo(repo: String, token: String): Boolean {
        val conn = (URL("https://api.github.com/repos/$repo").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "BalniNavi")
        }
        try {
            if (conn.responseCode !in 200..299) return false
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            return JSONObject(body).optBoolean("private", false)
        } finally {
            conn.disconnect()
        }
    }

    private fun putContents(repo: String, token: String, path: String, bytes: ByteArray, message: String) {
        val conn = (URL("https://api.github.com/repos/$repo/contents/$path").openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "BalniNavi")
            setRequestProperty("Content-Type", "application/json")
        }
        try {
            val payload = JSONObject().apply {
                put("message", message)
                put("content", Base64.getEncoder().encodeToString(bytes))
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("GitHub contents upload HTTP $code")
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val TAG = "VoiceFeedback"
    }
}
