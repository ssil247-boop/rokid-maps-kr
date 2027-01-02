package com.rokid.hud.shared.guide

/**
 * v0.71 (SIGN-01): **도로 방면 이정표지판 박스** — 순수 정책(공용).
 *
 * 교차로 임박 시 상단에 2~3칸 간판형 표지판(`← / ↑ / →`)을 띄우고 **내 갈 방향만 100% 밝기 +
 * 굵은 테두리 + `내 방향` 배지**로 강조한다.
 *
 * 데이터 원칙(0원·법적 OK):
 *  - 경로 응답 문구의 `○○ 방면`(TMAP·네이버·카카오 공통 문장)과 회전 지점 주변 상점/건물([landmark]),
 *  - OSM Overpass `destination` / `destination:lanes` + `turn:lanes` (도로 방면 태그).
 *  - 등록되지 않은 구간은 **내 방향 단독** 표시.
 *  - 안경에는 폰이 만든 짧은 문자열(≤ [FIELD_MAX_CHARS]자)만 보낸다(안경 추가 조회 0).
 */
data class SignSlot(
    /** `L` 왼쪽 · `S` 직진 · `R` 오른쪽 · `U` 유턴 */
    val dir: String,
    /** 방면 대표 지명 (예: `청라`, `검단`, `계양`) — 모르면 빈 문자열 */
    val title: String = "",
    /** 보조 지명 1 (예: `인천공항·영종`) */
    val sub1: String = "",
    /** 보조 지명 2 (예: `서부간선 방면`) */
    val sub2: String = ""
)

data class SignBoard(
    val slots: List<SignSlot>,
    /** 내 방향 칸의 인덱스 */
    val activeIndex: Int,
    val distM: Double,
    val speedKmh: Double = -1.0,
    val title: String = ""
) {
    val mine: SignSlot? get() = slots.getOrNull(activeIndex)
    val single: Boolean get() = slots.size == 1
}

object SignBoardPolicy {

    const val MAX_SLOTS = 3
    /** 안경으로 보내는 직렬화 문자열 길이 상한 */
    const val FIELD_MAX_CHARS = 220
    const val BADGE_TEXT = "내방향"

    /**
     * 교차로 임박(중앙 회전 표시 거리 안) + 방향을 알 수 있는 회전 안내인가.
     * v0.87 (GANTRY-STRAIGHT-BRANCH-01): 분기(`ramp/fork/exit/merge`)는 `highwayGuideSide`(left/right)로
     * 좌/우 칸을 정하고, 본선 직진(`straight`)은 **분기 문맥**(다른 갈래·IC/JC 출구·방향 표지)이 있을 때만 `S` 칸을 만든다.
     * 평범한 직진 도로에서는 문형(갠트리)이 상시 점등되지 않는다.
     */
    fun approaching(
        maneuver: String,
        distM: Double,
        speedKmh: Double,
        highwayGuideSide: String = "",
        branchContext: Boolean = false
    ): Boolean {
        if (!distM.isFinite() || distM < 0.0) return false
        if (dirOf(maneuver, highwayGuideSide, branchContext).isEmpty()) return false
        return ElasticDisplayPolicy.withinCenterTurnRange(speedKmh, distM)
    }

    /**
     * 회전 방향 → 칸 방향 키(`L`·`S`·`R`·`U`).
     * - 좌/우/유턴: 기존 그대로.
     * - v0.87: `ramp/fork/exit/merge` 는 `highwaySide`(left/right) 를 해석해 L/R 로 (모르면 빈 문자열 — 지어내지 않음).
     * - v0.87: `straight` 는 [branchContext] 가 참일 때만 `S`(본선 직진 vs IC 출구 같은 2~3갈래 문형).
     */
    fun dirOf(maneuver: String, highwaySide: String = "", branchContext: Boolean = false): String {
        val key = CenterManeuverPolicy.key(maneuver)
        return when (key) {
            "left", "sharp_left", "slight_left" -> "L"
            "right", "sharp_right", "slight_right" -> "R"
            "uturn" -> "U"
            "ramp", "fork", "exit", "merge" -> when (highwaySide.trim().lowercase()) {
                "left" -> "L"
                "right" -> "R"
                else -> ""
            }
            "straight" -> if (branchContext) "S" else ""
            else -> ""
        }
    }

