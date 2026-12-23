package com.rokid.hud.phone

/**
 * v6.6 → v6.6.1: 순정 내비 알림 연동 **1줄 진단** — 세부 설정 카드에 보여 줄 상태 문자열만 보관한다.
 *
 * - 원문 텍스트·개인정보는 절대 넣지 않는다 — 구조 신호(문자 수·줄 수·뷰 종류·액션 수·파싱 결과·예외 클래스)만 남긴다.
 * - v6.6.1 형식(실기기 `RV 0줄` 원인을 1초에 판별):
 *   `수신: 네이버 · EX17/RV0 · cv1/bcv1/hv0 · mAct=9 · txb · OK(차량)`
 *   `수신: 네이버 · EX17/RV0 · cv1/bcv1/hv0 · mAct=-1 · txb · FAIL(패턴미일치) · err=SecurityException`
 *   - `EX{n}` = 알림 EXTRA 글자 수 합 · `RV{n}` = RemoteViews 추출 글자 줄 수(`RV실패` = 시도했는데 0)
 *   - `cv/bcv/hv` = contentView · bigContentView · headsUpContentView 유무(1/0)
 *   - `mAct={n}` = `mActions` 리플렉션 액션 수(-1 = 리플렉션 막힘/볼 뷰 없음)
 *   - `t x b l s u` = EXTRA 키 존재 축약(title · text · bigText · textLines · summary · subText) — 없으면 `-`
 *   - 마지막 = `OK(차량)` / `OK` / `FAIL(패턴미일치)` / `도착문구`, 예외가 있으면 `· err=<예외 클래스 이름>`
 * - 자동 시작 결과(`자동 시작: 켜짐 …` / `자동 시작: 차단됨 … 배터리 최적화 예외`)도 함께 보관한다.
 *
 * v6.6.2: **원문 확인·복사(로컬 전용)** — 마지막으로 수신한 진행 중 순정 내비 알림의 원문 미리보기를
 * 메모리에만([rawPreview]) 보관한다. 설정 카드에서 눈으로 보고 `원문 복사` 버튼으로 폰 클립보드에 복사만
 * 할 수 있다 — **파일·`Log.*`·네트워크·BT·GitHub 어디로도 보내지 않는다.** 최대 [RAW_MAX_CHARS]자.
 */
object MirrorNotificationDiagnostic {

    @Volatile private var lastLine: String = ""
    @Volatile private var lastAtMs: Long = 0L
    @Volatile private var autoStartLine: String = ""
    /** v6.6.2: 마지막 진행 중 순정 내비 알림의 원문 미리보기(메모리 전용 · 기본 빈 문자열). */
    @Volatile private var rawPreview: String = ""

    const val PLACEHOLDER = "진단: 아직 순정 내비 알림을 받지 않았습니다"
    const val RAW_PLACEHOLDER = "아직 수신된 순정 내비 알림 원문이 없습니다"
    const val RAW_MAX_CHARS = 500
    private const val RAW_NONE = "(없음)"
    const val AUTO_START_DEFAULT =
        "자동 시작: 순정 내비 알림이 오면 Balni 내비가 자동으로 켜집니다 (순정 내비 + 안경 앱만 켜 두면 됨 · 차단 시 배터리 최적화 예외 필요)"

    fun sourceLabel(sourceKey: String): String = when (sourceKey.trim().lowercase()) {
        "naver" -> "네이버"
        "tmap" -> "티맵"
        "kakao" -> "카카오"
        "" -> "순정"
        else -> sourceKey.trim()
    }

    fun modeLabel(mode: String): String = when (mode.trim().lowercase()) {
        "driving" -> "차량"
        "transit" -> "대중교통"
        "walking" -> "도보"
        "bicycle" -> "자전거"
        "" -> ""
        else -> mode.trim()
    }

