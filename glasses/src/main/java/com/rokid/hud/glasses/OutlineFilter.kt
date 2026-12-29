package com.rokid.hud.glasses

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 지도 타일 픽셀 → 초록 윤곽선 픽셀(ARGB) 변환기 (v2.14, v2.17 다듬기).
 *
 * 안드로이드 Bitmap 에 의존하지 않는 순수 배열 연산만 담아 둔다(그래서 JVM 테스트로 합성/실제 타일을
 * 그대로 검증할 수 있다). TileManager.toOutline() 이 이 결과를 Bitmap 으로 옮긴다.
 *
 * 두 가지 모드:
 *  - [majorOnly] = false (도보 등): 윤곽선 모드 — 모든 건물·도로의 1px 윤곽선. 단 v2.17 부터
 *    아주 작은 글자·아이콘 파편(8px 이하 고립 요소)만 걷어 내고 선을 매끄럽게 정돈한다.
 *  - [majorOnly] = true (차량 주행): **v2.18 도로 단선 모드** — 건물은 한 개도 그리지 않고,
 *    OSM 타일의 도로 채움색만 골라 1px 중심선(단선)으로 남긴다. 자세한 것은 [toRoadLinePixels].
 *
 * v2.18 (사용자 요청 "건물을 단선으로만 표시… 소방서·경찰서처럼 특징 건물만, 눈이 어지러워"):
 *  주행 모드에서 Sobel 윤곽선(건물 사각형 포함)을 아예 쓰지 않고, 도로 픽셀 분류 → 넓은 영역 제거 →
 *  세선화 순서로 **도로 단선만** 남긴다. 경찰서·소방서·구청 같은 주요 지점은 타일이 아니라
 *  폰이 보내 준 `state.landmarks` 를 HudView 가 단선 마름모 + 짧은 이름으로 그린다.
 *
 * v2.17 에서 사람이 보기 편하게 다듬은 것(도보 윤곽선 모드):
 *  1) **세선화(Zhang-Suen)** — 2px 이상 뭉개진 굵은 테두리를 1px 중심선으로 정돈한다.
 *  2) **끊김 보간(gap bridging)** — 선이 1px 비어 점선처럼 끊겨 보이는 곳을 이어 준다
 *     (양쪽 이웃이 있고 수직 방향이 비어 있는 "구멍"만 메워, 나란한 두 선 사이를 막지 않는다).
 *  3) **작은 파편 정리** — 주행은 48px·14px 박스 미만, 도보는 6px·8px 박스 이하 고립 덩어리 제거.
 *  4) **밝기 균일화** — 남은 선의 밝기를 190~255 로 올리고 제곱근 곡선으로 고르게 밝혀
 *     도파관에서 약한 선도 또렷하게 보이게 한다.
 */
object OutlineFilter {

    /** 윤곽선 임계값을 정할 때 쓰는 그라디언트 백분위 (타일마다 자동 적응). */
    const val EDGE_PERCENTILE = 0.88
    /** 아무리 평평한 타일이어도 이 값보다 약한 기울기는 선으로 보지 않는다(노이즈 차단). */
    const val EDGE_MIN_GRADIENT = 26
    /**
     * 기본 지도층(건물·보조도로) 밝기 — v2.27에서 **저대비 은은한 톤**으로 낮췄다.
     *
     * 사용자 요청(2026-12-18): *"기존 외국 안경앱 내 건물등 표시 벤치마킹해서 단순하면서 볼 때 눈이
     * 어지럽지 않게 재정리"* — 해외 스마트글래스 HUD(Rokid·Vuzix·미니멀 AR HUD)는 배경 지도를
     * 어두운 한 톤으로만 깔고 **경로선·화살표·다음 회전만 고대비**로 띄운다.
     *
     * 그래서 건물 윤곽선은 110~165(예전 190~255)로 낮춰 "보조 정보"로 물러나게 하고,
     * 경로선(#00FF66, 7~10px)과 화살표(255)는 그대로 밝게 남긴다.
     */
    const val EDGE_MIN_VALUE = 110
    const val EDGE_FULL_VALUE = 165

    /** majorOnly: 저대비 경계를 거르기 위한 기울기 임계값의 하한/상한. */
    const val MAJOR_MIN_GRADIENT = 90
    const val MAJOR_MAX_GRADIENT = 160

    /** majorOnly: 이보다 작은 고립 윤곽선 덩어리는 지운다(픽셀 수). */
    const val MAJOR_MIN_COMPONENT_PX = 48
    /** majorOnly: 바운딩 박스 가로·세로가 모두 이 값(px) 이하인 덩어리는 지운다. */
    const val MAJOR_SMALL_BBOX_PX = 14

    /** 도보(majorOnly=false): 이보다 작은 고립 파편(글자·아이콘 조각)은 지운다(픽셀 수). */
    const val WALK_MIN_COMPONENT_PX = 8
    /**
     * 도보: 바운딩 박스 가로·세로가 모두 이 값(px) 이하인 조각은 지운다.
     * 지도 글자 크기 8px 짜리 요소도 Sobel 가장자리가 1px 씩 번지므로 10px 로 잡는다.
     */
    const val WALK_SMALL_BBOX_PX = 10

    /** 세선화 최대 반복 횟수(가로·세로 한 번씩 도는 1회를 1로 센다). */
    private const val THIN_MAX_ITERATIONS = 8

    // ── v2.27 건물 솎아 내기 ─────────────────────────────────────────────
    /**
     * 이보다 작은(가로·세로 모두) 윤곽선 덩어리는 **건물로 그리지 않는다** — 골목 안 잔건물·파편·글자 조각.
     *
     * 사용자 요청(2026-12-18): *"꼭 건물 모두를 현출하려 하지 말구"*, *"작은 건물·골목 안 건물·멀리 있는
     * 건물은 아예 제외하고 규모가 큰 주요 건물만"* — 도보 지도이므로 타일 픽셀 기준 24px(≈ 15m) 미만은 지운다.
     */
    const val MIN_BUILDING_BBOX_PX = 24
    /** 한 타일에서 남기는 윤곽선 덩어리 최대 개수 — 주요 건물·도로망 몇 개만 남긴다. */
    const val MAX_OUTLINE_COMPONENTS = 10

    // ── v2.17 지도 글자·아이콘 억제 ──
    /** 이보다 밝은 타일에서만 글자 억제를 한다(어두운 스타일 타일 보호). */
    private const val LABEL_MIN_TILE_LUM = 195
    /** 이 밝기 이하 픽셀을 글자·아이콘 획 후보로 본다(#333~#666). */
    private const val LABEL_MAX_LUM = 115
    /** 글자 한 줄·아이콘으로 볼 수 있는 최대 크기(px) — 둘 다 넘으면 도로·철도 같은 실제 선으로 본다. */
    private const val LABEL_MAX_BBOX_W = 96
    private const val LABEL_MAX_BBOX_H = 16
    private const val LABEL_RADIUS = 3
    private const val LABEL_INPAINT_PASSES = 2

