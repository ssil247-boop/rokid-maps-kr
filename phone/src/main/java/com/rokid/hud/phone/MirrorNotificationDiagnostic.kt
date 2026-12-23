package com.rokid.hud.phone

/**
 * v6.6: 순정 내비 알림 연동 **1줄 진단** — 세부 설정 카드에 보여 줄 상태 문자열만 보관한다.
 *
 * - 원문 텍스트·개인정보는 절대 넣지 않는다 — 패턴/줄 수/파싱 결과만 남긴다.
 * - 예: `수신: 네이버 · EXTRA 0자 / RV 3줄 · 파싱 OK (차량)`
 *       `수신: 네이버 · EXTRA 0자 / RV 2줄 · 파싱 FAIL (패턴 미일치)`
 * - 자동 시작 결과(`자동 시작: 켜짐 …` / `자동 시작: 차단됨 … 배터리 최적화 예외`)도 함께 보관한다.
 */
object MirrorNotificationDiagnostic {

    @Volatile private var lastLine: String = ""
    @Volatile private var lastAtMs: Long = 0L
    @Volatile private var autoStartLine: String = ""

    const val PLACEHOLDER = "진단: 아직 순정 내비 알림을 받지 않았습니다"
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

    private fun prefix(sourceKey: String, extraChars: Int, rvLines: Int, rvFailed: Boolean): String {
        val src = sourceLabel(sourceKey)
        val extra = extraChars.coerceAtLeast(0)
        val rv = if (rvFailed) "RV 실패" else "RV ${rvLines.coerceAtLeast(0)}줄"
        return "수신: $src · EXTRA ${extra}자 / $rv"
    }

    /** 예: `수신: 네이버 · EXTRA 0자 / RV 3줄 · 파싱 OK (차량)` / `... · 파싱 FAIL (패턴 미일치)` */
    fun format(
        sourceKey: String,
        extraChars: Int,
        rvLines: Int,
        rvFailed: Boolean = false,
        parsedOk: Boolean,
        mode: String = ""
    ): String {
        val result = if (parsedOk) {
            val m = modeLabel(mode)
            if (m.isNotEmpty()) "파싱 OK ($m)" else "파싱 OK"
        } else "파싱 FAIL (패턴 미일치)"
        return prefix(sourceKey, extraChars, rvLines, rvFailed) + " · " + result
    }

    /** 도착·안내 종료 문구를 감지했을 때의 1줄 진단. */
    fun formatArrival(sourceKey: String, extraChars: Int, rvLines: Int, rvFailed: Boolean = false): String =
        prefix(sourceKey, extraChars, rvLines, rvFailed) + " · 도착 문구 감지"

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

    fun reset() {
        lastLine = ""
        lastAtMs = 0L
        autoStartLine = ""
    }
}
