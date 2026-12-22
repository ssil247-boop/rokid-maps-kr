package com.rokid.hud.phone

/**
 * v6.3 (사용자 지시 11②): **안경 원터치 음성 대화 내비 흐름** — 순수 Kotlin(JVM 테스트 대상).
 *
 * 흐름:
 *   안경 원터치 → `"목적지 ㅇㅇㅇ 검색"` → 검색 결과 중 `"(목적지인) ㅇㅇㅇ"` 선택 →
 *   `"도착"` → `"차량" / "도보" / "대중교통" / "자전거"` → `"안내시작"` → 길안내 + `"길안내를 시작하겠습니다."`
 *
 * 7번의 버튼 흐름(`도착` → 4지선다 → `길안내`)과 같은 순서를 음성으로 그대로 밟는다.
 * STT 오인식(조사·군더더기·띄어쓰기)·취소·무음 타임아웃을 모두 규칙으로 다룬다.
 */
object VoiceDialogPolicy {

    enum class Stage { DEST, PICK, ACTION, MODE, READY }

    /** 단계별 무음 타임아웃(ms) — 이 시간 동안 말이 없으면 대화를 닫는다 */
    const val STAGE_TIMEOUT_MS = 45_000L

    private fun compact(text: String): String =
        text.replace(" ", "").replace(",", "").replace(".", "").trim().lowercase()

    /**
     * `"목적지 ㅇㅇㅇ 검색"` / `"ㅇㅇㅇ 검색"` / `"목적지 ㅇㅇㅇ"` 에서 검색어를 뽑는다.
     * 검색 명령이 아니면 null(기존처럼 목적지 이름으로 그대로 처리).
     */
    fun parseDestinationQuery(text: String): String? {
        var t = text.trim()
        if (t.isEmpty()) return null
        val c = compact(t)
        val hasSearchWord = c.contains("검색") || c.contains("찾아")
        val hasDestWord = c.startsWith("목적지") || c.startsWith("도착지")
        if (!hasSearchWord && !hasDestWord) return null
        t = t.replace(Regex("^(목적지|도착지)(인|는|가|를)"), "")
        t = t.replace(Regex("^(목적지|도착지)\\s*"), "")
        t = t.trim()
        t = t.replace(Regex("\\s*(을|를|좀)?\\s*(검색해\\s*줘|검색해줘|검색|찾아\\s*줘|찾아줘|찾아)$"), "")
        t = t.trim().trim('"', '\'', '.', ',')
        return t.ifBlank { null }
    }

    /** 검색 결과 이름들 중 발화에 해당하는 후보 인덱스. 못 찾으면 -1. */
    fun matchCandidate(text: String, names: List<String>): Int {
        if (names.isEmpty()) return -1
        var t = compact(text)
        t = t.replace(Regex("^(목적지(인|는|가)?|도착지(인|는|가)?)"), "")
        t = t.replace(Regex("(이|가|은|는|으로|로|맞나요|맞아요|이에요|입니다|이야|야)$"), "")
        if (t.isEmpty()) return -1
        // 1) 이름 후보와 정확히/부분 일치(후보가 발화를 포함하거나 발화가 후보를 포함)
        for ((i, n) in names.withIndex()) {
            val nn = compact(n).split(",").firstOrNull().orEmpty()
            if (nn.isEmpty()) continue
            if (nn == t || nn.contains(t) || t.contains(nn)) return i
        }
        // 2) 토큰 겹침 점수 — STT 오인식으로 일부만 같아도 가장 많이 겹치는 후보
        val tokens = t.split(Regex("\\s+")).filter { it.length >= 2 }
        if (tokens.isNotEmpty()) {
            var bestIdx = -1
            var bestScore = 0
            for ((i, n) in names.withIndex()) {
                val nn = compact(n)
                val score = tokens.count { nn.contains(it) }
                if (score > bestScore) { bestScore = score; bestIdx = i }
            }
            if (bestScore > 0) return bestIdx
        }
        return -1
    }