    // ── v2.18 도로 단선(road-only) 모드 ──
    /** 흰 도로로 볼 최소 밝기(채널 최솟값) — 이보다 어두우면 바탕·건물이다. */
    private const val ROAD_WHITE_MIN = 232
    /** 흰 도로로 볼 최대 채도 — 바탕(#F2EFE9)·건물(#D9D0C9)은 이보다 누렇게/붉게 뜬다. */
    private const val ROAD_WHITE_MAX_SAT = 7
    /** 도로로 볼 수 있는 최대 절반 폭(px) — 이보다 두꺼운 흰 영역(주차장·광장)은 비운다. */
    private const val ROAD_MAX_HALF_WIDTH = 10
    /** 이보다 큰 '두꺼운 속' 덩어리는 광장·주차장으로 보고 지운다(작은 것은 넓은 교차로). */
    private const val ROAD_WIDE_AREA_MIN_PX = 200
    /** 도로 마스크 닫기(구멍 메우기) 반지름. */
    private const val ROAD_CLOSE_RADIUS = 2
    /** 1px 구멍 메우기 반복 횟수. */
    private const val ROAD_HOLE_FILL_ROUNDS = 3
    /** 도로 위 글자 잉크를 메울 때 잉크 영역을 불리는 반경(안티에일리어싱 번짐 포함). */
    private const val ROAD_LABEL_DILATE = 2
    /** 글자 잉크 메우기 반복 횟수. */
    private const val ROAD_LABEL_INPAINT_PASSES = 3
    /** 짧은 가시(spur) 제거 반복 횟수. */
    private const val ROAD_PRUNE_ITERATIONS = 4
    /** 이보다 작은 고립 선 덩어리는 지운다(픽셀 수). */
    private const val ROAD_MIN_COMPONENT_PX = 20
    /** 바운딩 박스 가로·세로가 모두 이 값(px) 이하인 덩어리는 지운다. */
    private const val ROAD_SMALL_BBOX_PX = 8
    /**
     * v2.27: 이보다 좁은 도로(절반 폭 px)는 주행 지도에서 그리지 않는다 — 골목·주택가 잔도로.
     * 4~5px 폭 미만의 실타래 같은 골목을 걷어 내고 **큰길만** 남겨 "건물·도로를 모두 그리지 않는" 화면을 만든다.
     * (테스트의 6px 흰 도로는 남는다)
     */
    private const val MIN_ROAD_HALF_WIDTH = 1

    /** 도로 단선 밝기 — v2.27: 보조 정보로 물러나도록 낮춘다(경로선 255와 확실히 구분). */
    private const val ROAD_LINE_VALUE = 120
    /**
     * v2.27 **2단 대비(minimal wireframe)** — 간선급 도로는 조금 밝게(140), 주택가·골목은 더 은은하게(88).
     * 평이 좋은 글래스 내비 HUD 들처럼 "길 구조는 보이되 경로선을 이기지 않는" 계층을 만든다.
     */
    private const val ROAD_LINE_VALUE_MAJOR = 132
    private const val ROAD_LINE_VALUE_MINOR = 62

    // ── v0.73 (MINIMAP-01): 도로 위계 3단 ──────────────────────────────
    //  본선(고속·간선) 굵은 실선 #00FF66 · 진입로·보조간선 실선 #00AA44 · 측도·골목 얋은 점선 #006629
    /**
     * v0.90 (#15 MAP-BRIGHTNESS-HIERARCHY-01): 3층 밝기 위계 — 지도 배경 도로의 **일반 본선은 #00AA44**.
     * 최고 밝기 `#00FF66` 은 **우리 경로·자차·회전 강조 원·진행 차선** 전용으로 남겨, 배경 도로가 경로선을 이기지 않게 한다.
     */
    /** 본선(고속도로·간선) — 중간 밝기 #00AA44 (G=170, B=68) */
    const val ROAD_LINE_COLOR_MAIN = 0xFF00AA44.toInt()
    /** 진입로·분기·보조간선 — 더 어두운 #007733 (G=119, B=51) */
    const val ROAD_LINE_COLOR_MEDIUM = 0xFF007733.toInt()
    /** 측도·골목(흰 도로) — 가장 어두운 #004422 (G=68, B=34), 가로·세로로 점선 처리 */
    const val ROAD_LINE_COLOR_MINOR = 0xFF004422.toInt()
    /** 도로 위계 구분값 — 2 본선 · 1 보조·진입로 · 0 측도·골목 · -1 도로 아님 */
    const val TIER_MAIN = 2
    const val TIER_MEDIUM = 1
    const val TIER_MINOR = 0
    /** 본선 굵은 실선 판정 — 도로 채움 반폭(px)이 이 값 이상이면 본선(고속 본선)으로 본다 */
    private const val MAIN_ROAD_MIN_HALF_WIDTH = 3
    /** 점선 간격(px) — 측도 선에서 4px 마다 1px 을 비운다 */
    private const val MINOR_DASH_PERIOD = 4
    private const val MINOR_DASH_GAP_INDEX = 2
    /** 점선으로 처리하는 최소 연속 길이(px) — 짧은 조각·대각선은 그대로 둔다 */
    private const val MINOR_DASH_MIN_RUN = 8

    /**
     * [pixels] (ARGB, 길이 w*h) 를 윤곽선 픽셀로 바꾼다.
     * 결과는 입력과 같은 길이의 ARGB 배열이며, 윤곽선이 아닌 픽셀은 0(완전 투명 = 도파관 OFF)이다.
     */
    fun toOutlinePixels(pixels: IntArray, w: Int, h: Int, majorOnly: Boolean, scale: Float = 1f): IntArray {
        // v2.18: 주행(차량)은 건물을 전혀 그리지 않는 도로 단선 모드로 위임한다.
        if (majorOnly) return toRoadLinePixels(pixels, w, h)
        return toEdgeOutlinePixels(pixels, w, h, scale.coerceAtLeast(1f))
    }

