package com.rokid.hud.phone

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

/**
 * v0.98 (`v0.98-OSM-OVERPASS-ENDPOINT-RESILIENCE-01` A1) — **OSM Overpass 공용 엔드포인트·정책 단일 출처(SSOT)**.
 *
 * 실측(2027-01-02): 공개 인스턴스가 밤 시간대 504·과부하·응답 1.4~30.5초로 흔들렸고, 앱은 8초 타임아웃·
 * 이전 주소(kumi)·`Retry-After` 미처리·클라이언트마다 제각각 UA(7종)였다.
 *  - 1순위 `overpass.private.coffee` (무료·레이트리밋 없음, 앱 사용 허용) → 2순위 `overpass-api.de`(폴백)
 *  - UA 단일화 — Overpass 운영 정책이 요구하는 앱 식별
 *  - 읽기 타임아웃 8→15초(백그라운드 스레드 전용)
 *  - 429/504 는 `Retry-After`(초 또는 HTTP 날짜) 우선, 없으면 60초 백오프 — 인스턴스별 회로차단
 *  - 응답 최상위에 `"remark": "runtime error"`(Overpass 런타임 오류) 또는 HTML 오류 페이지가 오면 실패로 본다
 *
 * 데이터 출처: © OpenStreetMap contributors (ODbL 1.0). API 키 0개.
 */
object OverpassEndpoints {

    /** 1순위 private.coffee(앱 허용) → 2순위 overpass-api.de(폴백). kumi 는 private.coffee 로 이전됨. */
    val ENDPOINTS: List<String> = listOf(
        "https://overpass.private.coffee/api/interpreter",
        "https://overpass-api.de/api/interpreter"
    )

    /** 정책 요구 — 앱 식별 UA 하나로 통일 */
    const val USER_AGENT = "BalniNavi/0.98 (personal navigation app; ssil247@gmail.com)"

    const val CONNECT_TIMEOUT_MS = 6_000
    const val READ_TIMEOUT_MS = 15_000

    /** 429/504 에 Retry-After 가 없을 때 기본 백오프(ms) */
    const val DEFAULT_BACKOFF_MS = 60_000L

    /** 응답 본문 상한 — 이보다 큰 오류 페이지는 읽지 않는다 */
    private const val MAX_ERROR_BODY_CHARS = 64_000

    private val openUntilMs = ConcurrentHashMap<String, Long>()

    /** `Retry-After` 헤더(초 또는 HTTP-date)와 상태코드 → 백오프(ms). 429/504 만 의미, 그 외 0. */
    fun backoffMs(retryAfterHeader: String?, status: Int, nowMs: Long = System.currentTimeMillis()): Long {
        if (status != 429 && status != 504 && status !in 500..599) return 0L
        val raw = retryAfterHeader?.trim().orEmpty()
        if (raw.isEmpty()) return DEFAULT_BACKOFF_MS
        val secs = raw.toLongOrNull()
        if (secs != null) return (secs.coerceAtLeast(0L)) * 1000L
        // HTTP-date 형식 — 예: Wed, 21 Oct 2015 07:28:00 GMT
        return try {
            val fmt = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("GMT")
            }
            val at = fmt.parse(raw)?.time ?: return DEFAULT_BACKOFF_MS
            (at - nowMs).coerceIn(1_000L, 600_000L)
        } catch (_: Exception) {
            DEFAULT_BACKOFF_MS
        }
    }

    /** 이 엔드포인트가 백오프(회로 열림) 중인가 */
    fun isBackedOff(endpoint: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        (openUntilMs[endpoint] ?: 0L) > nowMs

    /** 429/5xx·Retry-After 기록 — 다음 [backoffMs] 동안 이 엔드포인트를 건너뛴다. */
    fun recordFailure(endpoint: String, status: Int, retryAfterHeader: String?, nowMs: Long = System.currentTimeMillis()) {
        val ms = backoffMs(retryAfterHeader, status, nowMs)
        if (ms <= 0L) return
        openUntilMs[endpoint] = nowMs + ms
    }

    fun recordSuccess(endpoint: String) {
        openUntilMs.remove(endpoint)
    }

    fun clearForTests() {
        openUntilMs.clear()
    }

    /** Overpass JSON 응답인지 — HTML 오류 페이지·`remark: runtime error` 는 실패. */
    fun isUsableBody(body: String?): Boolean {
        if (body.isNullOrBlank()) return false
        val head = body.trimStart()
        if (head.startsWith("<")) return false
        val idx = body.indexOf("\"remark\"")
        if (idx >= 0) {
            val tail = body.substring(idx, (idx + 160).coerceAtMost(body.length))
            if (tail.contains("runtime error", ignoreCase = true)) return false
        }
        return body.contains("\"elements\"")
    }

    /** 백오프 중이 아닌 첫 엔드포인트부터 시도 순서 */
    fun candidates(nowMs: Long = System.currentTimeMillis()): List<String> =
        ENDPOINTS.filter { !isBackedOff(it, nowMs) }.ifEmpty { ENDPOINTS }

    /**
     * 공용 POST 조회 — 엔드포인트를 순서대로 시도(429/5xx 는 기록 후 즉시 다음 미러로).
     * 성공 응답 본문만 돌려주고, 모두 실패하면 null.
     */
    fun post(query: String, readTimeoutMs: Int = READ_TIMEOUT_MS): String? {
        val body = "data=" + java.net.URLEncoder.encode(query, "UTF-8")
        val now = System.currentTimeMillis()
        for (endpoint in candidates(now)) {
            var conn: java.net.HttpURLConnection? = null
            try {
                conn = (java.net.URL(endpoint).openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", USER_AGENT)
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = readTimeoutMs
                }
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                if (code == 200) {
                    val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    if (isUsableBody(text)) {
                        recordSuccess(endpoint)
                        return text
                    }
                    // 200 이지만 런타임 오류 본문 — 실패로 보고 다음 미러
                    continue
                }
                val errBody = try {
                    conn.errorStream?.bufferedReader()?.use { r ->
                        val sb = StringBuilder()
                        val buf = CharArray(2048)
                        while (sb.length < MAX_ERROR_BODY_CHARS) {
                            val n = r.read(buf)
                            if (n <= 0) break
                            sb.append(buf, 0, n)
                        }
                        sb.toString()
                    }
                } catch (_: Exception) {
                    null
                }
                recordFailure(endpoint, code, conn.getHeaderField("Retry-After"))
                if (!isUsableBody(errBody)) {
                    // 오류 본문은 버린다 — 다음 미러 시도
                }
            } catch (_: Exception) {
                // 네트워크 오류 — 다음 미러 시도
            } finally {
                try { conn?.disconnect() } catch (_: Exception) {}
            }
        }
        return null
    }
}
