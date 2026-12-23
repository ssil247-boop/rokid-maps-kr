package com.rokid.hud.phone

import java.util.Locale

/**
 * v5.4: **순정 내비 알림 출처** — 네이버지도 · 티맵 · 카카오내비 · 카카오맵.
 *
 * 안드로이드 `NotificationListenerService` 가 받은 진행 중 알림의 **패키지 이름**으로만 구분한다.
 * (접근성 서비스·화면 크롤링 없음 — 알림 텍스트만 읽는다.)
 */
enum class MirrorNavSource(val key: String, val labelKo: String, val packages: List<String>) {
    NAVER("naver", "네이버내비 알림", listOf("com.nhn.android.nmap")),
    TMAP("tmap", "티맵 알림", listOf("com.skt.tmap.ku")),
    KAKAO("kakao", "카카오내비 알림", listOf("com.locnall.KimGiSa", "net.daum.android.map"));

    companion object {
        /** 지원 패키지 전체(소문자 비교). */
        val ALL_PACKAGES: Set<String> = entries.flatMap { it.packages }.map { it.lowercase(Locale.ROOT) }.toSet()

        fun fromPackage(packageName: String?): MirrorNavSource? {
            val pkg = packageName?.trim()?.lowercase(Locale.ROOT) ?: return null
            if (pkg.isEmpty()) return null
            return entries.firstOrNull { e -> e.packages.any { it.lowercase(Locale.ROOT) == pkg } }
        }
    }
}

/**
 * v5.4: 순정 내비 알림에서 뽑아낸 **연동 상태** — 순수 데이터(안드로이드 의존 없음).
 *
 * 값이 없는 항목은 빈 문자열·-1 로 두고, 안경 HUD 는 **있는 값만 안전하게** 표시한다.
 * (순정 앱 알림이 단순한 경우까지 지어내지 않는다.)
 */
data class MirrorNavState(
    val source: MirrorNavSource,
    /** `driving` | `transit` | `walking` | `bicycle` */
    val mode: String = "driving",
    /** 앱 공통 maneuver 키: straight | left | right | uturn | highway_enter | ic_exit | roundabout | fork */
    val maneuver: String = "",
    /** 다음 회전까지 남은 거리(m) — 없으면 -1 */
    val distanceM: Int = -1,
    /** 교차로·도로명·정류장/역 이름 (예: `만수사거리`) */
    val roadName: String = "",
    /** 도착 예정 문구 (예: `도착 19:12`) */
    val etaText: String = "",
    /** 남은 시간·거리 (예: `남은 38분 · 24.5km`) */
    val remainText: String = "",
    /** 순정 알림에 단속/제한속도가 있으면 그 제한속도(km/h) — 있으면 1순위 */
    val speedLimitKmh: Int = -1,
    /** 순정 알림의 단속/카메라 문구 (예: `단속 250m (50km/h)`, `50km 단속`) */
    val cameraText: String = "",
    /** 순정 알림의 단속 예고 거리(m) — 없으면 -1 */
    val cameraDistM: Int = -1,
    /** 대중교통 노선 (예: `72번`, `1호선`) */
    val transitLine: String = "",
    /** 대중교통 정류장/역 (예: `시청앞 정류장`, `인천역`) */
    val transitStop: String = "",
    /** 하차까지 남은 정거장 수 — 모르면 -1 */
    val transitStopsLeft: Int = -1,
    /** `하차` | `환승` | `탑승` */
    val transitAction: String = "",
    /** 대중교통 한 줄 요약 (예: `72번 · 시청앞 정류장 · 3정거장 후 하차`) */
    val transitText: String = "",
    /** 도보·자전거 한 줄 요약 (예: `도보 240m · 우회전`) */
    val walkText: String = "",
    /** 알림에서 읽은 원문 요약(진단용 — 프로토콜로 보내지 않는다) */
    val rawText: String = ""
)