    /**
     * v2.18 도로 단선(road-only) 모드 — 주행용.
     *
     * 사용자 요청("건물을 단선으로만 표시", "건물을 하나하나 표시하지 말고 소방서·경찰서 같은 주요 지점만",
     * "눈이 어지러워")에 맞춰 **건물은 한 개도 그리지 않는다**. OSM 타일에서 도로 채움색만 골라
     * 1px 중심선(단선)으로 남기므로, 건물 사각형·도로 양쪽 테두리(이중선)·지도 글자가 모두 사라진다.
     * 경찰서·소방서·구청 같은 특징 지점은 타일이 아니라 폰이 보낸 `state.landmarks` 로 HudView 가 그린다.
     *
     * 순서:
     *  1) 도로 위 도로명·아이콘(어두운 잉크)을 주변색으로 메운다 — 글자를 지우지 않으면 도로 흰색이
     *     글자 모양으로 파여 단선이 지저분해진다.
     *  2) 도로 채움색(흰색·보조간선 연노랑·주간선 주황·간선 살구·고속도로 분홍)만 마스크로 모은다.
     *     건물(#D9D0C9 계열)·바탕(#F2EFE9)·공원·물은 이 색 조건에 걸리지 않으므로 아예 들어오지 않는다.
     *  3) 넓고 두꺼운 흰 영역(주차장·광장·운동장)은 폭 기준으로 비운다.
     *  4) 닫기(closing)·1px 구멍 메우기로 도로 위 잉크 자국과 잔틈을 메운다.
     *  5) 세선화(Zhang-Suen)로 1px 중심선만 남긴다.
     *  6) 짧은 가시·작은 파편을 지워 깔끔한 격자만 남긴다.
     */
    fun toRoadLinePixels(pixels: IntArray, w: Int, h: Int): IntArray {
        val n = w * h
        val out = IntArray(n)
        if (w < 3 || h < 3) return out

        // 1) 도로 위 글자·아이콘 잉크 메우기
        val src = inpaintLabels(pixels, w, h)

        // 2) 도로 채움색만 골라 마스크로 (v2.27: 간선급은 따로 표시해 2단 대비로 그린다)
        val mask = BooleanArray(n)
        val majorSeed = BooleanArray(n)
        for (i in 0 until n) {
            mask[i] = isRoadColor(src[i])
            majorSeed[i] = isMajorRoadColor(src[i])
        }

        // 2-b) v2.27: 좁은 골목·잔도로 제외 — 큰길만 남긴다.
        val thickness = maskThickness(mask, w, h)
        // v0.73: 세선화 전 채움색·두께로 도로 위계(2 본선 · 1 보조·진입로 · 0 측도)를 적어 둔다.
        val tierAt = IntArray(n) { i ->
            if (mask[i]) roadTierOf(src[i], thickness[i]) else -1
        }
        for (i in 0 until n) {
            if (mask[i] && thickness[i] < MIN_ROAD_HALF_WIDTH) mask[i] = false
        }

        // 3) 주차장·광장 같은 넓은 흰 영역 제거
        dropWideAreas(mask, w, h)

        // 4) 닫기 + 1px 구멍 메우기
        closeMask(mask, w, h, ROAD_CLOSE_RADIUS)
        repeat(ROAD_HOLE_FILL_ROUNDS) { fillSinglePixelHoles(mask, w, h) }

        // 5) 1px 중심선(단선)으로 세선화
        thinLines(mask, w, h)

        // 6) 짧은 가시 제거 → 작은 파편 제거
        for (k in 0 until ROAD_PRUNE_ITERATIONS) {
            if (!removeEndpoints(mask, w, h)) break
        }
        removeSmallComponents(mask, w, h, ROAD_MIN_COMPONENT_PX, ROAD_SMALL_BBOX_PX)

        // 7) 타일 가장자리에 남은 굵은 테두리(이웃 타일과 이어지는 자리)를 한 줄로 정리
        trimBorder(mask, w, h)

        // 8) v0.73: 초록 단선을 위계별로 그린다 — 본선 굵은 실선 #00FF66 · 진입로/보조 실선 #00AA44 · 측도 얋은 점선 #006629.
        //    (안쪽 채움 없음, 알파 0 = 도파관 OFF)
        val fromMajor = distanceFrom(majorSeed, w, h)
        val tier = IntArray(n) { i ->
            if (!mask[i]) -1
            else {
                val t = tierAt[i]
                if (t >= 0) t
                else if (fromMajor[i] <= 2) {
                    // 세선화·구멍 메우기 과정에서 더해진 픽셀은 주변 간선 시드로 위계를 보완한다
                    var sawMain = false
                    var sawMedium = false
                    for (dy in -2..2) for (dx in -2..2) {
                        val nx = i % w + dx; val ny = i / w + dy
                        if (nx !in 0 until w || ny !in 0 until h) continue
                        val tt = tierAt[ny * w + nx]
                        if (tt == TIER_MAIN) sawMain = true else if (tt == TIER_MEDIUM) sawMedium = true
                    }
                    if (sawMain) TIER_MAIN else if (sawMedium) TIER_MEDIUM else TIER_MINOR
                }
                else TIER_MINOR
            }
        }
        // 측도(0)는 얋은 점선 — 가로/세로로 이어진 1px 선에서 4px 잡다 금 1px 을 비운다.
        val minorDashGap = BooleanArray(n)
        dashMinorLines(minorDashGap, mask, w, h)
        for (i in 0 until n) {
            val t = tier[i]
            if (t < 0) continue
            when (t) {
                TIER_MAIN -> out[i] = ROAD_LINE_COLOR_MAIN
                TIER_MEDIUM -> out[i] = ROAD_LINE_COLOR_MEDIUM
                else -> if (!minorDashGap[i]) out[i] = ROAD_LINE_COLOR_MINOR
            }
        }
        // 본선은 굵은 실선 — 각 본선 픽셀에 진행 방향의 직각 이웃을 하나 더 칠해 2px 두께로 만든다.
        for (i in 0 until n) {
            if (tier[i] != TIER_MAIN) continue
            val x = i % w; val y = i / w
            val horizontal = (x > 0 && tier[i - 1] == TIER_MAIN) || (x < w - 1 && tier[i + 1] == TIER_MAIN)
            val vertical = (y > 0 && tier[i - w] == TIER_MAIN) || (y < h - 1 && tier[i + w] == TIER_MAIN)
            val extra = when {
                horizontal && !vertical -> if (y + 1 < h) i + w else i - w
                vertical && !horizontal -> if (x + 1 < w) i + 1 else i - 1
                horizontal && vertical -> if (x + 1 < w) i + 1 else i - 1
                else -> -1
            }
            if (extra in 0 until n && out[extra] == 0) out[extra] = ROAD_LINE_COLOR_MAIN
        }
        return out
    }

    /**
     * v0.73: 도로 색·두께로 위계를 정한다.
     *  - 고속도로 분홍(#E892A2)·간선 살구(#F9B29C)·주간선 주황(#FCD6A4) → 두껍면 본선(2), 얇으면 진입로·분기(1)
     *  - 보조간선 연노랑(#F7FABF) → 보조간선(1)
     *  - 흰 도로(주택가·측도·골목) → 측도(0)
     */
    internal fun roadTierOf(c: Int, halfWidthPx: Int = MAIN_ROAD_MIN_HALF_WIDTH): Int {
        if (!isRoadColor(c)) return -1
        val r = (c ushr 16) and 0xFF
        val g = (c ushr 8) and 0xFF
        val b = c and 0xFF
        // 보조간선 #F7FABF — 보조(1)
        if (r >= 243 && g >= 244 && b in 150..205) return TIER_MEDIUM
        // 주간선 #FCD6A4 · 간선 #F9B29C · 고속도로 #E892A2 — 두께에 따라 본선/진입로
        val mainColored = (r >= 244 && g in 190..235 && b in 140..195) ||
            (r >= 244 && g in 150..199 && b in 130..180) ||
            (r in 215..246 && g in 120..168 && b in 140..190)
        if (mainColored) return if (halfWidthPx >= MAIN_ROAD_MIN_HALF_WIDTH) TIER_MAIN else TIER_MEDIUM
        return TIER_MINOR
    }