    /**
     * v6.6.1: 알림 EXTRA 키 존재 축약 — `t`(title) `x`(text) `b`(bigText) `l`(textLines) `s`(summaryText)
     * `u`(subText). 아무 키도 없으면 `-`.
     */
    fun extraKeyFlags(
        hasTitle: Boolean,
        hasText: Boolean,
        hasBigText: Boolean,
        hasTextLines: Boolean = false,
        hasSummaryText: Boolean = false,
        hasSubText: Boolean = false
    ): String {
        val sb = StringBuilder(6)
        if (hasTitle) sb.append('t')
        if (hasText) sb.append('x')
        if (hasBigText) sb.append('b')
        if (hasTextLines) sb.append('l')
        if (hasSummaryText) sb.append('s')
        if (hasSubText) sb.append('u')
        return sb.toString().ifEmpty { "-" }
    }

    private fun bit(v: Boolean): String = if (v) "1" else "0"

    private fun prefix(
        sourceKey: String,
        extraChars: Int,
        rvLines: Int,
        rvFailed: Boolean,
        hasContentView: Boolean,
        hasBigContentView: Boolean,
        hasHeadsUpContentView: Boolean,
        actionsCount: Int,
        extraKeys: String
    ): String {
        val src = sourceLabel(sourceKey)
        val extra = extraChars.coerceAtLeast(0)
        val rv = if (rvFailed) "RV실패" else "RV${rvLines.coerceAtLeast(0)}"
        val views = "cv${bit(hasContentView)}/bcv${bit(hasBigContentView)}/hv${bit(hasHeadsUpContentView)}"
        val mAct = "mAct=${if (actionsCount < 0) -1 else actionsCount.coerceAtLeast(0)}"
        val keys = extraKeys.trim().ifEmpty { "-" }
        return "수신: $src · EX$extra/$rv · $views · $mAct · $keys"
    }

    private fun withError(line: String, error: String): String =
        if (error.isBlank()) line else "$line · err=${error.trim()}"

    /**
     * 예: `수신: 네이버 · EX17/RV0 · cv1/bcv1/hv0 · mAct=9 · txb · OK(차량)`
     *     `수신: 네이버 · EX17/RV0 · cv1/bcv1/hv0 · mAct=-1 · txb · FAIL(패턴미일치) · err=SecurityException`
     */
    fun format(
        sourceKey: String,
        extraChars: Int,
        rvLines: Int,
        rvFailed: Boolean = false,
        parsedOk: Boolean,
        mode: String = "",
        hasContentView: Boolean = false,
        hasBigContentView: Boolean = false,
        hasHeadsUpContentView: Boolean = false,
        actionsCount: Int = -1,
        extraKeys: String = "",
        error: String = ""
    ): String {
        val result = if (parsedOk) {
            val m = modeLabel(mode)
            if (m.isNotEmpty()) "OK($m)" else "OK"
        } else "FAIL(패턴미일치)"
        return withError(
            prefix(
                sourceKey, extraChars, rvLines, rvFailed,
                hasContentView, hasBigContentView, hasHeadsUpContentView, actionsCount, extraKeys
            ) + " · " + result,
            error
        )
    }

    /** 도착·안내 종료 문구를 감지했을 때의 1줄 진단 (`… · 도착문구`). */
    fun formatArrival(
        sourceKey: String,
        extraChars: Int,
        rvLines: Int,
        rvFailed: Boolean = false,
        hasContentView: Boolean = false,
        hasBigContentView: Boolean = false,
        hasHeadsUpContentView: Boolean = false,
        actionsCount: Int = -1,
        extraKeys: String = "",
        error: String = ""
    ): String = withError(
        prefix(
            sourceKey, extraChars, rvLines, rvFailed,
            hasContentView, hasBigContentView, hasHeadsUpContentView, actionsCount, extraKeys
        ) + " · 도착문구",
        error
    )

    fun record(line: String, nowMs: Long = System.currentTimeMillis()) {
        lastLine = line
        lastAtMs = nowMs
    }

    fun latest(): String = lastLine

    fun latestOrDefault(): String = lastLine.ifBlank { PLACEHOLDER }

    fun lastUpdatedAtMs(): Long = lastAtMs