/**
 * v5.4: **`ExternalNavNotificationParser`** — 순정 내비 앱 진행 중 알림의
 * `title`·`text`·`subText`·`bigText` 에서 차량·대중교통·도보·자전거 안내를 뽑아내는 순수 Kotlin 파서.
 *
 * - 네이버지도(`com.nhn.android.nmap`) · 티맵(`com.skt.tmap.ku`) · 카카오내비(`com.locnall.KimGiSa`) ·
 *   카카오맵(`net.daum.android.map`) 만 처리한다.
 * - 알림 앱마다 문구가 달라도 핵심 토큰(회전 방향·거리·`도착 HH:MM`·`N분`·`Nkm`·`Nkm 단속`·
 *   `N번 버스`·`N호선`·`N정거장`·`하차/환승`·`도보`·`자전거`)으로 파싱한다.
 * - 안내와 무관한 알림(광고·일반 알림)이면 null → 기존 알림 미러링 경로로 그대로 흘러간다.
 */
object ExternalNavNotificationParser {

    private const val NUM = "(\\d+(?:\\.\\d+)?)"

    // 도착 예정 시각 — `도착 19:12`, `도착 예정 19:12`, `오후 7:12 도착`
    private val ETA_AFTER = Regex("도착\\s*(?:예정\\s*)?(?:(오전|오후)\\s*)?(\\d{1,2}:\\d{2})")
    private val ETA_BEFORE = Regex("(?:(오전|오후)\\s*)?(\\d{1,2}:\\d{2})\\s*(?:도착|도착\\s*예정)")
    // v6.6: 네이버지도 차량 알림 `6.8km · 오후 3:10 · 19분` — `도착` 없이 오전/오후 시각만 오는 형식
    private val ETA_AMPM_ONLY = Regex("(오전|오후)\\s*(\\d{1,2}):(\\d{2})")

    // 남은 시간 — `38분`, `1시간 20분`, `38분 남음`
    private val REMAIN_MINUTES = Regex("(?:남은\\s*)?(?:(\\d+)\\s*시간\\s*)?(\\d+)\\s*분(?:\\s*남음)?")
    // 남은 거리 — `24.5km`, `24.5km 남음`
    private val REMAIN_KM = Regex("${NUM}\\s*(?:km|킬로미터)(?:\\s*남음)?")

    // 회전 안내 거리 — `300m 앞`, `300m`, `1.2km 앞`
    private val ANY_DISTANCE = Regex("${NUM}\\s*(km|m|킬로미터|미터)")

    // 단속 / 제한속도
    private val LIMIT_BEFORE_UNIT = Regex("(?:제한속도?|단속)\\s*(\\d{1,3})\\s*(?:km|킬로)")
    // v5.7: `50km/h` · `60 km/h` · `50킬로미터/시` 형식 (예: `단속 250m (50km/h)`, `속도제한 60km/h`)
    private val LIMIT_KMH = Regex("(\\d{1,3})\\s*(?:km\\s*/\\s*h|킬로미터\\s*/\\s*시|kph)", RegexOption.IGNORE_CASE)
    // v5.7: `시속 50km` · `시속 60킬로미터` 형식 (예: `단속카메라 300m (시속 50km)`)
    private val LIMIT_SI_SPEED = Regex("시속\\s*(\\d{1,3})\\s*(?:km|킬로미터|킬로)")
    // v5.7: `구간` 을 뺐다 — `고속도로 100km 구간` 같은 거리 문구를 제한속도로 오탐하지 않는다.
    private val LIMIT_UNIT_BEFORE_WORD = Regex("(\\d{1,3})\\s*(?:km|킬로미터)(?:/h)?\\s*(?:단속|제한|이하|초과)")
    private val CAMERA_DIST = Regex("단속\\s*(?:까지\\s*)?${NUM}\\s*(km|m|킬로미터|미터)")
    private val CAMERA_MENTION = Regex("(?:과속\\s*)?단속\\s*카메라|단속\\s*구간|카메라\\s*단속")