    /**
     * v0.73: 측도(골목) 1px 선을 얋은 점선으로 만들기 위해 비울 픽셀을 표시한다.
     * 가로로 이어진 픽셀의 행/세로로 이어진 픽셀의 열을 따라 `MINOR_DASH_PERIOD` 마다 한 칸씩 비운다.
     */
    private fun dashMinorLines(drop: BooleanArray, mask: BooleanArray, w: Int, h: Int) {
        // 가로 런
        for (y in 0 until h) {
            var x = 0
            while (x < w) {
                if (!mask[y * w + x]) { x++; continue }
                val start = x
                while (x < w && mask[y * w + x]) x++
                val len = x - start
                if (len >= MINOR_DASH_MIN_RUN) {
                    for (k in 0 until len) {
                        if (k % MINOR_DASH_PERIOD == MINOR_DASH_GAP_INDEX) drop[y * w + start + k] = true
                    }
                }
            }
        }
        // 세로 런
        for (x in 0 until w) {
            var y = 0
            while (y < h) {
                if (!mask[y * w + x]) { y++; continue }
                val start = y
                while (y < h && mask[y * w + x]) y++
                val len = y - start
                if (len >= MINOR_DASH_MIN_RUN) {
                    for (k in 0 until len) {
                        if (k % MINOR_DASH_PERIOD == MINOR_DASH_GAP_INDEX) drop[(start + k) * w + x] = true
                    }
                }
            }
        }
    }

    /**
     * v2.27: 간선급 도로 색(보조간선·주간선·간선·고속도로)인가 — 흰 주택가·골목보다 밝게 그린다.
     * 흰 도로는 도로 중에서도 가장 잔잔한 배경으로 물러나게 해 "2단 대비" 지도를 만든다.
     */
    internal fun isMajorRoadColor(c: Int): Boolean {
        if (((c ushr 24) and 0xFF) < 8) return false
        val r = (c ushr 16) and 0xFF
        val g = (c ushr 8) and 0xFF
        val b = c and 0xFF
        if (r >= 243 && g >= 244 && b in 150..205) return true  // 보조간선 #F7FABF
        if (r >= 244 && g in 190..235 && b in 140..195) return true // 주간선 #FCD6A4
        if (r >= 244 && g in 150..199 && b in 130..180) return true // 간선 #F9B29C
        if (r in 215..246 && g in 120..168 && b in 140..190) return true // 고속도로 #E892A2
        return false
    }

    /** 도로 채움색인가 — OSM Carto 의 도로 색만 통과시킨다(건물·바탕·공원·물은 제외). */
    internal fun isRoadColor(c: Int): Boolean {
        if (((c ushr 24) and 0xFF) < 8) return false
        val r = (c ushr 16) and 0xFF
        val g = (c ushr 8) and 0xFF
        val b = c and 0xFF
        val mn = minOf(r, g, b)
        val mx = maxOf(r, g, b)
        if (mn >= ROAD_WHITE_MIN && (mx - mn) <= ROAD_WHITE_MAX_SAT) return true // 흰 도로(residential/tertiary)
        if (r >= 243 && g >= 244 && b in 150..205) return true                    // 보조간선 #F7FABF
        if (r >= 244 && g in 190..235 && b in 140..195) return true               // 주간선 #FCD6A4
        if (r >= 244 && g in 150..199 && b in 130..180) return true               // 간선 #F9B29C
        if (r in 215..246 && g in 120..168 && b in 140..190) return true          // 고속도로 #E892A2
        return false
    }