    /** 자동 시작 결과 — 성공/차단 사유(예외 클래스 이름만)를 남긴다. */
    fun noteAutoStart(success: Boolean, blockedReason: String = "") {
        autoStartLine = if (success) {
            "자동 시작: 켜짐 — 순정 내비 알림 수신 시 Balni 내비가 자동으로 시작됩니다"
        } else {
            val why = blockedReason.ifBlank { "백그라운드 시작 제한" }
            "자동 시작: 차단됨($why) — 배터리 최적화 예외(설정 → 앱 → Balni 내비 → 배터리 → 제한 없음)를 허용해 주세요"
        }
    }

    fun autoStartMessage(): String = autoStartLine.ifBlank { AUTO_START_DEFAULT }

    // ── v6.6.2: 원문 확인·복사 (로컬 전용 · 로그·전송 없음) ─────────────────────

    /**
     * v6.6.2: 원문 미리보기 문자열을 만든다.
     *
     * ```
     * [t] <title 또는 (없음)>
     * [x] <text 또는 (없음)>
     * [b] <bigText 또는 (없음)>
     * [l] <textLines 를 / 로 이음 — 있을 때만>
     * [s] <summaryText — 있을 때만>
     * [u] <subText — 있을 때만>
     * [rv] <RemoteViews 글자 — 있을 때만>
     * [extras] <EXTRA 키 축약 — 있을 때만>
     * ```
     * 전체 길이는 [capRaw] 로 [RAW_MAX_CHARS]자 이하로 자른다.
     */
    fun formatRawPreview(
        title: String?,
        text: String?,
        bigText: String?,
        textLines: List<String> = emptyList(),
        summaryText: String? = null,
        subText: String? = null,
        rvTexts: List<String> = emptyList(),
        extraKeys: String = ""
    ): String {
        fun value(s: String?): String = s?.trim()?.takeIf { it.isNotEmpty() } ?: RAW_NONE
        fun joined(list: List<String>): String = list
            .mapNotNull { it.trim().takeIf { s -> s.isNotEmpty() } }
            .joinToString(" / ")
        val sb = StringBuilder(128)
        sb.append("[t] ").append(value(title)).append('\n')
        sb.append("[x] ").append(value(text)).append('\n')
        sb.append("[b] ").append(value(bigText)).append('\n')
        val lines = joined(textLines)
        if (lines.isNotEmpty()) sb.append("[l] ").append(lines).append('\n')
        summaryText?.trim()?.takeIf { it.isNotEmpty() }?.let { sb.append("[s] ").append(it).append('\n') }
        subText?.trim()?.takeIf { it.isNotEmpty() }?.let { sb.append("[u] ").append(it).append('\n') }
        val rv = joined(rvTexts)
        if (rv.isNotEmpty()) sb.append("[rv] ").append(rv).append('\n')
        extraKeys.trim().takeIf { it.isNotEmpty() }?.let { sb.append("[extras] ").append(it).append('\n') }
        return capRaw(sb.toString().trimEnd())
    }

    /** v6.6.2: 원문 미리보기 길이 상한(기본 500자). 넘치면 말줄임표로 자른다. */
    fun capRaw(raw: String, max: Int = RAW_MAX_CHARS): String {
        val t = raw.trim()
        if (max <= 0) return ""
        if (t.length <= max) return t
        if (max == 1) return "…"
        return t.take(max - 1) + "…"
    }

    /** v6.6.2: 원문 미리보기를 메모리에만 기억한다(진행 중 순정 내비 알림일 때만 리스너가 호출). */
    fun recordRawPreview(raw: String) {
        rawPreview = capRaw(raw)
    }

    /** v6.6.2: 마지막 원문 미리보기(없으면 빈 문자열). */
    fun rawPreview(): String = rawPreview

    /** v6.6.2: 설정 카드 표시용 — 아직 없으면 안내 문구. */
    fun rawPreviewOrDefault(): String = rawPreview.ifBlank { RAW_PLACEHOLDER }

    /** v6.6.2: 원문 미리보기만 비운다(진단 줄은 유지). */
    fun clearRawPreview() {
        rawPreview = ""
    }

    fun reset() {
        lastLine = ""
        lastAtMs = 0L
        autoStartLine = ""
        rawPreview = ""
    }
}