    // 대중교통
    private val BUS_LINE = Regex("(\\d{1,4}(?:-\\d{1,2})?)\\s*번(?:\\s*버스)?")
    private val SUBWAY_LINE = Regex("([0-9]+\\s*호선|[가-힣]+선)")
    private val STOP_NAME = Regex("([가-힣A-Za-z0-9]+(?:\\s?[가-힣A-Za-z0-9]+)?\\s?(?:정류장|정류소|역))")
    private val STOPS_LEFT = Regex("(\\d+)\\s*정거장")
    private val DEST_UNTIL = Regex("([가-힣A-Za-z0-9]{2,}(?:\\s?[가-힣A-Za-z0-9]+)?)\\s*까지")

    // 도로/교차로명 후보 — 토큰 경계에서만 잡는다(예: `새로운` 속 `새로` 같은 부분 일치 금지)
    private val ROAD_FROM_TURN = Regex("([가-힣A-Za-z0-9]+)\\s*(?:에서|사거리에서|교차로에서)\\s*(?:좌회전|우회전|유턴|직진)")
    private val ROAD_TOKEN = Regex("(?:^|[\\s·|•,(])([가-힣A-Za-z0-9]+(?:사거리|교차로|삼거리|오거리|대로|고속도로|IC|JC|TG|대교|교량|터널|지하차도|로|길))(?=$|[\\s·|•,.)])")

    private val STOPWORDS = setOf(
        "네이버지도", "네이버", "티맵", "tmap", "카카오내비", "카카오맵", "카카오", "지도", "길안내",
        "도로", "진행", "안내", "방면", "고속도로", "도착", "현재", "남은", "앞", "후", "직진", "좌회전", "우회전"
    )

    /** 이 패키지가 v5.4 순정 내비 알림 연동 대상인가. */
    fun isSupportedPackage(packageName: String?): Boolean = MirrorNavSource.fromPackage(packageName) != null

