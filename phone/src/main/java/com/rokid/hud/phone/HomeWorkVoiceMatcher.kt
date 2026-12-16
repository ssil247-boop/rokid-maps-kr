package com.rokid.hud.phone

/**
 * 폰 화면의 원터치 버튼과 안경 음성 명령이 함께 쓰는 두 개의 저장 위치 구분자.
 * SharedPreferences(`rokid_hud_prefs`) 안에서 `home_*` / `work_*` 키로 저장한다.
 */
enum class HomeWorkSlot(val key: String, val emoji: String, val defaultLabel: String) {
    HOME("home", "\uD83C\uDFE0", "우리집"),
    WORK("work", "\uD83C\uDFE2", "회사");

    companion object {
        fun fromKey(key: String?): HomeWorkSlot? = entries.firstOrNull { it.key == key }
    }
}

/**
 * "집" · "우리집" · "집으로" · "회사" · "회사로" 처럼 **저장된 우리집/회사**를 가리키는 말인지 판정한다.
 *
 * - 안경 음성 검색(`VoiceNavigator`)과 폰 검색창(`MainActivity`)이 같은 규칙을 쓴다.
 * - 장소 이름 일부만 겹치는 경우("집현전", "회사동", "회사원")는 우리집/회사로 보지 않는다 —
 *   기존 장소 검색을 방해하지 않도록 **조사·요청 표현을 떼어 낸 뒤 정확히 일치**할 때만 인정한다.
 * - Android 의존성이 없어 단위 테스트(`HomeWorkVoiceMatcherTest`)로 검증한다.
 */
object HomeWorkVoiceMatcher {

    /** 우리집을 가리키는 말 — "수리집"은 "우리집"의 음성 인식 오타로 자주 나와 함께 받아 준다. */
    private val HOME_WORDS = setOf("집", "우리집", "수리집", "자택", "홈", "home")

    private val WORK_WORDS = setOf("회사", "직장", "사무실", "오피스", "work", "office", "company")

    /** 목적지 뒤에 붙는 조사·요청 표현과 동사 어미 (긴 것부터 떼어 낸다). */
    private val SUFFIXES = listOf(
        "으로가줘", "로가줘", "으로가자", "로가자", "으로안내해줘", "로안내해줘", "으로안내", "로안내",
        "으로가", "로가", "으로", "로", "까지", "가줘", "가자", "갈래", "에", "가"
    )

    /** "내비", "길안내" 처럼 앞에 붙는 말. */
    private val PREFIXES = listOf("내비게이션", "내비", "길안내")

    /** 음성·검색어가 우리집/회사를 가리키면 그 슬롯을, 아니면 null. */
    fun slotForPhrase(raw: String): HomeWorkSlot? {
        val base = normalize(raw)
        if (base.isEmpty()) return null
        return when {
            base in HOME_WORDS -> HomeWorkSlot.HOME
            base in WORK_WORDS -> HomeWorkSlot.WORK
            else -> null
        }
    }

    /** 공백·문장부호·앞뒤 수식어·조사를 떼어 낸 비교용 문자열. */
    fun normalize(raw: String): String {
        var t = raw.lowercase().replace(Regex("[\\s,.!?~·\"'()\\[\\]]"), "")
        for (p in PREFIXES) {
            if (t.length > p.length && t.startsWith(p)) {
                t = t.removePrefix(p)
                break
            }
        }
        // "우리집으로 가줘" → 우리집, "집에 가줘" → 집 처럼 조사·동사 어미를 모두 떼어 낼 때까지 반복한다.
        var changed = true
        while (changed) {
            changed = false
            for (s in SUFFIXES) {
                if (t.length > s.length && t.endsWith(s)) {
                    t = t.dropLast(s.length)
                    changed = true
                    break
                }
            }
        }
        return t
    }
}