    /**
     * 도로 위 도로명·아이콘(어두운 잉크)을 주변색으로 메운다.
     * 글자를 지우지 않으면 도로 흰색이 글자 모양으로 파여 단선이 글자 모양으로 흔들린다.
     * 어두운 스타일 타일(평균 밝기 낮음)에서는 이 규칙이 맞지 않으므로 그대로 돌려준다.
     */
    private fun inpaintLabels(pixels: IntArray, w: Int, h: Int): IntArray {
        val n = w * h
        var sum = 0L
        for (i in 0 until n) sum += lumOf(pixels[i])
        if (sum / n < LABEL_MIN_TILE_LUM) return pixels

        val ink = BooleanArray(n)
        val seen = BooleanArray(n)
        val queue = IntArray(n)
        val members = IntArray(n)
        var any = false
        for (start in 0 until n) {
            if (seen[start] || lumOf(pixels[start]) > LABEL_MAX_LUM) continue
            var qh = 0
            var qt = 0
            var count = 0
            var minX = w; var maxX = -1; var minY = h; var maxY = -1
            seen[start] = true
            queue[qt++] = start
            while (qh < qt) {
                val idx = queue[qh++]
                members[count++] = idx
                val x = idx % w
                val y = idx / w
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny < 0 || ny >= h) continue
                    for (dx in -1..1) {
                        val nx = x + dx
                        if (nx < 0 || nx >= w) continue
                        val ni = ny * w + nx
                        if (!seen[ni] && lumOf(pixels[ni]) <= LABEL_MAX_LUM) {
                            seen[ni] = true
                            queue[qt++] = ni
                        }
                    }
                }
            }
            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            // 가로로 누운 글자 한 줄(폭 넓고 높이 작음)과 세로로 선 글자(그 반대)를 모두 글자로 본다.
            val textLike = (bw <= LABEL_MAX_BBOX_W && bh <= LABEL_MAX_BBOX_H) ||
                (bw <= LABEL_MAX_BBOX_H && bh <= LABEL_MAX_BBOX_W)
            if (textLike) {
                for (k in 0 until count) ink[members[k]] = true
                any = true
            }
        }
        if (!any) return pixels

        dilateMask(ink, w, h, ROAD_LABEL_DILATE)
        var work = pixels.copyOf()
        var next = IntArray(n)
        repeat(ROAD_LABEL_INPAINT_PASSES) {
            next = work.copyOf()
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val i = y * w + x
                    if (!ink[i]) continue
                    var sr = 0; var sg = 0; var sb = 0; var cnt = 0
                    for (dy in -1..1) {
                        val ny = y + dy
                        if (ny < 0 || ny >= h) continue
                        for (dx in -1..1) {
                            val nx = x + dx
                            if (nx < 0 || nx >= w) continue
                            val ni = ny * w + nx
                            if (ink[ni]) continue
                            val c = work[ni]
                            sr += (c ushr 16) and 0xFF
                            sg += (c ushr 8) and 0xFF
                            sb += c and 0xFF
                            cnt++
                        }
                    }
                    if (cnt > 0) {
                        val r = sr / cnt; val g = sg / cnt; val b = sb / cnt
                        next[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
            }
            work = next
        }
        return work
    }

    private fun lumOf(c: Int): Int {
        if (((c ushr 24) and 0xFF) < 8) return 0
        val r = (c ushr 16) and 0xFF
        val g = (c ushr 8) and 0xFF
        val b = c and 0xFF
        return (r * 77 + g * 150 + b * 29) shr 8
    }

    /** 마스크 각 픽셀에서 경계(비마스크)까지의 맨해튼 거리 — 굵기의 절반을 뜻한다. */
    private fun maskThickness(mask: BooleanArray, w: Int, h: Int): IntArray {
        val big = 1 shl 20
        val d = IntArray(w * h)
        for (i in d.indices) d[i] = if (mask[i]) big else 0
        sweepDistance(d, w, h)
        return d
    }

    /** [seeds] 로부터의 맨해튼 거리(씨앗은 0) — 넓은 영역의 속에서 바깥까지의 거리를 잴 때 쓴다. */
    private fun distanceFrom(seeds: BooleanArray, w: Int, h: Int): IntArray {
        val big = 1 shl 20
        val d = IntArray(w * h)
        for (i in d.indices) d[i] = if (seeds[i]) 0 else big
        sweepDistance(d, w, h)
        return d
    }

    /** 4이웃 거리 전파(정방향·역방향 두 번씩). */
    private fun sweepDistance(d: IntArray, w: Int, h: Int) {
        repeat(2) {
            for (y in 0 until h) {
                var i = y * w
                for (x in 0 until w) {
                    var v = d[i]
                    if (v > 0) {
                        if (x > 0 && d[i - 1] + 1 < v) v = d[i - 1] + 1
                        if (y > 0 && d[i - w] + 1 < v) v = d[i - w] + 1
                    }
                    d[i] = v
                    i++
                }
            }
            for (y in h - 1 downTo 0) {
                var i = y * w + w - 1
                for (x in w - 1 downTo 0) {
                    var v = d[i]
                    if (v > 0) {
                        if (x < w - 1 && d[i + 1] + 1 < v) v = d[i + 1] + 1
                        if (y < h - 1 && d[i + w] + 1 < v) v = d[i + w] + 1
                    }
                    d[i] = v
                    i--
                }
            }
        }
    }

    /**
     * 도로가 아닌 넓은 흰 영역(주차장·광장·운동장)을 통째로 지운다.
     *
     * 두꺼운 속(절반 폭 [ROAD_MAX_HALF_WIDTH] 이상)을 찾고, 그 속이 **큰 덩어리**(광장)일 때만
     * 속 + 테두리를 함께 지운다. 넓은 교차로에서 생기는 작은 두꺼운 속은 그대로 둔다(도로망이 끊기지 않게).
     */
    private fun dropWideAreas(mask: BooleanArray, w: Int, h: Int) {
        val n = w * h
        val d = maskThickness(mask, w, h)
        val core = BooleanArray(n)
        var any = false
        for (i in 0 until n) if (mask[i] && d[i] >= ROAD_MAX_HALF_WIDTH) { core[i] = true; any = true }
        if (!any) return

        // 속 덩어리 크기 — 광장(수백 px)만 지우고, 교차로의 작은 속은 남긴다.
        val bigCore = BooleanArray(n)
        val seen = BooleanArray(n)
        val queue = IntArray(n)
        var anyBig = false
        for (start in 0 until n) {
            if (!core[start] || seen[start]) continue
            var qh = 0
            var qt = 0
            var count = 0
            seen[start] = true
            queue[qt++] = start
            while (qh < qt) {
                val idx = queue[qh++]
                count++
                val x = idx % w
                val y = idx / w
                if (x > 0 && core[idx - 1] && !seen[idx - 1]) { seen[idx - 1] = true; queue[qt++] = idx - 1 }
                if (x < w - 1 && core[idx + 1] && !seen[idx + 1]) { seen[idx + 1] = true; queue[qt++] = idx + 1 }
                if (y > 0 && core[idx - w] && !seen[idx - w]) { seen[idx - w] = true; queue[qt++] = idx - w }
                if (y < h - 1 && core[idx + w] && !seen[idx + w]) { seen[idx + w] = true; queue[qt++] = idx + w }
            }
            if (count >= ROAD_WIDE_AREA_MIN_PX) {
                // 이 덩어리에 속한 픽셀을 다시 표시한다.
                anyBig = true
                for (k in 0 until qt) bigCore[queue[k]] = true
            }
        }
        if (!anyBig) return

        // 큰 광장 속에서 [ROAD_MAX_HALF_WIDTH] 이내(테두리 포함)를 지운다.
        val dc = distanceFrom(bigCore, w, h)
        for (i in 0 until n) {
            if (mask[i] && dc[i] <= ROAD_MAX_HALF_WIDTH) mask[i] = false
        }
    }

    /** 마스크 팽창(정사각 반경 [r]). */
    private fun dilateMask(mask: BooleanArray, w: Int, h: Int, r: Int) {
        val src = mask.copyOf()
        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                if (src[i]) continue
                var hit = false
                var dy = -r
                while (dy <= r && !hit) {
                    val ny = y + dy
                    if (ny in 0 until h) {
                        var dx = -r
                        while (dx <= r) {
                            val nx = x + dx
                            if (nx in 0 until w && src[ny * w + nx]) { hit = true; break }
                            dx++
                        }
                    }
                    dy++
                }
                if (hit) mask[i] = true
            }
        }
    }

    /** 마스크 침식(정사각 반경 [r]). */
    private fun erodeMask(mask: BooleanArray, w: Int, h: Int, r: Int) {
        val src = mask.copyOf()
        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                if (!src[i]) continue
                var all = true
                var dy = -r
                while (dy <= r && all) {
                    val ny = y + dy
                    if (ny < 0 || ny >= h) { all = false; break }
                    var dx = -r
                    while (dx <= r) {
                        val nx = x + dx
                        if (nx < 0 || nx >= w || !src[ny * w + nx]) { all = false; break }
                        dx++
                    }
                    dy++
                }
                if (!all) mask[i] = false
            }
        }
    }

    /** 닫기(closing) — 팽창 후 침식으로 1~2px 틈·오목한 자국을 메운다. */
    private fun closeMask(mask: BooleanArray, w: Int, h: Int, r: Int) {
        dilateMask(mask, w, h, r)
        erodeMask(mask, w, h, r)
    }

    /** 좌우 또는 상하가 모두 마스크이고 자기만 빈 1px 구멍을 메운다. */
    private fun fillSinglePixelHoles(mask: BooleanArray, w: Int, h: Int) {
        val add = ArrayList<Int>(64)
        for (y in 1 until h - 1) {
            var i = y * w + 1
            for (x in 1 until w - 1) {
                if (!mask[i]) {
                    if ((mask[i - 1] && mask[i + 1]) || (mask[i - w] && mask[i + w])) add.add(i)
                }
                i++
            }
        }
        for (i in add) mask[i] = true
    }

    /** 끝점(8이웃 중 1개만 이어짐)을 하나씩 지워 짧은 가시를 없앤다. 지운 픽셀이 있으면 true. */
    private fun removeEndpoints(mask: BooleanArray, w: Int, h: Int): Boolean {
        val del = ArrayList<Int>(32)
        for (y in 1 until h - 1) {
            var i = y * w + 1
            for (x in 1 until w - 1) {
                if (mask[i]) {
                    var b = 0
                    if (mask[i - w - 1]) b++
                    if (mask[i - w]) b++
                    if (mask[i - w + 1]) b++
                    if (mask[i - 1]) b++
                    if (mask[i + 1]) b++
                    if (mask[i + w - 1]) b++
                    if (mask[i + w]) b++
                    if (mask[i + w + 1]) b++
                    if (b <= 1) del.add(i)
                }
                i++
            }
        }
        for (i in del) mask[i] = false
        return del.isNotEmpty()
    }

    /** 타일 가장자리에 이웃 타일과 이어지는 굵은 테두리가 남지 않도록 한 줄만 남긴다. */
    private fun trimBorder(mask: BooleanArray, w: Int, h: Int) {
        for (x in 0 until w) {
            if (mask[x] && mask[w + x]) mask[x] = false
            val last = (h - 1) * w + x
            if (mask[last] && mask[last - w]) mask[last] = false
        }
        for (y in 0 until h) {
            if (mask[y * w] && mask[y * w + 1]) mask[y * w] = false
            val last = y * w + w - 1
            if (mask[last] && mask[last - 1]) mask[last] = false
        }
    }

    /**
     * v2.17 윤곽선 모드(도보) — 모든 건물·도로의 1px 윤곽선을 뽑는다.
     *
     * [scale] 은 입력 타일을 미리 늘린 배율(v2.21 도보 1.6배)이다. 글자·파편 판정에 쓰는
     * 픽셀 크기 기준은 늘어난 만큼 함께 키워야, 확대된 타일에서도 도로명 글자가 지도 윤곽선으로
     * 되살아나지 않는다.
     */
    private fun toEdgeOutlinePixels(pixels: IntArray, w: Int, h: Int, scale: Float = 1f): IntArray {
        val n = w * h
        val out = IntArray(n)
        if (w < 3 || h < 3) return out

        // 1) 밝기 (투명 배경은 0)
        val lum = IntArray(n)
        for (i in 0 until n) {
            val c = pixels[i]
            val a = (c ushr 24) and 0xFF
            lum[i] = if (a < 8) 0 else {
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                (r * 77 + g * 150 + b * 29) shr 8
            }
        }

        // 1-b) v2.17: 지도 글자·아이콘(어두운 획)을 지우고 배경색으로 메운다.
        //      글자는 획 둘레에 구슬 같은 가짜 윤곽선을 만들어 지도를 읽기 어렵게 한다.
        suppressDarkLabels(lum, w, h, scale)

        // 2) Sobel 기울기
        val gxArr = IntArray(n)
        val gyArr = IntArray(n)
        val hist = IntArray(1024)
        var interiorCount = 0
        for (y in 1 until h - 1) {
            var idx = y * w + 1
            for (x in 1 until w - 1) {
                val l00 = lum[idx - w - 1]; val l01 = lum[idx - w]; val l02 = lum[idx - w + 1]
                val l10 = lum[idx - 1];                            val l12 = lum[idx + 1]
                val l20 = lum[idx + w - 1]; val l21 = lum[idx + w]; val l22 = lum[idx + w + 1]
                val gx = (-l00 + l02) - 2 * l10 + 2 * l12 - l20 + l22
                val gy = (-l00 - 2 * l01 - l02) + (l20 + 2 * l21 + l22)
                gxArr[idx] = gx
                gyArr[idx] = gy
                val mag = sqrt((gx * gx + gy * gy).toDouble()).toInt()
                hist[if (mag > 1023) 1023 else mag]++
                interiorCount++
                idx++
            }
        }
        if (interiorCount == 0) return out

        // 3) 타일별 자동 임계값 — 상위 (1-EDGE_PERCENTILE) 만 윤곽선으로 남긴다.
        //    majorOnly(차량)는 90~160 사이로 묶어 저대비 건물 경계를 거르고, 도로가 조각나지 않게 한다.
        val target = (interiorCount * EDGE_PERCENTILE).toInt()
        var acc = 0
        var percentileMag = 1023
        for (m in hist.indices) {
            acc += hist[m]
            if (acc >= target) { percentileMag = m; break }
        }
        val threshold = maxOf(EDGE_MIN_GRADIENT, percentileMag)
        val span = (1023 - threshold).coerceAtLeast(1)

        // 4) 그라디언트 방향 억제(NMS) → 1px 윤곽선
        val keep = BooleanArray(n)
        val magArr = IntArray(n)
        val diag = 2.414f // tan(67.5°) — 대각선/축 판정 경계
        for (y in 1 until h - 1) {
            var idx = y * w + 1
            for (x in 1 until w - 1) {
                val gx = gxArr[idx]
                val gy = gyArr[idx]
                if (gx == 0 && gy == 0) { idx++; continue }
                val mag = sqrt((gx * gx + gy * gy).toDouble()).toInt()
                magArr[idx] = mag
                if (mag < threshold) { idx++; continue }

                val ax = abs(gx)
                val ay = abs(gy)
                val (n1, n2) = when {
                    ax > ay * diag -> idx - 1 to idx + 1                            // 가로 기울기 → 좌우 비교
                    ay > ax * diag -> idx - w to idx + w                            // 세로 기울기 → 위아래 비교
                    gx * gy > 0 -> idx - w - 1 to idx + w + 1                       // ↘ 방향
                    else -> idx - w + 1 to idx + w - 1                              // ↗ 방향
                }
                val m1 = magArr[n1].let { if (it != 0) it else gradientMag(gxArr, gyArr, n1) }
                val m2 = magArr[n2].let { if (it != 0) it else gradientMag(gxArr, gyArr, n2) }
                if (mag < m1 || mag < m2) { idx++; continue }
                keep[idx] = true
                idx++
            }
        }

        // 5) v2.17 히스테리시스 — 강한 선에 8연결된 약한 기울기도 살려 점선처럼 끊긴 선을 잇는다.
        //    (안티에일리어싱된 건물·도로 경계는 1px 걸러 기울기가 약해져 선이 토막난다)
        growWeakEdges(keep, magArr, w, h, lowThreshold = maxOf(EDGE_MIN_GRADIENT, (threshold * 0.45f).toInt()))

        // 6) v2.17 세선화 — 2px 이상 뭉개진 굵은 테두리를 1px 중심선으로 정돈한다.
        thinLines(keep, w, h)

        // 7) v2.17 끊김(1px 구멍) 보간 — 점선처럼 끊긴 선을 이어 준다.
        bridgeGaps(keep, w, h)

        // 8) 작은 고립 덩어리 제거 — 도보는 아주 작은 글자 파편만 걷어 낸다.
        removeSmallComponents(
            keep, w, h,
            minPx = (WALK_MIN_COMPONENT_PX * scale * scale).toInt().coerceAtLeast(WALK_MIN_COMPONENT_PX),
            maxBbox = (WALK_SMALL_BBOX_PX * scale).toInt().coerceAtLeast(WALK_SMALL_BBOX_PX)
        )
        // 8-b) v2.27 건물 솎아 내기 — 잔건물·골목 안 건물을 버리고 큰 덩어리(주요 건물·간선 도로)만 남긴다.
        //      최대 [MAX_OUTLINE_COMPONENTS] 개까지만 그려 "건물을 모두 그리려 하지 않는" 화면을 만든다.
        keepLargestComponents(
            keep, w, h,
            maxCount = MAX_OUTLINE_COMPONENTS,
            minBboxPx = (MIN_BUILDING_BBOX_PX * scale).toInt().coerceAtLeast(MIN_BUILDING_BBOX_PX)
        )
        // 세선화·파편 제거 뒤에 다시 생긴 1px 끊김을 한 번 더 잇는다.
        bridgeGaps(keep, w, h)

        // 9) 윤곽선만 초록으로. 안쪽 채움색은 남기지 않는다(알파 0 = 완전 투명).
        //    v2.17: 밝기를 190~255 로 올리고 제곱근 곡선으로 고르게 밝힌다(약한 선도 또렷하게).
        for (i in keep.indices) {
            if (!keep[i]) continue
            val strength = ((magArr[i] - threshold).toFloat() / span).coerceIn(0f, 1f)
            val tone = sqrt(strength.toDouble()).toFloat()
            val v = (EDGE_MIN_VALUE + (EDGE_FULL_VALUE - EDGE_MIN_VALUE) * tone).toInt()
                .coerceIn(EDGE_MIN_VALUE, EDGE_FULL_VALUE)
            val blue = (v * 102) / 255 // #00FF66 계열
            out[i] = (0xFF shl 24) or (v shl 8) or blue
        }
        return out
    }

    private fun gradientMag(gxArr: IntArray, gyArr: IntArray, i: Int): Int {
        val gx = gxArr[i]
        val gy = gyArr[i]
        return sqrt((gx * gx + gy * gy).toDouble()).toInt()
    }

    /**
     * v2.17: 지도 글자·아이콘 억제.
     *
     * OSM 타일의 도로명 글자와 픽토그램은 **어두운 획(#333~#666)** 이고, 글자 한 줄은 폭은 넓지만
     * 높이가 작다(보통 8~14px). 반면 도로·철도 같은 실제 선은 길게 이어져 어느 한 변이 매우 크다.
     * 그래서 (1) 밝은 스타일 타일에서만, (2) 어두운 픽셀 덩어리 중 **가로·세로가 모두 작은** 덩어리
     * (글자 한 줄·아이콘)를 골라, (3) 주변 바탕색으로 메운다. 메운 자리는 기울기가 0 이라 윤곽선이
     * 생기지 않으므로, 글자 획 둘레에 생기던 구슬 같은 가짜 윤곽선이 사라진다.
     *
     * 어두운 스타일(CARTO dark 등)에서는 타일 평균 밝기 조건이 먼저 걸러 내 아무것도 지우지 않는다.
     */
    private fun suppressDarkLabels(lum: IntArray, w: Int, h: Int, scale: Float = 1f) {
        val maxBboxW = (LABEL_MAX_BBOX_W * scale).toInt().coerceAtLeast(LABEL_MAX_BBOX_W)
        val maxBboxH = (LABEL_MAX_BBOX_H * scale).toInt().coerceAtLeast(LABEL_MAX_BBOX_H)
        val labelRadius = (LABEL_RADIUS * scale).toInt().coerceAtLeast(LABEL_RADIUS)
        val n = w * h
        val pw = w + 1
        val integral = LongArray(pw * (h + 1))
        for (y in 0 until h) {
            var rowSum = 0L
            val o = y * w
            val po = (y + 1) * pw
            val ppo = y * pw
            for (x in 0 until w) {
                rowSum += lum[o + x]
                integral[po + x + 1] = integral[ppo + x + 1] + rowSum
            }
        }
        fun boxMean(x: Int, y: Int, r: Int): Int {
            val x0 = (x - r).coerceAtLeast(0)
            val y0 = (y - r).coerceAtLeast(0)
            val x1 = (x + r).coerceAtMost(w - 1)
            val y1 = (y + r).coerceAtMost(h - 1)
            val area = (x1 - x0 + 1) * (y1 - y0 + 1)
            val s = integral[(y1 + 1) * pw + (x1 + 1)] - integral[y0 * pw + (x1 + 1)] -
                integral[(y1 + 1) * pw + x0] + integral[y0 * pw + x0]
            return (s / area).toInt()
        }

        // 밝은 스타일 타일에서만 동작(어두운 스타일은 글자도 밝아 이 규칙이 맞지 않는다).
        val tileMean = integral[h * pw + w] / n
        if (tileMean < LABEL_MIN_TILE_LUM) return

        // 1) 어두운 픽셀 덩어리(8연결)를 모아 글자·아이콘 모양인 것만 표시한다.
        val mask = BooleanArray(n)
        val seen = BooleanArray(n)
        val queue = IntArray(n)
        val members = IntArray(n)
        var any = false
        for (start in 0 until n) {
            if (seen[start] || lum[start] > LABEL_MAX_LUM) continue
            var qh = 0
            var qt = 0
            var count = 0
            var minX = w; var maxX = -1; var minY = h; var maxY = -1
            seen[start] = true
            queue[qt++] = start
            while (qh < qt) {
                val idx = queue[qh++]
                members[count++] = idx
                val x = idx % w
                val y = idx / w
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny < 0 || ny >= h) continue
                    for (dx in -1..1) {
                        val nx = x + dx
                        if (nx < 0 || nx >= w) continue
                        val ni = ny * w + nx
                        if (!seen[ni] && lum[ni] <= LABEL_MAX_LUM) {
                            seen[ni] = true
                            queue[qt++] = ni
                        }
                    }
                }
            }
            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            // 글자 한 줄·아이콘 크기(가로·세로 모두 작음)만 글자로 본다 — 긴 도로·철도 선은 건드리지 않는다.
            if (bw <= maxBboxW && bh <= maxBboxH) {
                for (k in 0 until count) mask[members[k]] = true
                any = true
            }
        }
        if (!any) return

        // 2) 두 번 메우면 2~3px 두께 획도 바탕색으로 채워진다.
        val work = lum.copyOf()
        for (pass in 0 until LABEL_INPAINT_PASSES) {
            for (y in 0 until h) {
                val o = y * w
                for (x in 0 until w) {
                    val i = o + x
                    if (!mask[i]) continue
                    var sum = 0
                    var cnt = 0
                    for (dy in -1..1) {
                        val ny = y + dy
                        if (ny < 0 || ny >= h) continue
                        for (dx in -1..1) {
                            val nx = x + dx
                            if (nx < 0 || nx >= w) continue
                            val ni = ny * w + nx
                            if (mask[ni]) continue
                            sum += work[ni]; cnt++
                        }
                    }
                    work[i] = if (cnt > 0) sum / cnt else boxMean(x, y, labelRadius)
                }
            }
        }
        for (i in 0 until n) if (mask[i]) lum[i] = work[i]
    }

    /**
     * 히스테리시스 임계값 — NMS 로 강하게 남은 선([keep])에서 8연결로 이어진
     * [lowThreshold] 이상 픽셀을 함께 살린다. 안티에일리어싱 경계에서 생기는 1px 끊김을 메운다.
     */
    private fun growWeakEdges(keep: BooleanArray, magArr: IntArray, w: Int, h: Int, lowThreshold: Int) {
        val n = w * h
        val queue = IntArray(n)
        var qh = 0
        var qt = 0
        for (i in 0 until n) if (keep[i]) queue[qt++] = i
        while (qh < qt) {
            val i = queue[qh++]
            val x = i % w
            val y = i / w
            for (dy in -1..1) {
                val ny = y + dy
                if (ny < 0 || ny >= h) continue
                for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = x + dx
                    if (nx < 0 || nx >= w) continue
                    val ni = ny * w + nx
                    if (keep[ni] || magArr[ni] < lowThreshold) continue
                    keep[ni] = true
                    queue[qt++] = ni
                }
            }
        }
    }

    /**
     * Zhang-Suen 세선화 — 남은 윤곽선(boolean)을 1px 폭 중심선으로 줄인다.
     * 이미 1px 인 선은 그대로 두고, 2px 이상 뭉개진 테두리만 얇게 만든다(대각선 선은 보존).
     */
    private fun thinLines(keep: BooleanArray, w: Int, h: Int) {
        val del = ArrayList<Int>(256)
        var iter = 0
        var changed = true
        while (changed && iter < THIN_MAX_ITERATIONS) {
            changed = false
            for (step in 0..1) {
                del.clear()
                for (y in 1 until h - 1) {
                    var i = y * w + 1
                    for (x in 1 until w - 1) {
                        if (keep[i]) {
                            val p2 = keep[i - w]; val p3 = keep[i - w + 1]
                            val p4 = keep[i + 1]; val p5 = keep[i + w + 1]
                            val p6 = keep[i + w]; val p7 = keep[i + w - 1]
                            val p8 = keep[i - 1]; val p9 = keep[i - w - 1]
                            var b = 0
                            if (p2) b++; if (p3) b++; if (p4) b++; if (p5) b++
                            if (p6) b++; if (p7) b++; if (p8) b++; if (p9) b++
                            if (b in 2..6) {
                                var a = 0
                                if (!p2 && p3) a++
                                if (!p3 && p4) a++
                                if (!p4 && p5) a++
                                if (!p5 && p6) a++
                                if (!p6 && p7) a++
                                if (!p7 && p8) a++
                                if (!p8 && p9) a++
                                if (!p9 && p2) a++
                                if (a == 1) {
                                    val remove = if (step == 0) {
                                        !(p2 && p4 && p6) && !(p4 && p6 && p8)
                                    } else {
                                        !(p2 && p4 && p8) && !(p2 && p6 && p8)
                                    }
                                    if (remove) del.add(i)
                                }
                            }
                        }
                        i++
                    }
                }
                if (del.isNotEmpty()) {
                    for (i in del) keep[i] = false
                    changed = true
                }
            }
            iter++
        }
    }

    /**
     * 1px 구멍만 메운다 — 좌우(또는 상하·대각)에 윤곽선이 있고 **양쪽 수직 이웃이 함께 채워져 있지는
     * 않은** 자리만 채운다. 나란한 두 선 사이를 두껍게 덮지 않으면서, 선 하나가 1px 빠진 곳은 잇는다.
     */
    private fun bridgeGaps(keep: BooleanArray, w: Int, h: Int) {
        val add = ArrayList<Int>(128)
        for (y in 1 until h - 1) {
            var i = y * w + 1
            for (x in 1 until w - 1) {
                if (!keep[i]) {
                    val l = keep[i - 1]; val r = keep[i + 1]
                    val u = keep[i - w]; val d = keep[i + w]
                    val ul = keep[i - w - 1]; val ur = keep[i - w + 1]
                    val dl = keep[i + w - 1]; val dr = keep[i + w + 1]
                    // 양쪽 이웃이 함께 채워진 경우(다른 선과의 사이)는 메우지 않는다.
                    val horizontal = l && r && !(u && d)
                    val vertical = u && d && !(l && r)
                    val diagDown = ul && dr && !(ur && dl)
                    val diagUp = ur && dl && !(ul && dr)
                    if (horizontal || vertical || diagDown || diagUp) add.add(i)
                }
                i++
            }
        }
        for (i in add) keep[i] = true
    }

    /**
     * v2.27: 윤곽선 덩어리 중 **작은 것(잔건물·파편)은 지우고, 큰 것만 [maxCount] 개까지** 남긴다.
     * 가로·세로 어느 한 변이라도 [minBboxPx] 보다 길면 "큰 건물·도로"로 본다(긴 도로 선은 살아남는다).
     * 남길 때는 바운딩 박스 면적이 큰 순서다 — 눈에 들어오는 주요 건물부터 남는다.
     */
    private fun keepLargestComponents(
        keep: BooleanArray,
        w: Int,
        h: Int,
        maxCount: Int,
        minBboxPx: Int
    ) {
        val n = w * h
        val seen = BooleanArray(n)
        val queue = IntArray(n)
        val component = IntArray(n)
        val sizes = ArrayList<Int>()
        val kept = ArrayList<IntArray>()
        for (start in 0 until n) {
            if (seen[start] || !keep[start]) continue
            var qh = 0
            var qt = 0
            var count = 0
            seen[start] = true
            queue[qt++] = start
            var minX = w; var maxX = -1; var minY = h; var maxY = -1
            while (qh < qt) {
                val idx = queue[qh++]
                component[count++] = idx
                val x = idx % w
                val y = idx / w
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny < 0 || ny >= h) continue
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = x + dx
                        if (nx < 0 || nx >= w) continue
                        val ni = ny * w + nx
                        if (!seen[ni] && keep[ni]) {
                            seen[ni] = true
                            queue[qt++] = ni
                        }
                    }
                }
            }
            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            // 잔건물·파편은 아예 그리지 않는다.
            if (bw < minBboxPx && bh < minBboxPx) {
                for (k in 0 until count) keep[component[k]] = false
                continue
            }
            val pixels = component.copyOf(count)
            kept.add(pixels)
            sizes.add(bw * bh)
        }
        if (kept.size <= maxCount) return
        // 넓은 것부터 남기고 나머지는 지운다.
        val order = kept.indices.sortedByDescending { sizes[it] }
        for (rank in order.indices) {
            if (rank < maxCount) continue
            for (idx in kept[order[rank]]) keep[idx] = false
        }
    }

    /**
     * 남은 윤곽선 픽셀의 8연결 요소를 세어, 픽셀 수 < [minPx] 이거나
     * 바운딩 박스 가로·세로가 모두 [maxBbox] 이하인 덩어리를 지운다.
     */
    private fun removeSmallComponents(keep: BooleanArray, w: Int, h: Int, minPx: Int, maxBbox: Int) {
        val n = w * h
        val seen = BooleanArray(n)
        val queue = IntArray(n)
        val component = IntArray(n)
        for (start in 0 until n) {
            if (seen[start] || !keep[start]) continue
            var qh = 0
            var qt = 0
            var count = 0
            seen[start] = true
            queue[qt++] = start
            var minX = w; var maxX = -1; var minY = h; var maxY = -1
            while (qh < qt) {
                val idx = queue[qh++]
                component[count++] = idx
                val x = idx % w
                val y = idx / w
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny < 0 || ny >= h) continue
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = x + dx
                        if (nx < 0 || nx >= w) continue
                        val ni = ny * w + nx
                        if (!seen[ni] && keep[ni]) {
                            seen[ni] = true
                            queue[qt++] = ni
                        }
                    }
                }
            }
            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            if (count < minPx || (bw <= maxBbox && bh <= maxBbox)) {
                for (k in 0 until count) keep[component[k]] = false
            }
        }
    }
}