    /**
     * 알림 필드에서 연동 상태를 파싱한다.
     * 지원하지 않는 패키지이거나, 내비게이션과 무관한 알림(또는 아무 값도 못 뽑은 경우)이면 null.
     */
    fun parse(
        packageName: String?,
        title: String?,
        text: String?,
        subText: String? = null,
        bigText: String? = null,
        // v6.6: 커스텀 RemoteViews 에서 꺼낸 글자 조각(네이버지도 차량 알림 등)과 아이콘 힌트(회전 방향)
        remoteViewsTexts: List<String> = emptyList(),
        iconHint: String = "",
        // v6.6.1: 추가 폴백 — Notification.EXTRA_TEXT_LINES · EXTRA_SUMMARY_TEXT
        textLines: List<String> = emptyList(),
        summaryText: String? = null
    ): MirrorNavState? {
        val source = MirrorNavSource.fromPackage(packageName) ?: return null
        // bigText 가 가장 자세하고, title 은 앱 이름인 경우가 많아 마지막에 붙인다.
        val parts = (listOf(bigText, text, subText, summaryText, title)
            .mapNotNull { it?.trim()?.takeIf { s -> s.isNotEmpty() } } +
            textLines.mapNotNull { it.trim().takeIf { s -> s.isNotEmpty() } } +
            remoteViewsTexts.mapNotNull { it.trim().takeIf { s -> s.isNotEmpty() } })
            .distinct()
        if (parts.isEmpty()) return null
        val content = parts.joinToString(" \n ").replace(Regex("[\\r\\t]+"), " ")
        val normalized = content.replace(Regex("[ ]{2,}"), " ")

        val mode = detectMode(normalized)
        val etaText = parseEta(normalized)
        val remainText = parseRemain(normalized)
        val camera = parseCamera(normalized)
        val maneuver = parseManeuver(normalized, iconHint)

        // 남은 시간·거리 문구는 회전 거리 후보에서 뺀다(예: `도착 19:12 · 38분 · 24.5km` 의 24.5km).
        val withoutRemain = stripRemainClauses(normalized, etaText, remainText)
        val distanceM = parseDistance(withoutRemain)
        // v6.6: 거리·방향·시각·남은 시간 중 하나라도 있는 내비 알림일 때만 `~로` 접미사 없는 지명을 도로명으로 쓴다
        //       (일반 광고·안내 알림이 지명 하나로 내비 상태로 오인되지 않게).
        val navSignal = distanceM >= 0 || maneuver.isNotEmpty() || etaText.isNotEmpty() ||
            remainText.isNotEmpty() || camera.text.isNotEmpty() || camera.limitKmh > 0
        val roadNameForDriving = parseRoadName(withoutRemain, mode).ifEmpty {
            if (navSignal && mode == "driving") parseLandmarkName(withoutRemain) else ""
        }

        if (mode == "transit") {
            val line = parseTransitLine(normalized)
            val stop = parseStopName(normalized)
            val stopsLeft = STOPS_LEFT.find(normalized)?.groupValues?.get(1)?.toIntOrNull() ?: -1
            val action = when {
                normalized.contains("환승") -> "환승"
                normalized.contains("하차") || normalized.contains("내리") -> "하차"
                normalized.contains("탑승") || normalized.contains("승차") -> "탑승"
                else -> ""
            }
            val transitText = buildTransitText(line, stop, stopsLeft, action)
            val hasSomething = line.isNotEmpty() || stop.isNotEmpty() || stopsLeft >= 0 || action.isNotEmpty() ||
                etaText.isNotEmpty() || remainText.isNotEmpty() || camera.limitKmh > 0 || distanceM >= 0
            if (!hasSomething) return null
            return MirrorNavState(
                source = source,
                mode = "transit",
                maneuver = maneuver,
                distanceM = distanceM,
                roadName = stop.ifEmpty { line }.ifEmpty { roadNameForDriving },
                etaText = etaText,
                remainText = remainText,
                speedLimitKmh = camera.limitKmh,
                cameraText = camera.text,
                cameraDistM = camera.distM,
                transitLine = line,
                transitStop = stop,
                transitStopsLeft = stopsLeft,
                transitAction = action,
                transitText = transitText,
                rawText = normalized.take(180)
            )
        }

        if (mode == "walking" || mode == "bicycle") {
            val label = if (mode == "bicycle") "자전거" else "도보"
            val walkText = buildWalkText(label, distanceM, maneuver, normalized)
            val hasSomething = distanceM >= 0 || walkText.isNotEmpty() || etaText.isNotEmpty() ||
                remainText.isNotEmpty() || camera.limitKmh > 0
            if (!hasSomething) return null
            return MirrorNavState(
                source = source,
                mode = mode,
                maneuver = maneuver,
                distanceM = distanceM,
                roadName = parseDestName(normalized).ifEmpty { roadNameForDriving },
                etaText = etaText,
                remainText = remainText,
                speedLimitKmh = camera.limitKmh,
                cameraText = camera.text,
                cameraDistM = camera.distM,
                walkText = walkText,
                rawText = normalized.take(180)
            )
        }

        // 차량
        val hasSomething = maneuver.isNotEmpty() || distanceM >= 0 || etaText.isNotEmpty() ||
            remainText.isNotEmpty() || camera.limitKmh > 0 || camera.text.isNotEmpty() ||
            roadNameForDriving.isNotEmpty()
        if (!hasSomething) return null
        return MirrorNavState(
            source = source,
            mode = "driving",
            maneuver = maneuver,
            distanceM = distanceM,
            roadName = roadNameForDriving,
            etaText = etaText,
            remainText = remainText,
            speedLimitKmh = camera.limitKmh,
            cameraText = camera.text,
            cameraDistM = camera.distM,
            rawText = normalized.take(180)
        )
    }

    // ── 내부 파싱 ──────────────────────────────────────────────────────────────

    private fun detectMode(text: String): String {
        if (text.contains("자전거")) return "bicycle"
        // 대중교통 토큰 — 버스 번호·호선·정거장·정류장·환승·탑승·하차
        val transitHits = listOf("버스", "호선", "정거장", "정류장", "정류소", "환승", "탑승", "승차", "하차")
            .count { text.contains(it) }
        val hasStation = Regex("[가-힣A-Za-z0-9]+역(?:\\s|에서|까지|·|$|,|\\))").containsMatchIn(text)
        if (transitHits >= 1 || hasStation) return "transit"
        if (text.contains("도보")) return "walking"
        return "driving"
    }