    /** 후보 선택 단계의 확인/거절/이동 발화. */
    fun pickIntent(text: String): String { // "confirm_first" | "reject" | "next" | "prev" | "match" | "unknown"
        val c = compact(text)
        return when {
            c.contains("다음") || c.contains("넘겨") || c.contains("뒤") -> "next"
            c.contains("이전") || c.contains("앞") || c.contains("전에") -> "prev"
            c.contains("아니") || c.contains("재검색") || c.contains("다시") || c.contains("틀렸") || c.contains("그게") -> "reject"
            c == "도착" || c == "맞아" || c == "맞아요" || c == "응" || c == "네" || c == "예" ||
                c.contains("첫번째") || c.contains("첫째") || c.contains("그걸로") || c.contains("그거") -> "confirm_first"
            else -> "unknown"
        }
    }

    /** 목적지 확인 다음 선택 — `도착` 또는 `모의주행`. */
    fun parseAction(text: String): String? {
        val c = compact(text)
        return when {
            c.contains("모의주행") || c.contains("모의") || c.contains("시뮬") || c.contains("가상") -> "demo"
            c.contains("도착") -> "dest"
            else -> null
        }
    }

    /** 이동수단 4지선다. */
    fun parseMode(text: String): TravelMode? {
        val c = compact(text)
        return when {
            c.contains("자전거") || c.contains("바이크") || c.contains("싸이클") -> TravelMode.BICYCLE
            c.contains("대중교통") || c.contains("버스") || c.contains("지하철") || c.contains("전철") ||
                c.contains("기차") || c.contains("대중") || c.contains("뚜벅이") -> TravelMode.TRANSIT
            c.contains("도보") || c.contains("걷기") || c.contains("걸어") || c.contains("산책") || c.contains("워킹") -> TravelMode.WALKING
            c.contains("차량") || c.contains("자동차") || c.contains("운전") || c.contains("드라이브") ||
                c.contains("차로") || c == "카" -> TravelMode.DRIVING
            else -> null
        }
    }

    /** `안내시작` 발화 — 띄어쓰기 무관. */
    fun isStartCommand(text: String): Boolean {
        val c = compact(text)
        if (c.isEmpty()) return false
        if (c.contains("안내시작") || c.contains("안내를시작") || c.contains("길안내시작") || c.contains("길안내를시작")) return true
        return c == "시작" || c == "출발" || c == "길안내" || c == "시작해" || c == "출발해" ||
            c == "시작해줘" || c == "가자" || c == "안내해"
    }

    fun isCancel(text: String): Boolean = VoiceCommands.isCancel(text)

    fun modeKo(mode: TravelMode): String = when (mode) {
        TravelMode.DRIVING -> "차량"
        TravelMode.TRANSIT -> "대중교통"
        TravelMode.WALKING -> "도보"
        TravelMode.BICYCLE -> "자전거"
    }

    /** 단계별 안내 문구(안경 HUD 오버레이 + TTS). */
    fun promptFor(stage: Stage, destName: String = "", mode: TravelMode? = null, candidatePosition: String = ""): String =
        when (stage) {
            Stage.DEST -> "목적지를 말씀하세요. 예: 목적지 강남역 검색"
            Stage.PICK -> {
                val pos = if (candidatePosition.isNotBlank()) "$candidatePosition · " else ""
                "${pos}$destName — 목적지인 $destName 맞나요?"
            }
            Stage.ACTION -> "$destName 목적지입니다. '도착'이라고 말씀해 주세요."
            Stage.MODE -> "이동 수단을 말씀하세요. 차량, 도보, 대중교통, 자전거."
            Stage.READY -> "${mode?.let { modeKo(it) } ?: "차량"} 선택. '안내시작'이라고 말씀하시면 길안내를 시작하겠습니다."
        }

    /** 검색 결과 첫 후보를 `목적지인 ○○○` 처럼 부르는 이름(표시 이름 첫 조각). */
    fun spokenName(displayName: String): String =
        displayName.split(",", "|").firstOrNull()?.trim().orEmpty().ifBlank { displayName }
}
