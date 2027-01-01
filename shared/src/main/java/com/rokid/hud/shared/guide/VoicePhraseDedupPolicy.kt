package com.rokid.hud.shared.guide

/**
 * v0.97 (#2 `v0.97-DEDUP-BANGMYEON-TTS-01`): **음성 안내 방면 조사 정규화·연속 중복 구절 축약** — 순수 Kotlin.
 *
 * 발니님 실주행 제보(2027-01-01 16:46): *"내비 안내시 방면으로 방면으로 중복 음성안내 수정"*.
 * `directionActionPhrase(dir, phrase)` 가 `"$dir 방면으로 $phrase"` 를 조립할 때 `dir` 끝에 이미
 * `방면/방면으로/방향으로/방향/쪽` 이 붙어 있거나 `phrase` 가 이미 `방면으로 …` 로 시작하면
 * `"방면으로 방면으로"` 가 겹쳐 발화될 수 있었다.
 */
object VoicePhraseDedupPolicy {

    private const val PARTICLE_HEAD = "(?:방면으로|방면|방향으로|방향|쪽으로|쪽)"
    private const val PARTICLE_PHRASE = "(?:방면으로|방면|방향으로|방향)"

    private val TRAILING = Regex("\\s*$PARTICLE_HEAD\\s*$")
    private val LEADING = Regex("^\\s*$PARTICLE_PHRASE\\s+")
    private val HAS_PHRASE = Regex(PARTICLE_PHRASE)
    private val REPEATED = Regex("($PARTICLE_PHRASE)(?:\\s*$PARTICLE_PHRASE)+")

    /** `dir` 끝의 중복 조사(`방면으로|방면|방향으로|방향|쪽으로|쪽`)를 떼어 순수 지명만 남긴다. */
    fun normalizeDirection(dir: String): String {
        val raw = dir.trim()
        if (raw.isEmpty()) return ""
        val stripped = TRAILING.replace(raw, "").trim()
        // 입자만 덩그러니 남는 경우(예: "방면")는 원문 유지
        return if (stripped.isEmpty()) raw else stripped
    }

    /** `phrase` 앞머리에 붙은 `방면으로 …` / `방면 …` 절을 떼어 낸다. */
    fun stripLeadingParticle(phrase: String): String {
        val raw = phrase.trim()
        if (raw.isEmpty()) return ""
        val stripped = LEADING.replace(raw, "").trim()
        return if (stripped.isEmpty()) raw else stripped
    }

    /** 문구 안에 이미 `방면`/`방면으로`/`방향`/`방향으로` 가 들어 있는가. */
    fun hasParticle(phrase: String): Boolean = HAS_PHRASE.containsMatchIn(phrase)

    /**
     * 최종 TTS 문자열 안전 가드 — 연속으로 반복된 방면 구절(`방면으로 방면으로`, `방면 방면`,
     * `방향으로 방향으로`, `방면으로 방면`)을 첫 구절 하나로 축약하고 과도한 공백을 정리한다.
     */
    fun collapse(text: String): String {
        if (text.isEmpty()) return text
        var t = REPEATED.replace(text) { it.groupValues[1] }
        t = t.replace(Regex(" {2,}"), " ").trim()
        return t
    }
}