    private fun parseEta(text: String): String {
        ETA_AFTER.find(text)?.let { m ->
            val ampm = m.groupValues[1].trim()
            val time = m.groupValues[2]
            return ("도착 " + (if (ampm.isNotEmpty()) "$ampm " else "") + time).trim()
        }
        ETA_BEFORE.find(text)?.let { m ->
            val ampm = m.groupValues[1].trim()
            val time = m.groupValues[2]
            return ("도착 " + (if (ampm.isNotEmpty()) "$ampm " else "") + time).trim()
        }
        // v6.6: `오후 3:10` → `도착 15:10` (24시간제). `도착` 단어가 없는 네이버지도 차량 알림 형식.
        ETA_AMPM_ONLY.find(text)?.let { m ->
            val ampm = m.groupValues[1]
            val h = m.groupValues[2].toIntOrNull() ?: return@let
            val min = m.groupValues[3]
            if (h !in 0..23) return@let
            val h24 = when {
                ampm == "오후" && h in 1..11 -> h + 12
                ampm == "오후" && h == 12 -> 12
                ampm == "오전" && h == 12 -> 0
                else -> h
            }
            return "도착 " + String.format(Locale.US, "%02d:%s", h24, min)
        }
        return ""
    }

    private fun parseRemain(text: String): String {
        // `도착 19:12 · 38분 · 24.5km` 처럼 도착/남은 절과 그 뒤 절들에 남은 시간·거리가 흩어져 있다.
        // 도착·남은 절을 기준으로 뒤 2절까지만 본다 — 회전 안내 `2km 앞 우회전` 은 들어오지 않는다.
        val clauses = text.split('\n', '·', '|', '•').map { it.trim() }.filter { it.isNotEmpty() }
        val start = clauses.indexOfFirst { c ->
            ETA_AFTER.containsMatchIn(c) || ETA_BEFORE.containsMatchIn(c) || c.contains("남은") || c.contains("남음")
        }
        val scope: List<String> = if (start >= 0) {
            clauses.drop(start).take(3)
        } else {
            clauses.filter { c ->
                (REMAIN_MINUTES.containsMatchIn(c) || REMAIN_KM.containsMatchIn(c)) &&
                    !c.contains("앞") && !c.contains("좌회전") && !c.contains("우회전") && !c.contains("유턴")
            }.take(2)
        }
        val scopeText = scope.joinToString(" · ")
        if (scopeText.isEmpty()) return ""
        val minutes = REMAIN_MINUTES.find(scopeText)?.let { m ->
            val hours = m.groupValues[1].toIntOrNull() ?: 0
            val mins = m.groupValues[2].toIntOrNull() ?: 0
            when {
                hours > 0 && mins > 0 -> "${hours}시간 ${mins}분"
                hours > 0 -> "${hours}시간"
                mins > 0 -> "${mins}분"
                else -> ""
            }
        }.orEmpty()
        val remainKm = REMAIN_KM.find(scopeText)?.let { m ->
            val raw = m.groupValues[1]
            val v = raw.toDoubleOrNull() ?: return@let ""
            if (v == Math.floor(v)) "${v.toInt()}km" else "${raw}km"
        }.orEmpty()
        return when {
            minutes.isNotEmpty() && remainKm.isNotEmpty() -> "남은 $minutes · $remainKm"
            minutes.isNotEmpty() -> "남은 $minutes"
            remainKm.isNotEmpty() -> "남은 $remainKm"
            else -> ""
        }
    }

    private data class CameraInfo(val limitKmh: Int = -1, val distM: Int = -1, val text: String = "")

