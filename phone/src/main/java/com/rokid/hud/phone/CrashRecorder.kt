package com.rokid.hud.phone

import android.content.Context
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * v4.4: **자체 크래시 기록기** — 앱이 예외로 죽을 때 원인을 기기에 남긴다.
 *
 * - `Thread.setDefaultUncaughtExceptionHandler` 를 감싸, 원래 핸들러로 넘기기 전에
 *   `filesDir/crash_log.txt` 에 시각·스레드·예외·스택을 한 건씩 덧붙인다(최대 [MAX_BYTES], 오래된 것부터 정리).
 * - 서버로 보내지 않는다 — 이 기기에만 남고, 세부 설정 → `🛠 자체 크래시 기록 보기` 에서 확인·복사·지우기 할 수 있다.
 * - 예외 처리 중 크래시가 나지 않도록 모든 동작을 try/catch 로 감싼다.
 * - 안드로이드 API 에 의존하지 않는 부분(포맷·정리)은 JVM 단위 테스트로 검증한다(`CrashRecorderV44Test`).
 */
object CrashRecorder {

    private const val TAG = "CrashRecorder"
    const val FILE_NAME = "crash_log.txt"
    /** v0.71 (FB-02): 마지막으로 기록한 앱 버전 — 버전이 바뀌면 구버전 크래시 스택을 비운다 */
    const val VERSION_FILE_NAME = "crash_log_version.txt"
    /** 기록 파일 최대 크기 — 넘으면 앞쪽(오래된 기록)을 버린다. */
    const val MAX_BYTES = 96 * 1024
    /** 한 건에 남기는 스택 최대 길이(문자) */
    const val MAX_ENTRY_CHARS = 6_000

    private val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    @Volatile private var installed = false

