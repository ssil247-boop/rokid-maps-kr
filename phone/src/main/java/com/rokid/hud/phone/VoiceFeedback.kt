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
    val appVersion: String = ""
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

/** ⚙️ 설정에 저장하는 피드백 저장소(비공개 GitHub) — EncryptedSharedPreferences. */
object FeedbackSettings {
    const val KEY_FEEDBACK_REPO = "feedback_github_repo"
    const val KEY_FEEDBACK_TOKEN = "feedback_github_token"

    fun loadRepo(store: KeyValueStore): String = store.getString(KEY_FEEDBACK_REPO, "")?.trim().orEmpty()
    fun loadToken(store: KeyValueStore): String = store.getString(KEY_FEEDBACK_TOKEN, "")?.trim().orEmpty()
    fun save(store: KeyValueStore, repo: String, token: String) {
        store.putString(KEY_FEEDBACK_REPO, repo.trim())
        store.putString(KEY_FEEDBACK_TOKEN, token.trim())
    }
    fun loadRepo(context: Context): String = loadRepo(SecurePrefsFactory.getOrCreate(context))
    fun loadToken(context: Context): String = loadToken(SecurePrefsFactory.getOrCreate(context))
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
        val repo = FeedbackSettings.loadRepo(context)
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