    private fun parseCamera(text: String): CameraInfo {
        val limit = (LIMIT_BEFORE_UNIT.find(text)
            ?: LIMIT_KMH.find(text)
            ?: LIMIT_SI_SPEED.find(text)
            ?: LIMIT_UNIT_BEFORE_WORD.find(text))
            ?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 10..160 } ?: -1
        var dist = CAMERA_DIST.find(text)?.let { m ->
            val v = m.groupValues[1].toDoubleOrNull() ?: return@let null
            val unit = m.groupValues[2]
            if (unit.startsWith("km") || unit.startsWith("킬로")) (v * 1000).toInt() else v.toInt()
        } ?: -1
        if (dist < 0) {
            // `250m 앞 단속카메라` 처럼 거리와 단속/카메라가 한 절에 있으면 그 거리를 쓴다.
            // 단, `50km 단속`·`50km 제한` 은 제한속도라 거리로 보지 않는다.
            val clauses = text.split('\n', '·', '|', '•')
            for (c in clauses) {
                if (!(c.contains("단속") || c.contains("카메라"))) continue
                val m = ANY_DISTANCE.findAll(c).firstOrNull { mm ->
                    val after = c.substring(mm.range.last + 1).trimStart()
                    val unit = mm.groupValues[2]
                    !((unit.startsWith("km") || unit.startsWith("킬로")) &&
                        (after.startsWith("단속") || after.startsWith("제한") || after.startsWith("구간")))
                } ?: continue
                val v = m.groupValues[1].toDoubleOrNull() ?: continue
                val unit = m.groupValues[2]
                dist = if (unit.startsWith("km") || unit.startsWith("킬로")) (v * 1000).toInt() else v.toInt()
                break
            }
        }
        val mentioned = CAMERA_MENTION.containsMatchIn(text) || limit > 0 || dist >= 0
        if (!mentioned) return CameraInfo()
        val chip = when {
            dist >= 0 && limit > 0 -> "단속 ${if (dist >= 1000) String.format(Locale.US, "%.1fkm", dist / 1000.0) else "${dist}m"} (${limit}km/h)"
            limit > 0 -> "단속 (${limit}km/h)"
            dist >= 0 -> "단속 ${if (dist >= 1000) String.format(Locale.US, "%.1fkm", dist / 1000.0) else "${dist}m"}"
            else -> "단속 구간"
        }
        return CameraInfo(limitKmh = limit, distM = dist, text = chip)
    }

    private fun parseManeuver(text: String, iconHint: String = ""): String {
        // 유턴이 좌회전보다 먼저 — `유턴 좌회전` 같은 문구에서 유턴 우선
        if (text.contains("유턴") || text.contains("U턴") || text.contains("U-turn") || text.contains("u-turn")) return "uturn"
        if (Regex("고속도로\\s*(?:진입|입구)|진입로").containsMatchIn(text)) return "highway_enter"
        if (Regex("(?:IC|JC)\\s*(?:출구|진출|나들목)|출구로|진출로").containsMatchIn(text)) return "ic_exit"
        if (text.contains("좌회전") || text.contains("왼쪽")) return "left"
        if (text.contains("우회전") || text.contains("오른쪽")) return "right"
        if (text.contains("분기")) return "fork"
        if (text.contains("회전교차로") || text.contains("로터리")) return "roundabout"
        if (text.contains("직진") || text.contains("계속")) return "straight"
        // v6.6: 글자에 방향이 없으면 RemoteViews 회전 아이콘의 contentDescription·리소스 이름에서 읽는다.
        val fromIcon = parseManeuverFromHint(iconHint)
        if (fromIcon.isNotEmpty()) return fromIcon
        // 회전 문구가 없어도 거리·교차로 안내가 있으면 직진 안내로 본다
        return ""
    }

    /**
     * v6.6: RemoteViews ImageView 힌트(contentDescription·리소스 이름)에서 회전 방향을 읽는다 — 없으면 "".
     * v6.6.1: 리소스 이름 끝 한 글자 관례(`ic_arrow_l` · `turn_r`)도 좌/우로 읽는다.
     */
    fun parseManeuverFromHint(hint: String?): String {
        val h = hint?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (h.isEmpty()) return ""
        if (h.contains("유턴") || h.contains("uturn") || h.contains("u_turn") || h.contains("u-turn")) return "uturn"
        if (h.contains("좌회전") || h.contains("좌측") || h.contains("left") ||
            Regex("(^|[^a-z])l($|[^a-z])").containsMatchIn(h)) return "left"
        if (h.contains("우회전") || h.contains("우측") || h.contains("right") ||
            Regex("(^|[^a-z])r($|[^a-z])").containsMatchIn(h)) return "right"
        if (h.contains("직진") || h.contains("straight")) return "straight"
        if (h.contains("회전교차로") || h.contains("roundabout")) return "roundabout"
        return ""
    }

    private fun stripRemainClauses(text: String, eta: String, remain: String): String {
        if (eta.isEmpty() && remain.isEmpty()) return text
        val clauses = text.split('\n', '·', '|', '•')
        val kept = clauses.filterNot { c ->
            val t = c.trim()
            if (t.isEmpty()) return@filterNot true
            val isEta = ETA_AFTER.containsMatchIn(t) || ETA_BEFORE.containsMatchIn(t)
            // `38분`·`24.5km` 처럼 남은 시간·거리만 담긴 절
            val onlyRemain = (REMAIN_MINUTES.containsMatchIn(t) || REMAIN_KM.containsMatchIn(t)) &&
                !t.contains("앞") && !t.contains("좌회전") && !t.contains("우회전") && !t.contains("유턴") &&
                !t.contains("단속")
            isEta || onlyRemain
        }
        return kept.joinToString(" \n ")
    }

    private fun parseDistance(text: String): Int {
        // `300m 앞` 처럼 `앞`이 붙은 거리를 우선
        val all = ANY_DISTANCE.findAll(text).toList()
        if (all.isEmpty()) return -1
        val preferred = all.firstOrNull { m ->
            val after = text.substring(m.range.last + 1).trimStart()
            after.startsWith("앞") || after.startsWith("전")
        } ?: all.first()
        val v = preferred.groupValues[1].toDoubleOrNull() ?: return -1
        val unit = preferred.groupValues[2]
        val meters = if (unit.startsWith("km") || unit.startsWith("킬로")) v * 1000.0 else v
        if (!meters.isFinite() || meters < 0 || meters > 100_000) return -1
        return meters.toInt()
    }

    private fun parseRoadName(text: String, mode: String): String {
        ROAD_FROM_TURN.find(text)?.let { m ->
            val token = m.groupValues[1].trim()
            if (token.isNotEmpty() && token !in STOPWORDS && looksLikeRoadName(token)) return token
        }
        // `· 만수사거리` 처럼 구분자 절 하나가 통째로 교차로/도로 이름인 경우
        val clauses = text.split('\n', '·', '|', '•').map { it.trim() }.filter { it.isNotEmpty() }
        for (c in clauses) {
            if (c.startsWith("도착") || c.startsWith("남은")) continue
            if (c.length <= 16 && !c.any { it.isDigit() } && looksLikeRoadName(c) && c !in STOPWORDS) return c
        }
        ROAD_TOKEN.find(text)?.let { m ->
            val token = m.groupValues[1].trim()
            if (token !in STOPWORDS && token.length >= 2 && looksLikeRoadName(token)) return token
        }
        if (mode == "transit") return ""
        return ""
    }

    /**
     * v6.6: 네이버지도 차량 알림의 목적지·학교·건물 이름(`경인교육대학교`)처럼 `~로/사거리` 접미사가 없는 지명.
     * 거리·도착 시각·남은 시간 같은 다른 조각은 건너뛰고, 내비와 무관한 단어(지도·알림·안내·내비)는 쓰지 않는다.
     */
    private fun parseLandmarkName(text: String): String {
        val clauses = text.split('\n', '·', '|', '•').map { it.trim() }.filter { it.isNotEmpty() }
        for (c in clauses) {
            if (c.length !in 2..16) continue
            if (c.any { it.isDigit() }) continue
            if (c.contains(' ')) continue
            if (c in STOPWORDS) continue
            if (AutoExitOnArrivalPolicy.isActionButtonLabel(c)) continue
            if (c.contains("남은") || c.contains("도착") || c.contains("오전") || c.contains("오후")) continue
            if (c.contains("지도") || c.contains("알림") || c.contains("안내") || c.contains("내비")) continue
            if (!Regex("^[가-힣A-Za-z][가-힣A-Za-z0-9]*$").matches(c)) continue
            return c
        }
        return ""
    }

    private fun looksLikeRoadName(token: String): Boolean {
        if (token.length < 2) return false
        if (token.any { it.isDigit() }) return false
        val suffixes = listOf(
            "사거리", "교차로", "삼거리", "오거리", "대로", "고속도로", "IC", "JC", "TG",
            "대교", "교량", "터널", "지하차도", "로", "길"
        )
        if (suffixes.none { token.endsWith(it) }) return false
        // `~으로`, `~로서` 같은 조사 꼬리 제거
        val banned = setOf("으로", "로서", "로는", "길이", "로가")
        if (banned.any { token.endsWith(it) }) return false
        return true
    }

    private fun parseTransitLine(text: String): String {
        BUS_LINE.find(text)?.let { m ->
            val n = m.groupValues[1]
            if (n.isNotEmpty()) return "${n}번"
        }
        SUBWAY_LINE.find(text)?.let { m ->
            val v = m.groupValues[1].replace(" ", "")
            if (v.endsWith("호선") || v.endsWith("선")) return v
        }
        return ""
    }

    private fun parseStopName(text: String): String {
        STOP_NAME.find(text)?.let { m ->
            var v = m.groupValues[1].trim()
            // `1호선 인천역` 처럼 앞에 노선이 붙어 잡힌 경우 노선 토큰을 떼어 낸다.
            val tokens = v.split(Regex("\\s+")).filter { it.isNotEmpty() }
            val trimmed = tokens.dropWhile { t ->
                t.endsWith("호선") || t.endsWith("번") || t == "버스" || t == "지하철" || t == "열차"
            }
            if (trimmed.isNotEmpty()) v = trimmed.joinToString(" ")
            if (v.length >= 2 && v !in STOPWORDS) return v
        }
        return ""
    }

    private fun parseDestName(text: String): String {
        DEST_UNTIL.find(text)?.let { m ->
            val v = m.groupValues[1].trim()
            if (v.length >= 2 && v !in STOPWORDS) return v
        }
        return ""
    }

    private fun buildTransitText(line: String, stop: String, stopsLeft: Int, action: String): String {
        val parts = ArrayList<String>(4)
        if (line.isNotEmpty()) parts.add(line)
        if (stop.isNotEmpty()) parts.add(stop)
        if (stopsLeft >= 0) {
            parts.add(if (action == "하차") "${stopsLeft}정거장 후 하차" else "${stopsLeft}정거장 남음")
            // 환승처럼 남은 정거장과 함께 보여 줄 동작
            if (action.isNotEmpty() && action != "하차" && action != "탑승") parts.add(action)
        } else if (action.isNotEmpty()) {
            parts.add(action)
        }
        return parts.joinToString(" · ")
    }

    private fun buildWalkText(label: String, distanceM: Int, maneuver: String, text: String): String {
        val parts = ArrayList<String>(3)
        val dist = if (distanceM >= 0) {
            if (distanceM >= 1000) String.format(Locale.US, "%.1fkm", distanceM / 1000.0) else "${distanceM}m"
        } else ""
        val dir = when (maneuver) {
            "left" -> "좌회전"
            "right" -> "우회전"
            "uturn" -> "유턴"
            "straight" -> "직진"
            else -> ""
        }
        val head = listOf(label, dist).filter { it.isNotEmpty() }.joinToString(" ")
        if (head.isNotEmpty()) parts.add(head)
        if (dir.isNotEmpty()) parts.add(dir)
        if (parts.isEmpty() && text.contains(label)) parts.add(label)
        return parts.joinToString(" · ")
    }
}