    /** `○○ 방면` 문지에서 방면 지명을 뽑는다 — (대표 지명, 보조 지명). 없으면 빈 값. */
    fun parseDirectionPhrase(instruction: String): Pair<String, String> {
        val text = instruction.trim()
        if (text.isEmpty()) return "" to ""
        // 마지막 `방면` 앞의 짧은 구절 (예: `좌회전 — 청라·인천공항·영종 방면`)
        val idx = text.lastIndexOf("방면")
        if (idx < 0) return "" to ""
        val head = text.substring(0, idx)
        // 마지막 구분자(`—`, `-`, `:`, `,`) 뒤의 방면 명칭 구절만 쓴다
        val cut = head.lastIndexOfAny(charArrayOf('—', '–', ':', ','))
        var phrase = (if (cut >= 0) head.substring(cut + 1) else head).trim()
        // 앞머리 회전 단어 제거
        for (w in listOf("급좌회전", "급우회전", "좌회전", "우회전", "직진", "대각선", "유턴", "회전교차로", "왼쪽", "오른쪽", "좌측", "우측")) {
            if (phrase.startsWith("$w ") || phrase.startsWith("$w·")) phrase = phrase.removePrefix(w).trim()
        }
        phrase = phrase.trim().trimStart('-', ' ', '·')
        if (phrase.isEmpty()) return "" to ""
        val parts = phrase.split('·', 'ㆍ', ' ', '/')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "방면" }
            .distinct()
        if (parts.isEmpty()) return "" to ""
        return parts[0] to parts.drop(1).joinToString("·")
    }

    /**
     * OSM `turn:lanes` + `destination:lanes` → 방향별 방면 칸 목록.
     * 예: turn=`left|through|right`, destination=`청라|검단|계양` → [L/청라, S/검단, R/계양].
     * `;` 로 묶인 여러 방면은 첫 이름을 대표로, 나머지를 보조로 쓴다.
     */
    fun parseOsmSlots(turnLanesRaw: String, destinationLanesRaw: String): List<SignSlot> {
        val turns = turnLanesRaw.split('|')
        val dests = destinationLanesRaw.split('|')
        if (turns.isEmpty() || turns.all { it.isBlank() }) return emptyList()
        val best = LinkedHashMap<String, SignSlot>()
        for (i in turns.indices) {
            val dir = laneDir(turns[i])
            if (dir.isEmpty()) continue
            val raw = dests.getOrNull(i)?.trim().orEmpty()
            val names = raw.split(';', ',').map { it.trim() }.filter { it.isNotEmpty() }
            val title = names.firstOrNull().orEmpty()
            if (title.isEmpty()) continue
            val sub = names.drop(1).joinToString("·")
            if (!best.containsKey(dir) || (best[dir]?.title.isNullOrBlank() && title.isNotBlank())) {
                best[dir] = SignSlot(dir, title, sub)
            }
        }
        return best.values.toList()
    }

    private fun laneDir(cell: String): String {
        val c = cell.lowercase()
        return when {
            c.contains("uturn") || c.contains("u_turn") -> "U"
            c.contains("left") -> "L"
            c.contains("through") || c.contains("straight") -> "S"
            c.contains("right") -> "R"
            else -> ""
        }
    }

    /**
     * 이정표지판 한 벌을 만든다 — 교차로 임박이 아니거나 방향을 알 수 없으면 null.
     */
    fun build(
        maneuver: String,
        instruction: String,
        landmark: String = "",
        roadName: String = "",
        turnLanesRaw: String = "",
        destinationLanesRaw: String = "",
        destinationTag: String = "",
        distM: Double,
        speedKmh: Double,
        /** v0.87: 고속도로 안내 좌/우(`left`|`right`) — ramp/fork/exit/merge 의 갈래 방향 */
        highwayGuideSide: String = "",
        /** v0.87: 분기 문맥(다른 갈래·IC/JC 안내·방면 표지가 있는가) — 없으면 일반 직진에서 문형을 띄우지 않는다 */
        branchContext: Boolean = false,
        /** v0.92 (#3): 행정명칭 현행화·인근 랜드마크 우선 판정용 좌표(모르면 NaN) */
        lat: Double = Double.NaN,
        lng: Double = Double.NaN,
        /** v0.96 (#1 · #4): 진출 방위·랜드마크 방위(도) — 모르면 NaN(역방향 가드 생략) */
        outgoingBearingDeg: Double = Double.NaN,
        landmarkBearingDeg: Double = Double.NaN
    ): SignBoard? {
        // 분기 문맥 자동 판정: 좌우 안내·turn:lanes·방면 표지·안내문의 IC/JC/출구/분기 언급
        val branchCtx = branchContext || highwayGuideSide.isNotBlank() ||
            turnLanesRaw.isNotBlank() || destinationLanesRaw.isNotBlank() || destinationTag.isNotBlank() ||
            Regex("(IC|JC|TG|출구|분기|램프|합류|진출|분기점)").containsMatchIn(instruction.orEmpty())
        if (!approaching(maneuver, distM, speedKmh, highwayGuideSide, branchCtx)) return null
        val ourDir = dirOf(maneuver, highwayGuideSide, branchCtx)
        if (ourDir.isEmpty()) return null
        val phrase = parseDirectionPhrase(instruction)
        val tagTitle = destinationTag.split(';', ',').map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        val osmSlots = parseOsmSlots(turnLanesRaw, destinationLanesRaw)
        // v0.96 (#4): OSM destination:lanes 중 **내 진행 방향 칸**의 실제 방면 문자열만 보탠다(다른 차로 지명을 끌어오지 않는다)
        val mineOsmDest = osmSlots.firstOrNull { it.dir == ourDir }
            ?.let { listOf(it.title, it.sub1).filter { s -> s.isNotBlank() }.joinToString("·") }.orEmpty()
        // v0.92 (#3 NEARBY-LANDMARK-AND-NATIONAL-ADMIN-RENAME-01): 문형 제목도 방면 라벨 단일 선택 함수를 쓴다 —
        //   인근 랜드마크 우선·행정명칭 현행화가 우측 상자·음성과 한 값으로 움직인다.
        // v0.96 (#1·#4): 진출 방위 역방향 랜드마크 탈락 · 신도시·권역 지명은 OSM destination 실제 값에서만.
        //   OSM destination/destination:lanes 는 ‘목적지’가 아니라 방면 이름이므로 extraNames 로 넘긴다.
        val chosen = TurnDirectionLabelPolicy.nameOnly(
            TurnDirectionLabelPolicy.chooseDirectionName(
                instruction, landmark, roadName, null, lat, lng,
                outgoingBearingDeg = outgoingBearingDeg,
                landmarkBearingDeg = landmarkBearingDeg,
                extraNames = listOf(mineOsmDest, destinationTag).filter { it.isNotBlank() }.joinToString(";"),
                // v0.99 (#9): 고속도로 출구 문형에서는 공식 지역 방면이 시설 POI 랜드마크보다 우선
                isHighwayExit = TurnDirectionLabelPolicy.isHighwayExitContext(instruction, maneuver, null, null)
            )
        )
        val renamedTag = AdminRegionRenamePolicy.rename(tagTitle, lat, lng)
        // v0.92 (#3): `청라·인천공항·영종` 처럼 · 로 묶인 방면은 첫 이름을 제목, 나머지를 보조로 나눈다(기존 문형과 같은 모양)
        val chosenParts = chosen.split('·', 'ㆍ').map { it.trim() }.filter { it.isNotEmpty() }
        var ourTitle = chosenParts.firstOrNull().orEmpty().ifBlank { renamedTag }
        val ourSub1 = chosenParts.drop(1).joinToString("·").ifBlank { AdminRegionRenamePolicy.rename(phrase.second, lat, lng) }
        // 내 방향 제목은 16자 상한 — 안경 한 줄에 들어가게
        ourTitle = clean(ourTitle).take(16)
        val ourSub = clean(ourSub1).take(20)
        val mine = SignSlot(ourDir, ourTitle, ourSub)
        val others = osmSlots
            .filter { it.dir != ourDir && it.title.isNotBlank() }
            .map { it.copy(title = clean(it.title).take(10), sub1 = clean(it.sub1).take(16)) }
        // L → S → R/U 순으로 정렬, 최대 MAX_SLOTS 칸 — v0.71.1: 내 방향(U턴 등)이 4번째로 밀려 통째로 사라지지 않도록 내 방향 자리를 남겨 둔다
        val order = mapOf("L" to 0, "S" to 1, "R" to 2, "U" to 3)
        val othersKept = others.sortedWith(compareBy({ order[it.dir] ?: 9 })).take(MAX_SLOTS - 1)
        val combined = (othersKept + mine).sortedWith(compareBy({ order[it.dir] ?: 9 }))
        val active = combined.indexOfFirst { it.dir == ourDir && it.title == mine.title && it.sub1 == mine.sub1 }
            .let { if (it >= 0) it else combined.indexOfFirst { it.dir == ourDir } }
        if (active < 0) return null
        val board = SignBoard(combined, active, distM, speedKmh, title = ourTitle)
        return board
    }

    private fun clean(s: String): String = s.replace('~', ' ').replace(';', ' ').replace('|', ' ').trim()

    /** 짧은 직렬화 — `active;distM;L~청라~인천공항·영종~;S~검단~~;R~계양~~` */
    fun encode(board: SignBoard): String {
        if (board.slots.isEmpty()) return ""
        val sb = StringBuilder()
        sb.append(board.activeIndex).append(';').append(board.distM.toInt().coerceAtLeast(0)).append(';')
        val parts = board.slots.take(MAX_SLOTS).map { s ->
            listOf(s.dir, clean(s.title), clean(s.sub1), clean(s.sub2)).joinToString("~")
        }
        sb.append(parts.joinToString(";"))
        val text = sb.toString()
        return if (text.length > FIELD_MAX_CHARS) "" else text
    }

    /** [encode] 결과를 되돌린다. 형식이 틀리면 null. */
    fun decode(encoded: String?): SignBoard? {
        val text = encoded?.trim().orEmpty()
        if (text.isEmpty()) return null
        val parts = text.split(';')
        if (parts.size < 4) return null
        val active = parts[0].toIntOrNull() ?: return null
        val dist = parts[1].toDoubleOrNull() ?: return null
        val slots = ArrayList<SignSlot>()
        for (i in 2 until parts.size) {
            val f = parts[i].split('~')
            if (f.size < 2) continue
            val dir = f[0].trim().uppercase()
            if (dir !in setOf("L", "S", "R", "U")) continue
            slots.add(SignSlot(dir, f.getOrElse(1) { "" }.trim(), f.getOrElse(2) { "" }.trim(), f.getOrElse(3) { "" }.trim()))
            if (slots.size >= MAX_SLOTS) break
        }
        if (slots.isEmpty()) return null
        return SignBoard(slots, active.coerceIn(0, slots.size - 1), dist, title = slots.getOrNull(active.coerceIn(0, slots.size - 1))?.title.orEmpty())
    }
}
