package com.rokid.hud.shared.guide

/**
 * v6.8 (C-02/04): **회전교차로 출구 번호** 해석 — 순수 계산(공용).
 *
 * - TMAP·카카오·네이버 안내문 `"회전교차로 2번째 출구"` · `"두 번째 출구"` · `"2번 출구"` 에서
 *   출구 번호(N)를 뽑아 음성 문구(`2번째 출구`)와 화면 표시에 쓴다.
 * - 출구 번호를 모르면 지어내지 않는다(빈 문자열).
 */
object RoundaboutPolicy {

    private val NUM_EXIT = Regex("(\\d{1,2})\\s*번째\\s*출구|(\\d{1,2})\\s*번\\s*출구|출구\\s*(\\d{1,2})")
    private val KO_NUM_EXIT = Regex("(한|두|세|네|다섯|여섯|일곱|여덟|아홉|첫)\\s*번째\\s*출구|(한|두|세|네|다섯|여섯|일곱|여덟|아홉|첫)\\s*번\\s*출구")

    private fun koreanNumber(word: String): Int? = when (word) {
        "한", "첫" -> 1
        "두" -> 2
        "세" -> 3
        "네" -> 4
        "다섯" -> 5
        "여섯" -> 6
        "일곱" -> 7
        "여덟" -> 8
        "아홉" -> 9
        else -> null
    }

    /** 문장에서 회전교차로 출구 번호(1~20)를 뽑는다. 없으면 null. */
    fun exitNumber(text: String?): Int? {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return null
        NUM_EXIT.find(t)?.let { m ->
            val n = (m.groupValues[1].ifBlank { m.groupValues[2].ifBlank { m.groupValues[3] } }).toIntOrNull()
            if (n != null && n in 1..20) return n
        }
        KO_NUM_EXIT.find(t)?.let { m ->
            val word = m.groupValues[1].ifBlank { m.groupValues[2] }
            val n = koreanNumber(word)
            if (n != null && n in 1..20) return n
        }
        return null
    }

    /** 음성·화면용 출구 문구 — `2번째 출구`. 번호를 모르면 빈 문자열. */
    fun exitLabel(text: String?): String = exitNumber(text)?.let { "${it}번째 출구" } ?: ""

    /** 회전교차로 음성 문구 — 번호가 있으면 `"약 N미터 앞 회전교차로입니다. 2번째 출구로 진출하세요."` */
    fun voicePhrase(distanceLabel: String, maneuverText: String?): String {
        val base = if (distanceLabel.isBlank()) "회전교차로입니다." else "$distanceLabel 앞 회전교차로입니다."
        val exit = exitLabel(maneuverText)
        return if (exit.isBlank()) base else "$base ${exit}로 진출하세요."
    }
}