    /** 앱 시작 때 한 번 설치한다. v0.71 (FB-02): 앱 버전이 바뀌면 구버전 스택을 먼저 비운다. */
    fun install(context: Context) {
        if (installed) return
        installed = true
        val appContext = context.applicationContext
        // v0.71 (FB-02): 버전 변경 시 구버전(예: etOpinetKey lateinit) 크래시 스택이 계속 첨부되던 문제 —
        //   패키지 버전을 읽어 이전과 다르면 crash_log 를 비운다. 모든 동작은 try/catch.
        try {
            val pm = appContext.packageManager
            val pkg = appContext.packageName
            @Suppress("DEPRECATION")
            val versionName = pm.getPackageInfo(pkg, 0).versionName?.trim().orEmpty()
            if (versionName.isNotEmpty()) clearIfVersionChanged(appContext, versionName)
        } catch (_: Throwable) {
        }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                append(appContext, thread.name, throwable, currentVersion(appContext))
            } catch (_: Throwable) {
            }
            // 원래 핸들러(시스템 기본)로 넘겨 앱이 정상적으로 종료되게 한다.
            previous?.uncaughtException(thread, throwable)
        }
    }

    /** 앱 버전(패키지 versionName). 못 읽으면 빈 문자열. */
    fun currentVersion(context: Context): String = try {
        val pm = context.applicationContext.packageManager
        @Suppress("DEPRECATION")
        pm.getPackageInfo(context.applicationContext.packageName, 0).versionName?.trim().orEmpty()
    } catch (_: Throwable) {
        ""
    }

    /**
     * v0.71 (FB-02): 앱 버전이 바뀌었으면 이전 버전 크래시 기록을 지우고 새 버전을 저장한다.
     * @return 지웠으면 true.
     */
    fun clearIfVersionChanged(context: Context, appVersion: String): Boolean {
        val ver = appVersion.trim()
        if (ver.isEmpty()) return false
        return try {
            val dir = context.applicationContext.filesDir
            val vf = File(dir, VERSION_FILE_NAME)
            val prev = if (vf.exists()) vf.readText().trim() else ""
            if (prev == ver) return false
            val f = File(dir, FILE_NAME)
            if (f.exists()) f.delete()
            vf.writeText(ver)
            true
        } catch (_: Throwable) {
            false
        }
    }

    /** 예외 한 건을 기록한다(직접 호출해도 된다). */
    fun append(context: Context, threadName: String, throwable: Throwable, appVersion: String = "") {
        try {
            val entry = formatEntry(System.currentTimeMillis(), threadName, throwable, appVersion)
            val file = File(context.applicationContext.filesDir, FILE_NAME)
            val old = if (file.exists()) file.readText() else ""
            val sep = if (old.isEmpty() || old.endsWith("\n")) "" else "\n"
            // v6.0 B5-01: Kotlin '+' 가 if 보다 우선해 entry 가 버려지던 우선순위 버그 수정
            val merged = trimToMax(old + sep + entry)
            file.writeText(merged)
        } catch (e: Throwable) {
            Log.w(TAG, "크래시 기록 실패: ${e.message}")
        }
    }

    /**
     * 예외를 사람이 읽을 수 있는 한 건의 글로 만든다(순수 계산).
     * v0.71 (FB-02): 헤더에 발생 버전(`ver=`)을 함께 적어 구버전 크래시와 현버전 크래시를 구분한다.
     */
    fun formatEntry(nowMs: Long, threadName: String, throwable: Throwable, appVersion: String = ""): String {
        val sw = StringWriter()
        PrintWriter(sw).use { throwable.printStackTrace(it) }
        val trace = sw.toString().take(MAX_ENTRY_CHARS)
        val whenText = synchronized(stamp) { stamp.format(Date(nowMs)) }
        val verPart = if (appVersion.isBlank()) "" else " · ver=${appVersion.trim()}"
        return "═══ $whenText$verPart · thread=$threadName · ${throwable.javaClass.name}: ${throwable.message ?: ""}\n" +
            trace.trimEnd() + "\n"
    }

    /** v0.71 (FB-02): 기록 글에서 가장 마지막(최신) 크래시의 발생 버전·시각을 뽑는다. 없으면 빈 값. */
    fun latestEntryMeta(text: String): Pair<String, String> {
        val lastHeader = text.lineSequence().lastOrNull { it.startsWith("═══") } ?: return "" to ""
        val body = lastHeader.removePrefix("═══ ")
        val parts = body.split(" · ")
        val at = parts.getOrNull(0)?.trim().orEmpty()
        val ver = parts.firstOrNull { it.trim().startsWith("ver=") }?.substringAfter("ver=")?.trim().orEmpty()
        return ver to at
    }

    /** 너무 길어지면 앞쪽(오래된 기록)을 잘라낸다(순수 계산) — 기록 경계에서 최신 것부터 남긴다. */
    fun trimToMax(text: String, maxBytes: Int = MAX_BYTES): String {
        if (text.toByteArray(Charsets.UTF_8).size <= maxBytes) return text
        val parts = text.split("═══").drop(1)
        if (parts.isEmpty()) return takeLastBytesUtf8(text, maxBytes)
        val kept = ArrayDeque<String>()
        var size = 0
        for (p in parts.asReversed()) {
            val entryBytes = ("═══" + p).toByteArray(Charsets.UTF_8).size
            if (size + entryBytes > maxBytes && kept.isNotEmpty()) break
            kept.addFirst("═══" + p)
            size += entryBytes
        }
        val out = kept.joinToString("")
        return if (out.toByteArray(Charsets.UTF_8).size <= maxBytes) out else takeLastBytesUtf8(out, maxBytes)
    }

    /** v6.0 B5-03: UTF-8 바이트 상한으로 뒤에서 잘라낸다 — 멀티바이트(한글) 경계를 깨지 않는다. */
    internal fun takeLastBytesUtf8(text: String, maxBytes: Int): String {
        if (maxBytes <= 0) return ""
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size <= maxBytes) return text
        var start = bytes.size - maxBytes
        // UTF-8 연속 바이트(10xxxxxx)는 건너뛰고 선행 바이트에서 시작한다
        while (start < bytes.size && (bytes[start].toInt() and 0xC0) == 0x80) start++
        return String(bytes, start, bytes.size - start, Charsets.UTF_8)
    }

    /** 저장된 기록 전체(최신이 아래). 없으면 빈 문자열. */
    fun read(context: Context): String {
        return try {
            val file = File(context.applicationContext.filesDir, FILE_NAME)
            if (file.exists()) file.readText() else ""
        } catch (_: Throwable) {
            ""
        }
    }

    /** 마지막 기록 한 줄 요약 — 기록이 없으면 "최근 오류 기록 없음". */
    fun summary(context: Context): String = summaryOf(read(context))

    /** v4.4: 저장된 기록 글 → 한 줄 요약(순수 계산). */
    fun summaryOf(text: String): String {
        if (text.isBlank()) return "최근 오류 기록 없음"
        val lastHeader = text.lineSequence().lastOrNull { it.startsWith("═══") } ?: ""
        val count = text.lineSequence().count { it.startsWith("═══") }
        return "최근 오류 ${count}건 · ${lastHeader.removePrefix("═══ ")}"
    }

    fun clear(context: Context) {
        try {
            val file = File(context.applicationContext.filesDir, FILE_NAME)
            if (file.exists()) file.delete()
        } catch (_: Throwable) {
        }
    }
}
