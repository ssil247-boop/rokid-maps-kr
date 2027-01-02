package com.rokid.hud.glasses

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import com.rokid.hud.shared.guide.RouteStylePolicy
import com.rokid.hud.shared.protocol.LaneInfo
import com.rokid.hud.shared.protocol.Waypoint
import kotlin.math.*

class HudView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        private const val TILE_SIZE = 256
        private const val MAP_ZOOM = 16
        /** v2.21: 도보 지도 확대 — 타일 줌 19 + 캔버스 1.6배(교차로에서는 1.25배 더). 규칙은 HudRenderPolicy. */
        private const val WALK_MAP_ZOOM = HudRenderPolicy.WALK_ZOOM
        /** 도보 안내에서 지도 중심을 진행 방향으로 미는 비율(지도 높이 기준) — 걸어갈 길이 위쪽에 보인다 */
        private const val WALK_AHEAD_FRACTION = 0.18f
        private const val GPS_BAD = "GPS:수신불량"
        private const val GPS_OK = "GPS:양호"
        /** v6.4.1: 출발 전 1회 기지국·Wi-Fi 초기 위치 기준 (실내/기지국 기준) */
        private const val GPS_NET = "실내/기지국"
        /** v2.15: 앱 실행·대기 화면 브랜드 제목 (사용자 닉네임 Balni) */
        private const val BRAND_TITLE = "Balni의 HUD 내비게이션"
        /** 상태줄 기본선 y — 안경 상단 시스템 바/엣지 아래로 내린 위치(14 → 32 → 60). */
        private const val STATUS_BAR_Y = 60f
        /** 상태줄을 내린 만큼(46) 그 아래 내용(지도·지시·요약)도 같은 양만큼 내린다. */
        private const val STATUS_BAR_SHIFT = STATUS_BAR_Y - 14f
        /** 상태줄 글자 아래쪽 끝(≈63)보다 내려 잡은 내용 시작 y — 상태줄과 지도·지시가 겹치지 않는다. */
        private const val CONTENT_TOP = STATUS_BAR_Y + 6f
        /** v6.7 (1): 전방 과속 단속 카메라 알림 거리 범위(m) — 속도별 탄력 표시 상한(최대 1,000m)으로 확대. */
        private const val CAMERA_ALERT_RANGE_M = com.rokid.hud.shared.guide.SpeedCameraRangePolicy.MAX_DISPLAY_M
        /** 교차로 차선 박스 높이 — 글자 한 줄만 담는 작은 상자(v2.13). */
        private const val LANE_BOX_HEIGHT = 20f
        private const val LANE_BOX_STROKE = 1.5f
        private const val LANE_BOX_RADIUS = 5f
        /** 상자 안 글자 좌우 여백. */
        private const val LANE_BOX_PAD_X = 6f
        /** 미니 하단 띠에서 상자를 올리는 위치(띠 높이 52 안). */
        private const val LANE_BOX_COMPACT_TOP = 26f
        /** 차선 박스를 띄우는 거리 범위(m) — 회전 지점이 이보다 멀면 아직 이르므로 표시하지 않는다. */
        private const val LANE_BOX_RANGE_M = 300.0
        /** 차량 내비 교차로 하단 화살표 박스(v2.14): 안내 교차로 300m 안에서만 화면 하단 가운데에 작은 테두리 상자 하나. */
        private const val ARROW_BOX_SIZE = 44f
        private const val ARROW_BOX_STROKE = 1.5f
        private const val ARROW_BOX_RADIUS = 6f
        private const val ARROW_BOX_MARGIN = 8f
        /** v2.16: 안경 지도에 표시하는 주요 지점(관공서·역·주요 교차로·유명 지점) 라벨 수 상한 */
        private const val MAX_LANDMARK_LABELS = 4
        /** v2.24: 안내가 끝난 뒤 "경로 안내를 종료했습니다"를 띄우는 시간(ms) */
        private const val GUIDANCE_ENDED_NOTICE_MS = 3_000L
        /** v2.27: 고속도로 배지 높이(px) — 배치 규칙은 HudRenderPolicy 한 곳에 모또다. */
        val ROAD_BADGE_HEIGHT = HudRenderPolicy.ROAD_BADGE_HEIGHT
        /** v2.27: 고속도로 배지 좌우 여백(px) */
        val ROAD_BADGE_PAD_X = HudRenderPolicy.ROAD_BADGE_PAD_X
    }


    // Monochrome green palette — these glasses only display green
    // v6.0 R7-07: 구형 초록 5단계(#00FF00/#00CC00/#008800/#004400/#003300)를 단일 초록 #00FF66 의 알파 래더로 통일
    /** v6.3 지시 4: 야간 밝기 커브에 따른 글자 알파 배율(0.72~1.0) — HudActivity 가 설정 */
    var textAlpha: Float = 1f
    private val baseBrightGreen = Color.parseColor("#00FF66")
    private val baseGreen = Color.argb(0xCC, 0x00, 0xFF, 0x66)
    private val baseDimGreen = Color.argb(0x99, 0x00, 0xFF, 0x66)
    private fun alphaScale(c: Int, f: Float): Int =
        if (f >= 0.999f) c else Color.argb((Color.alpha(c) * f).toInt().coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))
    /**
     * v0.71 (EYE-01): 야간/저조도·장시간(눈 피로 방지 모드 비트 2)이면 전역 밝기를 한 단계 낮춘다.
     * v0.71.1 (긴급 핫픽스): 이 게터는 `var state` 필드가 초기화되기 **전에** 아래 Paint 필드 초기화가
     * 호출한다 — 그 시점의 `state` 백킹 필드는 null 이므로 반드시 null 을 방어한다(방어 없으면
     * HudView 생성 즉시 NullPointerException 크래시). state 가 아직 없으면 디밍 없음(1f).
     */
    private val eyeDimFactor: Float
        get() {
            val s: HudState? = state
            return if (s != null && com.rokid.hud.shared.guide.EyeComfortPolicy.isDim(s.eyeMode))
                com.rokid.hud.shared.guide.EyeComfortPolicy.DIM_ALPHA_SCALE else 1f
        }
    private val hudBrightGreen: Int get() = alphaScale(baseBrightGreen, textAlpha * eyeDimFactor)
    private val hudGreen: Int get() = alphaScale(baseGreen, textAlpha * eyeDimFactor)
    private val hudDimGreen: Int get() = alphaScale(baseDimGreen, textAlpha * eyeDimFactor)

    /** v2.24: 교차로 집중 모드 상태 — 프레임 사이 유지(해제 히스테리시스) */
    private var focusActive = false
    /** v2.24: 집중 모드 교차로 표식 — 고리(테두리)와 중심 점 */
    private val focusMarkerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = hudBrightGreen
    }
    private val focusMarkerDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = hudBrightGreen
    }
    private val hudDarkGreen = Color.argb(0x55, 0x00, 0xFF, 0x66)
    private val hudFaintGreen = Color.argb(0x33, 0x00, 0xFF, 0x66)

    // v2.27: 고속도로 배지 — 테두리 상자 + 굵은 글자(단색 HUD에서 눈에 띄게)
    private val roadBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.5f; color = hudBrightGreen
    }
    private val roadBadgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 13f
        textAlign = Paint.Align.LEFT
    }

    // v2.11 윤곽선 모드: 타일 비트맵은 TileManager 가 이미 '초록 윤곽선 + 완전 투명 바탕'으로 가공해 둔다.
    // 여기에 초록 휘도 필터를 다시 씌우면 선이 어두워지고 안쪽 음영이 되살아나므로 필터 없이 그대로 그린다.
    private val tilePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    /** v0.76 (WALK-BUILDING-OUTLINE-01): 도보 건물 윤곽선 타일은 더 연하게 그려 경로·화살표에 양보한다 */
    private val walkTilePaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        alpha = com.rokid.hud.shared.guide.WalkMapPolicy.WALK_TILE_ALPHA
    }
    /** v0.76 (MYCAR-ARROW-HEADING-01): 내 차 화살표 회전·차선 이동 평활 상태 */
    private var carArrowAngleDeg: Double = 0.0
    private var carArrowDrawMs: Long = 0L
    private var carLaneShiftPx: Float = 0f
    /** v0.80 (MAP-CENTER-ON-CAR-01): 이번 프레임에 계산한 화살표 회전 dt(ms) */
    private var arrowDtMsForCenter: Long = 0L
    private var playerHeadingHoldDeg: Double = Double.NaN
    /** v0.81 (MAP-SPEED-AUTO-ZOOM-01): 차량 속도 자동 확대·축소 — 직전 속도 구간(히스테리시스 ±5km/h)과 보간 배율 */
    private var speedZoomTier: com.rokid.hud.shared.guide.SpeedAutoZoomPolicy.Tier? = null
    private var speedZoomFactorNow: Float = 1f
    /** v0.81 (TURN-ARROW-SPEED-ADAPTIVE-DIST-01): 방향 화살표 탄력 거리 — 직전 속도 구간(히스테리시스) */
    private var turnLookTier: com.rokid.hud.shared.guide.SpeedAutoZoomPolicy.Tier? = null
    /** v0.81 (TURN-ARROW-DIRECTION-LABEL-01): 이번 프레임 회전 화살표에 함께 띄우는 방면 라벨 */
    private var turnDirectionLabelNow: String = ""
    private val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudBrightGreen; style = Paint.Style.STROKE; strokeWidth = 7f
        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    }
    private val routeGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(0x66, 0, 0xFF, 0x66); style = Paint.Style.STROKE; strokeWidth = 18f
        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    }
    // v2.20: 순수 경로선 HUD — 배경 타일 없이 경로선만 또렷하고 두껍게 그린다.
    private val routeHudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudBrightGreen; style = Paint.Style.STROKE; strokeWidth = 10f
        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    }
    private val routeHudGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(0x66, 0, 0xFF, 0x66); style = Paint.Style.STROKE; strokeWidth = 22f
        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    }
    // v3.8: 도보 구간은 점선(•••) — 굵은 실선(승차·차량) 경로선과 구분한다.
    private val routeWalkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudBrightGreen; style = Paint.Style.STROKE; strokeWidth = 7f
        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
        pathEffect = DashPathEffect(floatArrayOf(0.1f, 12f), 0f)
    }
    private val routeHudWalkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudBrightGreen; style = Paint.Style.STROKE; strokeWidth = 10f
        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
        pathEffect = DashPathEffect(floatArrayOf(0.1f, 16f), 0f)
    }
    // v3.8: 초미니 지도 경로선 — 실선(승차·차량) / 점선(도보)
    private val tripleRoutePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudBrightGreen; style = Paint.Style.STROKE
        strokeWidth = HudRenderPolicy.TRIPLE_MAP_ROUTE_STROKE
        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    }
    private val tripleWalkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudBrightGreen; style = Paint.Style.STROKE
        strokeWidth = HudRenderPolicy.TRIPLE_MAP_WALK_STROKE
        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
        pathEffect = DashPathEffect(floatArrayOf(0.1f, HudRenderPolicy.TRIPLE_MAP_WALK_DOT_GAP), 0f)
    }

    // ── v4.6: 오른쪽 미니맵 TMAP 스타일 강화 — 단색 녹색 #00FF66, 위계는 알파·굵기·패턴으로만 ──
    /** 안경 도파관 단색 녹색(#00FF66) — 미니맵 요소 공통 */
    private val hudMapGreen = Color.parseColor("#00FF66")
    /** 경로 이중 리본 바깥 케이싱 — 낮은 알파(α=110) 굵은 선 */
    private val tripleRouteCasingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(HudRenderPolicy.TRIPLE_MAP_CASING_ALPHA, 0x00, 0xFF, 0x66)
        style = Paint.Style.STROKE
        strokeWidth = HudRenderPolicy.TRIPLE_MAP_ROUTE_CASING_STROKE
        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    }
    /** 경로 이중 리본 안쪽 밝은 코어 — 굵은 리본을 두른 밝은 실선 */
    private val tripleRouteCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudMapGreen; style = Paint.Style.STROKE
        strokeWidth = HudRenderPolicy.TRIPLE_MAP_ROUTE_CORE_STROKE
        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    }
    /** 경로 방향 화살표(▲) */
    private val tripleRouteArrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudMapGreen; style = Paint.Style.FILL
    }
    /** 경로 방향 화살표 뒤 노치 — 같은 #00FF66 계열의 아주 어두운 초록으로 리본을 살짝 가려 화살표가 도드라지게 */
    private val tripleRouteArrowNotchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0x00, 0x18, 0x09); style = Paint.Style.FILL
    }
    /** 마커(카메라 숫자·회전 점) 뒤 노치 — 경로선 위에 놓인 숫자·점이 묻히지 않게 같은 어두운 초록으로 바탕을 비운다 */
    private val tripleMarkerNotchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0x00, 0x18, 0x09); style = Paint.Style.FILL
    }
    /** 다음 회전 강조 원·중심 점 */
    private val tripleTurnRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudMapGreen; style = Paint.Style.STROKE; strokeWidth = 2f
    }
    private val tripleTurnDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudMapGreen; style = Paint.Style.FILL
    }
    /** 단속카메라 링·속도 숫자 — 작고 또렷하게 */
    private val tripleCameraRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudMapGreen; style = Paint.Style.STROKE; strokeWidth = 1.6f
    }
    private val tripleCameraTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudMapGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textSize = HudRenderPolicy.TRIPLE_CAMERA_TEXT_SIZE; textAlign = Paint.Align.CENTER
    }
    /** 지하차도·터널 양옆 점선 벽 가이드 */
    private val tripleUnderpassWallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(205, 0x00, 0xFF, 0x66); style = Paint.Style.STROKE
        strokeWidth = HudRenderPolicy.TRIPLE_UNDERPASS_WALL_STROKE
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        pathEffect = DashPathEffect(
            floatArrayOf(HudRenderPolicy.TRIPLE_UNDERPASS_DASH_ON, HudRenderPolicy.TRIPLE_UNDERPASS_DASH_OFF), 0f
        )
    }
    /** 강조 꺾쇠(>>) */
    private val tripleChevronPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudMapGreen; style = Paint.Style.STROKE; strokeWidth = 2.0f
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    /** 강조 꺾쇠 뒤 노치 — 경로선(밝은 코어) 위에서도 꺾쇠가 또렷이 보이게 어두운 초록으로 휴지를 둔다 */
    private val tripleChevronNotchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0x00, 0x18, 0x09); style = Paint.Style.STROKE; strokeWidth = 4.2f
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    /** 자차 삼각형 뒤 초록 헤일로 — 시인성 강화(알파 90) */
    private val tripleCarHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(90, 0x00, 0xFF, 0x66); style = Paint.Style.FILL
    }
    /** 자차 삼각형 본체 — 밝은 단색 녹색 */
    private val tripleCarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudMapGreen; style = Paint.Style.FILL
    }
    /** 자차 앞쪽 방향 표시 V */
    private val tripleCarNosePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudMapGreen; style = Paint.Style.STROKE; strokeWidth = 1.6f
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudBrightGreen; style = Paint.Style.FILL
    }
    private val arrowOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudGreen; style = Paint.Style.STROKE; strokeWidth = 2f
    }
    private val compassPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudGreen; style = Paint.Style.STROKE; strokeWidth = 2f
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudGreen; typeface = Typeface.MONOSPACE; textSize = 20f
    }
    private val smallTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudDimGreen; typeface = Typeface.MONOSPACE; textSize = 16f
    }
    private val notifTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 15f
    }
    private val notifBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudDimGreen; typeface = Typeface.MONOSPACE; textSize = 13f
    }
    private val separatorPaint = Paint().apply {
        color = hudDarkGreen; strokeWidth = 1f
    }
    private val bgPaint = Paint().apply {
        color = Color.BLACK; style = Paint.Style.FILL
    }
    /** 지도 바탕 — 윤곽선 모드에서 순수 검정(투명과 같은 도파관 OFF 상태) */
    private val mapBackgroundPaint = Paint().apply {
        color = Color.BLACK; style = Paint.Style.FILL
    }
    private val mapBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudGreen; style = Paint.Style.STROKE; strokeWidth = 2f
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudGreen; style = Paint.Style.FILL
    }
    // v2.16: 주요 지점 라벨(작은 마름모 + 12f 이름) — 지도 회전과 무관하게 글자는 수평으로 그린다.
    // v2.18: 마름모는 채우지 않고 **단선(1.5px 테두리)** 으로만 그린다(건물을 다 그리지 않는 대신
    //        주요 지점만 얇은 선 아이콘 + 짧은 이름으로 표시).
    private val landmarkTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudDimGreen; typeface = Typeface.MONOSPACE; textSize = 12f
    }
    private val landmarkMarkerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudBrightGreen; style = Paint.Style.STROKE; strokeWidth = 1.5f
        strokeJoin = Paint.Join.MITER
    }
    private val landmarkMarkerPath = Path()
    // Overspeed badge (inverted monochrome green: bright fill, black text)
    private val overspeedBgPaint = Paint().apply {
        color = hudBrightGreen; style = Paint.Style.FILL
    }
    private val overspeedBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudBrightGreen; style = Paint.Style.STROKE; strokeWidth = 3f
    }

    // Turn alert overlay paints (pre-allocated, all green)
    private val turnAlertBgPaint = Paint().apply {
        color = Color.argb(200, 0, 0, 0); style = Paint.Style.FILL
    }
    // Vector maneuver arrows (no font glyphs — crisp on the glasses display)
    private val arrowShaftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudBrightGreen; style = Paint.Style.STROKE; strokeWidth = 3f
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val arrowHeadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudBrightGreen; style = Paint.Style.FILL
    }
    private val arrowPath = Path()
    private val turnAlertInstrPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 22f
        textAlign = Paint.Align.CENTER
    }
    private val turnAlertDistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudBrightGreen; typeface = Typeface.MONOSPACE; textSize = 28f
        textAlign = Paint.Align.CENTER
    }

    // Reusable Rect for tile drawing (avoids allocation in draw loop)
    private val tileDestRect = Rect()

    // ── v0.70 (opt P1-5): onDraw 재사용 필드 — 프레임마다 Paint/Path/디코드 재생성 제거 ──
    private val mapLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudDimGreen; textSize = 6f; textAlign = Paint.Align.RIGHT
    }
    private val routeArrowNotchPath = Path()
    private val routeArrowPath = Path()
    private val entryChevronPath = Path()
    private val forkDimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val forkBrightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    @Volatile private var outlineCacheKey: String = ""
    private var outlineCachePts: List<FloatArray> = emptyList()
    /** v0.71 (APT-01): 밝기 레이어(1=100% · 2=40% · 3=22%)별 도형 캐시 */
    private var outlineCacheLayers: List<Pair<Int, List<FloatArray>>> = emptyList()
    /** v0.71.1: 출발지·도착지 두 도형을 번갈아 그릴 때 매 프레임 두 번 디코드하던 것 — 문자열별 캐시(최대 4개) */
    private val outlineCacheByKey = HashMap<String, List<Pair<Int, List<FloatArray>>>>()
    private val outlineFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; alpha = 36 }
    private val outlineStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.8f; strokeJoin = Paint.Join.ROUND
    }
    private val mobileNoticePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudBrightGreen; textSize = 15f; textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }

    var state: HudState = HudState()
        set(value) {
            // v0.70 (opt P1-5): 같은 상태면 invalidate 를 생략한다(같은 fix 재전송·5초 틱의 불필요한 redraw 제거)
            if (value == field) return
            // v6.0 2단계: 상태가 실제로 바뀐 시각을 기록해 적응형 AR 프레임(변화 없으면 15fps)을 고른다
            lastStateChangeAtMs = android.os.SystemClock.elapsedRealtime()
            field = value
            postInvalidate()
        }
    /** v6.0 2단계: 마지막 상태 변화 시각(elapsedRealtime ms) */
    @Volatile private var lastStateChangeAtMs: Long = 0L

    /**
     * v0.88 (GLASSES-FRESH-INSTALL-RV301-FIX-01): **시작 상태/오류 문구** — 초기화·런타임 예외로
     * `#000000` 블랙아웃 무반응이 되지 않게 안경 HUD 가운데에 짧은 녹색 한 줄을 띄운다.
     */
    var startupNotice: String = ""
        set(value) {
            if (value == field) return
            field = value
            postInvalidate()
        }

    /** v2.20: 교차로 자동 줌인 상태(히스테리시스) — 다음 회전이 250m 안이면 true, 280m 밖·교차로 아님으로 바뀌면 false. */
    private var autoZoomed: Boolean = false

    /** v2.22: 고속 주행 자동 줌아웃 — 60km/h·80km/h 이상에서 지도를 넓게 보여 준다. */
    private val speedZoom = SpeedZoomPolicy()

    /**
     * v2.22: 안내 중 터치 메뉴(경로 취소·카메라 제보·음성 명령).
     * HudActivity 가 열고/닫고/항목을 옮기며, HudView 는 그 상태를 그리기만 한다.
     */
    val touchMenu = TouchMenuState()

    var tileManager: TileManager? = null
    var onLayoutToggle: (() -> Unit)? = null
    var onDoubleTap: (() -> Unit)? = null
    /** 음성 안내 중 한 번 탭 (수단 변경 / 다시 듣기) */
    var onSingleTap: (() -> Unit)? = null
    /** 길게 누르기 = 안내 시작 */
    var onLongPressAction: (() -> Unit)? = null
    /** v2.22: 터치패드 앞/뒤 스와이프 (왼쪽으로 밀기 = 다음, 오른쪽으로 밀기 = 이전) */
    var onSwipeLeft: (() -> Unit)? = null
    var onSwipeRight: (() -> Unit)? = null

    /** 이번 제스처에서 스와이프를 이미 처리했는지(한 번 제스처당 한 번만) */
    private var swipeHandled = false
    private var swipeAccumX = 0f
    private var swipeAccumY = 0f

    private val swipeThresholdPx: Float get() = 36f * resources.displayMetrics.density

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            val handler = onSingleTap
            if (handler != null) handler() else onLayoutToggle?.invoke()
            return true
        }
        override fun onDoubleTap(e: MotionEvent): Boolean {
            onDoubleTap?.invoke()
            return true
        }
        override fun onLongPress(e: MotionEvent) {
            onLongPressAction?.invoke()
        }
        override fun onDown(e: MotionEvent): Boolean {
            swipeHandled = false
            swipeAccumX = 0f
            swipeAccumY = 0f
            return true
        }
        /** 빠른 스와이프 */
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
            if (e1 == null) return false
            val dx = e2.x - e1.x
            val dy = e2.y - e1.y
            if (abs(dx) < swipeThresholdPx || abs(dx) < abs(dy) * 1.4f) return false
            fireSwipe(dx)
            return true
        }
        /** 느린 스와이프 — 터치패드가 fling 을 주지 않을 때도 임계값을 넘으면 한 번 처리한다. */
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            if (e1 == null) return false
            swipeAccumX = e2.x - e1.x
            swipeAccumY = e2.y - e1.y
            if (!swipeHandled && abs(swipeAccumX) > swipeThresholdPx && abs(swipeAccumX) > abs(swipeAccumY) * 1.4f) {
                fireSwipe(swipeAccumX)
            }
            return false
        }
    })

    /** 왼쪽으로 밀기 = 다음(onSwipeLeft), 오른쪽으로 밀기 = 이전(onSwipeRight). */
    private fun fireSwipe(dx: Float) {
        if (swipeHandled) return
        swipeHandled = true
        if (dx < 0) onSwipeLeft?.invoke() else onSwipeRight?.invoke()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        return gestureDetector.onTouchEvent(event) || super.onTouchEvent(event)
    }

    /** v3.6: Heading-Up 부드러운 회전 — 서비스가 보낸 방위를 짧은 쪽 호로 조금씩 따라간다(지도·나침반·자차 화살표 공통). */
    private var displayBearingDeg: Float = 0f
    /** v0.85 (IC-EXIT-ARROW-FLIP-FIX-01): 3분할 중앙 회전 화살표 히스테리시스용 — 직전에 표시한 방향 */
    private var lastTripleCenterManeuver: String = ""
    /** v0.83 (MAP-HEADING-UP-TOGGLE-01): 지도 회전에 쓸 방위 — 설정 OFF(지도고정)면 0(북쪽 위) */
    private val mapRotationDeg: Float get() = if (state.headingUpMap) displayBearingDeg else 0f

    /**
     * v0.83 (HUD-PAINT-CACHE-OPT-01): 그리기 메서드 안의 `Paint(ANTI_ALIAS_FLAG)` 165곳을
     * 재사용 링 버퍼(128개 선할당)로 대체 — 프레임마다 객체 생성·GC 지터를 줄인다.
     * [ringPaint]는 매번 reset()해 새 Paint 와 같은 초기 상태(antiAlias=true)로 돌려준다.
     */
    private val paintRing = Array(128) { Paint(Paint.ANTI_ALIAS_FLAG) }
    private var paintRingIdx = 0
    private fun ringPaint(): Paint {
        val p = paintRing[(paintRingIdx++ and 127)]
        p.reset()
        p.isAntiAlias = true
        return p
    }
    /**
     * v0.84 (HUD-PATH-REUSE-OPT-01): 그리기 메서드 안의 `Path()` 40곳을 재사용 링 버퍼(96개 선할당)로 대체 —
     * 프레임마다 Path 할당/GC 를 없앤다. [ringPath]는 매번 reset()해 새 Path 와 같은 상태로 돌려준다.
     */
    private val pathRing = Array(96) { Path() }
    private var pathRingIdx = 0
    private fun ringPath(): Path {
        val p = pathRing[pathRingIdx++ % pathRing.size]
        p.reset()
        return p
    }
    /** v6.0 P3-06/G5-04: 그리기 간격(ms) 기반 방위 평활용 — 1Hz 그리기에서도 90° 회전이 7초 지연되지 않는다 */
    private var lastBearingDrawMs: Long = 0L

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val drawNowMs = android.os.SystemClock.elapsedRealtime()
        val drawDtMs = if (lastBearingDrawMs > 0L) (drawNowMs - lastBearingDrawMs).coerceIn(1L, 2000L) else 16L
        lastBearingDrawMs = drawNowMs
        if (state.bearing.isFinite() && state.bearing >= 0f) {
            // v0.87 (REROUTE-OFFROUTE-HEADING-UP-01): 경로이탈·재경로 중에도 실제 이동 방위(폰이 보낸 state.bearing)로
            //   지도 회전을 유지한다. 정지·저속에서는 큰 방위 점프를 히스테리시스로 막아 떨림을 없앤다.
            displayBearingDeg = com.rokid.hud.shared.guide.OffRouteHeadingPolicy.stepDisplayBearing(
                displayBearingDeg, state.bearing, state.speed, drawDtMs
            )
        }
        canvas.drawRect(0f, 0f, w, h, bgPaint)
        // v0.81 (TURN-ARROW-SPEED-ADAPTIVE-DIST-01): 속도 3구간(저속<40 · 중속<80 · 고속≥80)을 히스테리시스로 — 프레임마다 한 번만 갱신
        turnLookTier = com.rokid.hud.shared.guide.SpeedAutoZoomPolicy.nextTier(
            (state.speed * 3.6f).toDouble(), turnLookTier
        )
        // v6.3 지시 2: 도착 완료 화면 리디자인 — 체크→도착했습니다→목적지명→요약 줄→친환경 한 줄(전용 화면, 겹침 0)
        if (state.instruction.isNotBlank() && isArrivedScreen()) {
            drawArrivalScreen(canvas, w, h)
            drawStartupNotice(canvas, w, h)
            return
        }
        // 목적지가 없으면 안전운전 모드: 윤곽선 지도(실시간 GPS 위치) + 속도 패널
        // v2.28: 안내가 끝나도(도착·중지·취소) **사용자가 고른 표시 모드를 그대로 유지**한다.
        //        (예전에는 안내가 끝나면 무조건 전체 화면으로 바꿔 하단 모드 설정이 풀렸다.)
        val mode = HudRenderPolicy.layoutModeWhileIdle(state.layoutMode)
        // v2.22: 안경 화면 좌우 위치 조정 — 운전자 눈 위치에 맞춰 전체 HUD 를 좌우로 민다.
        // v5.9 (5): 3분할에서는 좌우 이동을 안전 범위로 제한해 맨 우측 미니맵이 화면 밖으로 잘리지 않게 한다.
        val offsetX = HudRenderPolicy.safeHudOffsetX(w, h, mode, state.hudOffsetX.toFloat())
        val shifted = offsetX != 0f
        if (shifted) canvas.save()
        if (shifted) canvas.translate(offsetX, 0f)
        when (mode) {
            MapLayoutMode.FULL_SCREEN -> drawFullScreenLayout(canvas, w, h)
            MapLayoutMode.SMALL_CORNER -> drawSmallCornerLayout(canvas, w, h)
            MapLayoutMode.SUMMARY -> drawSummaryLayout(canvas, w, h)
            MapLayoutMode.MINI_BOTTOM -> drawMiniBottomLayout(canvas, w, h)
            MapLayoutMode.MINI_SPLIT -> drawMiniSplitLayout(canvas, w, h)
            // v3.0: 하단 3분할 HUD — 상단 2/3 는 완전히 비우고 하단 1/3 만 3열로 (v0.75: AR 오버레이 삭제)
            MapLayoutMode.BOTTOM_TRIPLE -> drawTripleLayout(canvas, w, h)
        }
        // v0.86 (BT-DISCONNECT-CLEAR-HUD-01): BT 끊김 — 옛 길안내를 숨긴 자리에 `폰 연결 끊김 — 안내 멈춤` 배너
        drawBtDisconnectNotice(canvas, w, h)
        // v0.81 (CAM-ICON-VISIBLE-BANNER-01): 전방 단속카메라 — 화면 하단 우측에 큰 카메라 그림 + 작은 종류 글자 + `N m` 거리
        drawCameraAlertChip(canvas, w, h, mode)
        // v2.20: 차량 내비 — 안내 교차로 300m 안에서만 화면 하단에 작은 테두리 박스로 회전 화살표만.
        drawBottomIntersectionArrowIfNeeded(canvas, w, h, mode)
        // v2.21: 도보 내비 — 화면 하단 가운데에 큰 회전 화살표 상자를 늘 띄운다(걷는 길은 비워 둔다).
        drawWalkArrowIfNeeded(canvas, w, h, mode)
        // v2.25: 경고(어린이보호구역·단속카메라·구간단속·과속)는 하단 내비 안내 **바로 위** 한 줄 밴드에만.
        drawWarningBand(canvas, w, h, mode)
        drawStatusBar(canvas, w)
        drawModeIndicator(canvas, w)
        // v2.28: 상단 속도 영역 — 원형 제한속도 표지 + 그 옆 현재 속도(과속이면 진함↔보통 점멸)
        drawSpeedPanel(canvas, w, h, mode)
        drawTurnAlertOverlay(canvas, w, h)
        // v5.2 (#13): 사용자 도로 알림(공사중 그림 아이콘 등) — 상단 2/3 빈 영역 맨 위 가운데
        drawRoadAlertChip(canvas, w, h)
        // v0.70 (MC-02): 이동식 카메라 제보 20초 표시를 3분할 외 레이아웃에도 배너로 띄운다
        if (mode != MapLayoutMode.BOTTOM_TRIPLE && isDriving() && state.mobileCameraNotice) {
            drawMobileCameraNoticeBanner(canvas, w, h)
        }
        // v0.71 (EYE-01): 3분할 외 레이아웃에서도 20분 휴식 배지 표시
        if (mode != MapLayoutMode.BOTTOM_TRIPLE) drawEyeBreakBadge(canvas, w, h)
        // v2.24: 도착·중지로 안내가 끝났을 때 잠깐 "경로 안내를 종료했습니다"
        drawGuidanceEndedNotice(canvas, w, h)
        // v5.6: 도착 후 자동 종료 5초 카운트다운 배너 (취소 가능)
        drawAutoExitBanner(canvas, w, h)
        // v6.3 지시 9: 내릴 역 직전 — 느린 테두리 깜박임 + `내리세요` 배너
        drawAlightOverlay(canvas, w, h)
        state.closingMessage?.let { drawClosingMessage(canvas, w, h, it) }
        drawVoiceOverlay(canvas, w, h)
        drawTouchMenu(canvas, w, h)
        // v0.88 (GLASSES-FRESH-INSTALL-RV301-FIX-01): 초기화/오류 상태 문구 — 블랙아웃 대신 짧은 녹색 한 줄
        drawStartupNotice(canvas, w, h)
        if (shifted) canvas.restore()
    }

    /**
     * v0.88 (GLASSES-FRESH-INSTALL-RV301-FIX-01): **시작 상태/오류 문구** — 화면 가운데에 검정 띠 + 녹색 한 줄.
     * 초기화 예외·권한 문제로 `#000000` 블랙아웃 무반응이 되는 대신 무엇이 문제인지 짧게 보여 준다.
     */
    private fun drawStartupNotice(canvas: Canvas, w: Float, h: Float) {
        val msg = startupNotice.trim()
        if (msg.isEmpty()) return
        val p = ringPaint().apply {
            color = Color.parseColor("#00FF66")
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 16f
            textAlign = Paint.Align.CENTER
        }
        val fitted = fitTextToWidth(msg, p, w - 24f, 0.62f)
        val bandH = 30f
        val cy = h * 0.5f
        val band = Paint().apply {
            style = Paint.Style.FILL
            color = Color.BLACK
            alpha = 242
        }
        canvas.drawRect(0f, cy - bandH / 2f, w, cy + bandH / 2f, band)
        val border = ringPaint().apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            color = Color.parseColor("#00FF66")
        }
        canvas.drawRect(0f, cy - bandH / 2f, w, cy + bandH / 2f, border)
        canvas.drawText(fitted, w / 2f, cy - (p.descent() + p.ascent()) / 2f, p)
    }

    /**
     * v0.86 (BT-DISCONNECT-CLEAR-HUD-01): **BT 연결 끊김 안내 배너** — 길안내 중 폰과의 연결이 끊기면
     * 옛 회전 안내를 지운 자리 위쪽에 `폰 연결 끊김 — 안내 멈춤` 카드를 띄운다(재연결되면 사라지고 resync 로 복원).
     */
    private fun drawBtDisconnectNotice(canvas: Canvas, w: Float, h: Float) {
        if (!BtDisconnectHudPolicy.shouldShowBanner(state)) return
        val r = HudRenderPolicy.btDisconnectBannerRect(w, h)
        val fill = ringPaint().apply { style = Paint.Style.FILL; color = Color.BLACK; alpha = 232 }
        canvas.drawRoundRect(r[0], r[1], r[2], r[3], 8f, 8f, fill)
        val border = ringPaint().apply {
            style = Paint.Style.STROKE; strokeWidth = 2.0f; color = hudBrightGreen
        }
        canvas.drawRoundRect(r[0], r[1], r[2], r[3], 8f, 8f, border)
        val tp = ringPaint().apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 15f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(
            truncateText(BtDisconnectHudPolicy.DISCONNECT_TEXT, tp, r[2] - r[0] - 14f),
            (r[0] + r[2]) / 2f,
            (r[1] + r[3]) / 2f - (tp.descent() + tp.ascent()) / 2f, tp
        )
    }

    /**
     * v5.6: **도착 후 자동 종료 5초 카운트다운 배너** — `#00FF66` 테두리 카드에
     * `도착했습니다 — 5초 후 자동 종료 (취소 가능)` 를 그린다. 폰이 보낸 [HudState.autoExitText] 가 있을 때만.
     */
    private fun drawAutoExitBanner(canvas: Canvas, w: Float, h: Float) {
        val msg = state.autoExitText.trim()
        if (msg.isEmpty()) return
        val r = HudRenderPolicy.autoExitBannerRect(w, h)
        val fill = ringPaint().apply { style = Paint.Style.FILL; color = Color.BLACK; alpha = 230 }
        canvas.drawRoundRect(r[0], r[1], r[2], r[3], 8f, 8f, fill)
        val border = ringPaint().apply {
            style = Paint.Style.STROKE; strokeWidth = 1.8f; color = hudBrightGreen
        }
        canvas.drawRoundRect(r[0], r[1], r[2], r[3], 8f, 8f, border)
        val tp = ringPaint().apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 14f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(
            truncateText(msg, tp, r[2] - r[0] - 16f), (r[0] + r[2]) / 2f,
            (r[1] + r[3]) / 2f - (tp.descent() + tp.ascent()) / 2f, tp
        )
    }

    // ── v6.3 지시 2: 도착 완료 화면(체크→도착했습니다→목적지명→요약 줄→친환경 한 줄) ──
    private fun drawArrivalScreen(canvas: Canvas, w: Float, h: Float) {
        val circle = HudRenderPolicy.arrivalCheckCircleRect(w, h)
        val cx = (circle[0] + circle[2]) / 2f
        val cy = (circle[1] + circle[3]) / 2f
        val r = (circle[2] - circle[0]) / 2f
        val stroke = ringPaint().apply {
            style = Paint.Style.STROKE; strokeWidth = 5f; color = hudBrightGreen
        }
        canvas.drawCircle(cx, cy, r, stroke)
        val check = ringPaint().apply {
            style = Paint.Style.STROKE; strokeWidth = 6f; color = hudBrightGreen
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val path = ringPath().apply {
            moveTo(cx - r * 0.44f, cy + r * 0.02f)
            lineTo(cx - r * 0.12f, cy + r * 0.34f)
            lineTo(cx + r * 0.50f, cy - r * 0.30f)
        }
        canvas.drawPath(path, check)

        val rows = HudRenderPolicy.arrivalTextRects(w, h)
        fun row(rect: FloatArray, text: String, size: Float, bold: Boolean, color: Int) {
            if (text.isBlank()) return
            val p = ringPaint().apply {
                this.color = color
                typeface = Typeface.create(Typeface.MONOSPACE, if (bold) Typeface.BOLD else Typeface.NORMAL)
                textSize = size
                textAlign = Paint.Align.CENTER
            }
            val fitted = truncateText(text, p, rect[2] - rect[0])
            val ty = (rect[1] + rect[3]) / 2f - (p.descent() + p.ascent()) / 2f
            canvas.drawText(fitted, (rect[0] + rect[2]) / 2f, ty, p)
        }
        row(rows[0], "도착했습니다", 36f, true, hudBrightGreen)
        row(rows[1], state.destName.trim(), 24f, true, hudBrightGreen)
        row(rows[2], state.arrivalSummary.trim(), 20f, false, hudGreen)
        row(rows[3], state.arrivalEco.trim(), 18f, false, hudGreen)
        // 상단 우측 16px 배터리(안경·폰) — 도착 화면에서도 유지
        drawTopRightBattery(canvas, w)
    }

    // ── v6.3 지시 9: 내릴 역 직전 — 느린 테두리 깜번임 + `내리세요` 배너 ──
    private fun drawAlightOverlay(canvas: Canvas, w: Float, h: Float) {
        val text = state.alightAlert.trim()
        if (text.isEmpty()) return
        val blink = com.rokid.hud.shared.guide.SubwayHudPolicy.blinkOn(System.currentTimeMillis(), true)
        if (blink) {
            val border = ringPaint().apply {
                style = Paint.Style.STROKE; strokeWidth = 4f; color = hudBrightGreen
            }
            val br = HudRenderPolicy.alightBorderRect(w, h)
            canvas.drawRect(br[0], br[1], br[2], br[3], border)
        }
        val r = HudRenderPolicy.alightBannerRect(w, h)
        val fill = ringPaint().apply { style = Paint.Style.FILL; color = Color.BLACK; alpha = 235 }
        canvas.drawRoundRect(r[0], r[1], r[2], r[3], 6f, 6f, fill)
        val border = ringPaint().apply {
            style = Paint.Style.STROKE; strokeWidth = 1.8f; color = hudBrightGreen
        }
        canvas.drawRoundRect(r[0], r[1], r[2], r[3], 6f, 6f, border)
        val size = 22f * com.rokid.hud.shared.guide.SubwayHudPolicy.textScale(state.subwayTextBig)
        val tp = ringPaint().apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = size
            textAlign = Paint.Align.CENTER
        }
        val fitted = truncateText(text, tp, r[2] - r[0] - 12f)
        canvas.drawText(fitted, (r[0] + r[2]) / 2f, (r[1] + r[3]) / 2f - (tp.descent() + tp.ascent()) / 2f, tp)
        // 느린 깜번임 계속 — 0.9초 주기(반주기 450ms)
        postInvalidateDelayed(com.rokid.hud.shared.guide.SubwayHudPolicy.BLINK_HALF_PERIOD_MS)
    }

    // ── 차량 내비 하단 화살표 박스 (v2.14) ───────────────────────────────────

    /** 차량 안내인가(도보·대중교통이 아니면 차량). */
    private fun isDriving(): Boolean =
        !isWalking() && !state.travelMode.equals("transit", true)

    /**
     * 하단 화살표 박스를 띄울 조건(v2.14): 차량 안내이고, 좌·우회전/유턴/분기/회전교차로 안내가
     * [LANE_BOX_RANGE_M](300m) 안으로 들어왔을 때만. 직진·일반 도로·도착 안내에서는 그리지 않는다.
     */
    private fun shouldShowBottomIntersectionArrow(): Boolean {
        if (!isDriving()) return false
        // v3.9: 주차장·건물 안에서는 방향 전환 안내(화살표)를 멈춘다 — 도로 진입 시 즉시 재개
        if (state.indoorParking) return false
        // v0.70 (LA-01): Step 메시지(state.maneuver) 대신 지금 안내 중인 회전(activeManeuver) 기준 — 지난 회전 잔류 제거
        if (activeInstruction().isBlank()) return false
        val m = activeManeuver()
        if (m.contains("arrive", true)) return false
        if (!isIntersectionTurn(m)) return false
        val dist = effectiveStepDistance()
        if (dist >= 0 && dist > LANE_BOX_RANGE_M) return false
        return true
    }

    /**
     * 화면 하단 가운데에 작은 테두리 박스 하나를 두고 그 안에 회전 화살표([drawManeuverArrow])만 그린다(v2.14).
     * 차선 문구 같은 글자는 넣지 않는다. 호출부는 이 박스가 차지하는 높이(ARROW_BOX_SIZE + ARROW_BOX_MARGIN)만큼
     * 정보 영역을 비워 두어 다른 글자와 겹치지 않게 한다. 반환값은 그린 박스의 사각형.
     */
    private fun drawBottomIntersectionArrowBox(canvas: Canvas, w: Float, h: Float): RectF {
        val size = ARROW_BOX_SIZE
        val cx = w / 2f
        val cy = h - ARROW_BOX_MARGIN - size / 2f
        val half = size / 2f
        val rect = RectF(cx - half, cy - half, cx + half, cy + half)
        val box = ringPaint().apply {
            color = hudBrightGreen; style = Paint.Style.STROKE; strokeWidth = ARROW_BOX_STROKE
        }
        canvas.drawRoundRect(rect, ARROW_BOX_RADIUS, ARROW_BOX_RADIUS, box)
        drawManeuverArrow(canvas, cx, cy, size * 0.62f, activeManeuver())
        return rect
    }

    /** FULL_SCREEN·SMALL_CORNER 레이아웃에서만 하단 화살표 박스를 그린다(미니 스트립·요약 화면 제외). */
    private fun drawBottomIntersectionArrowIfNeeded(canvas: Canvas, w: Float, h: Float, mode: MapLayoutMode) {
        if (mode != MapLayoutMode.FULL_SCREEN && mode != MapLayoutMode.SMALL_CORNER) return
        if (!shouldShowBottomIntersectionArrow()) return
        drawBottomIntersectionArrowBox(canvas, w, h)
        // v2.28: 회전 화살표 박스 **바로 옆** 차선 칸 — `[↰][↰][ ][ ]` / `[ ][ ][ ][↱]`
        drawLaneCells(canvas, w, h)
    }

    /**
     * v2.28: 하단 회전 화살표 옆 **차선 칸** — 몇 차선에서 회전하는지 한눈에 보이게.
     *
     * 사용자 요청(2026-12-18): *"좌우회전시 하단 모드시 좌우회전 표시 옆에 차선 안내박스 표시"*
     *
     *  - 폰이 보낸 `laneTurns`(`L,L,-,-` — OSM turn:lanes 또는 한국 표준 기본값)를 그대로 그린다.
     *  - 쓸 수 있는 칸은 밝은 녹색 테두리 + 화살표, 아닌 칸은 흐린 테두리만.
     *  - 획수가 화면 오른쪽으로 넘치면 끝에서 줄인다(480px 폭에서 5칸까지 들어간다).
     */
    private fun drawLaneCells(canvas: Canvas, w: Float, h: Float) {
        // v0.73 (LANE-01): 검증된 공개 차선 자료가 있을 때만 각 차선 화살표를 그린다(자료 없으면 기본 화살표 안내만)
        if (!state.lanePublic) return
        val codes = state.laneTurns.split(',').map { it.trim().uppercase() }.filter { it.isNotEmpty() }
        if (codes.isEmpty()) return
        var count = codes.size
        while (count > 0 && !HudRenderPolicy.laneRowOnScreen(w, h, count)) count--
        if (count <= 0) return
        val row = HudRenderPolicy.laneRowRect(w, h, count)
        for (i in 0 until count) {
            val code = codes[i]
            // v0.70 (LA-10): 원시 문자열 비교 대신 정규화된 칸 글자로 판정(NONE·미지 토큰·C 는 사용 불가)
            val usable = com.rokid.hud.shared.guide.LaneGuidePolicy.cellChars(code).isNotEmpty()
            val cell = HudRenderPolicy.laneCellRect(row, i)
            val border = ringPaint().apply {
                color = if (usable) hudBrightGreen else hudDimGreen
                style = Paint.Style.STROKE
                strokeWidth = if (usable) 1.5f else 1f
            }
            canvas.drawRoundRect(cell[0], cell[1], cell[2], cell[3], 3f, 3f, border)
            // 화살표는 글자(↰·↱)가 아니라 **도형**으로 그린다 — 안경 모노스페이스 글꼴에 없는 글자가
            // 네모(두부)로 보이는 것을 막고, 실제 회전 아이콘과 같은 모양으로 보이게 한다.
            if (usable) {
                drawLaneArrow(canvas, cell, code)
            }
        }
    }

    /**
     * v2.28: 차선 칸 안 작은 화살표 — 글자가 아니라 **도형**으로 그린다.
     */
    private fun drawLaneArrow(canvas: Canvas, cell: FloatArray, code: String) {
        val cx = (cell[0] + cell[2]) / 2f
        val cy = (cell[1] + cell[3]) / 2f
        // v3.6: 겸용 차선(`SR` = 직진+우회전)은 두 화살표를 작게 나란히 그린다.
        val chars = com.rokid.hud.shared.guide.LaneGuidePolicy.cellChars(code)
        if (chars.isEmpty()) return
        val scale = if (chars.size <= 1) 1f else 0.58f
        val spacing = if (chars.size <= 1) 0f else 5.5f
        val startX = cx - spacing * (chars.size - 1) / 2f
        chars.forEachIndexed { i, c ->
            canvas.save()
            canvas.translate(startX + spacing * i, cy)
            canvas.scale(scale, scale)
            drawLaneArrowUnit(canvas, c)
            canvas.restore()
        }
    }

    /** 차선 칸 화살표 하나를 (0,0) 기준으로 그린다 — 복합 칸은 이 단위를 나란히 그린다. */
    private fun drawLaneArrowUnit(canvas: Canvas, code: String) {
        val paint = ringPaint().apply {
            color = hudBrightGreen
            style = Paint.Style.STROKE
            strokeWidth = 2f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = ringPath()
        when (code) {
            "L", "R" -> {
                val s = if (code == "L") -1f else 1f
                // 아래에서 올라와 회전 방향으로 꺾이는 모양 + 열린 화살촉
                path.moveTo(-s * 3f, 8f)
                path.lineTo(-s * 3f, -4f)
                path.lineTo(s * 4f, -4f)
                path.moveTo(s * 1f, -7f)
                path.lineTo(s * 4f, -4f)
                path.lineTo(s * 1f, -1f)
            }
            "U" -> {
                path.moveTo(3f, 8f)
                path.lineTo(3f, -2f)
                path.lineTo(-3f, -2f)
                path.lineTo(-3f, 3f)
                path.moveTo(-6f, 0f)
                path.lineTo(-3f, 3f)
                path.lineTo(0f, 0f)
            }
            else -> {
                path.moveTo(0f, 8f)
                path.lineTo(0f, -5f)
                path.moveTo(-3f, -2f)
                path.lineTo(0f, -5f)
                path.lineTo(3f, -2f)
            }
        }
        canvas.drawPath(path, paint)
    }

    // ── 도보 회전 화살표 상자 (v2.21) ─────────────────────────────────────

    /**
     * 도보 화면에서 화살표·안내 문장에 쓸 방향.
     * 스텝의 maneuver 는 그 스텝 **시작** 지점의 회전이라, 걷는 동안 그대로 쓰면 이미 지나온 회전이 된다.
     * 그래서 폰이 함께 보내 준 **다음 회전**([HudState.nextManeuver])이 있으면 그것을 쓴다.
     */
    private fun activeManeuver(): String =
        // v5.2 (#14): 차량은 폰이 보낸 교차로 안내 방향(stateManeuver)을 우선 쓴다 —
        //   3분할 중앙 아이콘·AR 화살표·카메라 차선폭 보정이 같은 방향을 본다.
        // v6.0 P0-4: 차량은 탄력 거리 밖에서 회전 화살표를 'straight' 로 숨긴다(원거리 4.6km 화살표 방지).
        // v0.69 (3): 안내 문장이 `대각선` 이면 방향 표기가 비거나 straight 여도 대각선 화살표로 그린다.
        // v0.76 (CENTER-CLEAR-TURN-01): 회전을 마친 뒤에는 다가오는 다음 회전 방향만 보여 준다(없으면 직진).
        // v0.77 (TURN-SPEED-LOOKAHEAD-01): 회전 통과·출발 완료 뒤에는 속도별 탄력 거리 안에서만 다가오는 회전 화살표를 보여 준다.
        // v0.78 (WALK-DEMO-SIMPLE-TURN-01): 도보(대중교통 도보 구간 포함)는 왼쪽·오른쪽·직진만 남긴다.
        if (isWalkingHud()) com.rokid.hud.shared.guide.CenterManeuverPolicy.inferFromInstruction(
            HudRenderPolicy.walkingManeuver(state.maneuver, state.nextManeuver), rawWalkInstruction()
        )
        else com.rokid.hud.shared.guide.TurnLookaheadPolicy.decideManeuver(
            state.instruction, state.maneuver, state.turnCleared,
            state.turnAheadManeuver, state.turnAheadDistM, (state.speed * 3.6f).toDouble(),
            gatedCurrentManeuver = com.rokid.hud.shared.guide.ElasticDisplayPolicy.gatedCenterManeuverForDisplay(
                com.rokid.hud.shared.guide.CenterManeuverPolicy.inferFromInstruction(
                    state.effectiveManeuver(), state.instruction
                ),
                state.distToNextStep, (state.speed * 3.6f).toDouble()
            ),
            tier = turnLookTier
        )

    /**
     * v6.8 (A-01) → v0.69 (1·3·5): **하단 3분할 중앙 안내 화살표 방향**.
     *
     *  - 안내 문장 `대각선` → 대각선(좌상/우상) 화살표로 보완한다.
     *  - 속도별 탄력 거리(저속 300~350m · 중속 500~700m · 고속 800~1000m) 밖은 **직진(↑)** 으로 둔다.
     *    거리 글자는 실제 남은 거리 그대로다.
     *  - 안내 방향 표기에 좌/우가 있으면(좌회전·우회전·대각선·급회전) **그 좌/우를 절대 뒤집지 않는다**.
     *    v6.8 은 경로 기하 각도(`turnExitHeadingDeg - displayBearingDeg`)를 우선해 좌/우를 뒤집거나
     *    대각선(|각도| < 25°)을 직진으로 덮어쓸 수 있었다. 이제 기하는 방향 표기가 직진/미상일 때만 보완한다.
     */
    private fun tripleCenterManeuver(): String {
        if (isWalking()) return activeManeuver()
        // v0.76 (CENTER-CLEAR-TURN-01): 회전을 마치고 직진 구간에 들어서면 지난 회전 화살표를 지우고
        //   다가오는 다음 회전(nextTurn) 또는 직진으로 통일한다.
        // v0.77 (TURN-SPEED-LOOKAHEAD-01): "회전 통과·출발 완료" 상태는 activeManeuver 가 속도별 탄력 거리까지 반영해 결정한다.
        if (state.turnCleared) return activeManeuver()
        // v0.77: 직진·출발 스텝에서도 탄력 거리 안이면 다가오는 회전 화살표로 전환(글씨와 동시)
        if (com.rokid.hud.shared.guide.TurnLookaheadPolicy.aheadVisible(
                (state.speed * 3.6f).toDouble(), state.turnAheadDistM, state.turnAheadManeuver,
                tier = turnLookTier
            )
        ) return state.turnAheadManeuver.trim()
        // v0.70 (화살표-01): 폰이 게이트를 덮어 보낸 stateManeuver 대신 **게이트 전 rawManeuver** 를 기준으로 본다 —
        //   예전에는 raw=infer(stateManeuver="straight")="straight" 라 가드가 꺼져 2km 전부터 ↰ 가 다시 떴다.
        val preGate = com.rokid.hud.shared.guide.CenterManeuverPolicy.inferFromInstruction(
            state.rawManeuver.ifBlank { state.effectiveManeuver() }, state.instruction
        )
        val raw = com.rokid.hud.shared.guide.CenterManeuverPolicy.inferFromInstruction(
            state.effectiveManeuver(), state.instruction
        )
        if (preGate.isEmpty() && raw.isEmpty()) return raw
        val gated = com.rokid.hud.shared.guide.ElasticDisplayPolicy.gatedCenterManeuverForDisplay(
            preGate.ifEmpty { raw }, state.distToNextStep, (state.speed * 3.6f).toDouble()
        )
        // v0.70 (LA-06): merge/fork/ramp/exit 도 CenterManeuverPolicy.key 가 "straight" 가 아닌 별도 키라
        //   게이트 밖에서는 기하 각도로 좌/우 화살표를 띄우지 않는다.
        if (gated == "straight" && com.rokid.hud.shared.guide.CenterManeuverPolicy.key(preGate.ifEmpty { raw }) != "straight") {
            return "straight"
        }
        val turnKnown = state.turnLat != 0.0 || state.turnLng != 0.0
        val exitHeading = if (turnKnown) HudRenderPolicy.turnExitHeadingDeg(state.waypoints, state.turnLat, state.turnLng) else null
        val delta = exitHeading?.let { d ->
            ((d - displayBearingDeg) % 360.0 + 540.0) % 360.0 - 180.0
        }
        // v0.71 (HUD-01): 원본 길안내(스텝 maneuver·instruction = 음성안내·하단 안내 SSOT)와 어긋나면 원본에 맞춘다
        val aligned = com.rokid.hud.shared.guide.CenterManeuverPolicy.alignWithGuidance(
            com.rokid.hud.shared.guide.CenterManeuverPolicy.resolveCenter(gated, delta),
            state.maneuver,
            state.instruction
        )
        // v0.72 (V072-MANEUVER): 우측 미니맵이 그리는 경로선이 이 회전 지점에서 거의 직진이면 중앙 화살표도 직진
        //   — 실주행 제보 "하단 화면 3분할 우측지도 방향에 따라서 정중앙 안내". 좌/우 반전은 하지 않는다.
        val bend = if (turnKnown) {
            com.rokid.hud.shared.guide.TurnBendPolicy.exitDeltaDeg(state.waypoints, state.turnLat, state.turnLng)
        } else null
        val geomAligned = com.rokid.hud.shared.guide.CenterManeuverPolicy.alignWithMapGeometry(aligned, bend)
        // v0.73 (CENTER-01): 우측 미니맵 강조 꺾쇠·경로선이 쓰는 **진출 방위 − 화면 진행 방위**(SSOT)로 중앙 화살표를 맞춘다.
        val mapExitDelta = exitHeading?.let { d ->
            ((d - displayBearingDeg) % 360.0 + 540.0) % 360.0 - 180.0
        }
        val mapAligned = com.rokid.hud.shared.guide.CenterManeuverPolicy.alignWithMapDirection(geomAligned, mapExitDelta)
        // v0.85 (IC-EXIT-ARROW-FLIP-FIX-01): 지도 기하 각도 경계에서 좌↔우가 떨리지 않게 히스테리시스(±180° 반전은 정책에서 차단)
        val stable = com.rokid.hud.shared.guide.CenterManeuverPolicy.applyFlipHysteresis(
            mapAligned, geomAligned, mapExitDelta, lastTripleCenterManeuver
        )
        lastTripleCenterManeuver = stable
        return stable
    }

    /** v0.78 (WALK-DEMO-SIMPLE-TURN-01): 도보 원본 안내문 — 단순화 전(다음 회전 문장 우선). */
    private fun rawWalkInstruction(): String =
        HudRenderPolicy.walkingInstruction(state.instruction, state.nextInstruction)

    /** 도보 화면의 안내 문장 — 다음 회전 문장이 있으면 그것을 쓴다. v0.76: 회전을 마치면 지난 회전 문구를 지운다.
     *  v0.78: 도보·대중교통 도보 구간은 `왼쪽`·`오른쪽`·`직진` + `횡단보도 건너세요.` 등 핵심만 보여 준다. */
    private fun activeInstruction(): String =
        if (isWalkingHud()) com.rokid.hud.shared.guide.WalkSimpleTurnPolicy.displayText(
            HudRenderPolicy.walkingManeuver(state.maneuver, state.nextManeuver), rawWalkInstruction(), state.nextLandmark
        )
        // v0.77 (TURN-SPEED-LOOKAHEAD-01): 회전 통과·출발 후 지난 글자를 지우고, 탄력 거리 안의 다가오는 회전 문장으로 전환
        else com.rokid.hud.shared.guide.TurnLookaheadPolicy.decideInstruction(
            state.instruction, state.maneuver, state.turnCleared,
            state.turnAheadManeuver, state.turnAheadInstruction, state.turnAheadDistM,
            (state.speed * 3.6f).toDouble(), tier = turnLookTier
        )

    /** 도착 화면인가(도착 안내 + 남은 거리 0). */
    private fun isArrivedScreen(): Boolean =
        activeManeuver().contains("arrive", true) && state.stepDistance <= 0.0

    /**
     * 도보 회전 화살표 상자를 띄울 조건 — **전체 화면** 도보 안내 중이고 도착 화면이 아닐 때.
     * 상자는 화면 아래 가장자리 가운데에 두므로 정중앙 40% 걷는 길을 가리지 않는다.
     */
    private fun shouldShowWalkArrow(mode: MapLayoutMode): Boolean {
        if (mode != MapLayoutMode.FULL_SCREEN) return false
        if (!isWalking()) return false
        return HudRenderPolicy.showsWalkArrow(
            walking = true,
            hasGuidance = state.instruction.isNotBlank() && state.waypoints.isNotEmpty(),
            arrived = isArrivedScreen()
        )
    }

    /** 도보 화살표 상자가 차지하는 세로 공간(거리 글자 포함) — 정보 영역을 그만큼 비워 둔다. */
    private fun walkArrowReserveHeight(mode: MapLayoutMode): Float =
        if (shouldShowWalkArrow(mode)) {
            HudRenderPolicy.WALK_ARROW_BOX_SIZE + HudRenderPolicy.WALK_ARROW_BOX_MARGIN +
                HudRenderPolicy.WALK_ARROW_LABEL_HEIGHT
        } else 0f

    /**
     * 도보 화면 하단 가운데의 큰 회전 화살표 상자(v2.21).
     * 78x78 테두리 상자 안에 다음 회전 화살표를 크게 그리고, 바로 위에 남은 거리를 쓴다.
     * 바탕을 검정으로 덮어 지도 선과 겹쳐도 화살표가 또렷하게 보인다.
     */
    private fun drawWalkArrowBox(canvas: Canvas, w: Float, h: Float) {
        val box = HudRenderPolicy.walkArrowBoxRect(w, h)
        val rect = RectF(box[0], box[1], box[2], box[3])
        val border = ringPaint().apply {
            color = hudBrightGreen; style = Paint.Style.STROKE; strokeWidth = 2f
        }
        canvas.drawRoundRect(rect, 9f, 9f, bgPaint)
        canvas.drawRoundRect(rect, 9f, 9f, border)
        drawManeuverArrow(canvas, rect.centerX(), rect.centerY(), rect.width() * 0.68f, activeManeuver())

        val distText = formatDistance(effectiveStepDistance())
        if (distText.isNotBlank()) {
            val p = ringPaint().apply {
                color = hudBrightGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = 16f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawRect(
                rect.centerX() - HudRenderPolicy.WALK_ARROW_LABEL_HALF_WIDTH,
                rect.top - HudRenderPolicy.WALK_ARROW_LABEL_HEIGHT + 1f,
                rect.centerX() + HudRenderPolicy.WALK_ARROW_LABEL_HALF_WIDTH,
                rect.top - 1f, bgPaint
            )
            canvas.drawText(distText, rect.centerX(), rect.top - 5f, p)
        }
    }

    private fun drawWalkArrowIfNeeded(canvas: Canvas, w: Float, h: Float, mode: MapLayoutMode) {
        if (!shouldShowWalkArrow(mode)) return
        drawWalkArrowBox(canvas, w, h)
    }

    // ── 안전운전 모드: 목적지가 없을 때 — 지도는 그대로, 아래는 속도·제한속도·카메라 패널 ──

    /** 목적지/안내가 하나도 없으면 안전운전 모드. 안내가 시작되면 바로 일반 내비 화면으로 돌아간다. */
    private fun isSafeDrivingMode(): Boolean =
        state.instruction.isBlank() && state.waypoints.isEmpty()

    /**
     * 안전운전 모드 정보 패널 (v2.11 사용자 요청: "목적지 미입력시 안전운전모드 즉 속도등만 안내").
     *  - 지도는 위쪽에 윤곽선 모드로 그대로 보인다(실시간 GPS 위치 화살표 + 도로/건물 윤곽선).
     *  - 이 패널은 기존 "내비게이션 대기 중..." 자리에 들어간다: 큰 현재 속도, 제한속도,
     *    전방 과속카메라, 안내 문구만 남기고 나머지는 비워 둔다.
     */
    private fun drawSafeDrivingPanel(canvas: Canvas, left: Float, top: Float, w: Float, h: Float) {
        val hasFix = state.latitude != 0.0 || state.longitude != 0.0
        val unit = if (state.useImperial) "mph" else "km/h"
        val speedVal = if (state.useImperial) (state.speed * 2.23694f).toInt() else (state.speed * 3.6f).toInt()
        val speedText = if (hasFix) "$speedVal" else "--"
        val over = isOverspeed()

        // 1줄: 모드 이름 + 탭 힌트
        val titlePaint = ringPaint().apply {
            color = hudGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 15f
        }
        val titleY = top + 14f
        // v2.15: 실행·대기(안전운전) 화면 상단 제목을 사용자 닉네임 브랜드로 표시한다.
        canvas.drawText(BRAND_TITLE, left, titleY, titlePaint)

        val hintPaint = ringPaint().apply {
            color = hudDimGreen; typeface = Typeface.MONOSPACE; textSize = 12f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText(
            if (state.btConnected) "탭: 음성 목적지" else "폰 연결 대기",
            left + w, titleY, hintPaint
        )

        // 2줄: 큰 현재 속도 + 제한속도
        val speedPaint = ringPaint().apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 40f
        }
        val speedBaseline = titleY + 40f
        canvas.drawText(speedText, left, speedBaseline, speedPaint)
        val speedWidth = speedPaint.measureText(speedText)

        val unitPaint = ringPaint().apply {
            color = hudGreen; typeface = Typeface.MONOSPACE; textSize = 18f
        }
        canvas.drawText(unit, left + speedWidth + 8f, speedBaseline - 6f, unitPaint)

        // v2.28: 제한속도는 **동그라미(도로 표지판) 안 숫자**로, 현재 속도 옆에 나란히.
        if (state.speedLimitKmh > 0) {
            val limitVal = if (state.useImperial) (state.speedLimitKmh / 1.60934).roundToInt() else state.speedLimitKmh
            val radius = 21f
            val cx = left + w - radius - 2f
            val cy = speedBaseline - 12f
            val ring = ringPaint().apply {
                color = if (over) hudBrightGreen else hudGreen
                style = Paint.Style.STROKE
                strokeWidth = if (over) HudRenderPolicy.SPEED_SIGN_STROKE_BOLD else HudRenderPolicy.SPEED_SIGN_STROKE
            }
            canvas.drawCircle(cx, cy, radius - HudRenderPolicy.SPEED_SIGN_STROKE / 2f, ring)
            val numPaint = ringPaint().apply {
                color = if (over) hudBrightGreen else hudGreen
                typeface = Typeface.create(Typeface.MONOSPACE, if (over) Typeface.BOLD else Typeface.NORMAL)
                textSize = 20f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("$limitVal", cx, cy - (numPaint.descent() + numPaint.ascent()) / 2f, numPaint)
            if (over) postInvalidateDelayed(HudRenderPolicy.SPEED_BLINK_PERIOD_MS)
        }

        // 3줄: 전방 과속카메라 (또는 GPS 대기 안내)
        val camPaint = ringPaint().apply {
            color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 15f
        }
        val noteY = speedBaseline + 22f
        if (state.sectionRemainingM >= 0) {
            // v2.15: 구간단속 구간 안 — 시점 통과 후 종점까지 남은 거리와 구간 제한속도를 유지 표시.
            val lim = if (state.cameraLimitKmh > 0) " · 제한 ${state.cameraLimitKmh}" else
                if (state.speedLimitKmh > 0) " · 제한 ${state.speedLimitKmh}" else ""
            val secText = "! 구간단속 " + formatDistance(state.sectionRemainingM.toDouble()) + " 남음" +
                (if (state.sectionAvgKmh > 0f) " · 평균 ${state.sectionAvgKmh.roundToInt()}km/h" else "") + lim
            canvas.drawText(truncateText(secText, camPaint, w), left, noteY, camPaint)
        } else if (!hasFix) {
            val waitPaint = ringPaint().apply {
                color = hudDimGreen; typeface = Typeface.MONOSPACE; textSize = 13f
            }
            canvas.drawText("GPS 신호 대기 중", left, noteY, waitPaint)
        }
        // v0.81 (CAM-ICON-VISIBLE-BANNER-01): 전방 카메라의 긴 글자 줄(`! 200m 전방 과속단속 · 제한 60`)은 삭제 —
        //   화면 하단 우측 카메라 그림 칩([drawCameraAlertChip])이 대신한다.
    }

    // ── Voice destination flow panel ─────────────────────────────────────

    /**
     * v2.28: **속도 영역** — 제한속도를 동그라미(도로 표지판) 안에, 그 바로 옆에 현재 속도.
     *
     * 사용자 요청(2026-12-18): *"제한속도는 상자안에 동그라미로 표시하고 그 옆에 현재속도를 표시
     * 과속시는 제한속도/현재속도 표시가 진했다 보통으로 점멸해서 확실히 알수 있게"*
     *
     *  - 자리: 화면 오른쪽 위(상태줄 아래, 상단 띠 30% 안).
     *  - 과속이면 [HudRenderPolicy.speedEmphasisBright] 로 밝은 녹색·굵은 테두리와
     *    보통 녹색·보통 테두리를 번갈아 그려 **진함 ↔ 보통**으로 점멸한다.
     *  - 제한속도를 모르면 표지 안에 `--` 를 흐리게 그린다.
     */
    private fun drawSpeedPanel(canvas: Canvas, w: Float, h: Float, mode: MapLayoutMode) {
        if (mode != MapLayoutMode.FULL_SCREEN) return
        if (isSafeDrivingMode()) return // 안전운전 패널이 이미 큰 속도·제한속도를 보여 준다
        if (!state.showSpeed) return
        if (!HudRenderPolicy.speedPanelInTopBand(w, h)) return

        val over = isOverspeed()
        val bright = !over || HudRenderPolicy.speedEmphasisBright(System.currentTimeMillis())
        val panel = HudRenderPolicy.speedPanelRect(w)
        // 지도 선과 겹쳐도 읽히도록 패널 바탕을 검정으로 덮는다.
        canvas.drawRect(panel[0] - 3f, panel[1] - 3f, panel[2] + 3f, panel[3] + 3f, bgPaint)

        // 현재 속도 — 표지 **바로 옆**에 나란히
        val speedVal = if (state.useImperial) (state.speed * 2.23694f).roundToInt().coerceAtLeast(0)
            else (state.speed * 3.6f).roundToInt().coerceAtLeast(0)
        val speedPaint = ringPaint().apply {
            color = if (over && bright) hudBrightGreen else if (over) hudGreen else hudBrightGreen
            typeface = Typeface.create(
                Typeface.MONOSPACE,
                if (!over || bright) Typeface.BOLD else Typeface.NORMAL
            )
            textSize = HudRenderPolicy.SPEED_PANEL_TEXT_SIZE
            textAlign = Paint.Align.RIGHT
        }
        val cy = panel[1] + HudRenderPolicy.SPEED_SIGN_DIAMETER / 2f
        val baseline = cy - (speedPaint.descent() + speedPaint.ascent()) / 2f
        canvas.drawText("$speedVal", panel[0] + HudRenderPolicy.SPEED_PANEL_TEXT_W, baseline, speedPaint)
        val unitPaint = ringPaint().apply {
            color = if (over && bright) hudBrightGreen else hudGreen
            typeface = Typeface.MONOSPACE
            textSize = 10f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText(
            if (state.useImperial) "mph" else "km/h",
            panel[0] + HudRenderPolicy.SPEED_PANEL_TEXT_W,
            panel[1] + 9f, unitPaint
        )

        // 제한속도 — 도로 표지판 모양 원형 테두리 안에 숫자
        if (state.showSpeedLimit) {
            val center = HudRenderPolicy.speedSignCenter(w)
            val radius = HudRenderPolicy.SPEED_SIGN_DIAMETER / 2f - HudRenderPolicy.SPEED_SIGN_STROKE / 2f
            val ring = ringPaint().apply {
                color = if (over && bright) hudBrightGreen else hudGreen
                style = Paint.Style.STROKE
                strokeWidth = if (over && bright) HudRenderPolicy.SPEED_SIGN_STROKE_BOLD
                    else HudRenderPolicy.SPEED_SIGN_STROKE
            }
            canvas.drawCircle(center[0], center[1], radius, ring)
            val limitVal = if (state.speedLimitKmh > 0) {
                if (state.useImperial) (state.speedLimitKmh / 1.60934).roundToInt() else state.speedLimitKmh
            } else null
            val limitPaint = ringPaint().apply {
                color = when {
                    limitVal == null -> hudDimGreen
                    over && bright -> hudBrightGreen
                    else -> hudGreen
                }
                typeface = Typeface.create(
                    Typeface.MONOSPACE,
                    if (over && bright) Typeface.BOLD else Typeface.NORMAL
                )
                textSize = 20f
                textAlign = Paint.Align.CENTER
            }
            val text = limitVal?.toString() ?: "--"
            canvas.drawText(
                text, center[0], center[1] - (limitPaint.descent() + limitPaint.ascent()) / 2f, limitPaint
            )
        }
        // 과속이면 다음 밝기 단계에서 다시 그린다(진함 ↔ 보통 점멸)
        if (over) postInvalidateDelayed(HudRenderPolicy.SPEED_BLINK_PERIOD_MS)
    }

    /** v2.28: 속도 영역(원형 표지+현재 속도)을 그리고 있는가 — 상태줄 글자와 중복되지 않게. */
    private fun showsSpeedPanel(): Boolean {
        val mode = HudRenderPolicy.layoutModeWhileIdle(state.layoutMode)
        return mode == MapLayoutMode.FULL_SCREEN && !isSafeDrivingMode() && state.showSpeed
    }

    private fun voiceActive(): Boolean {
        val v = state.voiceState
        return v.isNotBlank() && v != "idle"
    }

    private fun drawVoiceOverlay(canvas: Canvas, w: Float, h: Float) {
        if (!voiceActive()) return
        // v3.9: 도보·주행 3분할에서는 상단 2/3 시야를 가리지 않도록 음성 제보 대기만 작은 배너로 띄운다.
        if (usesTripleLayout() && state.voiceState == "listening" && state.voiceMessage.contains("제보")) {
            drawTripleVoiceReportBanner(canvas, w)
            return
        }
        val pad = 12f
        val panelLeft = pad
        val panelRight = w - pad
        val panelTop = h * 0.18f
        val panelBottom = h * 0.92f

        val box = Paint().apply { color = Color.argb(0xE6, 0, 0, 0) }
        canvas.drawRect(panelLeft, panelTop, panelRight, panelBottom, box)
        val border = ringPaint().apply {
            style = Paint.Style.STROKE; strokeWidth = 2f; color = hudBrightGreen
        }
        canvas.drawRect(panelLeft, panelTop, panelRight, panelBottom, border)

        val titlePaint = ringPaint().apply {
            color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 19f
        }
        val bigPaint = ringPaint().apply {
            color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 22f
            textAlign = Paint.Align.CENTER
        }
        val bodyPaint = ringPaint().apply {
            color = hudGreen; typeface = Typeface.MONOSPACE; textSize = 15f; textAlign = Paint.Align.CENTER
        }
        val hintPaint = ringPaint().apply {
            color = hudDimGreen; typeface = Typeface.MONOSPACE; textSize = 12f; textAlign = Paint.Align.CENTER
        }
        val cx = w / 2f
        var y = panelTop + 28f
        canvas.drawText("음성 안내", pad + 10f, y, titlePaint)
        y += 30f

        val stateKo = when (state.voiceState) {
            "listening" -> "듣는 중"
            "searching" -> "찾는 중"
            "confirm" -> "확인"
            "starting" -> "출발"
            "error" -> "다시 시도"
            else -> state.voiceState
        }

        when (state.voiceState) {
            "listening" -> {
                // v3.9: 안경테 1회 터치 후 음성 제보 대기 중이면 🎤 음성 제보 대기 중... 표시
                val isFieldReport = state.voiceMessage.contains("제보")
                if (isFieldReport) {
                    canvas.drawText(
                        truncateText(HudRenderPolicy.VOICE_FIELD_REPORT_TITLE, bigPaint, panelRight - panelLeft - 24f),
                        cx, y + 14f, bigPaint
                    )
                    y += 44f
                    canvas.drawText(
                        truncateText("제한속도·카메라·보호구역·차선을 말하세요", hintPaint, panelRight - panelLeft - 24f),
                        cx, y, hintPaint
                    )
                } else {
                    canvas.drawText("목적지를 말씀하세요", cx, y + 14f, bigPaint)
                    y += 48f
                    canvas.drawText(truncateText(state.voiceMessage, bodyPaint, panelRight - panelLeft - 24f), cx, y, bodyPaint)
                }
            }
            "searching" -> {
                canvas.drawText("찾는 중...", cx, y + 14f, bigPaint)
                y += 48f
                canvas.drawText(truncateText(state.voiceDestination, bodyPaint, panelRight - panelLeft - 24f), cx, y, bodyPaint)
            }
            "confirm", "starting" -> {
                val destLine = truncateText(state.voiceDestination, bodyPaint, panelRight - panelLeft - 24f)
                canvas.drawText(destLine, cx, y, bodyPaint)
                y += 30f
                canvas.drawText(
                    if (state.voiceState == "starting") "안내를 시작합니다" else "안내를 시작할까요?",
                    cx, y, bigPaint
                )
                y += 40f
                // mode row: selected mode in brackets
                val modePaint = ringPaint().apply {
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 18f
                    textAlign = Paint.Align.CENTER
                }
                val modes = listOf("driving" to "차량", "transit" to "대중교통", "walking" to "도보")
                val cellW = (panelRight - panelLeft - 20f) / 3f
                modes.forEachIndexed { i, (key, label) ->
                    val selected = key == state.voiceMode
                    val mx = panelLeft + 10f + cellW * i + cellW / 2f
                    modePaint.color = if (selected) hudBrightGreen else hudDimGreen
                    val text = if (selected) "[ $label ]" else label
                    if (selected) {
                        val r = Paint().apply { color = hudDarkGreen }
                        canvas.drawRect(mx - cellW / 2f + 4f, y - 20f, mx + cellW / 2f - 4f, y + 6f, r)
                    }
                    canvas.drawText(text, mx, y, modePaint)
                }
                y += 30f
            }
            else -> {
                canvas.drawText(truncateText(state.voiceMessage.ifBlank { "음성을 듣지 못했습니다" },
                    bodyPaint, panelRight - panelLeft - 24f), cx, y, bodyPaint)
            }
        }

        // hints at bottom of the panel
        val hintY = panelBottom - 36f
        if (state.voiceState == "confirm" || state.voiceState == "starting") {
            canvas.drawText("한 번 탭 = 수단 변경", cx, hintY, hintPaint)
            canvas.drawText("길게 누르기 = 출발", cx, hintY + 15f, hintPaint)
        } else {
            canvas.drawText("한 번 탭 = 다시 듣기", cx, hintY, hintPaint)
        }
        canvas.drawText("두 번 탭 = 종료", cx, hintY + 15f, hintPaint)
    }

    /** v3.9: 3분할 HUD 에서 음성 제보를 듣는 동안 상단 가운데에 띄우는 작은 배너(시야를 가리지 않음). */
    private fun drawTripleVoiceReportBanner(canvas: Canvas, w: Float) {
        val p = ringPaint().apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 16f
            textAlign = Paint.Align.CENTER
        }
        val text = HudRenderPolicy.VOICE_FIELD_REPORT_TITLE
        val bw = minOf(w - 24f, p.measureText(text) + 28f)
        val rect = RectF((w - bw) / 2f, 20f, (w + bw) / 2f, 52f)
        canvas.drawRoundRect(rect, 6f, 6f, bgPaint)
        canvas.drawRoundRect(rect, 6f, 6f, ringPaint().apply {
            color = hudBrightGreen; style = Paint.Style.STROKE; strokeWidth = 1.5f
        })
        canvas.drawText(text, w / 2f, rect.centerY() - (p.descent() + p.ascent()) / 2f, p)
    }

    // ── v2.22: 안내 중 터치 메뉴 ─────────────────────────────────────────

    /**
     * 주행 중 안경 1터치로 여는 메뉴 — 경로 취소 / 카메라 제보 / 음성 명령.
     *  - 터치패드 앞/뒤 스와이프로 항목 이동(선택된 칸은 반전 표시)
     *  - 다시 터치하면 실행(HudActivity 가 hud_action 을 폰으로 보낸다)
     */
    private fun drawTouchMenu(canvas: Canvas, w: Float, h: Float) {
        if (!touchMenu.isOpen) return
        val items = touchMenu.items
        if (items.isEmpty()) return
        val rowH = 30f
        val padV = 8f
        val p = ringPaint().apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 16f
            textAlign = Paint.Align.LEFT
        }
        val hintPaint = ringPaint().apply {
            typeface = Typeface.MONOSPACE; textSize = 10f; color = hudDimGreen; textAlign = Paint.Align.CENTER
        }
        val headPaint = ringPaint().apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 12f
            color = hudDimGreen; textAlign = Paint.Align.LEFT
        }
        var contentW = 0f
        for (it in items) contentW = maxOf(contentW, p.measureText(it.label))
        val boxW = (contentW + 60f).coerceAtMost(w - 24f)
        val boxH = padV * 2 + rowH * items.size + 16f
        val left = (w - boxW) / 2f
        val top = (h - boxH) / 2f
        canvas.drawRect(left, top, left + boxW, top + boxH, bgPaint)
        canvas.drawRect(left, top, left + boxW, top + boxH, mapBorderPaint)
        canvas.drawText("안내 메뉴", left + 10f, top + 14f, headPaint)
        var y = top + padV + 16f
        for ((i, it) in items.withIndex()) {
            val selected = i == touchMenu.index
            val rowRect = RectF(left + 6f, y + 2f, left + boxW - 6f, y + rowH - 2f)
            if (selected) {
                canvas.drawRect(rowRect, overspeedBgPaint)
                p.color = Color.BLACK
            } else {
                p.color = hudGreen
            }
            val label = (if (selected) "▶ " else "   ") + it.label
            canvas.drawText(label, left + 12f, y + rowH / 2f - (p.descent() + p.ascent()) / 2f, p)
            y += rowH
        }
        canvas.drawText("스와이프: 항목 이동 · 터치: 실행", left + boxW / 2f, top + boxH - 4f, hintPaint)
    }

    private fun drawClosingMessage(canvas: Canvas, w: Float, h: Float, message: String) {
        val overlayPaint = Paint().apply {
            color = Color.argb(180, 0, 0, 0)
            style = Paint.Style.FILL
        }
        canvas.drawRect(0f, 0f, w, h, overlayPaint)
        val msgPaint = ringPaint().apply {
            color = hudGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 28f
            textAlign = Paint.Align.CENTER
        }
        val x = w / 2f
        val y = h / 2f - (msgPaint.descent() + msgPaint.ascent()) / 2f
        canvas.drawText(message, x, y, msgPaint)
    }

    /**
     * v2.24: 안내 종료 알림 — 목적지 도착·중지로 경로가 비워진 뒤 [GUIDANCE_ENDED_NOTICE_MS] 동안
     * 상단 안내 띠에 `경로 안내를 종료했습니다`를 반전 없이 테두리 상자로 띄운다.
     * (정중앙 운전 시야를 가리지 않도록 상단 띠 안에만 그린다.)
     */
    private fun drawGuidanceEndedNotice(canvas: Canvas, w: Float, h: Float) {
        val at = state.guidanceEndedAtMs
        if (at <= 0L) return
        val elapsed = System.currentTimeMillis() - at
        if (elapsed < 0L || elapsed > GUIDANCE_ENDED_NOTICE_MS) return
        val text = "경로 안내를 종료했습니다"
        // v3.0: 하단 3분할에서는 상단 2/3 를 비우므로 가운데 구역(회전 안내 자리) 안에 띄운다.
        val triple = usesTripleLayout()
        val p = ringPaint().apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = if (triple) 15f else 18f
            textAlign = Paint.Align.CENTER
            color = hudBrightGreen
        }
        val boxH = if (triple) 26f else 30f
        val rect: RectF
        if (triple) {
            val m = HudRenderPolicy.tripleManeuverRect(w, h, state.mapOnRight)
            val cy = (m[1] + m[3]) / 2f
            val halfW = minOf((m[2] - m[0]) / 2f - 2f, p.measureText(text) / 2f + 10f)
            val cxm = (m[0] + m[2]) / 2f
            rect = RectF(cxm - halfW, cy - boxH / 2f, cxm + halfW, cy + boxH / 2f)
        } else {
            val bandTop = CONTENT_TOP
            val bandBottom = HudRenderPolicy.guidanceBandLimit(h).coerceAtLeast(bandTop + 44f)
            val boxCy = (bandTop + bandBottom) / 2f
            val halfW = minOf(w / 2f - 10f, p.measureText(text) / 2f + 12f)
            rect = RectF(w / 2f - halfW, boxCy - boxH / 2f, w / 2f + halfW, boxCy + boxH / 2f)
        }
        canvas.drawRect(rect, bgPaint)
        canvas.drawRect(rect, overspeedBorderPaint)
        canvas.drawText(text, rect.centerX(), rect.centerY() + p.textSize * 0.36f, p)
        postInvalidateDelayed(300L)
    }

    private fun drawTurnAlertOverlay(canvas: Canvas, w: Float, h: Float) {
        // v3.0: 하단 3분할에서는 상단 2/3 를 비우고, 회전 안내는 가운데 구역이 이미 크게 보여 준다.
        if (usesTripleLayout()) return
        // v3.9: 주차장·건물 안에서는 방향 전환 안내를 띄우지 않는다
        if (state.indoorParking) return
        if (!state.showTurnAlert) return
        if (state.instruction.isBlank()) return
        if (activeManeuver().contains("arrive", true)) return
        val dist = state.distToNextStep
        // 도보는 곁에 있는 회전 지점만 크게 보여 준다 (걷는 동안 화면을 가리지 않도록).
        val maxDist = if (isWalking()) 40.0 else 200.0
        if (dist < 1.0 || dist > maxDist) return

        // v2.20: 회전 경고도 화면 정중앙을 가리지 않는다 — 상태줄(y=60) 아래 상단 띠에만 띄운다.
        val bandTop = CONTENT_TOP
        val bandBottom = HudRenderPolicy.guidanceBandLimit(h).coerceAtLeast(bandTop + 64f)
        canvas.drawRect(0f, bandTop, w, bandBottom, turnAlertBgPaint)

        val cy = (bandTop + bandBottom) / 2f
        val arrowSize = 56f
        val arrowCx = 12f + arrowSize / 2f
        // Large maneuver arrow (vector, not a font glyph) — 왼쪽 구석
        drawManeuverArrow(canvas, arrowCx, cy, arrowSize, activeManeuver())

        val distX = 12f + arrowSize + 10f
        val distStr = formatDistance(dist)
        turnAlertDistPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(distStr, distX, bandTop + 38f, turnAlertDistPaint)

        // Instruction text (truncated)
        turnAlertInstrPaint.textAlign = Paint.Align.LEFT
        val instrTrunc = truncateText(activeInstruction(), turnAlertInstrPaint, w - distX - 8f)
        canvas.drawText(instrTrunc, distX, bandTop + 68f, turnAlertInstrPaint)
    }

    // ── Full-screen: 지도·경로선은 화면 전체에 깔고, 안내는 위·아래 가장자리 띠에만 ──
    //
    // v2.20 시선 정중앙 비우기(Even G1 / BMW Peripheral HUD 배치):
    //  - 상태줄은 y=60(시스템 바 아래) 그대로, 속도·제한속도도 상태줄 안(상단 가장자리)에 있다.
    //  - 회전 화살표·남은 거리·안내 문구는 상단 띠(화면 30% 위)에만 그린다.
    //  - 하단 화살표 상자·알림·안전운전 패널은 하단 가장자리(화면 70% 아래)에만 그린다.
    //  - 정중앙 40% 구간에는 글자·상자·화살표를 두지 않아 운전 시야가 트인다.

    private fun drawFullScreenLayout(canvas: Canvas, w: Float, h: Float) {
        val pad = 8f
        val routeHud = HudRenderPolicy.isRouteHudMode(state.mapStyle)
        val mapTop = maxOf(pad + STATUS_BAR_SHIFT, CONTENT_TOP)
        // 지도(또는 순수 경로선)는 화면 가장자리까지 넓게 그린다.
        drawLiveMap(canvas, pad, mapTop, w - 2 * pad, h - pad - mapTop)
        if (!routeHud) {
            canvas.drawRect(pad, mapTop, w - pad, h - pad, mapBorderPaint)
            // 나침반은 오른쪽 위 구석에만 둔다(경로선 HUD는 목록 외 요소라 생략).
            // v2.28: 오른쪽 위 속도 영역(원형 표지+현재 속도)이 생기면 그 아래로 내린다.
            val compassCy = CONTENT_TOP + 30f +
                if (state.showSpeed) HudRenderPolicy.SPEED_SIGN_DIAMETER + 10f else 0f
            drawCompass(canvas, w - 42f, compassCy, 24f)
        }

        // 상단 가장자리 띠: 과속 배지가 뜨면 그 아래에서 시작한다.
        val bandTop = CONTENT_TOP
        val bandBottom = HudRenderPolicy.guidanceBandLimit(h).coerceAtLeast(bandTop + 44f)

        if (isSafeDrivingMode()) {
            // 목적지 없음 → 속도·제한속도·카메라 안전운전 패널을 하단 가장자리로 내린다.
            val panelH = 82f
            val panelTop = if (routeHud) h - pad - panelH else HudRenderPolicy.bottomElementsTop(h)
            canvas.drawRect(pad, panelTop - 2f, w - pad, panelTop + panelH, bgPaint)
            drawSafeDrivingPanel(canvas, pad, panelTop, w - 2 * pad, panelH)
            if (!routeHud) {
                val notifTop = panelTop + panelH
                drawInfoArea(canvas, pad, notifTop, w - 2 * pad, maxOf(0f, h - notifTop - pad))
            }
            return
        }

        // 상단 안내 띠 — 회전 화살표·남은 거리·안내 문구. 30% 아래로는 내려가지 않게 자른다.
        // v2.28: 오른쪽 속도 영역(원형 제한속도 표지+현재 속도)을 비워 두고 글자를 그린다.
        val speedReserve = if (state.showSpeed) HudRenderPolicy.speedPanelWidthPx() + 6f else 0f
        canvas.save()
        canvas.clipRect(0f, 0f, w, bandBottom)
        canvas.drawRect(pad, bandTop - 2f, w - pad, bandBottom, bgPaint)
        drawDirections(canvas, pad, bandTop, w - 2 * pad, showWarningLine = false, rightReserve = speedReserve)
        canvas.restore()

        if (!routeHud) {
            // 알림·다음 단계는 하단 가장자리(70% 아래)에만. 하단 화살표 상자 자리는 비워 둔다.
            val arrowReserve = if (shouldShowBottomIntersectionArrow()) ARROW_BOX_SIZE + ARROW_BOX_MARGIN else 0f
            val walkReserve = walkArrowReserveHeight(MapLayoutMode.FULL_SCREEN)
            val bottomTop = HudRenderPolicy.bottomElementsTop(h)
            // v2.25: 경고 밴드가 떠 있으면 그 높이만큼 알림 영역을 비워 글자가 밴드에 가리지 않게 한다.
            val warningReserve = if (warningBanner() != null) {
                HudRenderPolicy.WARNING_BAND_HEIGHT + HudRenderPolicy.WARNING_BAND_GAP
            } else 0f
            drawInfoArea(
                canvas, pad, bottomTop, w - 2 * pad,
                h - bottomTop - pad - maxOf(arrowReserve, walkReserve) - warningReserve
            )
        }
    }

    // ── Mini bottom (phone toggle): map 25% at bottom, direction+distance at bottom, no notifications ─

    private fun drawMiniBottomLayout(canvas: Canvas, w: Float, h: Float) {
        val dirStripH = 52f
        val mapHeight = h * 0.25f - dirStripH
        val mapTop = h - h * 0.25f
        val pad = 6f
        drawLiveMap(canvas, pad, mapTop + pad, w - 2 * pad, mapHeight - pad)
        canvas.drawRect(pad, mapTop + pad, w - pad, mapTop + mapHeight, mapBorderPaint)
        drawCompass(canvas, w - 32f, mapTop + 20f, 20f)
        drawDirections(canvas, pad, h - dirStripH, w - 2 * pad, compact = true)
    }

    // ── Mini split: bottom 25% — map left, directions right ───────────────

    private fun drawMiniSplitLayout(canvas: Canvas, w: Float, h: Float) {
        val stripH = h * 0.25f
        val stripTop = h - stripH
        val pad = 6f
        val halfW = w / 2f

        // Left half: map
        drawLiveMap(canvas, pad, stripTop + pad, halfW - 2 * pad, stripH - 2 * pad)
        canvas.drawRect(pad, stripTop + pad, halfW - pad, stripTop + stripH - pad, mapBorderPaint)
        drawCompass(canvas, halfW - pad - 20f, stripTop + pad + 20f, 16f)

        // Right half: directions
        val textLeft = halfW + pad
        val textW = halfW - 2 * pad
        val centerY = stripTop + stripH / 2f

        if (state.instruction.isBlank()) {
            val p = Paint(textPaint).apply { textSize = 15f; color = hudBrightGreen }
            canvas.drawText(truncateText(BRAND_TITLE, p, textW), textLeft, centerY + 6f, p)
        } else {
            val isArrived = activeManeuver().contains("arrive", true) && state.stepDistance <= 0.0
            if (isArrived) {
                val checkPaint = ringPaint().apply {
                    color = hudGreen; typeface = Typeface.MONOSPACE; textSize = 22f
                }
                val arrivedPaint = ringPaint().apply {
                    color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 16f
                }
                canvas.drawText("\u2713", textLeft, centerY - 4f, checkPaint)
                canvas.drawText("도착!", textLeft + 28f, centerY - 4f, arrivedPaint)
            } else {
                // Vector maneuver arrow + distance
                drawManeuverArrow(canvas, textLeft + 14f, centerY - 16f, 28f, activeManeuver())
                val dist = formatDistance(effectiveStepDistance())
                val distPaintL = Paint(textPaint).apply { textSize = 20f }
                canvas.drawText(dist, textLeft + 36f, centerY - 8f, distPaintL)

                // v2.13: 교차로일 때만 차선 박스 하나 — 거리 줄 오른쪽 끝에 붙여 겹치지 않게 한다.
                val laneLabel = laneBoxLabel()
                if (laneLabel.isNotBlank()) {
                    drawLaneBox(canvas, textLeft + textW - laneBoxWidth(laneLabel), centerY - 20f, textW, laneLabel)
                }

                // Instruction text (truncated to fit)
                val instrPaint = Paint(smallTextPaint).apply { textSize = 14f; color = hudGreen }
                val instrTrunc = truncateText(state.instruction, instrPaint, textW)
                canvas.drawText(instrTrunc, textLeft, centerY + 16f, instrPaint)

                // v2.13: 교차로 차선은 아래 작은 상자로 따로 띄운다(줄 안에 섞지 않는다).
                // v0.81 (CAM-ICON-VISIBLE-BANNER-01): 긴 카메라 글자(`카메라 300m`) 삭제 — 하단 우측 카메라 그림 칩이 대신한다
                val extra = listOfNotNull(
                    state.landmark.takeIf { it.isNotBlank() }?.let { "$it 앞" },
                    state.transitStopInfo.takeIf { it.isNotBlank() },
                    if (state.sectionRemainingM >= 0) "구간단속 ${formatDistance(state.sectionRemainingM.toDouble())}" +
                        (if (state.sectionAvgKmh > 0f) " 평균${state.sectionAvgKmh.roundToInt()}" else "")
                    else null
                ).joinToString(" · ")
                if (extra.isNotBlank()) {
                    val extraPaint = ringPaint().apply {
                        color = hudBrightGreen; typeface = Typeface.MONOSPACE; textSize = 12f
                    }
                    canvas.drawText(truncateText(extra, extraPaint, textW), textLeft, centerY + 34f, extraPaint)
                }
            }
        }
    }

    // ── Small-corner: text left 62%, map bottom-right 38% ─────────────────

    private fun drawSmallCornerLayout(canvas: Canvas, w: Float, h: Float) {
        val mapW = w * 0.38f
        val mapH = h * 0.42f
        val mapLeft = w - mapW - 6f
        val mapTop = h - mapH - 6f
        val pad = 8f

        drawLiveMap(canvas, mapLeft, mapTop, mapW, mapH)
        canvas.drawRect(mapLeft, mapTop, mapLeft + mapW, mapTop + mapH, mapBorderPaint)
        drawCompass(canvas, mapLeft + mapW - 30f, mapTop - 36f, 28f)

        val textW = w - mapW - 20f
        // 과속 배지가 뜨면 그 아래에서 지시 글자를 시작해 배지와 겹치지 않는다.
        val textTop = maxOf(pad + STATUS_BAR_SHIFT, CONTENT_TOP)
        val dirH = drawDirections(canvas, pad, textTop, textW)
        // 하단 화살표 박스가 뜨면 그 높이만큼 정보 영역을 비워 둔다(상자 중심 x=w/2 는 이 글자 열 안이다).
        val arrowReserve = if (shouldShowBottomIntersectionArrow()) ARROW_BOX_SIZE + ARROW_BOX_MARGIN else 0f
        drawInfoArea(canvas, pad, textTop + dirH, textW, h - dirH - textTop - pad - arrowReserve)
    }

    // ── Summary layout: key points of the whole route ────────────────────

    private fun summaryModeKo(mode: String): String = when (mode) {
        "walking" -> "도보"
        "transit" -> "대중교통"
        else -> "차량"
    }

    private fun summaryIcon(kind: String): String = when (kind) {
        "depart" -> "▶"
        "arrive" -> "●"
        "transfer" -> "⇄"
        "ride" -> "▶"
        "turn" -> "↱"
        else -> "·"
    }

    private fun drawSummaryLayout(canvas: Canvas, w: Float, h: Float) {
        val pad = 10f
        val headerPaint = ringPaint().apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 20f
        }
        val subPaint = ringPaint().apply {
            color = hudGreen; typeface = Typeface.MONOSPACE; textSize = 14f
        }
        var y = 38f + STATUS_BAR_SHIFT
        // v2.25: 과속 배지가 하단 밴드로 옮겨졌으므로 제목은 상태줄 아래에서 시작한다.
        y = maxOf(y, CONTENT_TOP + 20f)
        canvas.drawText("주요 지점 요약", pad, y, headerPaint)
        y += 18f
        val summary = buildString {
            append("${summaryModeKo(state.summaryMode)} · ${formatDistance(state.summaryTotalDistance)} · 약 ${formatDurationKo(state.summaryTotalDuration)}")
            // v2.12: 대중교통 총 요금을 요약 헤더에 표시 (예: "대중교통 · 3.4 km · 약 28분 · 1,500원")
            if (state.summaryFareWon > 0) append(" · ${formatWon(state.summaryFareWon)}")
        }
        canvas.drawText(truncateText(summary, subPaint, w - 2 * pad), pad, y, subPaint)
        y += 8f
        canvas.drawLine(pad, y, w - pad, y, separatorPaint)
        y += 20f

        // 대중교통 여정 사슬: "도보 240m → 72번 버스(5정거장) → 도보 120m → …"
        val chain = state.summaryChain.trim()
        if (chain.isNotEmpty()) {
            val chainPaint = ringPaint().apply {
                color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 14f
            }
            canvas.drawText(truncateText(chain, chainPaint, w - 2 * pad), pad, y + 10f, chainPaint)
            y += 26f
            canvas.drawLine(pad, y, w - pad, y, separatorPaint)
            y += 14f
        }

        if (state.summaryPoints.isEmpty()) {
            canvas.drawText("경로를 계산하면 주요 지점이 표시됩니다", pad, y, textPaint)
            return
        }

        val titlePaint = ringPaint().apply {
            color = hudBrightGreen; typeface = Typeface.MONOSPACE; textSize = 15f
        }
        val detailPaint = ringPaint().apply {
            color = hudGreen; typeface = Typeface.MONOSPACE; textSize = 13f
        }
        val distPaint = ringPaint().apply {
            color = hudDimGreen; typeface = Typeface.MONOSPACE; textSize = 12f; textAlign = Paint.Align.RIGHT
        }
        val rowH = 42f
        val maxY = h - 12f
        val points = state.summaryPoints
        // Keep the list readable on the small display: show up to 8 rows
        for (i in points.indices) {
            if (i >= 8) break
            if (y + rowH > maxY) break
            val p = points[i]
            val title = "${summaryIcon(p.kind)} ${i + 1}. ${p.title}"
            canvas.drawText(truncateText(title, titlePaint, w - 2 * pad - 70f), pad, y, titlePaint)
            if (p.distance > 0) {
                canvas.drawText(formatDistance(p.distance), w - pad, y, distPaint)
            }
            if (p.detail.isNotBlank()) {
                canvas.drawText(truncateText(p.detail, detailPaint, w - 2 * pad), pad + 16f, y + 17f, detailPaint)
            }
            y += rowH
            canvas.drawLine(pad, y - 12f, w - pad, y - 12f, separatorPaint)
        }
    }

    private fun formatDurationKo(seconds: Double): String {
        val mins = (seconds / 60).toInt().coerceAtLeast(1)
        return if (mins >= 60) "${mins / 60}시간 ${mins % 60}분" else "${mins}분"
    }

    /** 원 단위 요금 표시 (예: 1500 → "1,500원") */
    private fun formatWon(won: Int): String = String.format(java.util.Locale.US, "%,d원", won)

    // ── Overspeed badge (blinking, high contrast) ─────────────────────────

    private fun isOverspeed(): Boolean {
        if (state.overSpeed) return true
        if (!state.showSpeedLimit || state.speedLimitKmh <= 0) return false
        val currentKmh = state.speed * 3.6f
        // v2.22: 폰 설정의 허용 속도(제한속도 +0/+10/+15/+20)를 그대로 따른다.
        return currentKmh > state.speedLimitKmh + state.overspeedToleranceKmh
    }

    // v2.25: 과속 배지는 상단(y=74)에서 **하단 내비 바로 위 경고 밴드**로 옮겼다([drawWarningBand]).

    // ── Live tile map with bearing rotation ───────────────────────────────

    private fun drawLiveMap(canvas: Canvas, left: Float, top: Float, w: Float, h: Float) {
        canvas.save()
        canvas.clipRect(left, top, left + w, top + h)

        val cx = left + w / 2
        val cy = top + h / 2

        if (state.latitude == 0.0 && state.longitude == 0.0) {
            val p = Paint(smallTextPaint).apply { textAlign = Paint.Align.CENTER }
            canvas.drawText("GPS 대기 중...", cx, cy, p)
            canvas.restore()
            return
        }

        // v2.11: 도보 안내는 지도를 크게 보여 준다. 차량·대중교통은 16.
        // v2.21: 도보는 타일 줌 19 + 캔버스 1.6배(= v2.20 zoom 18 대비 건물 약 3.2배), 교차로 250m 안에서는 1.25배 더.
        val autoZoom = updateAutoZoom()
        // v2.24: 회전(좌·우회전 등) 150m 안 — 교차로만 보여 주는 집중 모드
        val focus = updateIntersectionFocus()
        val zoom = HudRenderPolicy.effectiveZoom(isWalking(), autoZoom, focus, state.roadClass)
        // v2.22: 차량은 속도가 빠를수록 배율을 낮춰(0.82·0.68) 지도를 넓게 본다.
        // v2.24: 교차로 집중 모드에서는 속도와 무관하게 확대를 유지한다(교차로 형상이 작아지면 안 된다).
        val speedScale = if (isWalking() || focus) 1f else {
            speedZoom.update(state.speed * 3.6f)
            speedZoom.factor()
        }
        val scale = HudRenderPolicy.mapScale(isWalking(), autoZoom, focus, state.roadClass) * speedScale
        val n = (1 shl zoom).toDouble()
        // 집중 모드에서는 지도 중심을 **플레이어와 교차로의 중간**에 둔다 — 교차로가 화면 가운데,
        // 내 위치 화살표도 화면 안에 남아 방향을 잃지 않는다.
        val focusCenter = if (focus) {
            HudRenderPolicy.focusCenter(state.latitude, state.longitude, state.turnLat, state.turnLng)
        } else null
        val centerLat = focusCenter?.get(0) ?: state.latitude
        val centerLng = focusCenter?.get(1) ?: state.longitude
        val fracX = (centerLng + 180.0) / 360.0 * n
        val latRad = Math.toRadians(centerLat)
        val fracY = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / Math.PI) / 2.0 * n
        // 도보: 내가 걷는 길(앞쪽 보도·골목)이 위쪽 화면을 채우도록 중심을 진행 방향으로 살짝 밀어 둔다.
        // 화면에서 밀리는 양은 배율과 무관하게 일정해야 하므로 월도 좌표에서는 scale 로 나눈 값을 더한다.
        val aheadPx = if (isWalking() && !focus) h * WALK_AHEAD_FRACTION else 0f
        val aheadWorld = if (scale > 0f) aheadPx / scale else aheadPx
        val gpxX = if (aheadPx > 0f) {
            fracX * TILE_SIZE + sin(Math.toRadians(mapRotationDeg.toDouble())) * aheadWorld
        } else fracX * TILE_SIZE
        val gpxY = if (aheadPx > 0f) {
            fracY * TILE_SIZE - cos(Math.toRadians(mapRotationDeg.toDouble())) * aheadWorld
        } else fracY * TILE_SIZE

        // Rotate map so heading points up
        canvas.save()
        canvas.rotate(-mapRotationDeg, cx, cy)

        val routeHud = HudRenderPolicy.isRouteHudMode(state.mapStyle)
        if (routeHud) {
            // v2.20 순수 경로선 HUD: 배경 지도 타일을 **한 장도** 그리지(요청하지) 않는다.
            // 완전 검정(투명) 바탕 위에 주행 경로선만 그린다 — 운전 시야 100% 확보.
            val diag = sqrt(w * w + h * h)
            canvas.drawRect(cx - diag, cy - diag, cx + diag, cy + diag, mapBackgroundPaint)
        } else {
            drawTiles(canvas, cx, cy, gpxX, gpxY, w, h, n, zoom, majorOnly = !isWalking(), scale = scale)
        }

        if (state.waypoints.size >= 2) {
            // v2.24: 집중 모드에서는 교차로 반경 밖의 먼 경로선을 그리지 않는다(교차로 형상만 선명하게).
            drawRouteOnTiles(
                canvas, cx, cy, gpxX, gpxY, n, routeHud, scale,
                clipRadiusM = if (focus) HudRenderPolicy.FOCUS_RADIUS_M else 0.0
            )
        }

        canvas.restore() // undo rotation

        // Player arrow always points up (direction of travel).
        // (지도를 앞쪽으로 밀었으므로 내 위치는 중심보다 아래에 그린다)
        // v2.26: 진행 방향·다음 회전(좌·우)에 맞춰 화살표를 회전해 그린다.
        val arrowAngle = playerArrowAngleDeg()
        if (focus) {
            // 집중 모드: 중심이 교차로 쪽으로 옮겨졌으므로 내 위치를 실제 좌표로 투영해 그린다.
            val player = projectToScreen(
                state.latitude, state.longitude, gpxX, gpxY, n, scale, cx, cy
            )
            drawPlayerArrow(canvas, player[0], player[1], arrowAngle)
            // 교차로 표식 — 회전 지점 자리에 작은 고리(선만)로 "여기가 교차로"를 보여 준다.
            val turn = projectToScreen(state.turnLat, state.turnLng, gpxX, gpxY, n, scale, cx, cy)
            if (turn[0] > left && turn[0] < left + w && turn[1] > top && turn[1] < top + h) {
                drawFocusTurnMarker(canvas, turn[0], turn[1])
            }
            // 주변 부가 마커(주요 지점·주유소 가격)는 집중 모드에서 생략한다 — 교차로 형상만 남긴다.
        } else {
            drawPlayerArrow(canvas, cx, cy + aheadPx, arrowAngle)
            // v2.16: 주요 지점 이름표는 글자가 기울지 않도록 회전을 풀린 화면 좌표에 그린다.
            drawLandmarkLabels(canvas, cx, cy, gpxX, gpxY, n, left, top, w, h, aheadPx, scale)
            // v2.22: 주유소 가격 라벨(오피넷 가격이 있을 때만)
            if (!routeHud) drawFuelPrices(canvas, cx, cy, gpxX, gpxY, n, left, top, w, h, scale)
        }

        canvas.restore() // undo clip
    }

    /**
     * v2.24: 교차로 집중 모드 여부를 이번 프레임에 갱신한다.
     * 좌·우회전·유턴·분기·램프·회전교차로가 150m 안(유지 190m)이고 교차로 좌표를 받았으면 켠다.
     */
    private fun updateIntersectionFocus(): Boolean {
        // 전체 화면 지도에서만 — 미니 띠·모서리 지도는 너무 좁아 교차로 반경이 들어오지 않는다.
        if (isWalking() || state.layoutMode != MapLayoutMode.FULL_SCREEN) {
            focusActive = false
            return false
        }
        val hasGuidance = state.waypoints.isNotEmpty() && state.instruction.isNotBlank()
        val turnKnown = state.turnLat != 0.0 || state.turnLng != 0.0
        focusActive = HudRenderPolicy.shouldFocusIntersection(
            maneuver = activeManeuver(),
            distM = effectiveStepDistance(),
            currentlyFocused = focusActive,
            hasGuidance = hasGuidance,
            turnKnown = turnKnown
        )
        return focusActive
    }

    /** 위경도를 지금 지도(중심·배율·회전) 기준 화면 좌표로 투영한다. */
    private fun projectToScreen(
        lat: Double, lng: Double,
        gpxX: Double, gpxY: Double, n: Double, scale: Float,
        cx: Float, cy: Float
    ): FloatArray {
        val fx = (lng + 180.0) / 360.0 * n
        val latRad = Math.toRadians(lat)
        val fy = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / Math.PI) / 2.0 * n
        val dx = ((fx * TILE_SIZE - gpxX) * scale).toFloat()
        val dy = ((fy * TILE_SIZE - gpxY) * scale).toFloat()
        val b = Math.toRadians(mapRotationDeg.toDouble())
        val cosB = cos(b).toFloat()
        val sinB = sin(b).toFloat()
        return floatArrayOf(cx + dx * cosB + dy * sinB, cy - dx * sinB + dy * cosB)
    }

    /** v2.24: 집중 모드 교차로 표식 — 채우지 않은 고리 두 겹(단색 HUD 에서 눈에 띄지 않게). */
    private fun drawFocusTurnMarker(canvas: Canvas, x: Float, y: Float) {
        canvas.drawCircle(x, y, 11f, focusMarkerRingPaint)
        canvas.drawCircle(x, y, 3f, focusMarkerDotPaint)
    }

    /**
     * v2.16: 폰이 골라 보낸 주요 지점(경찰서·소방서·구청·역·주요 교차로·유명 지점)을
     * 작은 마름모 + 짧은 이름으로 그린다(최대 5곳).
     *
     * v2.18: 타일에서 일반 건물을 모두 걷어 냈으므로, 지도 위에 남는 "건물" 표시는 이 주요 지점뿐이다.
     * 마름모는 채우지 않고 단선(1.5px 테두리)으로만 그려 눈이 어지럽지 않게 한다.
     *
     * - 사용자 요청대로 건물을 전부 그리지 않고 **지도 화면 안에 들어온 곳만** 표시한다.
     * - 이름표끼리 겹치면 알아보기 어려우므로 **겹치는 순서는 건너뛴다**(최소 간격 검사).
     */
    private fun drawLandmarkLabels(
        canvas: Canvas, cx: Float, cy: Float,
        gpxX: Double, gpxY: Double, n: Double,
        left: Float, top: Float, w: Float, h: Float, aheadPx: Float, scale: Float = 1f
    ) {
        val items = state.landmarks
        if (items.isEmpty()) return
        // 아주 작은 지도(미니 띠 등)에서는 이름표가 지도를 덮으므로 그리지 않는다.
        if (w < 120f || h < 100f) return
        val bearingRad = Math.toRadians(mapRotationDeg.toDouble())
        val cosB = cos(bearingRad).toFloat()
        val sinB = sin(bearingRad).toFloat()
        val occupied = ArrayList<RectF>(MAX_LANDMARK_LABELS + 1)
        // 내 위치 화살표 자리를 먼저 차지해 라벨이 화살표를 덮지 않게 한다.
        occupied.add(RectF(cx - 20f, cy + aheadPx - 22f, cx + 20f, cy + aheadPx + 20f))
        // v0.87 (MAP-SCHOOL-ICONS-LABELS-01): 지도 시설은 글자 없이 그림(아이콘)만 표시한다.
        fun poiPriority(lm: com.rokid.hud.shared.protocol.LandmarkItem): Int = when (
            com.rokid.hud.shared.guide.MapPoiIconPolicy.category(lm.kind, lm.name)
        ) {
            com.rokid.hud.shared.guide.MapPoiIconPolicy.SUBWAY -> 0
            com.rokid.hud.shared.guide.MapPoiIconPolicy.POLICE -> 1
            com.rokid.hud.shared.guide.MapPoiIconPolicy.FIRE -> 1
            com.rokid.hud.shared.guide.MapPoiIconPolicy.SCHOOL -> 2
            com.rokid.hud.shared.guide.MapPoiIconPolicy.HOSPITAL -> 2
            com.rokid.hud.shared.guide.MapPoiIconPolicy.GOV -> 2
            com.rokid.hud.shared.guide.MapPoiIconPolicy.LANDMARK -> 3
            else -> 4
        }
        val ordered = items.sortedBy { poiPriority(it) }
        for (lm in ordered.take(MAX_LANDMARK_LABELS)) {
            val fracX = (lm.lng + 180.0) / 360.0 * n
            val latRad = Math.toRadians(lm.lat)
            val fracY = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / Math.PI) / 2.0 * n
            val dx = ((fracX * TILE_SIZE - gpxX) * scale).toFloat()
            val dy = ((fracY * TILE_SIZE - gpxY) * scale).toFloat()
            val sx = cx + dx * cosB + dy * sinB
            val sy = cy - dx * sinB + dy * cosB
            if (sx < left + 6f || sx > left + w - 6f || sy < top + 6f || sy > top + h - 6f) continue
            val iconRect = RectF(sx - 6f, sy - 6f, sx + 6f, sy + 6f)
            if (occupied.any { RectF.intersects(it, iconRect) }) continue
            occupied.add(iconRect)

            landmarkMarkerPath.reset()
            // v0.87: 분류별 직관적 선화 아이콘만 — 이름 글자는 그리지 않는다
            val poiCat = com.rokid.hud.shared.guide.MapPoiIconPolicy.category(lm.kind, lm.name)
            if (poiCat.isNotEmpty()) {
                drawPoiGlyphSmall(canvas, sx, sy, poiCat)
            } else {
                landmarkMarkerPath.moveTo(sx, sy - 4f)
                landmarkMarkerPath.lineTo(sx + 4f, sy)
                landmarkMarkerPath.lineTo(sx, sy + 4f)
                landmarkMarkerPath.lineTo(sx - 4f, sy)
                landmarkMarkerPath.close()
                canvas.drawPath(landmarkMarkerPath, landmarkMarkerPaint)
            }
        }
    }

    /**
     * v0.83 (MAP-SUBWAY-GOV-ICON-01): 지도 위 작은 POI 아이콘(단색 `#00FF66`, 회전 밖 좌표계에서 그려 항상 똑바로 upright).
     * - subway: 열차 앞면(M 즌 사각형)
     * - gov: 청사 기둥(지붕 선 + 3기둥 + 바닥 선)
     * - landmark: 별(참 5검· 작은 삼각 별 모양)
     */
    private fun drawPoiGlyphSmall(canvas: Canvas, x: Float, y: Float, category: String) {
        val p = ringPaint().apply {
            color = hudBrightGreen
            style = Paint.Style.STROKE
            // v0.87 (HUD-EYE-NIGHT-STROKE-FLOOR-01): 눈피로·야간·터널에서도 아이콘 선이 사라지지 않게 하한 적용
            strokeWidth = com.rokid.hud.shared.guide.HudReadabilityFloorPolicy.strokePx(1.5f, com.rokid.hud.shared.guide.EyeComfortPolicy.isDim(state.eyeMode), nightNow(), inTunnelNow())
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val fill = ringPaint().apply { color = hudBrightGreen; style = Paint.Style.FILL }
        val r = 5.0f
        when (category) {
            com.rokid.hud.shared.guide.MapPoiIconPolicy.SUBWAY -> {
                // 열차 앞면: 둥근 지붕 + 앞면 사각형 + 바퀴 두 점 + M 즌 선
                canvas.drawRoundRect(x - r + 0.6f, y - r, x + r - 0.6f, y + r * 0.55f, 1.8f, 1.8f, p)
                canvas.drawLine(x - r * 0.55f, y - r * 0.25f, x - r * 0.15f, y + r * 0.05f, p)
                canvas.drawLine(x - r * 0.15f, y + r * 0.05f, x + r * 0.15f, y - r * 0.05f, p)
                canvas.drawLine(x + r * 0.15f, y - r * 0.05f, x + r * 0.55f, y - r * 0.25f, p)
                canvas.drawCircle(x - r * 0.45f, y + r * 0.78f, 0.7f, p)
                canvas.drawCircle(x + r * 0.45f, y + r * 0.78f, 0.7f, p)
            }
            com.rokid.hud.shared.guide.MapPoiIconPolicy.POLICE -> {
                // 경찰모 — 챙 달린 모자: 돔 + 띠 + 챙 + 배지 점
                canvas.drawArc(RectF(x - r * 0.72f, y - r * 1.15f, x + r * 0.72f, y + r * 0.05f), 180f, 180f, false, p)
                canvas.drawLine(x - r * 0.82f, y + r * 0.05f, x + r * 0.82f, y + r * 0.05f, p)
                canvas.drawArc(RectF(x - r * 1.15f, y - r * 0.25f, x + r * 1.15f, y + r * 0.95f), 15f, 150f, false, p)
                canvas.drawCircle(x, y - r * 0.38f, r * 0.18f, fill)
            }
            com.rokid.hud.shared.guide.MapPoiIconPolicy.FIRE -> {
                // 소방헬멧 — 둥근 헬멧 + 앞 챙 + 목가리개 + 가로 줄
                canvas.drawArc(RectF(x - r * 0.85f, y - r * 1.1f, x + r * 0.85f, y + r * 0.6f), 180f, 180f, false, p)
                canvas.drawLine(x - r * 0.95f, y, x + r * 1.05f, y, p)
                canvas.drawLine(x + r * 0.55f, y, x + r * 0.85f, y + r * 0.85f, p)
                canvas.drawLine(x - r * 0.5f, y - r * 0.45f, x + r * 0.5f, y - r * 0.45f, p)
            }
            com.rokid.hud.shared.guide.MapPoiIconPolicy.SCHOOL -> {
                // 학교 — 깃발 단 건물: 지붕 + 본체 + 창문 + 깃대/깃발
                canvas.drawLine(x - r, y + r * 0.9f, x + r, y + r * 0.9f, p)
                canvas.drawRect(x - r * 0.72f, y - r * 0.1f, x + r * 0.62f, y + r * 0.9f, p)
                canvas.drawLine(x - r * 1.0f, y - r * 0.1f, x, y - r * 0.9f, p)
                canvas.drawLine(x, y - r * 0.9f, x + r * 0.62f, y - r * 0.35f, p)
                canvas.drawLine(x + r * 0.75f, y + r * 0.9f, x + r * 0.75f, y - r * 1.35f, p)
                canvas.drawPath(ringPath().apply {
                    moveTo(x + r * 0.75f, y - r * 1.35f); lineTo(x + r * 1.35f, y - r * 1.1f); lineTo(x + r * 0.75f, y - r * 0.85f); close()
                }, fill)
            }
            com.rokid.hud.shared.guide.MapPoiIconPolicy.HOSPITAL -> {
                // 병원 — 십자가: 둥근 사각 테두리 + 굵은 십자
                canvas.drawRoundRect(RectF(x - r, y - r, x + r, y + r), 1.4f, 1.4f, p)
                canvas.drawRect(x - r * 0.22f, y - r * 0.72f, x + r * 0.22f, y + r * 0.72f, fill)
                canvas.drawRect(x - r * 0.72f, y - r * 0.22f, x + r * 0.72f, y + r * 0.22f, fill)
            }
            com.rokid.hud.shared.guide.MapPoiIconPolicy.GOV -> {
                // 청사: 지붕 삼각형 + 기둥 3개 + 바닥 선
                canvas.drawLine(x - r, y - r * 0.45f, x, y - r * 1.05f, p)
                canvas.drawLine(x, y - r * 1.05f, x + r, y - r * 0.45f, p)
                canvas.drawLine(x - r, y - r * 0.45f, x + r, y - r * 0.45f, p)
                for (dx in listOf(-r * 0.6f, 0f, r * 0.6f)) {
                    canvas.drawLine(x + dx, y - r * 0.25f, x + dx, y + r * 0.55f, p)
                }
                canvas.drawLine(x - r, y + r * 0.75f, x + r, y + r * 0.75f, p)
            }
            com.rokid.hud.shared.guide.MapPoiIconPolicy.APARTMENT -> {
                // v0.97 (#3): 아파트 — 건물 픽토그램(높은 동+낮은 동 실루엣·창문 점·바닥선)
                val tw = r * 1.9f
                canvas.drawRoundRect(x - r * 2.0f, y - r * 0.25f, x - r * 2.0f + tw * 0.48f, y + r, 0.8f, 0.8f, p)
                canvas.drawRoundRect(x + r * 2.0f - tw * 0.48f, y - r, x + r * 2.0f, y + r, 0.8f, 0.8f, p)
                canvas.drawCircle(x - r * 1.5f, y + r * 0.25f, r * 0.16f, fill)
                canvas.drawCircle(x + r * 1.5f, y - r * 0.4f, r * 0.16f, fill)
                canvas.drawLine(x - r * 2.5f, y + r, x + r * 2.5f, y + r, p)
            }
            else -> {
                // 랜드마크: 5각 별
                val path = ringPath()
                val outer = r * 1.15f
                val inner = r * 0.48f
                for (i in 0 until 10) {
                    val rad = if (i % 2 == 0) outer else inner
                    val ang = Math.toRadians(-90.0 + i * 36.0)
                    val px = x + (Math.cos(ang) * rad).toFloat()
                    val py = y + (Math.sin(ang) * rad).toFloat()
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close()
                canvas.drawPath(path, p)
            }
        }
    }

    /** v0.87 (HUD-EYE-NIGHT-STROKE-FLOOR-01): 지금 시각이 야간(19~07시)인가. */
    private fun nightNow(): Boolean {
        val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        return h >= com.rokid.hud.shared.guide.EyeComfortPolicy.NIGHT_START_HOUR || h < com.rokid.hud.shared.guide.EyeComfortPolicy.NIGHT_END_HOUR
    }

    /** v0.87: 터널 안인가(구조물 종류·안내문). */
    private fun inTunnelNow(): Boolean =
        state.structureKind == "tunnel" || state.instruction.contains("터널")

    /**
     * v2.25: 지금 띄울 경고 한 줄 — 규칙은 [HudRenderPolicy.warningBanner] 한 곳에 모아 단위 테스트한다.
     * 운전 경고(보호구역·카메라·구간단속)는 차량 안내에서만, 과속은 폰이 알려 준 값 그대로 쓴다.
     */
    private fun warningBanner(): HudRenderPolicy.HudWarning? {
        // 안내가 없는 안전운전 모드·요약 화면은 하단 패널이 이미 경고 줄을 담고 있다.
        if (isSafeDrivingMode()) return null
        if (state.waypoints.isEmpty()) return null
        val driving = isDriving()
        return HudRenderPolicy.warningBanner(
            HudRenderPolicy.WarningInput(
                overSpeed = isOverspeed(),
                speedKmh = (state.speed * 3.6f).roundToInt(),
                speedLimitKmh = state.speedLimitKmh,
                inSchoolZone = driving && state.inSchoolZone,
                schoolZoneDistM = if (driving) state.schoolZoneDistM else -1,
                schoolZoneName = if (driving) state.schoolZoneName else "",
                sectionRemainingM = if (driving) state.sectionRemainingM else -1,
                sectionAvgKmh = if (driving) state.sectionAvgKmh else -1f,
                // v0.81 (CAM-ICON-VISIBLE-BANNER-01): 전방 카메라의 긴 경고 문구(`! 200m 전방 과속단속 · 제한 60`)를 HUD 에서 삭제 —
                //   카메라는 화면 하단 우측 카메라 그림 칩([drawCameraAlertChip])이 그림+작은 종류 글자+거리로만 보여 준다.
                cameraDistM = -1,
                cameraLimitKmh = if (driving) state.cameraLimitKmh else -1,
                cameraIsMobile = driving && state.cameraIsMobile,
                // v0.80 (SIGNAL-SPEED-CAM-ICON-01): 전방 카메라 종류 — 종류별 이름으로 안내
                cameraKind = if (driving) state.cameraKind else "",
                // v2.28: 경로는 일반도로(옆길)인데 바로 옆에 고속도로 진입 램프·IC가 있다
                highwayEntryCaution = driving && HudRenderPolicy.isHighwayCaution(state.highwayEntry),
                // v3.9: 전방 톨게이트(차종별 요금) · 도로표지판/위험구간 · 주차장/건물 내 상태
                tollName = if (driving) state.tollName else "",
                tollFareWon = if (driving) state.tollFareWon else -1,
                tollDistM = if (driving) state.tollDistM else -1,
                tollFareSource = if (driving) state.tollFareSource else "",
                roadSignText = if (driving) state.roadSignText else "",
                roadSignDistM = if (driving) state.roadSignDistM else -1,
                indoorParking = driving && state.indoorParking
            )
        )
    }

    /**
     * v2.25: 경고 배너 — 하단 내비 안내(회전 화살표 박스 / 도보 화살표 상자) **바로 위** 전용 밴드.
     *
     * 사용자 요청: "어린이보호구역 등 경고 현출은 다른글과 겹치지않게 HUD 하단에서 내비안내시 그 위에 경고 현출"
     *
     *  - 자리: [HudRenderPolicy.warningBandRect] — 하단 내비 띠 바로 위, 화면 70% 아래.
     *  - 여러 경고가 겹쳐도 **한 줄만**(우선순위 규칙) 그리므로 경고끼리도 상자를 쌓지 않는다.
     *  - 깜빡임 경고(과속·보호구역 안)는 반전 상자로, 나머지는 테두리 상자로 그린다.
     */
    private fun drawWarningBand(canvas: Canvas, w: Float, h: Float, mode: MapLayoutMode) {
        if (mode != MapLayoutMode.FULL_SCREEN) return
        val warning = warningBanner() ?: return
        val rect = HudRenderPolicy.warningBandRect(w, h, isWalking(), shouldShowBottomIntersectionArrow())
        val p = ringPaint().apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 16f
            textAlign = Paint.Align.LEFT
        }
        val label = truncateText(warning.text, p, rect[2] - rect[0] - 14f)
        val border = ringPaint().apply {
            color = hudBrightGreen; style = Paint.Style.STROKE; strokeWidth = 2f
        }
        val blinkOn = (System.currentTimeMillis() / 600L) % 2L == 0L
        if (warning.blinking && blinkOn) {
            canvas.drawRect(rect[0], rect[1], rect[2], rect[3], overspeedBgPaint)
            p.color = Color.BLACK
        } else {
            canvas.drawRect(rect[0], rect[1], rect[2], rect[3], border)
            p.color = hudBrightGreen
        }
        canvas.drawText(label, rect[0] + 7f, (rect[1] + rect[3]) / 2f -
            (p.descent() + p.ascent()) / 2f, p)
        if (warning.blinking) postInvalidateDelayed(600L)
    }

    /**
     * v2.22: 지도 위 주유소 가격 라벨 — 가격이 있는 주유소만, 최저가는 밝은 반전 상자 + `★`.
     * (안경은 단색이라 색 대신 반전·별표로 구분한다. 컬러를 지원하는 기기에서는 상자를 주황색으로 그린다.)
     */
    private fun drawFuelPrices(
        canvas: Canvas, cx: Float, cy: Float,
        gpxX: Double, gpxY: Double, n: Double,
        left: Float, top: Float, w: Float, h: Float, scale: Float
    ) {
        val items = FuelPriceLabels.priced(state.fuelStations)
        if (items.isEmpty()) return
        if (w < 160f || h < 120f) return
        val bearingRad = Math.toRadians(mapRotationDeg.toDouble())
        val cosB = cos(bearingRad).toFloat()
        val sinB = sin(bearingRad).toFloat()
        val p = ringPaint().apply {
            typeface = Typeface.MONOSPACE
            textSize = 12f
            textAlign = Paint.Align.CENTER
            color = hudGreen
        }
        val occupied = ArrayList<RectF>(items.size)
        for (item in items.take(6)) {
            val fracX = (item.lng + 180.0) / 360.0 * n
            val latRad = Math.toRadians(item.lat)
            val fracY = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / Math.PI) / 2.0 * n
            val dx = ((fracX * TILE_SIZE - gpxX) * scale).toFloat()
            val dy = ((fracY * TILE_SIZE - gpxY) * scale).toFloat()
            val sx = cx + dx * cosB + dy * sinB
            val sy = cy - dx * sinB + dy * cosB
            if (sx < left + 10f || sx > left + w - 10f || sy < top + 10f || sy > top + h - 10f) continue
            val label = FuelPriceLabels.label(item)
            val tw = p.measureText(label)
            val bw = tw + 8f
            val bh = 16f
            val rect = RectF(sx - bw / 2f, sy - bh / 2f, sx + bw / 2f, sy + bh / 2f)
            if (occupied.any { RectF.intersects(it, rect) }) continue
            occupied.add(rect)
            if (item.isCheapest) {
                // v2.22: 최저가 — 밝은 상자 + 검정 글자(단색이라 가장 눈에 띄는 표현).
                canvas.drawRect(rect, overspeedBgPaint)
                p.color = Color.BLACK
                p.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            } else {
                canvas.drawRect(rect, Paint().apply { color = Color.BLACK; style = Paint.Style.FILL })
                canvas.drawRect(rect, ringPaint().apply {
                    color = hudDimGreen; style = Paint.Style.STROKE; strokeWidth = 1f
                })
                p.color = hudGreen
                p.typeface = Typeface.MONOSPACE
            }
            canvas.drawText(label, sx, sy + p.textSize * 0.36f, p)
        }
    }

    private fun drawTiles(        canvas: Canvas, cx: Float, cy: Float,
        gpxX: Double, gpxY: Double, viewW: Float, viewH: Float, n: Double, zoom: Int = MAP_ZOOM,
        majorOnly: Boolean = true, scale: Float = 1f
    ) {
        // 윤곽선 모드: 지도 바탕은 완전 검정(#000000)으로 고정한다 — 도파관에서 완전히 꺼진 상태.
        // (회전된 캔버스라 대각선 절반만큼 채우면 지도 영역 전체가 덮인다. 실제 표시는 clipRect 로 제한된다.)
        val diag = sqrt(viewW * viewW + viewH * viewH)
        canvas.drawRect(cx - diag, cy - diag, cx + diag, cy + diag, mapBackgroundPaint)
        // 타일 한 장이 화면에서 차지하는 크기 — 도보는 배율만큼 키워 그린다(윤곽선 비트맵도 그 배율로 미리 키워 둔 것).
        val tileSizeOnScreen = TILE_SIZE * scale
        val margin = (diag / 2 + tileSizeOnScreen).toInt()
        val tilesMargin = (margin / tileSizeOnScreen).toInt() + 1
        val centerTileX = floor(gpxX / TILE_SIZE).toInt()
        val centerTileY = floor(gpxY / TILE_SIZE).toInt()
        val maxTile = n.toInt()

        for (dy in -tilesMargin..tilesMargin) {
            for (dx in -tilesMargin..tilesMargin) {
                val tx = centerTileX + dx
                val ty = centerTileY + dy
                if (ty < 0 || ty >= maxTile) continue
                val wrappedTx = ((tx % maxTile) + maxTile) % maxTile

                val screenX = ((tx * TILE_SIZE - gpxX) * scale + cx).toFloat()
                val screenY = ((ty * TILE_SIZE - gpxY) * scale + cy).toFloat()

                // v2.14: 주행·일반은 주요 건물만(majorOnly=true), 도보는 주변 건물까지 모두(majorOnly=false).
                val bmp = tileManager?.getTile(zoom, wrappedTx, ty, majorOnly)
                if (bmp != null && !bmp.isRecycled) {
                    tileDestRect.set(
                        screenX.toInt(), screenY.toInt(),
                        (screenX + tileSizeOnScreen).toInt() + 1, (screenY + tileSizeOnScreen).toInt() + 1
                    )
                    // v0.76 (WALK-BUILDING-OUTLINE-01): 도보 건물 윤곽선 타일은 얇고 연하게 — 경로·화살표가 먼저 보이게
                    canvas.drawBitmap(bmp, null, tileDestRect, if (!majorOnly) walkTilePaint else tilePaint)
                }
            }
        }
    }

    /**
     * v2.20 → v2.21: 이번 프레임에 교차로 자동 줌인을 유지할지 갱신한다.
     * 주요 교차로(좌·우회전·유턴·분기·램프·회전교차로)가 250m 안으로 들어오면 확대하고,
     * 교차로를 지나 직진 구간으로 돌아오면(또는 280m 밖으로 멀어지면) 원래 배율로 되돌린다.
     */
    private fun updateAutoZoom(): Boolean {
        val hasGuidance = state.waypoints.isNotEmpty() && state.instruction.isNotBlank()
        autoZoomed = HudRenderPolicy.shouldAutoZoom(
            maneuver = activeManeuver(),
            distM = effectiveStepDistance(),
            currentlyZoomed = autoZoomed,
            hasGuidance = hasGuidance
        )
        return autoZoomed
    }

    /**
     * @param clipRadiusM 0 보다 크면 이 반경(m) 안의 경로 점만 잇는다 — 교차로 집중 모드에서
     *        교차로 주변 진입·진출 구간만 남기고 먼 경로선을 지운다(중심은 [state] 의 교차로 좌표).
     */
    private fun drawRouteOnTiles(
        canvas: Canvas, cx: Float, cy: Float,
        gpxX: Double, gpxY: Double, n: Double,
        routeHud: Boolean = false,
        scale: Float = 1f,
        clipRadiusM: Double = 0.0
    ) {
        val wps = state.waypoints
        if (wps.size < 2) return
        // v3.8: 도보 구간(점선)과 승차·차량 구간(굵은 실선)을 나눠 그린다.
        val walkMask = RouteStylePolicy.walkingSegmentsFor(state.walkRanges, wps.size, state.travelMode)
        val hasWalk = walkMask.any { it }
        val xs = FloatArray(wps.size)
        val ys = FloatArray(wps.size)
        val inside = BooleanArray(wps.size) { true }
        for (i in wps.indices) {
            val wp = wps[i]
            if (clipRadiusM > 0.0) {
                val d = HudRenderPolicy.distanceM(state.turnLat, state.turnLng, wp.latitude, wp.longitude)
                if (d > clipRadiusM) {
                    // 반경 밖 — 선을 끊고 다음 안쪽 구간을 새로 시작한다(먼 경로선이 화면을 가로지르지 않게).
                    inside[i] = false
                    continue
                }
            }
            val wpFracX = (wp.longitude + 180.0) / 360.0 * n
            val wpLatRad = Math.toRadians(wp.latitude)
            val wpFracY = (1.0 - ln(tan(wpLatRad) + 1.0 / cos(wpLatRad)) / Math.PI) / 2.0 * n
            xs[i] = ((wpFracX * TILE_SIZE - gpxX) * scale + cx).toFloat()
            ys[i] = ((wpFracY * TILE_SIZE - gpxY) * scale + cy).toFloat()
        }
        if (!hasWalk) {
            val path = ringPath()
            var first = true
            for (i in wps.indices) {
                if (!inside[i]) { first = true; continue }
                if (first) { path.moveTo(xs[i], ys[i]); first = false } else { path.lineTo(xs[i], ys[i]) }
            }
            // v6.0 2단계: GPS 신뢰도가 낮으면 경로선을 가늘고 흐리게 + 점선으로 그린다(openpilot 신뢰도 렌더링)
            applyGpsConfidenceStyle(routeHudPaint, routePaint)
            if (routeHud) {
                canvas.drawPath(path, routeHudGlowPaint)
                canvas.drawPath(path, routeHudPaint)
            } else {
                canvas.drawPath(path, routeGlowPaint)
                canvas.drawPath(path, routePaint)
            }
            return
        }
        val solid = ringPath()
        val walk = ringPath()
        var solidFirst = true
        var walkFirst = true
        for (i in 0 until wps.size - 1) {
            if (!inside[i] || !inside[i + 1]) { solidFirst = true; walkFirst = true; continue }
            val walking = walkMask.getOrElse(i) { false }
            if (walking) {
                solidFirst = true
                if (walkFirst) { walk.moveTo(xs[i], ys[i]); walkFirst = false }
                walk.lineTo(xs[i + 1], ys[i + 1])
            } else {
                walkFirst = true
                if (solidFirst) { solid.moveTo(xs[i], ys[i]); solidFirst = false }
                solid.lineTo(xs[i + 1], ys[i + 1])
            }
        }
        applyGpsConfidenceStyle(routeHudPaint, routePaint)
        if (routeHud) {
            canvas.drawPath(solid, routeHudGlowPaint)
            canvas.drawPath(solid, routeHudPaint)
            canvas.drawPath(walk, routeHudWalkPaint)
        } else {
            canvas.drawPath(solid, routeGlowPaint)
            canvas.drawPath(solid, routePaint)
            canvas.drawPath(walk, routeWalkPaint)
        }
    }

    /**
     * v2.27: 자차 화살표 회전각 — **내비 안내 방향과 일치**.
     * 방위는 폰이 보내 준 **맵 매칭 방위(경로 접선)** 를 그대로 쓰고, 다음 안내의 방향 표기(left/right)로만 꺾는다.
     * 그래야 heading-up 지도에서 직진 중에는 화살표가 경로선 위 정면(0°)을 가리키고,
     * 회전 구간에서는 안내 아이콘(좌·우회전)과 같은 쪽으로 꺾인다.
     */
    private fun playerArrowAngleDeg(): Float {
        // v0.76 (MYCAR-ARROW-HEADING-01): 경로 접선(길안내 진행 방향)을 우선 쓰고, 정차·저속 중에는 직전 방향을 유지한다.
        // v0.85 (IC-EXIT-ARROW-FLIP-FIX-01): 직전 방향과 이어지는 구간만 골라 IC 램프 병렬·귀로 구간의 180° 반전을 막는다.
        val tangent = com.rokid.hud.shared.guide.MyCarArrowPolicy.routeTangentHeadingDeg(
            state.waypoints, state.latitude, state.longitude, playerHeadingHoldDeg
        )
        val travel = com.rokid.hud.shared.guide.MyCarArrowPolicy.travelHeadingDeg(
            tangent, displayBearingDeg.toDouble(), state.speed, playerHeadingHoldDeg
        )
        playerHeadingHoldDeg = travel
        val turnKnown = state.turnLat != 0.0 || state.turnLng != 0.0
        val exit = if (turnKnown) {
            HudRenderPolicy.turnExitHeadingDeg(state.waypoints, state.turnLat, state.turnLng)
        } else null
        return HudRenderPolicy.playerArrowAngleDeg(
            mapBearingDeg = mapRotationDeg.toDouble(),
            travelHeadingDeg = travel,
            turnExitHeadingDeg = exit,
            distToTurnM = effectiveStepDistance(),
            focused = focusActive,
            maneuver = activeManeuver()
        ).toFloat()
    }

    /**
     * v2.26: 자차 화살표 — [angleDeg] 만큼 돌려 그린다(0=위, 음수=왼쪽, 양수=오른쪽).
     * 진행 방향·좌우회전에 맞춰 화살촉이 실제로 가야 할 쪽을 가리킨다.
     */
    private fun drawPlayerArrow(canvas: Canvas, cx: Float, cy: Float, angleDeg: Float = 0f) {
        canvas.save()
        if (angleDeg != 0f) canvas.rotate(angleDeg, cx, cy)
        val arrowPath = ringPath().apply {
            moveTo(cx, cy - 16f)
            lineTo(cx - 10f, cy + 12f)
            lineTo(cx, cy + 5f)
            lineTo(cx + 10f, cy + 12f)
            close()
        }
        canvas.drawPath(arrowPath, arrowPaint)
        canvas.drawPath(arrowPath, arrowOutlinePaint)
        canvas.restore()
    }

    // ── Compass ───────────────────────────────────────────────────────────

    private fun drawCompass(canvas: Canvas, cx: Float, cy: Float, radius: Float) {
        canvas.drawCircle(cx, cy, radius, compassPaint)
        canvas.save()
        canvas.rotate(-mapRotationDeg, cx, cy)
        val nPaint = Paint(textPaint).apply { textSize = 14f; textAlign = Paint.Align.CENTER; color = hudGreen }
        canvas.drawText("N", cx, cy - radius + 14f, nPaint)
        canvas.drawLine(cx, cy, cx, cy - radius + 4f, dotPaint)
        canvas.restore()
        val degPaint = Paint(smallTextPaint).apply { textSize = 11f; textAlign = Paint.Align.CENTER }
        canvas.drawText("${displayBearingDeg.toInt()}°", cx, cy + radius + 14f, degPaint)
    }

    // ── Directions ────────────────────────────────────────────────────────

    private fun effectiveStepDistance(): Double {
        return if (state.distToNextStep >= 0) state.distToNextStep else state.stepDistance
    }

    /**
     * @param showWarningLine v2.25: 경고 한 줄을 이 지시 영역에 함께 그릴지. 전체화면은 경고를
     *        하단 밴드([drawWarningBand])에 따로 띄우므로 false 로 넘긴다(같은 경고가 두 번 나오지 않게).
     */
    private fun drawDirections(
        canvas: Canvas, left: Float, top: Float, maxWidth: Float,
        compact: Boolean = false, showWarningLine: Boolean = true,
        rightReserve: Float = 0f
    ): Float {
        // v2.28: 상단 속도 영역(원형 제한속도 표지+현재 속도)이 차지하는 오른쪽 폭을 빼고 글자를 쓴다.
        val availW = (maxWidth - rightReserve).coerceAtLeast(80f)
        val instruction = activeInstruction()
        if (instruction.isBlank()) {
            val p = Paint(textPaint).apply { textSize = 18f; color = hudBrightGreen }
            canvas.drawText(truncateText(BRAND_TITLE, p, availW), left, top + 20f, p)
            val wait = Paint(smallTextPaint).apply { textSize = 13f }
            canvas.drawText("내비게이션 대기 중...", left, top + 38f, wait)
            if (state.btConnected) {
                val hint = Paint(smallTextPaint).apply { textSize = 13f; color = hudGreen }
                canvas.drawText("탭 하여 음성으로 목적지 말하기", left, top + 54f, hint)
            }
            return 46f
        }

        val isArrived = isArrivedScreen()

        if (isArrived) {
            val arrivedPaint = ringPaint().apply {
                color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 24f
                textAlign = Paint.Align.CENTER
            }
            val checkPaint = ringPaint().apply {
                color = hudGreen; typeface = Typeface.MONOSPACE; textSize = 28f
                textAlign = Paint.Align.CENTER
            }
            val cx = left + maxWidth / 2
            canvas.drawText("\u2713", cx, top + 24f, checkPaint)
            canvas.drawText("목적지에 도착했습니다!", cx, top + 52f, arrivedPaint)
            // v0.69 (8): 도착지 상세 명칭(건물명·관공서명·주차장명 + 행정동)
            if (state.destDetail.isNotBlank()) {
                val detailPaint = ringPaint().apply {
                    color = hudBrightGreen; typeface = Typeface.MONOSPACE; textSize = 13f
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(truncateText(state.destDetail, detailPaint, maxWidth), cx, top + 72f, detailPaint)
                return 76f
            }
            return 56f
        }

        val arrowSize = 24f
        drawManeuverArrow(canvas, left + arrowSize / 2f, top + 13f, arrowSize, activeManeuver())

        val dist = formatDistance(effectiveStepDistance())
        val instrPaint = Paint(textPaint).apply { textSize = 20f }
        val distPaint = Paint(textPaint).apply { textSize = 18f; textAlign = Paint.Align.RIGHT }
        val textLeft = left + arrowSize + 6f
        val statusText = transitStatusLine(includeStopInfo = compact)
        // v2.27 → v0.69 (6): 고속도로는 고속도로명, 일반도로는 시·도 군·구·동 배지
        val highwayBadge = HudRenderPolicy.locationBadgeText(state.locationLabel, state.roadClass, state.roadName, state.highwayGuide)
        val structureBadge = HudRenderPolicy.tripleStructureLabel(state.structureKind, state.structureName)
        val stopLine = if (compact) "" else state.transitStopInfo
        val landmarkName = if (isWalking()) state.nextLandmark.ifBlank { state.landmark } else state.landmark
        val landmarkLine = landmarkName.takeIf { it.isNotBlank() }?.let { "$it 앞" } ?: ""
        val hasStatus = statusText.isNotBlank()
        val hasStop = stopLine.isNotBlank()
        val hasLandmark = landmarkLine.isNotBlank()
        val instrTrunc = truncateText(instruction, instrPaint, (left + availW) - textLeft - 72f)
        canvas.drawText(instrTrunc, textLeft, top + 18f, instrPaint)
        canvas.drawText(dist, left + availW, top + 18f, distPaint)

        var y = top + 36f
        // v2.28: 배지 줄 — `고속도로` · `지하차도 진입/우측 옆길` · `고속도로 진입`. 일반도로에서는 그리지 않는다.
        val badges = ArrayList<String>(3)
        if (highwayBadge.isNotBlank()) badges.add(highwayBadge)
        if (structureBadge.isNotBlank()) badges.add(structureBadge)
        HudRenderPolicy.underpassBadgeText(state.underpass, state.underpassName).let {
            if (it.isNotBlank()) badges.add(it)
        }
        HudRenderPolicy.highwayEntryBadgeText(state.highwayEntry).let {
            // v5.3: 고속도로·IC/JC 안내가 있으면 그 배지가 같은 자리를 쓴다(중복 배지 금지)
            if (it.isNotBlank() && state.highwayGuide.isBlank()) badges.add(it)
        }
        // v5.3: 고속도로·IC/JC 진입·진출 안내 배지(`경인고속도로 진입` · `신월IC 출구`)
        HudRenderPolicy.highwayGuideBadge(state.highwayGuide, state.highwayGuideKind).let {
            if (it.isNotBlank()) badges.add(it)
        }
        if (badges.isNotEmpty() && !compact) {
            var bx = left
            for (badge in badges) {
                val bw = HudRenderPolicy.roadBadgeWidthPx(badge)
                // 오른쪽 속도 영역을 밟지 않게 남은 폭 안에서만 그린다.
                if (bx + bw > left + availW) break
                drawRoadClassBadge(canvas, bx, top + 26f, badge)
                bx += bw + 4f
            }
            y = top + 26f + ROAD_BADGE_HEIGHT + 6f
        }
        var compactLaneRight = left
        // v2.13: 미니 하단 띠는 두 줄뿐이라 차선 박스를 둘째 줄 왼쪽에 두고 상태 글자는 그 오른쪽에 쓴다.
        if (compact) {
            val laneLabel = laneBoxLabel()
            if (laneLabel.isNotBlank()) {
                compactLaneRight = drawLaneBox(canvas, left, top + LANE_BOX_COMPACT_TOP, maxWidth, laneLabel) + 6f
            }
        }
        val compactBadge = if (compact) badges.joinToString(" · ") else ""
        if (hasStatus || compactBadge.isNotBlank()) {
            val statusPaint = ringPaint().apply {
                color = hudBrightGreen; typeface = Typeface.MONOSPACE; textSize = 13f
            }
            val statusMaxW = left + maxWidth - compactLaneRight
            val line = when {
                compactBadge.isNotBlank() && hasStatus -> "$statusText · $compactBadge"
                compactBadge.isNotBlank() -> compactBadge
                else -> statusText
            }
            canvas.drawText(truncateText(line, statusPaint, statusMaxW), compactLaneRight, y, statusPaint)
            y += 16f
        }
        if (hasStop) {
            val stopPaint = ringPaint().apply {
                color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 14f
            }
            canvas.drawText(truncateText(stopLine, stopPaint, maxWidth), left, y, stopPaint)
            y += 16f
        }
        // v2.25: 경고 한 줄(어린이보호구역·단속카메라·구간단속·과속) — 전체화면은 하단 밴드가 담당한다.
        if (showWarningLine) {
            val warnText = warningBanner()?.text
            if (!warnText.isNullOrBlank()) {
                val camPaint = ringPaint().apply {
                    color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 14f
                }
                canvas.drawText(truncateText(warnText, camPaint, maxWidth), left, y, camPaint)
                y += 16f
            }
        }
        if (hasLandmark) {
            // 회전 지점 대표 상점/건물 — 작은 원 표시 + 이름
            val dot = ringPaint().apply { color = hudBrightGreen; style = Paint.Style.FILL }
            canvas.drawCircle(left + 4f, y - 5f, 3f, dot)
            val lmPaint = ringPaint().apply {
                color = hudBrightGreen; typeface = Typeface.MONOSPACE; textSize = 14f
            }
            canvas.drawText(truncateText(landmarkLine, lmPaint, maxWidth - 12f), left + 12f, y, lmPaint)
            y += 16f
        }
        // v2.13: 직진·일반 도로의 차선 막대는 없애고, 교차로·분기에서만 작은 차선 박스 하나를 띄운다.
        if (!compact) {
            val laneLabel = laneBoxLabel()
            if (laneLabel.isNotBlank()) {
                drawLaneBox(canvas, left, y, maxWidth, laneLabel)
                y += LANE_BOX_HEIGHT + 4f
            }
        }
        if (y == top + 36f) {
            canvas.drawLine(left, top + 34f, left + maxWidth, top + 34f, separatorPaint)
            return 44f
        }
        return y - top + 4f
    }

    // ── 교차로 차선 박스 (v2.13) ─────────────────────────────────────────
    //
    // 사용자 요청(2026-12-17): "도로를 차선 디테일하게 나누지말고 안내만작은박스로 몇차선인지
    // 교차로에서만 만들어줘" — 차선을 1칸씩 늘어놓던 막대(drawLaneBar)는 없애고, 회전·분기
    // 안내가 300m 안으로 들어왔을 때만 진입 가능한 차선을 작은 테두리 상자 하나로 알려 준다.

    /** 주요 교차로로 보는 방향 토막 — 어느 제공자(OSRM·TMAP·네이버·구글) 키든 같은 규칙으로 읽는다. */
    /**
     * 주요 교차로·회전·분기 판단: 좌/우회전, 급회전(sharp), 유턴, 분기점(fork)·램프, 회전교차로만 true.
     * 판정 규칙은 [HudRenderPolicy.isIntersectionTurn] 하나로 모아 단위 테스트한다(v2.20).
     */
    private fun isIntersectionTurn(maneuver: String): Boolean =
        HudRenderPolicy.isIntersectionTurn(maneuver)

    /**
     * 차선 박스 문구 — 진입 가능(valid)한 차선 번호만 짧게. 예: "1차선", "1·2차선", "3·4차선".
     * 모든 차선이 진입 가능하면 방향 쪽 한 차선만 알려 주고, 진입 차선이 0건이면 빈 문자열(상자를 그리지 않는다).
     */
    private fun intersectionLaneLabel(lanes: List<LaneInfo>, maneuver: String): String {
        if (lanes.isEmpty()) return ""
        val valid = lanes.mapIndexedNotNull { i, lane -> if (lane.valid) i + 1 else null }
        if (valid.isEmpty()) return ""
        if (valid.size < lanes.size) return "${valid.joinToString("·")}차선"
        val m = maneuver.lowercase()
        return when {
            m.contains("right") -> "${lanes.size}차선"
            m.contains("left") || m.contains("uturn") || m.contains("u-turn") ||
                m.contains("roundabout") || m.contains("fork") -> "1차선"
            // 합류(merge) 등은 모든 차선이 진입 가능해 알려 줄 차선이 따로 없다.
            else -> if (lanes.size == 1) "1차선" else ""
        }
    }

    /** 지금 띄울 차선 박스 문구 — 교차로·분기이고 회전 지점이 300m 안(거리 미확정 포함)일 때만. */
    private fun laneBoxLabel(): String {
        // v2.14: 차량 내비는 차선 문구 상자 대신 화면 하단의 화살표 박스만 띄운다(차선 텍스트 없음).
        //       도보·대중교통 화면은 기존 동작을 그대로 둔다.
        if (isDriving()) return ""
        if (!isIntersectionTurn(state.maneuver)) return ""
        val dist = effectiveStepDistance()
        if (dist >= 0 && dist > LANE_BOX_RANGE_M) return ""
        return intersectionLaneLabel(state.lanes, state.maneuver)
    }

    /** 차선 문구를 담을 상자 폭(글자 폭 + 좌우 여백). */
    private fun laneBoxWidth(label: String): Float {
        val paint = ringPaint().apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 12f
        }
        return laneBoxWidth(label, paint)
    }

    private fun laneBoxWidth(label: String, paint: Paint): Float = paint.measureText(label) + LANE_BOX_PAD_X * 2

    /**
     * 작은 테두리 상자 하나에 차선 문구를 그린다(안경 단색 녹색).
     * 반환값은 상자의 오른쪽 x — 옆에 다른 글자를 이어 쓸 때 쓴다.
     */
    /**
     * v2.27: 고속도로 배지 — `고속도로`(도로명이 있으면 `고속도로 경부`) 테두리 상자.
     * 일반도로에서는 호출하지 않는다. 상자는 상단 안내 띠(30% 위) 안에 들어온다.
     */
    private fun drawRoadClassBadge(canvas: Canvas, left: Float, top: Float, text: String) {
        val textW = roadBadgeTextPaint.measureText(text)
        val w = textW + ROAD_BADGE_PAD_X * 2
        val rect = RectF(left, top, left + w, top + ROAD_BADGE_HEIGHT)
        canvas.drawRoundRect(rect, 4f, 4f, roadBadgePaint)
        canvas.drawText(text, left + ROAD_BADGE_PAD_X, top + ROAD_BADGE_HEIGHT - 4f, roadBadgeTextPaint)
    }

    private fun drawLaneBox(
        canvas: Canvas,
        left: Float,
        top: Float,
        maxWidth: Float,
        label: String
    ): Float {
        val text = ringPaint().apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 12f
        }
        val box = ringPaint().apply {
            color = hudBrightGreen; style = Paint.Style.STROKE; strokeWidth = LANE_BOX_STROKE
        }
        val boxW = minOf(laneBoxWidth(label, text), maxWidth)
        val boxRight = left + boxW
        canvas.drawRoundRect(
            left + LANE_BOX_STROKE, top + LANE_BOX_STROKE,
            boxRight - LANE_BOX_STROKE, top + LANE_BOX_HEIGHT - LANE_BOX_STROKE,
            LANE_BOX_RADIUS, LANE_BOX_RADIUS, box
        )
        // 글자를 상자 세로 가운데에 맞춘다(모노스페이스 12f 기준 대략 상자의 0.36 지점이 기준선).
        val baseline = top + LANE_BOX_HEIGHT / 2f + 12f * 0.36f
        canvas.drawText(label, left + LANE_BOX_PAD_X, baseline, text)
        return boxRight
    }

    private fun isWalking(): Boolean = state.travelMode.equals("walking", true)

    /** v3.8: 지금 화면이 도보 구간인가 — travelMode 가 walking 이거나 구간 아이콘(icM)이 도보일 때.
     *  v0.89 (#11): 자전거도 도보식 단순 방향 정책(WalkSimpleTurnPolicy)을 쓴다. */
    private fun isWalkingHud(): Boolean =
        isWalking() || HudRenderPolicy.tripleMapWalking(state.travelMode, state.iconMode) ||
            HudRenderPolicy.tripleMapBicycle(state.travelMode, state.iconMode)

    // v2.25: 카메라·구간단속 문구는 [HudRenderPolicy.warningBanner] 한 곳에서 만든다(하단 경고 밴드).

    /** 대중교통 안내 아래에 표시할 출발·도착 시각 + 실시간 도착 정보 한 줄. */
    private fun transitStatusLine(includeStopInfo: Boolean = false, extra: String = ""): String {
        val parts = mutableListOf<String>()
        // v5.3: 대중교통 승차 안내(`🚏 시청앞 정류장 · 72번 버스 탑승`)가 있으면 맨 앞에
        if (state.transitBoardText.isNotBlank()) parts.add(state.transitBoardText)
        if (includeStopInfo && state.transitStopInfo.isNotBlank()) parts.add(state.transitStopInfo)
        // v0.81 (CAM-ICON-VISIBLE-BANNER-01): 상태줄의 `카메라 N m` 글자 삭제 — 하단 우측 카메라 그림 칩이 대신한다
        if (state.departTime.isNotBlank() || state.arriveTime.isNotBlank()) {
            parts.add("${state.departTime} → ${state.arriveTime}".trim(' ', '→'))
        }
        if (state.realtime.isNotBlank()) parts.add(state.realtime)
        if (extra.isNotBlank()) parts.add(extra)
        return parts.joinToString(" · ")
    }

    // ── Notifications / upcoming steps area ──────────────────────────────

    private fun drawInfoArea(canvas: Canvas, left: Float, top: Float, maxWidth: Float, maxHeight: Float) {
        if (!state.streamNotifications && state.showUpcomingSteps && state.allSteps.isNotEmpty()) {
            drawUpcomingSteps(canvas, left, top, maxWidth, maxHeight)
        } else if (state.streamNotifications) {
            drawNotifications(canvas, left, top, maxWidth, maxHeight)
        }
        // If streamNotifications is off and showUpcomingSteps is off, draw nothing
    }

    private fun drawNotifications(canvas: Canvas, left: Float, top: Float, maxWidth: Float, maxHeight: Float) {
        if (state.notifications.isEmpty()) return
        var y = top + 6f
        val lineHeight = 30f
        for (notif in state.notifications) {
            if (y + lineHeight > top + maxHeight) break
            val title = notif.title ?: "알림"
            val body = notif.text ?: ""
            canvas.drawText(truncateText(title, notifTitlePaint, maxWidth - 10f), left + 2f, y + 14f, notifTitlePaint)
            if (body.isNotBlank()) {
                canvas.drawText(truncateText(body, notifBodyPaint, maxWidth - 10f), left + 2f, y + 28f, notifBodyPaint)
            }
            y += lineHeight
            canvas.drawLine(left, y, left + maxWidth, y, separatorPaint)
            y += 4f
        }
    }

    private fun drawUpcomingSteps(canvas: Canvas, left: Float, top: Float, maxWidth: Float, maxHeight: Float) {
        // Show steps after the current one (current step is already in the directions bar)
        val startIdx = state.currentStepIndex + 1
        if (startIdx >= state.allSteps.size) return

        val stepPaint = ringPaint().apply {
            color = hudDimGreen; typeface = Typeface.MONOSPACE; textSize = 14f
        }
        val distPaint = ringPaint().apply {
            color = hudGreen; typeface = Typeface.MONOSPACE; textSize = 13f; textAlign = Paint.Align.RIGHT
        }

        var y = top + 6f
        val lineHeight = 24f
        for (i in startIdx until state.allSteps.size) {
            if (y + lineHeight > top + maxHeight) break
            val step = state.allSteps[i]
            val dist = formatDistance(step.distance)
            drawManeuverArrow(canvas, left + 8f, y + 8f, 14f, step.maneuver, hudDimGreen)
            val instr = truncateText(step.instruction, stepPaint, maxWidth - 78f)
            canvas.drawText(instr, left + 18f, y + 14f, stepPaint)
            canvas.drawText(dist, left + maxWidth - 2f, y + 14f, distPaint)
            y += lineHeight
            canvas.drawLine(left, y, left + maxWidth, y, separatorPaint)
            y += 3f
        }
    }

    // ── Status bar (BT + WiFi) ────────────────────────────────────────────

    /** 안경 상태줄 GPS 표시 문구. 실내·음영이거나 위치가 없으면 수신불량. */
    private fun gpsStatusLabel(): String {
        // v0.78 (TUNNEL-DR-01): 터널 안 GPS 끊김 → 마지막 속도로 진행을 추정 중이면 정직하게 `GPS 끊김 · 추정`
        if (state.gpsEstimate) return com.rokid.hud.shared.guide.TunnelDeadReckoningPolicy.STATUS_ESTIMATE
        val stale = state.lastStateAtMs > 0 &&
            System.currentTimeMillis() - state.lastStateAtMs > 15_000L
        if (stale) return GPS_BAD
        return when (state.gpsQuality) {
            "poor", "none" -> GPS_BAD
            "good" -> GPS_OK
            // v6.4.1: 출발 전 GPS fix 없이 1회 허용한 기지국·Wi-Fi 초기 위치
            "network" -> GPS_NET
            else -> when {
                state.latitude == 0.0 && state.longitude == 0.0 -> GPS_BAD
                state.accuracy > 200f -> GPS_BAD
                else -> GPS_OK
            }
        }
    }

    private fun drawStatusBar(canvas: Canvas, w: Float) {
        // v3.0: 하단 3분할에서는 상단 2/3 를 비우기 위해 상태줄을 맨 아래 1줄(9px)로 내린다.
        if (usesTripleLayout()) {
            drawTripleStatusLine(canvas, w)
            // v6.2: 안경 배터리 잔량을 상단 우측 16px 로 승격 — 내비 안내 중에도 잘 보이게 한다.
            drawTopRightBattery(canvas, w)
            return
        }
        val p = ringPaint().apply {
            typeface = Typeface.MONOSPACE; textSize = 11f; textAlign = Paint.Align.LEFT
        }
        val y = STATUS_BAR_Y
        var x = 8f

        p.color = if (state.btConnected) hudGreen else hudDimGreen
        val btLabel = if (state.btConnected) "BT:연결" else "BT:--"
        canvas.drawText(btLabel, x, y, p)
        x += p.measureText(btLabel) + 10f

        p.color = if (state.wifiConnected) hudGreen else hudDimGreen
        val wifiLabel = if (state.wifiConnected) "WiFi:연결" else "WiFi:--"
        canvas.drawText(wifiLabel, x, y, p)
        x += p.measureText(wifiLabel) + 10f

        // v5.2 (#9): 안경 배터리 잔량 — 미수신이면 `--%` 로 안전 표시
        p.color = if (state.batteryLevel in 0..100) hudGreen else hudDimGreen
        val batLabel = if (state.batteryLevel in 0..100) "${state.batteryLevel}%" else "--%"
        drawBatteryGlyph(canvas, x, y, p.color, state.batteryLevel)
        x += 13f
        canvas.drawText(batLabel, x, y, p)
        x += p.measureText(batLabel) + 10f

        // v0.77 (BATTERY-VISIBILITY-01): 폰 배터리도 3분할 외 모든 레이아웃 상태줄에 밝게 표시(미수신이면 `폰 --%`)
        val phoneStaleNow = HudRenderPolicy.phoneBatteryStale(
            state.phoneBatteryPct, state.phoneBatteryUpdatedAtMs, System.currentTimeMillis()
        )
        p.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        p.color = if (phoneStaleNow) hudGreen else hudBrightGreen
        val phoneLabel = HudRenderPolicy.phoneBatteryLabel(state.phoneBatteryPct, phoneStaleNow)
        canvas.drawText(phoneLabel, x, y, p)
        x += p.measureText(phoneLabel) + 10f
        p.typeface = Typeface.MONOSPACE

        // GPS 수신 상태: 실내에서 위치를 못 잡으면 상태줄에 "GPS:수신불량"을 켜서 보여 준다.
        // (좌표가 남아 있으면 지도는 마지막/네트워크 위치를 그대로 보여 준다)
        val gpsLabel = gpsStatusLabel()
        p.color = if (gpsLabel == GPS_BAD) hudBrightGreen else hudDimGreen
        canvas.drawText(gpsLabel, x, y, p)
        x += p.measureText(gpsLabel) + 10f

        // Speed display (always show when enabled)
        // v2.28: 전체화면에서는 오른쪽 **원형 제한속도 표지 + 현재 속도** 영역이 대신한다.
        if (state.showSpeed && !showsSpeedPanel()) {
            val speedVal: Int
            val speedUnit: String
            if (state.useImperial) {
                speedVal = (state.speed * 2.23694f).toInt() // m/s to mph
                speedUnit = "mph"
            } else {
                speedVal = (state.speed * 3.6f).toInt() // m/s to km/h
                speedUnit = "km/h"
            }

            // Over speed limit (badge also blinks separately on the HUD)
            val overLimit = isOverspeed()

            p.color = if (overLimit) hudBrightGreen else hudGreen
            val speedPrefix = if (overLimit) "! " else ""
            val speedLabel = "$speedPrefix$speedVal $speedUnit"
            canvas.drawText(speedLabel, x, y, p)
            x += p.measureText(speedLabel) + 10f

            // Speed limit if available and enabled
            if (state.showSpeedLimit && state.speedLimitKmh > 0) {
                val limitVal = if (state.useImperial) {
                    (state.speedLimitKmh / 1.60934).toInt()
                } else state.speedLimitKmh
                val limitUnit = if (state.useImperial) "mph" else "km/h"
                // v2.27: 고속도로 구간 제한속도는 밝게(단속 기준 확정) 표시한다
                p.color = if (HudRenderPolicy.isHighwayRoad(state.roadClass)) hudBrightGreen else hudDimGreen
                val limitLabel = "제한:$limitVal$limitUnit"
                canvas.drawText(limitLabel, x, y, p)
            }
        }
    }

    // ── Mode indicator ────────────────────────────────────────────────────

    private fun drawModeIndicator(canvas: Canvas, w: Float) {
        val triple = usesTripleLayout()
        val label = if (isSafeDrivingMode()) "[ 안전 ]" else when (state.layoutMode) {
            MapLayoutMode.FULL_SCREEN -> "[ 전체 ]"
            MapLayoutMode.SMALL_CORNER -> "[ 코너 ]"
            MapLayoutMode.SUMMARY -> "[ 요약 ]"
            MapLayoutMode.MINI_BOTTOM -> "[ 스트립 ]"
            MapLayoutMode.MINI_SPLIT -> "[ 스플릿 ]"
            MapLayoutMode.BOTTOM_TRIPLE -> "[ 3분할 ]"
        }
        val p = Paint(smallTextPaint).apply {
            textSize = if (triple) 9f else 11f; textAlign = Paint.Align.RIGHT
        }
        // v3.0: 하단 3분할에서는 모드 표시도 맨 아래 상태줄 오른쪽에 붙인다.
        val y = if (triple) height - 4f else STATUS_BAR_Y
        canvas.drawText(label, if (triple) w - 6f else w - 8f, y, p)
    }

    // ── Helpers ────────────────────────────────────────────────────────────

    private fun truncateText(text: String, paint: Paint, maxW: Float): String {
        if (paint.measureText(text) <= maxW) return text
        var end = text.length
        while (end > 0 && paint.measureText(text, 0, end) + paint.measureText("...") > maxW) end--
        // v6.0 L5-07: 이모지(서로게이트 쌍) 중간에서 잘리지 않게 한다
        if (end > 0 && Character.isHighSurrogate(text[end - 1])) end--
        return text.substring(0, end) + "..."
    }

    /**
     * v0.74 (CENTERFIT-01): **말줄임 대신 글자 크기 자동 축소** — [text] 가 [maxW] 안에 들어오도록
     * [paint].textSize 를 [minScale] 배까지 줄이고, 그래도 넘칠 때만 마지막에 말줄임한다.
     * 하단 3분할 가운데(32% · 154px@480, 102px@320)의 거리·회전 문구·경유 지점이 잘리지 않게 쓴다.
     */
    private fun fitTextToWidth(text: String, paint: Paint, maxW: Float, minScale: Float = 0.60f): String {
        if (text.isEmpty() || maxW <= 0f) return text
        val baseSize = paint.textSize
        val need = paint.measureText(text)
        if (need <= maxW) return text
        paint.textSize = HudRenderPolicy.fitTextSize(baseSize, need, maxW, minScale)
        if (paint.measureText(text) <= maxW + 0.25f) return text
        return truncateText(text, paint, maxW)
    }

    private fun formatDistance(meters: Double): String {
        // v6.2 A1: 비정상적으로 큰 거리(예: (0,0)→서울 14,000km)·NaN 은 `--`
        if (!meters.isFinite() || meters > 2_000_000) return "--"
        if (meters < 1) return ""
        return if (state.useImperial) {
            val feet = meters * 3.28084
            val miles = meters / 1609.344
            when {
                miles >= 0.1 -> String.format(java.util.Locale.US, "%.1f mi", miles)
                else -> String.format(java.util.Locale.US, "%.0f ft", feet)
            }
        } else {
            when {
                meters >= 1000 -> String.format(java.util.Locale.US, "%.1f km", meters / 1000)
                // 도보는 1m 단위 그대로, 차량·대중교통은 20m 이상부터 10m 단위로 반올림해 흔들림을 줄인다.
                isWalking() || meters < 20 -> String.format(java.util.Locale.US, "%.0f m", meters)
                else -> String.format(java.util.Locale.US, "%.0f m", (meters / 10.0).roundToInt() * 10.0)
            }
        }
    }

    /** 안내 방향 키: straight | slight_left | slight_right | left | right | sharp_left | sharp_right | uturn | roundabout | depart | arrive */
    private fun maneuverKey(maneuver: String): String {
        val m = maneuver.lowercase().replace('-', '_').replace(' ', '_')
        return when {
            m.isBlank() -> "straight"
            m.contains("arrive") -> "arrive"
            m.contains("depart") || m.contains("start") -> "depart"
            m.contains("uturn") || m.contains("u_turn") -> "uturn"
            m.contains("roundabout") || m.contains("rotary") -> "roundabout"
            m.contains("sharp_left") || m.contains("sharpleft") -> "sharp_left"
            m.contains("sharp_right") || m.contains("sharpright") -> "sharp_right"
            m.contains("slight_left") || m.contains("slightleft") -> "slight_left"
            m.contains("slight_right") || m.contains("slightright") -> "slight_right"
            m.contains("keep_left") || m.contains("keepleft") -> "slight_left"
            m.contains("keep_right") || m.contains("keepright") -> "slight_right"
            m.contains("left") -> "left"
            m.contains("right") -> "right"
            else -> "straight"
        }
    }

    /**
     * 방향 화살표를 Canvas 벡터로 그린다(유니코드 글리프 깨짐 없이 안경에서 또렷하게).
     * cx, cy 는 화살표 상자의 중심, size 는 상자 한 변 길이.
     */
    private fun drawManeuverArrow(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        size: Float,
        maneuver: String,
        color: Int = hudBrightGreen,
        weight: Float = 1f,
        /** v0.69 (4·7): 고가·지하차도 상황에서 진한(굵은) 화살표로 그린다 */
        bold: Boolean = false
    ) {
        arrowShaftPaint.color = color
        arrowHeadPaint.color = color
        val effectiveWeight = if (bold) weight * 1.35f else weight
        arrowShaftPaint.strokeWidth = (size * 0.14f * effectiveWeight).coerceAtLeast(2f)
        val key = maneuverKey(maneuver)
        // v0.74 (ARROW-CURVE-01): 직진은 곧은 세로 화살표, 좌회전·우회전·대각선·급회전은 진행 줄기가
        //   각각 왼쪽·오른쪽으로 뚜렷하게 휘어진 곡선형 화살표로 그린다(CurvedTurnArrowPolicy 기하).
        val curvedKind = com.rokid.hud.shared.guide.CurvedTurnArrowPolicy.kindOf(key)
        // v1.01 (#6 `v1.01-BOLD-ROUNDED-TURN-ARROW-01`): 일반 교차로 회전은 로키드 카페 참고 사진처럼
        //   **굵고 균일한 단색 라운드 몸통 + 큼직한 쉐브론 화살촉**(drawBoldRoundedTurnArrow)으로 그린다.
        //   헷갈리는 지점(지하차도·IC 분기·연속 회전)은 TMAP형 중앙 확장 도식이 담당한다(역할 분리).
        when {
            key == "arrive" -> canvas.drawCircle(cx, cy, size * 0.26f, arrowHeadPaint)
            key == "roundabout" -> drawRoundaboutArrow(canvas, cx, cy, size)
            else -> drawBoldRoundedTurnArrow(
                canvas, cx, cy, size,
                com.rokid.hud.shared.guide.BoldRoundedArrowPolicy.directionFor(
                    when (key) {
                        "uturn" -> "uturn"
                        "slight_left" -> "slight_left"
                        "slight_right" -> "slight_right"
                        "sharp_left" -> "left"
                        "sharp_right" -> "right"
                        else -> curvedKind.name.lowercase()
                    }
                ),
                color = color, weight = effectiveWeight
            )
        }
    }

    /**
     * v1.01 (#6 `v1.01-BOLD-ROUNDED-TURN-ARROW-01`): **굵은 단색 라운드 방향 화살표** —
     * 로키드 카페 참고 사진(`200m` 우회전 `↱`)처럼 둥근 모서리로 꺾이는 굵고 균일한 솔리드 몸통 +
     * 큼직한 쉐브론 화살촉. 6방향(`straight`·`right`·`left`·`slight_right`·`slight_left`·`uturn`)을
     * [com.rokid.hud.shared.guide.BoldRoundedArrowPolicy] 기하 SSOT 로 그린다(비용 0원).
     * [cx],[cy] 중심, [size] 상자 한 변.
     */
    private fun drawBoldRoundedTurnArrow(
        canvas: Canvas, cx: Float, cy: Float, size: Float, direction: String,
        color: Int = hudBrightGreen, weight: Float = 1f
    ) {
        val g = com.rokid.hud.shared.guide.BoldRoundedArrowPolicy.geometry(direction)
        val stroke = (size * com.rokid.hud.shared.guide.BoldRoundedArrowPolicy.STROKE_FRACTION * weight).coerceAtLeast(2f)
        val shaft = ringPaint().apply {
            style = Paint.Style.STROKE
            this.color = color
            strokeWidth = stroke
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = ringPath().apply {
            moveTo(cx + g.startX * size, cy + g.startY * size)
            for (s in g.segs) {
                when (s) {
                    is com.rokid.hud.shared.guide.BoldRoundedArrowPolicy.Seg.L -> lineTo(cx + s.x * size, cy + s.y * size)
                    is com.rokid.hud.shared.guide.BoldRoundedArrowPolicy.Seg.Q -> quadTo(
                        cx + s.cx * size, cy + s.cy * size, cx + s.x * size, cy + s.y * size
                    )
                }
            }
        }
        canvas.drawPath(path, shaft)
        val head = ringPath().apply {
            moveTo(cx + g.tipX * size, cy + g.tipY * size)
            lineTo(cx + g.leftX * size, cy + g.leftY * size)
            lineTo(cx + g.notchX * size, cy + g.notchY * size)
            lineTo(cx + g.rightX * size, cy + g.rightY * size)
            close()
        }
        canvas.drawPath(head, ringPaint().apply { style = Paint.Style.FILL; this.color = color })
    }

    /**
     * v0.74 (ARROW-CURVE-01): 곡선형 회전 화살표 — [CurvedTurnArrowPolicy.shape] 의 3차 베지어 줄기와
     * 화살촉 삼각형을 [cx],[cy] 중심·[size] 크기 상자에 맞춰 그린다.
     * 좌회전은 왼쪽, 우회전은 오른쪽으로 휘어지고, 대각선(45°)·급회전(135°)은 휘어짐으로 구분한다.
     */
    private fun drawCurvedTurnArrow(
        canvas: Canvas, cx: Float, cy: Float, size: Float,
        kind: com.rokid.hud.shared.guide.CurvedTurnArrowPolicy.Kind
    ) {
        val s = com.rokid.hud.shared.guide.CurvedTurnArrowPolicy.shape(kind)
        arrowPath.reset()
        arrowPath.moveTo(cx + s.sx * size, cy + s.sy * size)
        arrowPath.cubicTo(
            cx + s.c1x * size, cy + s.c1y * size,
            cx + s.c2x * size, cy + s.c2y * size,
            cx + s.ex * size, cy + s.ey * size
        )
        canvas.drawPath(arrowPath, arrowShaftPaint)
        arrowPath.reset()
        arrowPath.moveTo(cx + s.tipX * size, cy + s.tipY * size)
        arrowPath.lineTo(cx + s.leftX * size, cy + s.leftY * size)
        arrowPath.lineTo(cx + s.rightX * size, cy + s.rightY * size)
        arrowPath.close()
        canvas.drawPath(arrowPath, arrowHeadPaint)
    }

    /** v6.0 2단계: GPS 품질이 poor/none 이면 경로선을 가늘게·반투명·점선으로 표시한다. */
    private fun applyGpsConfidenceStyle(hudPaint: Paint, normalPaint: Paint) {
        val q = state.gpsQuality.lowercase()
        val weak = q == "poor" || q == "none"
        val dash = if (weak) DashPathEffect(floatArrayOf(14f, 10f), 0f) else null
        hudPaint.strokeWidth = if (weak) 6f else 10f
        hudPaint.alpha = if (weak) 150 else 255
        hudPaint.pathEffect = dash
        normalPaint.strokeWidth = if (weak) 4.5f else 7f
        normalPaint.alpha = if (weak) 150 else 255
        normalPaint.pathEffect = dash
    }

    /** 직진/대각선 화살표 — angle 만큼 돌려서 쓴다(음수=왼쪽). */
    private fun drawStraightArrow(canvas: Canvas, cx: Float, cy: Float, size: Float, angle: Float) {
        canvas.save()
        canvas.rotate(angle, cx, cy)
        val topY = cy - size * 0.46f
        val botY = cy + size * 0.46f
        val headBase = topY + size * 0.30f
        canvas.drawLine(cx, botY, cx, headBase, arrowShaftPaint)
        arrowPath.reset()
        arrowPath.moveTo(cx, topY)
        arrowPath.lineTo(cx - size * 0.24f, headBase)
        arrowPath.lineTo(cx + size * 0.24f, headBase)
        arrowPath.close()
        canvas.drawPath(arrowPath, arrowHeadPaint)
        canvas.restore()
    }

    /** 좌/우회전 — 아래에서 올라와 옆으로 꺾이는 곡선 화살표. */
    private fun drawTurnArrow(canvas: Canvas, cx: Float, cy: Float, size: Float, left: Boolean) {
        val dir = if (left) -1f else 1f
        val startX = cx - dir * size * 0.26f
        val cornerY = cy - size * 0.24f
        arrowPath.reset()
        arrowPath.moveTo(startX, cy + size * 0.46f)
        arrowPath.lineTo(startX, cornerY + size * 0.10f)
        arrowPath.quadTo(startX, cornerY, startX + dir * size * 0.20f, cornerY)
        arrowPath.lineTo(cx + dir * size * 0.26f, cornerY)
        canvas.drawPath(arrowPath, arrowShaftPaint)

        val tipX = cx + dir * size * 0.46f
        arrowPath.reset()
        arrowPath.moveTo(tipX, cornerY)
        arrowPath.lineTo(tipX - dir * size * 0.22f, cornerY - size * 0.17f)
        arrowPath.lineTo(tipX - dir * size * 0.22f, cornerY + size * 0.17f)
        arrowPath.close()
        canvas.drawPath(arrowPath, arrowHeadPaint)
    }

    /** U턴 — 위로 올라가 반원을 그린 뒤 아래로 내려오는 화살표. */
    private fun drawUturnArrow(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        val r = size * 0.25f
        val topY = cy - size * 0.06f
        val tipY = cy + size * 0.44f
        arrowPath.reset()
        arrowPath.moveTo(cx + r, cy + size * 0.46f)
        arrowPath.lineTo(cx + r, topY)
        arrowPath.arcTo(RectF(cx - r, topY - r, cx + r, topY + r), 0f, -180f, false)
        // v0.70 (화살표-11): 아치 왼쪽 끝에서 화살촉까지 내려오는 왼쪽 다리 복원 — 화살촉이 몸통과 떨어져 보이던 문제
        arrowPath.lineTo(cx - r, tipY - size * 0.18f)
        canvas.drawPath(arrowPath, arrowShaftPaint)

        arrowPath.reset()
        arrowPath.moveTo(cx - r, tipY)
        arrowPath.lineTo(cx - r - size * 0.19f, tipY - size * 0.24f)
        arrowPath.lineTo(cx - r + size * 0.19f, tipY - size * 0.24f)
        arrowPath.close()
        canvas.drawPath(arrowPath, arrowHeadPaint)
    }

    /**
     * 회전교차로 — 원형 화살표.
     * v6.8 (C-05 / H-14): 한국 회전교차로는 **반시계 방향**이다. 예전 `addArc(120f, +280f)`(시계 방향)을
     *   반시계로 뒤집고 화살촉을 진행 방향 끝에 붙인다.
     */
    private fun drawRoundaboutArrow(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        val r = size * 0.30f
        val rect = RectF(cx - r, cy - r, cx + r, cy + r)
        arrowPath.reset()
        // 안드로이드 Canvas 각도: 0°=오른쪽, 양의 sweep=시계 방향 → 음의 sweep 이 반시계(한국식)
        val startDeg = 60f
        val sweepDeg = -280f
        arrowPath.addArc(rect, startDeg, sweepDeg)
        canvas.drawPath(arrowPath, arrowShaftPaint)
        val endDeg = startDeg + sweepDeg // 140°
        val rad = Math.toRadians(endDeg.toDouble())
        val tipX = cx + (r * cos(rad)).toFloat()
        val tipY = cy + (r * sin(rad)).toFloat()
        // 진행 방향 단위 벡터(각도 감소 방향): (sinθ, -cosθ)
        val ux = sin(rad).toFloat()
        val uy = -cos(rad).toFloat()
        val bx = tipX - ux * size * 0.20f
        val by = tipY - uy * size * 0.20f
        val px = -uy * size * 0.13f
        val py = ux * size * 0.13f
        arrowPath.reset()
        arrowPath.moveTo(tipX, tipY)
        arrowPath.lineTo(bx + px, by + py)
        arrowPath.lineTo(bx - px, by - py)
        arrowPath.close()
        canvas.drawPath(arrowPath, arrowHeadPaint)
    }
    // ── v3.0 하단 3분할 AR HUD — 상단 2/3 비움 · 하단 1/3 3열 ───────────────────
    //  왼쪽: 원형 속도 아크 게이지 + 원형 제한속도 표지(과속 시 진함↔보통 점멸) + 자동차 아이콘·도착 예정 시각
    //  가운데: 차선 화살표 열(활성=밝고 굵은 초록 · 비활성=연한 초록) + 회전 아이콘·남은 거리 + 도로/진입 안내명 + 배지
    //  오른쪽: 건물 없이 도로선·경로선·내 차 화살표·단속카메라/신호 점만 띄우는 초미니 지도

    private val tripleLaneActiveColor: Int
        get() = alphaScale(Color.parseColor("#00FF66"), eyeDimFactor)
    private val tripleLaneInactiveColor: Int
        get() = alphaScale(Color.parseColor("#2A7A45"), eyeDimFactor)

    /** 지금 표시 모드가 v3.0 하단 3분할 AR HUD 인가. */
    private fun usesTripleLayout(): Boolean =
        HudRenderPolicy.layoutModeWhileIdle(state.layoutMode) == MapLayoutMode.BOTTOM_TRIPLE

    private fun drawTripleLayout(canvas: Canvas, w: Float, h: Float) {
        // v0.94 (#1~#4 RIGHT-COLUMN POV SCHEMATIC): 우측 칸 전용 POV 도식 모드 — 평상시 `하단 3분할` 그대로
        //   (좌 속도/ETA + 중앙 미니 지도 + 우 안내)에서 **우측 칸만** 운전석 시점 도식 + 시설 이름으로 바꾼다.
        //   구간을 통과해 폰이 상태를 지우면 `pov == null` 이 되어 자동으로 원래 3분할 안내 화면으로 복귀한다.
        val pov = rightPovNow()
        // v0.98 (#4 `v0.98-CONFUSING-ROAD-MID-HUD-EXPAND-01`): 헷갈리는 구간(터널 진입·IC/JC 분기·지하차도 옆길·
        //   고가 아래길·출구 직후 연속 회전)에서만 하단 3분할 위쪽 y≈50%~띠 위로 도식을 확장한다. 통과 즉시 자동 복귀.
        val midExpand = if (pov == null || pov.kind == com.rokid.hud.shared.guide.RightPovPolicy.KIND_UNDERPASS_SIDE ||
            pov.kind == com.rokid.hud.shared.guide.RightPovPolicy.KIND_OVERPASS_BELOW ||
            pov.kind == com.rokid.hud.shared.guide.RightPovPolicy.KIND_EXIT_CHAIN) confusingExpandNow() else null
        if (midExpand != null && com.rokid.hud.shared.guide.ConfusingRoadExpandPolicy.canExpand(
                w, h, HudRenderPolicy.tripleBandTop(w, h))) {
            drawTripleLeftZone(canvas, w, h)
            // v1.01 (#4 `v1.01-HWY-EXIT-CONNECTED-FORK-01`): 중앙 확장 중에는 하단 우측(안내 칸)의
            //   중복 대형 거리·표지판 카드·POV 도식을 숨기고 **간결한 2줄 요약 카드**만 남겨 시선을 중앙 한 곳으로 집중한다.
            drawTripleMiniMap(canvas, w, h)
            drawConfusingMidExpand(canvas, w, h, midExpand)
            drawTripleMidExpandSummaryCard(canvas, w, h, midExpand)
            drawEyeBreakBadge(canvas, w, h)
            return
        }
        // v0.93 (#2 BOTTOM-ONLY-PERSPECTIVE-LANE-01): 상단 정면 시야 100% 순검정 유지 —
        //   하단 원근 3차선 모드가 자동 전환 조건(고속 IC/JC·헷갈리는 다차로 분기)에 들면
        //   상단 이정표 없이 하단 영역에만 좌(속도) + 중(원근 3차선 유도 리본) + 우(반전 표지판·TG)를 그린다.
        if (pov == null && perspectiveModeActive()) {
            drawTripleLeftZone(canvas, w, h)
            drawPerspectiveZone(canvas, w, h)
            drawEyeBreakBadge(canvas, w, h)
            return
        }
        // 상단 2/3(y < h*2/3)는 아무것도 그리지 않는다 — 바탕 검정 그대로.
        // v6.7 (7): 고속도로 주행 중에는 예외로 우측 상단에 전방 IC/JC 이정표(최대 3줄)를 그린다.
        // v0.94: 우측 칸 POV 모드에서도 상단은 순검정 그대로 둔다(안전 원칙 — 이정표·간판 생략).
        if (pov == null) drawTripleHighwaySignboard(canvas, w, h)
        // v0.71 (SIGN-01): 교차로 임박 시 상단 간판형 도로 방면 이정표지판 박스
        if (pov == null) drawTripleSignBoard(canvas, w, h)
        drawTripleLeftZone(canvas, w, h)
        if (pov != null) drawTripleRightPovZone(canvas, w, h, pov) else drawTripleCenterZone(canvas, w, h)
        drawTripleMiniMap(canvas, w, h)
        // v0.71 (EYE-01): 20분 연속 사용 휴식 알림 짧은 배지
        drawEyeBreakBadge(canvas, w, h)
    }

    /**
     * v0.71 (SIGN-01): **도로 방면 이정표지판 박스** — 교차로 임박 시 상단 2~3칸 간판형 표지판.
     * `← / ↑ / →` 방향 + 방면 지명, **내 갈 방향만 100% 밝기 + 굵은 테두리 + `내방향` 테두리 배지**,
     * 나머지 방면은 흐리게. 데이터가 없으면(빈 문자열) 아무것도 그리지 않는다.
     */
    private fun drawTripleSignBoard(canvas: Canvas, w: Float, h: Float) {
        val board = com.rokid.hud.shared.guide.SignBoardPolicy.decode(state.signBoard) ?: return
        if (board.slots.isEmpty()) return
        if (state.instruction.isBlank() || isWalkingHud()) return
        // v0.87 (TOP-BOARD-CROSS-OVERLAP-01): 문형(하단 갠트리)이 활성이면 상단 이정표지판은 중복 억제한다
        val gantryOn = HudRenderPolicy.tripleGantryActive(
            state.signBoard, isDriving(), state.instruction.isNotBlank() && isArrivedScreen(),
            eyeMinimalNow(), state.indoorParking, isWalkingHud()
        )
        val r = if (gantryOn) return else HudRenderPolicy.topBoardsLayout(w, h, board.slots.size, 0, gantryActive = false).signBoard ?: return
        val bg = ringPaint().apply { style = Paint.Style.FILL; color = Color.BLACK; alpha = 236 }
        canvas.drawRoundRect(r[0] - 3f, r[1] - 3f, r[2] + 3f, r[3] + 3f, 6f, 6f, bg)
        val scale = (w / 480f).coerceIn(0.8f, 1.25f)
        for (i in board.slots.indices) {
            val slot = board.slots[i]
            val mine = i == board.activeIndex
            val sr = HudRenderPolicy.tripleSignBoardSlotRect(r, i, board.slots.size)
            val border = ringPaint().apply {
                style = Paint.Style.STROKE
                strokeWidth = if (mine) 2.4f else 1.0f
                color = if (mine) hudBrightGreen else hudDimGreen
            }
            canvas.drawRoundRect(sr[0], sr[1], sr[2], sr[3], 5f, 5f, border)
            val cx = (sr[0] + sr[2]) / 2f
            val slotW = sr[2] - sr[0]
            // 내 방향 테두리형 배지 (`내방향`)
            var arrowCy = sr[1] + (sr[3] - sr[1]) * 0.30f
            if (mine) {
                val bp = ringPaint().apply {
                    color = hudBrightGreen
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    textSize = HudRenderPolicy.SIGNBOARD_BADGE_TEXT_SIZE * scale
                    textAlign = Paint.Align.CENTER
                }
                val badge = com.rokid.hud.shared.guide.SignBoardPolicy.BADGE_TEXT
                val bw = bp.measureText(badge) + 10f
                val bh = 13f * scale
                val bl = sr[0] + 5f
                val bt = sr[1] + 4f
                canvas.drawRoundRect(bl, bt, bl + bw, bt + bh, 4f, 4f, border)
                canvas.drawText(badge, bl + bw / 2f, bt + bh - 3f * scale, bp)
            }
            // 화살표(벡터)
            val arrow = when (slot.dir) {
                "L" -> "left"; "R" -> "right"; "U" -> "uturn"; else -> "straight"
            }
            drawManeuverArrow(
                canvas, cx, arrowCy, HudRenderPolicy.SIGNBOARD_ARROW_SIZE * scale * (if (mine) 1.15f else 1f), arrow,
                color = if (mine) hudBrightGreen else hudDimGreen, weight = if (mine) 1.25f else 1f, bold = mine
            )
            // 방면 지명 — 내 방향만 밝게, 나머지 흐리게
            val tp = ringPaint().apply {
                color = if (mine) hudBrightGreen else withAlpha(hudGreen, 0.62f)
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = HudRenderPolicy.SIGNBOARD_TITLE_TEXT_SIZE * scale * (if (mine) 1f else 0.82f)
                textAlign = Paint.Align.CENTER
            }
            val titleY = sr[1] + (sr[3] - sr[1]) * 0.62f
            if (slot.title.isNotBlank()) {
                canvas.drawText(truncateText(slot.title, tp, slotW - 8f), cx, titleY, tp)
            }
            val sp = ringPaint().apply {
                color = if (mine) hudGreen else withAlpha(hudDimGreen, 0.9f)
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
                textSize = HudRenderPolicy.SIGNBOARD_SUB_TEXT_SIZE * scale
                textAlign = Paint.Align.CENTER
            }
            val sub1 = slot.sub1.trim()
            if (sub1.isNotBlank()) {
                canvas.drawText(truncateText(sub1, sp, slotW - 8f), cx, titleY + 14f * scale, sp)
            }
        }
    }

    private fun withAlpha(color: Int, k: Float): Int =
        Color.argb((Color.alpha(color) * k).toInt().coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    /** v0.71 (EYE-01): 20분 연속 사용 휴식 알림 — 3분할 띠 위쪽 짧은 테두리 배지. */
    private fun drawEyeBreakBadge(canvas: Canvas, w: Float, h: Float) {
        val text = state.eyeBadge.trim()
        if (text.isEmpty()) return
        val p = ringPaint().apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 11f
            textAlign = Paint.Align.CENTER
        }
        val tw = p.measureText(text)
        val bw = tw + 16f
        val bh = 18f
        val cx = w / 2f
        // v0.86 (ROKID-GEN1-GEN2-AUTO-LAYOUT-01): 가로형(480×380)에서 자동 종료 배너와 2px 겹치지 않게 정책이 자리를 정한다
        val r = HudRenderPolicy.eyeBreakBadgeRect(w, h, bw, bh)
        val top = r[1]
        val edge = ringPaint().apply {
            style = Paint.Style.STROKE; strokeWidth = 1.2f; color = hudBrightGreen
        }
        val bg = ringPaint().apply { style = Paint.Style.FILL; color = Color.BLACK; alpha = 230 }
        canvas.drawRoundRect(r[0], r[1], r[2], r[3], 5f, 5f, bg)
        canvas.drawRoundRect(r[0], r[1], r[2], r[3], 5f, 5f, edge)
        canvas.drawText(text, cx, top + bh - 4.5f, p)
    }

    /** v0.71 (EYE-01): 직선 최소 표시를 풀어야 하는 임박 이벤트(카메라·보호구역·이정표·휴게소·구조물·경고)가 있나. */
    private fun eyeHasUpcomingEvent(): Boolean {
        if (state.cameraDistM in 1..500) return true
        if (state.schoolZoneDistM in 1..300) return true
        if (state.tollDistM in 1..500) return true
        if (state.roadSignDistM in 1..250) return true
        if (state.restAreaDistM in 1..2000) return true
        if (state.nextTurnCaution) return true
        if (state.structureKind.isNotBlank() || state.highwayGuide.isNotBlank()) return true
        if (state.signBoard.isNotBlank()) return true
        if (warningBanner() != null) return true
        if (state.cautionDistM in 1..400) return true
        if (state.roadAlertDistM in 1..400) return true
        return false
    }

    // ── v6.2: 상단 우측 안경·폰 배터리 (16px) ──────────────────────────────

    /** v6.2: 내비 안내 중 상단 우측에 안경 배터리(16px)와 폰 배터리를 그린다. */
    private fun drawTopRightBattery(canvas: Canvas, w: Float) {
        // v0.84 (HUD-BATTERY-BACK-TOP-01): 기본값은 화면 맨 상단(예전 v6.2 16px/13px 배치)으로 원복.
        //   설정 `배터리 위치: 하단`(state.batteryBottom=true)일 때만 하단 3분할 우측 화면 상단에 작게 그린다.
        //   도착 완료 화면은 인레이 없이 항상 상단 우측.
        val arrived = isArrivedScreen()
        val topMode = arrived || !state.batteryBottom
        val rect = when {
            arrived -> HudRenderPolicy.tripleBatteryArrivalRect(w, height.toFloat())
            state.batteryBottom -> HudRenderPolicy.tripleBatteryRect(w, height.toFloat())
            else -> HudRenderPolicy.topBatteryRect(w, height.toFloat())
        }
        val batScale = if (topMode) 1f else HudRenderPolicy.tripleCenterScale(w, height.toFloat())
        val batTextSize = if (topMode) HudRenderPolicy.TOP_BATTERY_TEXT_SIZE
            else HudRenderPolicy.TRIPLE_BATTERY_TEXT_SIZE * batScale
        val phoneTextSize = if (topMode) HudRenderPolicy.TOP_PHONE_BATTERY_TEXT_SIZE
            else HudRenderPolicy.TRIPLE_PHONE_BATTERY_TEXT_SIZE * batScale
        val now = System.currentTimeMillis()
        val stale = HudRenderPolicy.topBatteryStale(state.batteryLevel, state.batteryUpdatedAtMs, now)
        val low = state.batteryLevel in 0..20
        val blinkOn = !low || HudRenderPolicy.speedEmphasisBright(now)
        val p = ringPaint().apply {
            typeface = Typeface.MONOSPACE
            textSize = batTextSize
            textAlign = Paint.Align.RIGHT
            color = when {
                stale -> hudDimGreen
                low && blinkOn -> hudBrightGreen
                else -> hudGreen
            }
        }
        val baseline = rect[1] + batTextSize + if (topMode) 1f else 0.5f
        val label = HudRenderPolicy.topBatteryLabel(state.batteryLevel, state.batteryUpdatedAtMs, now)
        canvas.drawText(label, rect[2], baseline, p)
        val labelW = p.measureText(label)
        val glyphRight = rect[2] - labelW - if (topMode) 4f else 3f
        val scale = if (topMode) HudRenderPolicy.TOP_BATTERY_TEXT_SIZE / 16f
            else HudRenderPolicy.TRIPLE_BATTERY_TEXT_SIZE * batScale / 16f * 0.9f
        drawBatteryGlyph(canvas, glyphRight - 13f * scale, baseline, p.color, if (stale) 0 else state.batteryLevel, scale)
        // v6.2 G11 → v0.77 (BATTERY-VISIBILITY-01): 폰 배터리 — 미수신·오래됨이면 숨기지 않고 `폰 --%` 로 보여 준다.
        val phoneStale = HudRenderPolicy.phoneBatteryStale(state.phoneBatteryPct, state.phoneBatteryUpdatedAtMs, now)
        val pp = ringPaint().apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = phoneTextSize
            textAlign = if (topMode) Paint.Align.RIGHT else Paint.Align.LEFT
            color = if (phoneStale) hudGreen else hudBrightGreen
        }
        val phoneLabel = HudRenderPolicy.phoneBatteryLabel(state.phoneBatteryPct, phoneStale)
        if (topMode) {
            canvas.drawText(phoneLabel, rect[2], baseline + phoneTextSize + 3f, pp)
        } else {
            canvas.drawText(phoneLabel, rect[0], baseline, pp)
        }
    }

    /** 왼쪽 구역 — 속도 아크 게이지·원형 제한속도 표지·자동차+도착 예정 시각. */
    private fun drawTripleLeftZone(canvas: Canvas, w: Float, h: Float) {
        val over = isOverspeed()
        val now = System.currentTimeMillis()
        val bright = HudRenderPolicy.tripleGaugeBright(over, now)
        val hasFix = state.latitude != 0.0 || state.longitude != 0.0
        val speedKmh = state.speed * 3.6f
        val speedVal = if (state.useImperial) (state.speed * 2.23694f).roundToInt().coerceAtLeast(0)
            else speedKmh.roundToInt().coerceAtLeast(0)
        val accent = if (over && bright) hudBrightGreen else if (over) hudGreen else hudBrightGreen

        // 1) 원형 아크 게이지 — 아래가 트인 270° 아크. 제한속도의 125%에서 꽉 찬다.
        if (state.showSpeed) {
            val g = HudRenderPolicy.tripleGaugeRect(w, h)
            val gcx = (g[0] + g[2]) / 2f
            val gcy = (g[1] + g[3]) / 2f
            val stroke = if (over && bright) HudRenderPolicy.TRIPLE_GAUGE_STROKE_BOLD
                else HudRenderPolicy.TRIPLE_GAUGE_STROKE
            val inset = HudRenderPolicy.TRIPLE_GAUGE_STROKE_BOLD / 2f
            val arcRect = RectF(g[0] + inset, g[1] + inset, g[2] - inset, g[3] - inset)
            val track = ringPaint().apply {
                style = Paint.Style.STROKE
                strokeWidth = HudRenderPolicy.TRIPLE_GAUGE_STROKE
                strokeCap = Paint.Cap.ROUND
                color = hudDarkGreen
            }
            canvas.drawArc(
                arcRect, HudRenderPolicy.TRIPLE_GAUGE_START_DEG,
                HudRenderPolicy.TRIPLE_GAUGE_SWEEP_MAX_DEG, false, track
            )
            val limitForGauge = if (state.showSpeedLimit) state.speedLimitKmh else -1
            val sweepKmh = if (state.useImperial) speedVal * 1.60934f else speedKmh
            val sweep = HudRenderPolicy.tripleGaugeSweepDeg(if (hasFix) sweepKmh else 0f, limitForGauge)
            if (sweep > 0f) {
                val arcPaint = ringPaint().apply {
                    style = Paint.Style.STROKE
                    strokeWidth = stroke
                    strokeCap = Paint.Cap.ROUND
                    color = accent
                }
                canvas.drawArc(arcRect, HudRenderPolicy.TRIPLE_GAUGE_START_DEG, sweep, false, arcPaint)
            }
            val numText = if (hasFix) "$speedVal" else "--"
            // v0.74 (LEFT-ETA-01): 짧은 화면(640x480)에서도 도착 시각·소요시간 두 줄과 겹치지 않게 왼쪽 세로 배율(es)을 쓴다
            val ls = HudRenderPolicy.tripleLeftVScale(w, h)
            val numPaint = ringPaint().apply {
                color = accent
                typeface = Typeface.create(
                    Typeface.MONOSPACE, if (!over || bright) Typeface.BOLD else Typeface.NORMAL
                )
                textSize = (if (numText.length >= 3) 21f else 27f) * ls
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(numText, gcx, gcy - 5f * ls - (numPaint.descent() + numPaint.ascent()) / 2f, numPaint)
            val unitPaint = ringPaint().apply {
                color = if (over && bright) hudGreen else hudDimGreen
                typeface = Typeface.MONOSPACE
                textSize = 9f * ls
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(if (state.useImperial) "mph" else "km/h", gcx, gcy + 17f * ls, unitPaint)
        }

        // 2) 원형 제한속도 표지 — 과속이면 굵은 밝은 테두리·굵은 숫자로 진함↔보통 점멸
        if (state.showSpeedLimit) {
            val lr = HudRenderPolicy.tripleLimitRect(w, h)
            val lcx = (lr[0] + lr[2]) / 2f
            val lcy = (lr[1] + lr[3]) / 2f
            val strokeL = if (over && bright) HudRenderPolicy.TRIPLE_LIMIT_STROKE_BOLD
                else HudRenderPolicy.TRIPLE_LIMIT_STROKE
            val radius = (lr[2] - lr[0]) / 2f - strokeL / 2f
            val ring = ringPaint().apply {
                style = Paint.Style.STROKE
                strokeWidth = strokeL
                color = if (over && bright) hudBrightGreen else hudGreen
            }
            canvas.drawCircle(lcx, lcy, radius, ring)
            val limitVal = if (state.speedLimitKmh > 0) {
                if (state.useImperial) (state.speedLimitKmh / 1.60934f).roundToInt() else state.speedLimitKmh
            } else null
            val limitText = limitVal?.toString() ?: "--"
            val limitPaint = ringPaint().apply {
                color = when {
                    limitVal == null -> hudDimGreen
                    over && bright -> hudBrightGreen
                    else -> hudGreen
                }
                typeface = Typeface.create(
                    Typeface.MONOSPACE, if (over && bright) Typeface.BOLD else Typeface.NORMAL
                )
                textSize = (if (limitText.length >= 3) 11f else 14f) * HudRenderPolicy.tripleLeftVScale(w, h)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(limitText, lcx, lcy - (limitPaint.descent() + limitPaint.ascent()) / 2f, limitPaint)
        }
        if (over) postInvalidateDelayed(HudRenderPolicy.SPEED_BLINK_PERIOD_MS)

        // 3) 이동 수단 아이콘(차량·도보·버스·지하철) + 도착 예정 시각 (🚗 20:56)
        // v0.73: 320px 처럼 좁은 화면에서는 왼쪽 구역 배율을 줄여 글자가 구역을 넘지 않게 한다
        // v0.74 (LEFT-ETA-01): 도착 시각(24시간 HH:mm) + 남은 소요시간 두 줄 — 좁은 폭·짧은 화면 배율(es)
        val es = HudRenderPolicy.tripleLeftVScale(w, h)
        val row = HudRenderPolicy.tripleEtaRect(w, h)
        val rowCy = (row[1] + row[3]) / 2f
        val iconMode = HudRenderPolicy.tripleIconMode(state.iconMode, state.travelMode)
        drawTripleModeIcon(
            canvas, row[0] + HudRenderPolicy.TRIPLE_ETA_CAR_W * es / 2f, rowCy,
            HudRenderPolicy.TRIPLE_ETA_CAR_W * es, iconMode
        )
        val etaText = HudRenderPolicy.tripleArrivalClock(now, state.etaMinutes)
        val etaPaint = ringPaint().apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = HudRenderPolicy.TRIPLE_ETA_TEXT_SIZE * es
            textAlign = Paint.Align.LEFT
        }
        // v0.74 (LEFT-ETA-01): 도착 시각 24시간(HH:mm) — 28% 폭 안에 들어오게 글자 크기 자동 축소
        val etaLeft = row[0] + (HudRenderPolicy.TRIPLE_ETA_CAR_W + 5f) * es
        val etaFit = fitTextToWidth(etaText, etaPaint, (row[2] - etaLeft).coerceAtLeast(1f), 0.62f)
        canvas.drawText(
            etaFit, etaLeft,
            rowCy - (etaPaint.descent() + etaPaint.ascent()) / 2f, etaPaint
        )
        // v0.81 (REMAINING-TIME-DIST-SINGLE-LINE-01): 남은 시간과 남은 거리 **한 줄** — `18분 · 3.2km`.
        //   v0.80 의 소요시간 줄 + 남은 거리 줄 두 줄을 한 줄로 합쳤다(공간 부족 시 글자 크기 자동 축소 → 말줄임).
        val remText = HudRenderPolicy.tripleRemainingTimeDistLabel(state.etaMinutes, state.remainingDestDistM)
        if (remText.isNotBlank()) {
            val rr = HudRenderPolicy.tripleRemainRect(w, h)
            val remPaint = ringPaint().apply {
                color = hudBrightGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = HudRenderPolicy.TRIPLE_REMAIN_TEXT_SIZE * es
                textAlign = Paint.Align.LEFT
            }
            val remFit = truncateText(
                remText,
                remPaint.apply {
                    textSize = HudRenderPolicy.fitTextSize(
                        textSize, measureText(remText), (rr[2] - rr[0]).coerceAtLeast(1f), 0.62f
                    )
                },
                (rr[2] - rr[0]).coerceAtLeast(1f)
            )
            val remCy = (rr[1] + rr[3]) / 2f
            canvas.drawText(remFit, rr[0], remCy - (remPaint.descent() + remPaint.ascent()) / 2f, remPaint)
        }
        // v0.82 (#12 SIGNAL-LABEL-AND-SLOT-01): 신호 배지(`[▲ 진행 12s] 직진`)를 왼쪽 칸 빈 소요시간 슬롯으로 옮겼다 —
        //   가이드 구역 맨 아래 자리를 카메라 경고 칩이 써도 항상 함께 보인다(겹침 0).
        if (HudRenderPolicy.tripleShowsSignalBadge(state.signalState)) {
            drawTripleSignalBadge(canvas, w, h)
        }
    }

    /** 작은 자동차 아이콘 — 글자(🚗)가 아니라 도형으로 그린다(단색 HUD·글꼴 없음 대비). */
    private fun drawTripleCarIcon(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        val p = ringPaint().apply {
            color = hudBrightGreen
            style = Paint.Style.STROKE
            strokeWidth = 1.8f
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        val left = cx - size / 2f
        val right = cx + size / 2f
        val top = cy - size * 0.02f
        val bottom = cy + size * 0.26f
        canvas.drawRoundRect(RectF(left, top, right, bottom), 3f, 3f, p)
        val roof = ringPath().apply {
            moveTo(left + size * 0.16f, top)
            lineTo(left + size * 0.30f, top - size * 0.28f)
            lineTo(right - size * 0.30f, top - size * 0.28f)
            lineTo(right - size * 0.16f, top)
        }
        canvas.drawPath(roof, p)
        canvas.drawCircle(left + size * 0.24f, bottom, size * 0.10f, p)
        canvas.drawCircle(right - size * 0.24f, bottom, size * 0.10f, p)
    }

    /** v3.5: 현재 이동 수단·구간에 맞는 작은 아이콘을 도형으로 그린다(글자·글꼴 없음 대비). */
    private fun drawTripleModeIcon(
        canvas: Canvas, cx: Float, cy: Float, size: Float, mode: HudRenderPolicy.TripleIconMode
    ) {
        when (mode) {
            HudRenderPolicy.TripleIconMode.CAR -> drawTripleCarIcon(canvas, cx, cy, size)
            HudRenderPolicy.TripleIconMode.WALK -> drawTripleWalkIcon(canvas, cx, cy, size)
            HudRenderPolicy.TripleIconMode.BUS -> drawTripleBusIcon(canvas, cx, cy, size)
            HudRenderPolicy.TripleIconMode.SUBWAY -> drawTripleSubwayIcon(canvas, cx, cy, size)
            // v6.2 P1-1: 기차(KTX·SRT) 아이콘
            HudRenderPolicy.TripleIconMode.TRAIN -> drawTripleTrainIcon(canvas, cx, cy, size)
            // v5.3: 자전거 아이콘 — 두 바퀴 + 프레임
            HudRenderPolicy.TripleIconMode.BICYCLE -> drawTripleBikeIcon(canvas, cx, cy, size)
        }
    }

    /** v6.2: 기차 아이콘 — 둥근 앞면 + 앞유리 + 레일 + 바퀴(단색 #00FF66). */
    private fun drawTripleTrainIcon(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        val p = ringPaint().apply {
            color = hudBrightGreen
            style = Paint.Style.STROKE
            strokeWidth = 1.8f
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        val left = cx - size * 0.40f
        val right = cx + size * 0.40f
        val top = cy - size * 0.40f
        val bottom = cy + size * 0.16f
        canvas.drawRoundRect(RectF(left, top, right, bottom), 4f, 4f, p)
        val wy = top + (bottom - top) * 0.40f
        canvas.drawLine(left + size * 0.16f, wy, right - size * 0.16f, wy, p)
        canvas.drawLine(left + size * 0.12f, bottom + size * 0.20f, right - size * 0.12f, bottom + size * 0.20f, p)
        canvas.drawLine(left + size * 0.06f, bottom + size * 0.32f, right - size * 0.06f, bottom + size * 0.32f, p)
        canvas.drawCircle(left + size * 0.22f, bottom + size * 0.04f, size * 0.08f, p)
        canvas.drawCircle(right - size * 0.22f, bottom + size * 0.04f, size * 0.08f, p)
    }

    /** v5.3: 자전거 아이콘 — 같은 지름의 두 바퀴 + 안장·핸들·프레임(단색 #00FF66). */
    private fun drawTripleBikeIcon(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        val u = size / 24f
        fun gx(g: Float) = cx + (g - 12f) * u
        fun gy(g: Float) = cy + (g - 12f) * u
        val p = ringPaint().apply {
            color = hudBrightGreen; style = Paint.Style.STROKE; strokeWidth = 1.7f * u
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        canvas.drawCircle(gx(5.5f), gy(16f), 4.4f * u, p)
        canvas.drawCircle(gx(18.5f), gy(16f), 4.4f * u, p)
        // 프레임: 안장 지점 — 페달(가운데 아래) — 앞바퀴 중심
        canvas.drawLine(gx(8.5f), gy(9.5f), gx(12.0f), gy(16f), p)
        canvas.drawLine(gx(8.5f), gy(9.5f), gx(15.5f), gy(10.5f), p)
        canvas.drawLine(gx(12.0f), gy(16f), gx(15.5f), gy(10.5f), p)
        canvas.drawLine(gx(15.5f), gy(10.5f), gx(18.5f), gy(16f), p)
        canvas.drawLine(gx(15.5f), gy(10.5f), gx(15.0f), gy(7.2f), p)
        canvas.drawLine(gx(13.4f), gy(7.2f), gx(17.0f), gy(7.2f), p)
        canvas.drawLine(gx(7.0f), gy(9.0f), gx(10.2f), gy(9.0f), p)
    }

    /**
     * v3.5: 사람 걷는 아이콘 — Material `directions_walk` 스타일의 균형 잡힌 보행자.
     * 채운 둥근 머리 + 앞으로 기울인 굵은 상체 + 앞뒤로 흔드는 굽힌 팔 +
     * 무릎을 살짝 굽혀 힘있게 내딛는 앞다리·뒷다리 (24 격자 좌표를 [size] 상자에 맞춘다).
     */
    private fun drawTripleWalkIcon(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        val u = size / 24f
        fun gx(g: Float) = cx + (g - 12f) * u
        fun gy(g: Float) = cy + (g - 12f) * u
        val fill = ringPaint().apply {
            color = hudBrightGreen
            style = Paint.Style.FILL
        }
        val stroke = ringPaint().apply {
            color = hudBrightGreen
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        // 머리 (채운 원)
        canvas.drawCircle(gx(13.6f), gy(4.4f), 2.2f * u, fill)
        // 상체 — 앞으로 살짝 기운 굵은 선
        stroke.strokeWidth = 2.4f * u
        canvas.drawLine(gx(13.4f), gy(8.2f), gx(12.2f), gy(14.0f), stroke)
        // 앞팔·뒷팔 — 팔꿈치를 살짝 굽혀 앞뒤로 흔드는 모양
        stroke.strokeWidth = 2.0f * u
        canvas.drawPath(ringPath().apply {
            moveTo(gx(13.1f), gy(9.2f))
            lineTo(gx(15.2f), gy(10.2f))
            lineTo(gx(16.2f), gy(12.4f))
        }, stroke)
        canvas.drawPath(ringPath().apply {
            moveTo(gx(12.7f), gy(9.2f))
            lineTo(gx(10.4f), gy(10.4f))
            lineTo(gx(9.2f), gy(12.4f))
        }, stroke)
        // 앞다리·뒷다리 — 무릎을 살짝 굽혀 힘있게 내딛는 자세
        stroke.strokeWidth = 2.3f * u
        canvas.drawPath(ringPath().apply {
            moveTo(gx(12.4f), gy(13.8f))
            lineTo(gx(14.8f), gy(16.8f))
            lineTo(gx(15.6f), gy(21.0f))
        }, stroke)
        canvas.drawPath(ringPath().apply {
            moveTo(gx(11.8f), gy(14.2f))
            lineTo(gx(9.4f), gy(16.4f))
            lineTo(gx(7.8f), gy(20.4f))
        }, stroke)
    }

    /** v3.5: 버스 아이콘 — 둥근 차체·앞유리 띠·아래 두 바퀴. */
    private fun drawTripleBusIcon(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        val p = ringPaint().apply {
            color = hudBrightGreen
            style = Paint.Style.STROKE
            strokeWidth = 1.8f
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        val left = cx - size * 0.44f
        val right = cx + size * 0.44f
        val top = cy - size * 0.34f
        val bottom = cy + size * 0.20f
        canvas.drawRoundRect(RectF(left, top, right, bottom), 3f, 3f, p)
        // 앞유리 띠 (몸통 위쪽 1/3)
        val windowY = top + (bottom - top) * 0.42f
        canvas.drawLine(left + 2.5f, windowY, right - 2.5f, windowY, p)
        // 바퀴 두 개
        val wr = size * 0.095f
        canvas.drawCircle(left + size * 0.24f, bottom + wr * 0.5f, wr, p)
        canvas.drawCircle(right - size * 0.24f, bottom + wr * 0.5f, wr, p)
    }

    /** v3.5: 지하철(열차) 아이콘 — 좁은 차체·앞창·아래 두 등과 선로. */
    private fun drawTripleSubwayIcon(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        val p = ringPaint().apply {
            color = hudBrightGreen
            style = Paint.Style.STROKE
            strokeWidth = 1.8f
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        val left = cx - size * 0.34f
        val right = cx + size * 0.34f
        val top = cy - size * 0.36f
        val bottom = cy + size * 0.16f
        // 차체
        canvas.drawRoundRect(RectF(left, top, right, bottom), 4f, 4f, p)
        // 앞창
        canvas.drawRoundRect(
            RectF(left + size * 0.10f, top + size * 0.10f, right - size * 0.10f, top + size * 0.34f),
            1.5f, 1.5f, p
        )
        // 아래 두 등
        val lr = size * 0.055f
        canvas.drawCircle(left + size * 0.16f, bottom - size * 0.10f, lr, p)
        canvas.drawCircle(right - size * 0.16f, bottom - size * 0.10f, lr, p)
        // 선로(짧은 가로선 두 개)
        canvas.drawLine(left - size * 0.06f, bottom + size * 0.16f, right + size * 0.06f, bottom + size * 0.16f, p)
        canvas.drawLine(left + size * 0.06f, bottom + size * 0.28f, right - size * 0.06f, bottom + size * 0.28f, p)
    }

    /** 차선안내·회전·도식 구역 (v0.79: 가운데에서 우측으로 이동) — 차선 화살표 열·회전 아이콘+남은 거리·도로/진입 안내명+배지. */
    private fun drawTripleCenterZone(canvas: Canvas, w: Float, h: Float) {
        val z = HudRenderPolicy.tripleGuideZone(w, h, state.mapOnRight)
        val cx = (z[0] + z[2]) / 2f

        // 1) 차선·갈림길 그림 — v6.7 (4)(6): 터널은 아치 포털, 지하차도는 지하 입구, 고속도로 진입·출구·합류·고가·교차로는
        //    각각 전용 도형으로 통일했다. 이동식 카메라 제보 직후에는 이동식 카메라 그림을 먼저 보여 준다.
        val centerManeuver = tripleCenterManeuver()
        // v0.71 (EYE-01): 배터리 절약 — 변화 없는 직선 구간 최소 표시(임박 이벤트·교차로·이정표가 없을 때만)
        val eyeMinimal = com.rokid.hud.shared.guide.EyeComfortPolicy.minimalStraight(
            state.eyeMode, centerManeuver, state.distToNextStep, (state.speed * 3.6f).toDouble(),
            eyeHasUpcomingEvent()
        )
        val portalKind = HudRenderPolicy.triplePortalKind(state.structureKind, state.underpass)
        // v0.87 (GANTRY-OVERHEAD-SIGN-01 · GANTRY-CHAIN-DIAGRAM-01 · TRANSIT-RIGHT-PANEL-STOPS-01)
        val arrivedNow = state.instruction.isNotBlank() && isArrivedScreen()
        val gantryBoard = com.rokid.hud.shared.guide.SignBoardPolicy.decode(state.signBoard)
        val gantryOn = HudRenderPolicy.tripleGantryActive(
            state.signBoard, isDriving(), arrivedNow, eyeMinimal, state.indoorParking, isWalkingHud()
        )
        val gantryChainOn = HudRenderPolicy.tripleGantryChainActive(
            state.signBoard, isDriving(), arrivedNow, eyeMinimal, state.indoorParking, isWalkingHud(),
            state.nextTurnManeuver, state.nextTurnDistM
        )
        val transitRide = com.rokid.hud.shared.guide.TransitTimelinePolicy.decode(state.transitStops)
        val transitTimelineOn = transitRide != null && transitRide.hasRide
        val forkKind = HudRenderPolicy.tripleForkKind(
            centerManeuver, state.laneTurns, state.underpass, state.highwayEntry, state.structureKind, state.highwayGuideKind
        )
        // v0.93 (#1 HWY-TMAP-SIGNBOARD-SCHEMATIC-01): 고속 진입·진출·분기·합류·지하차도·고가도로 메인 도식(SSOT)
        val schematic = if (state.v5ExtrasEnabled) schematicNow() else null
        val schematicOn = schematic != null && !eyeMinimal && !state.indoorParking && !transitTimelineOn &&
            !(isDriving() && state.mobileCameraNotice)
        // v0.93 (#1): 실제 도로 위험·주의 데이터(결빙 등)가 있을 때만 삼각 주의 스트립 — 추정 금지
        val hazard = if (schematicOn) com.rokid.hud.shared.guide.HighwaySchematicPolicy.hazard(
            state.roadSignKind, state.roadSignText, state.roadSignDistM,
            state.cautionKind, state.cautionText, state.cautionDistM
        ) else null
        // v0.78: 고속 2연속 분기 · 회전교차로 출구 도식 · 교차로 비교 도식 · 요금소 하이패스 큐
        // v0.87 (GANTRY-CHAIN-DIAGRAM-01): 문형 2단 선화가 활성이면 doubleJct/confusingFork 도식을 이중 표시하지 않는다
        val doubleJct = if (isDriving() && !gantryChainOn) com.rokid.hud.shared.guide.DoubleJctPolicy.decode(state.doubleJct) else null
        // v0.90 (S2-N01): 지난 회전 문구(state.instruction) 대신 **화면이 가리키는 문구**(activeInstruction()) 로 판정 —
        //   회전교차로를 빠져나온 직후 최대 345m 동안 출구 도식이 남던 문제 수정
        val roundaboutShown = isDriving() && state.roundaboutExit in 1..20 && (
            HudRenderPolicy.isRoundaboutManeuver(activeManeuver()) ||
                activeInstruction().contains("회전교차로") || activeInstruction().contains("로터리")
            )
        // v0.86 (ROUNDABOUT-ROUTE-SHIELD-OSM-01): 출구 번호가 없으면 번호 없는 회전교차로 도식 폴백(번호를 지어내지 않는다)
        val roundaboutNumberless = isDriving() && HudRenderPolicy.tripleShowsRoundaboutNumberlessDiagram(
            activeManeuver(), activeInstruction(), state.roundaboutExit
        )
        val compareKind = if (isDriving()) HudRenderPolicy.tripleJunctionCompareKind(
            state.underpass, state.structureKind, activeManeuver(), activeInstruction(), state.highwayGuideKind
        ) else ""
        // v0.82 (#4 CONFUSING-FORK-NATIONWIDE-DIAGRAM-01): 150m 안 연속 진입로·헷갈리는 구조물 분기(고속 연속·지하차도·고가·대교)
        val confusingFork = if (isDriving() && !eyeMinimal && !gantryChainOn) com.rokid.hud.shared.guide.ConfusingForkPolicy.detect(
            highway = com.rokid.hud.shared.guide.DoubleJctPolicy.isHighwayContext(
                state.roadClass, state.roadName, state.highwayGuide, state.highwayGuideKind
            ),
            structureKind = state.structureKind, underpass = state.underpass, highwayEntry = state.highwayEntry,
            instruction = activeInstruction(), firstManeuver = centerManeuver,
            secondManeuver = state.nextTurnManeuver, gapM = state.nextTurnDistM.toDouble(),
            // v0.92 (#2): 안경도 전화 빌더와 같은 인자(다음 안내문·고속 좌우)를 넘긴다
            secondInstruction = state.nextTurnInstruction, highwaySide = state.highwayGuideSide
        ) else null
        if (transitTimelineOn) {
            // v0.87 (TRANSIT-RIGHT-PANEL-STOPS-01): 승차 중 우측 칸 — 수단 아이콘+현재 역명 헤더 + 슬라이딩 정류장 타임라인
            drawTripleTransitTimelinePanel(canvas, w, h, transitRide!!)
        } else if (isDriving() && state.mobileCameraNotice) {
            drawTripleMobileCameraNotice(canvas, w, h)
        } else if (!schematicOn && state.v5ExtrasEnabled && HudRenderPolicy.tripleShowsTunnelPortal(state.structureKind, state.underpass)) {
            drawTripleTunnelPortal(canvas, w, h)
        } else if (!schematicOn && state.v5ExtrasEnabled && HudRenderPolicy.tripleShowsUnderpassPortal(state.structureKind, state.underpass)) {
            drawTripleUnderpassPortal(canvas, w, h)
        } else if (HudRenderPolicy.tripleTransitVehicleKind(state.transitVehicle).isNotEmpty()) {
            // v0.76 (TRANSIT-BOARD-ICON-01): 승차 중 버스는 버스모양, 지하철은 지하철모양 그림 표시
            drawTripleTransitVehicleIcon(canvas, w, h)
        } else if (isDriving() && !state.indoorParking && !eyeMinimal) {
            if (schematicOn) {
                // v0.93 (#1): 메인 칸에 큰 도식이 올라가면 위쪽 중복 미니 그림은 숨기고,
                //   실제 도로 위험(결빙 등) 데이터가 있을 때만 그 자리에 삼각 주의 스트립을 띄운다.
                if (hazard != null) drawTripleSchematicHazardStrip(canvas, w, h, hazard)
            } else if (doubleJct != null) drawTripleDoubleJctDiagram(canvas, w, h, doubleJct)
            else if (roundaboutShown) drawTripleRoundaboutDiagram(canvas, w, h, state.roundaboutExit)
            else if (roundaboutNumberless) drawTripleRoundaboutNumberlessDiagram(canvas, w, h)
            else if (confusingFork != null) drawTripleConfusingForkDiagram(canvas, w, h, confusingFork)
            else if (compareKind.isNotEmpty()) drawTripleJunctionCompare(canvas, w, h, compareKind)
            else if (HudRenderPolicy.tripleShowsTollCue(state.tollName, state.tollDistM)) drawTripleTollCueBanner(canvas, w, h)
            else when (forkKind) {
                com.rokid.hud.shared.guide.LaneForkKind.HIGHWAY_ENTER -> drawTripleHighwayEntryGraphic(canvas, w, h, forkKind)
                // v0.82 (#9): 경로는 일반도로·옆에 램프 — 진입(합류) 그림 대신 주의 전용 비교 도식을 그린다
                com.rokid.hud.shared.guide.LaneForkKind.HIGHWAY_CAUTION -> drawTripleHighwayCautionGraphic(canvas, w, h)
                com.rokid.hud.shared.guide.LaneForkKind.HIGHWAY_EXIT -> drawTripleHighwayExitGraphic(canvas, w, h, forkKind)
                com.rokid.hud.shared.guide.LaneForkKind.MERGE -> drawTripleMergeGraphic(canvas, w, h, forkKind)
                com.rokid.hud.shared.guide.LaneForkKind.OVERPASS -> drawTripleOverpassGraphic(canvas, w, h, forkKind)
                // v0.69 (4·7): 고가도로 옆길 · 지하차도 옆길(지상 측도) 그림
                com.rokid.hud.shared.guide.LaneForkKind.OVERPASS_SIDE -> drawTripleOverpassSideGraphic(canvas, w, h, forkKind)
                com.rokid.hud.shared.guide.LaneForkKind.UNDERPASS_SIDE -> drawTripleUnderpassSideGraphic(canvas, w, h, forkKind)
                // v0.80 (ROAD-STRUCTURE-ICONS-01): 다리(교량) 구간이면 상판·교각·케이블 다리 그림
                // v0.84 (TRIPLE-BRIDGE-LABEL-01): TripleStructure.BRIDGE 도 렌더 연결
                else -> if (HudRenderPolicy.tripleStructure(state.underpass, state.highwayEntry, state.structureKind) == HudRenderPolicy.TripleStructure.BRIDGE ||
                    HudRenderPolicy.tripleShowsBridge(state.structureKind, state.underpass, activeInstruction(), state.roadName)) {
                    drawTripleBridgeGraphic(canvas, w, h)
                } else drawTripleLaneArrows(canvas, w, h)
            }
        }

        // v3.5: 대중교통 실시간 도착 한 줄(`72번 · 3분 후 도착`) — 가운데 구역 맨 아래
        // v5.0: 신호등 배지(`[▲ 진행 12s]` / `[■ 정지 25s]` / `[● 황색]`)가 있으면 같은 자리에 그린다
        // v6.7 (5): 톨게이트 500m 안이면 같은 자리에 차종별 예상 통행료 한 줄을 그린다.
        // v0.81 (CAM-ICON-VISIBLE-BANNER-01): 전방 카메라가 있으면 안내 구역 맨 아래 자리를 카메라 경고 칩이 대신 쓴다(겹침 0).
        val camChip = cameraAlertChipActive()
        val tollLine = if (isDriving() && !HudRenderPolicy.tripleShowsSignalBadge(state.signalState) &&
            HudRenderPolicy.tripleTransitBannerText(state.transitBoardText, state.transitArrivalText).isBlank()
        ) HudRenderPolicy.tripleTollLine(state.tollName, state.tollFareWon, state.tollFareSource, state.tollDistM) else ""
        // v0.82 (#12): 신호 배지는 왼쪽 칸 슬롯으로 이동 — 여기(가이드 구역 맨 아래)는 카메라 칩이 없을 때만 대중교통·톨게이트·경유지를 그린다.
        if (!camChip) {
            val transitBanner = HudRenderPolicy.tripleTransitBannerText(state.transitBoardText, state.transitArrivalText)
            if (tollLine.isNotBlank()) drawTripleTollLine(canvas, w, h, tollLine)
            else if (transitBanner.isNotBlank() && !HudRenderPolicy.tripleShowsSignalBadge(state.signalState)) drawTripleTransitArrival(canvas, w, h)
            else if (!eyeMinimal && !HudRenderPolicy.tripleShowsSignalBadge(state.signalState)) drawTripleViaPoints(canvas, w, h)
        }

        val row = HudRenderPolicy.tripleManeuverRect(w, h, state.mapOnRight)
        val rowCy = (row[1] + row[3]) / 2f
        val idle = state.instruction.isBlank()
        val arrived = !idle && isArrivedScreen()
        // v0.69 (4·7): 고가·지하차도 상황에서는 가운데 화살표를 진하게 그린다(문구·그림과 3종 세트)
        val structureBold = state.underpass.isNotBlank() ||
            state.structureKind == "overpass" || state.structureKind == "overpass_side"
        // v1.01 (#3 `v1.01-UNDERPASS-COMPARE-CONSISTENCY-01`): 지하차도 옆길 문맥에서는 거리 옆 아이콘·표지판 화살표도
        //   `↗`/`↖` 로 통일한다(우측 옆길 안내 바로 아래에 큰 `↑` 직진 화살표가 떠서 상충되던 문제 제거).
        val underpassSideIcon = when (state.underpass) {
            "side" -> "slight_right"
            "side_left" -> "slight_left"
            else -> ""
        }
        val iconManeuver = underpassSideIcon.ifEmpty { centerManeuver }

        if (idle) {
            // 안내가 없을 때(안전운전·대기) — 상단 대신 가운데 구역에 짧게 브랜드 표시
            val titlePaint = ringPaint().apply {
                color = hudBrightGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = 24f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("Balni 내비", cx, rowCy - 6f, titlePaint)
            val sub = ringPaint().apply {
                color = hudGreen
                typeface = Typeface.MONOSPACE
                textSize = 13f
                textAlign = Paint.Align.CENTER
            }
            // v6.4 지시 1: `연결 안 됨` / `폰 대기 중` / `경로 수신 대기` 3상태를 분명히 구분한다.
            // v6.4.1: 핸드셰이크 미응답(엉뚱한 채널 차단)은 `서버 미응답` 으로 구분한다.
            val linkLabel = com.rokid.hud.shared.guide.HudLinkStatusPolicy.idleLabel(
                state.btConnected, state.guideActive, state.waypoints.size, state.instruction.isBlank(),
                state.btHandshakeFailed
            )
            canvas.drawText(linkLabel, cx, row[3] + 16f, sub)
            return
        }

        if (arrived) {
            val p = ringPaint().apply {
                color = hudBrightGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = 26f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("\u2713 도착", cx, rowCy - (p.descent() + p.ascent()) / 2f, p)
        } else if (state.indoorParking) {
            // v3.9: 주차장·건물 안 — 방향 전환 대신 조용히 상태만 보여 준다
            val p = ringPaint().apply {
                color = hudBrightGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = 16f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(
                truncateText("주차장/건물 내", p, z[2] - z[0] - 12f),
                cx, rowCy - (p.descent() + p.ascent()) / 2f, p
            )
        } else if (!gantryOn && !transitTimelineOn) {
            // 2) 회전 아이콘 + 남은 거리 — 크게·또렷하게
            //    v3.9: 도보는 회전 50m 안에서 거리 대신 `↱ 우회전` 처럼 방향 이름을 크게 보여 준다(시뮬레이션과 동일).
            // v0.80 (GPS-MAP-PRECISION-01): 교차로 직전 정차·저속이면 `30m` 대신 `바로 앞`/`곧` — 정확도·속도 반영 보정 거리
            val rawStepDist = effectiveStepDistance()
            val preciseDist = if (isDriving() && !isWalkingHud()) {
                com.rokid.hud.shared.guide.GpsPrecisionPolicy.hudDistanceText(rawStepDist, state.speed * 3.6f, state.accuracy)
            } else ""
            val dist = (preciseDist.ifBlank { formatDistance(rawStepDist) }).replace(" ", "")
            // v0.78 (WALK-DEMO-SIMPLE-TURN-01): 도보(대중교통 도보 구간 포함)는 왼쪽·오른쪽·직진만 크게 보여 준다
            val walkWord = if (isWalkingHud()) {
                com.rokid.hud.shared.guide.WalkSimpleTurnPolicy.turnWord(activeManeuver(), rawWalkInstruction())
            } else ""
            val nearTurn = if (isWalkingHud() && walkWord.isBlank()) {
                HudRenderPolicy.tripleWalkingTurnLabel(activeManeuver(), effectiveStepDistance())
            } else ""
            val rowText = when {
                walkWord.isNotBlank() -> walkWord
                nearTurn.isNotBlank() -> nearTurn
                else -> dist
            }
            val distPaint = ringPaint().apply {
                color = hudBrightGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = HudRenderPolicy.TRIPLE_DIST_TEXT_SIZE
                textAlign = Paint.Align.LEFT
            }
            // v0.73 (MINIMAP-01): 가운데 칸이 32%(480px 154px)로 좁아져 320px 화면에서도 넘치지 않게 가로 배율을 적용
            val cwScale = HudRenderPolicy.tripleCenterWidthScale(w, state.mapOnRight)
            distPaint.textSize = HudRenderPolicy.TRIPLE_DIST_TEXT_SIZE * cwScale
            // v0.93 (#1): 고속·지하·고가 도식 구간은 메인 단순 화살표 대신 굵고 큰 도식(아이콘 폭 확대)
            val bigSchematic = if (schematicOn && !gantryOn && !transitTimelineOn) schematic else null
            val iconSize = (if (bigSchematic != null) 62f else HudRenderPolicy.TRIPLE_MANEUVER_ICON) * cwScale
            val gap = 8f * cwScale
            var distW = if (rowText.isBlank()) 0f else distPaint.measureText(rowText)
            // v0.73: 좁아진 가운데(154px)에서도 `1.2km` 같은 긴 거리가 구역을 넘지 않게 글자 크기를 한 번 더 줄인다
            val maxGroupW = z[2] - z[0] - 6f
            if (distW > 0f && iconSize + gap + distW > maxGroupW) {
                val fit = ((maxGroupW - iconSize - gap) / distW).coerceIn(0.5f, 1f)
                distPaint.textSize *= fit
                distW = distPaint.measureText(rowText)
            }
            val groupW = iconSize + if (distW > 0f) gap + distW else 0f
            val startX = cx - groupW / 2f
            // v0.77 (WALK-TRANSIT-DEMO-ICON-01 ③): 대중교통 탑승 중에는 내비 안내 모양(화살표) 자체를 버스·지하철·기차 그림으로 그린다
            val rideKind = HudRenderPolicy.tripleTransitVehicleKind(state.transitVehicle)
            if (rideKind.isNotEmpty()) {
                drawTransitVehicleGlyph(canvas, startX + iconSize / 2f, rowCy, iconSize * 1.2f, rideKind)
            } else if (bigSchematic != null) {
                // v0.93 (#1): 굵은 분기·합류·터널 도식 + 반전 배지(IN/OUT/지하/옆길/고가/아래길)
                drawHighwaySchematic(canvas, startX, row[1] + 1f, startX + iconSize, row[3] - 1f, bigSchematic, withBadge = true)
            } else {
                // v6.8 (A-07): 연속 회전 주의요망 구간에서는 안내 방향을 더 진하게(굵게) 그린다
                drawManeuverArrow(canvas, startX + iconSize / 2f, rowCy, iconSize, iconManeuver,
                    weight = if (state.nextTurnCaution) 1.35f else 1f, bold = structureBold)
            }
            if (distW > 0f) {
                canvas.drawText(
                    rowText, startX + iconSize + gap,
                    rowCy - (distPaint.descent() + distPaint.ascent()) / 2f, distPaint
                )
            }
        }

        // 3) 도로/진입 안내명 한 줄 — 도보는 `수산물회센타까지 120m` 목적지 줄(시뮬레이션과 동일),
        //    그 밖에는 `원이시루 터널 진입`, `문학지하차도 진입`, `서인천IC` …
        val walkingDest = if (isWalkingHud()) {
            HudRenderPolicy.tripleWalkingDestinationLabel(state.destName, state.remainingDestDistM)
        } else ""
        // v0.78 (WALK-DEMO-SIMPLE-TURN-01): 도보 횡단보도는 `횡단보도 건너세요.` 한 줄만 먼저 보여 준다
        val walkingCross = if (isWalkingHud()) {
            com.rokid.hud.shared.guide.WalkSimpleTurnPolicy.crosswalkCue(activeManeuver(), rawWalkInstruction(), state.nextLandmark)
        } else ""
        // v0.69 (8): 도착 화면에서는 도착지 상세 명칭(건물명·관공서명·주차장명 + 행정동)을 보여 준다
        val arrivedDetail = if (arrived && state.destDetail.isNotBlank()) state.destDetail else ""
        val structureLabel = HudRenderPolicy.tripleStructureLabel(state.structureKind, state.structureName)
        // v0.81 (TURN-ARROW-DIRECTION-LABEL-01): 화살표로 방향 안내 중이면 어느 방향인지 방면 글자를 함께 — `가정역 사거리 방면`·`봉오대로`
        //   (안내문 → 교차로명 → 랜드마크 → 도로명 → 목적지 순 폴백, 없으면 지어내지 않는다).
        // v0.89 (#3 RIGHT-PANEL-DIRECTION-TEXT-01): 화면은 항상 `○○ 방향` (음성은 `○○ 방면` — 접미만 다름)
        // v0.90 (S2-N01): 회전 통과(turnCleared) 뒤에는 지나온 스텝 랜드마크(state.landmark)를 쓰지 않고
        //   다음 회전 랜드마크(state.nextLandmark)로 폴백한다 — 지난 지명이 방면 글자에 남던 문제 수정
        val dirLabel = if (isDriving()) com.rokid.hud.shared.guide.TurnDirectionLabelPolicy.screenLabel(
            activeInstruction(), state.roadName,
            (if (state.turnCleared) "" else state.landmark).ifBlank { state.nextLandmark }, state.destName,
            // v0.92 (#3): 현재 좌표로 행정명칭 현행화·인근 랜드마크 우선 가드
            state.latitude, state.longitude,
            // v0.96 (#4): OSM destination:lanes 실제 값(laneDestinations) 속 신도시·권역 지명을 보탠다
            extraNames = state.laneDestinations,
            // v0.99 (#9): 고속도로 출구에서는 공식 지역 방면(`계양`)이 시설 POI(`계양경찰서`)보다 우선
            isHighwayExit = com.rokid.hud.shared.guide.TurnDirectionLabelPolicy.isHighwayExitContext(
                activeInstruction(), activeManeuver(), state.highwayGuideKind, state.highwayGuide
            )
        ) else ""
        turnDirectionLabelNow = dirLabel
        val isTurnArrow = centerManeuver.isNotBlank() &&
            !com.rokid.hud.shared.guide.CenterManeuverPolicy.key(centerManeuver).equals("straight", true)
        val roadText = if (eyeMinimal) "" else when {
            arrivedDetail.isNotBlank() -> arrivedDetail
            walkingCross.isNotBlank() -> walkingCross
            walkingDest.isNotBlank() -> walkingDest
            // v5.3 (#1): 탑승 중 현재 정류장 + 남은 정거장 수(`남동구청 · 3정거장 남음`)
            HudRenderPolicy.tripleTransitStopLabel(state.transitStopInfo, state.travelMode, state.iconMode).isNotBlank() ->
                HudRenderPolicy.tripleTransitStopLabel(state.transitStopInfo, state.travelMode, state.iconMode)
            // v5.3: 고속도로·IC/JC 안내(예: `경인고속도로 진입`)가 있으면 도로명 줄에 먼저 띄운다
            HudRenderPolicy.tripleHighwayGuideLabel(state.highwayGuide).isNotBlank() ->
                HudRenderPolicy.tripleHighwayGuideLabel(state.highwayGuide)
            // v0.69 (4): 고가도로 진입 / 고가도로 옆길 문구
            structureLabel.isNotBlank() -> structureLabel
            // v0.81 (TURN-ARROW-DIRECTION-LABEL-01): 회전 화살표와 한 쌍으로 방면 글자
            // v0.83 (TRIPLE-TURN-TEXT-ENHANCE-01): 방면 라벨이 안내문을 통째로 덮지 않게 핵심 지명과 병기한다
            // v0.84 (TRIPLE-ROAD-LABEL-FIT-01): 3분할 폭(145.6px ≈ 최소배율 11자)에 24자 병기가 잘리지 않게
            //   폭에 들어갈 때만 병기하고, 아니면 짧은 방면 라벨을 우선한다.
            isTurnArrow && dirLabel.isNotBlank() -> {
                val combined = com.rokid.hud.shared.guide.TurnDirectionLabelPolicy.combinedLabel(
                    activeInstruction(), dirLabel, state.nextLandmark
                ).ifBlank { dirLabel }
                val rr = HudRenderPolicy.tripleRoadRect(w, h, state.mapOnRight)
                val maxChars = ((rr[2] - rr[0]) / (HudRenderPolicy.TRIPLE_ROAD_TEXT_SIZE * 0.62f)).toInt().coerceAtLeast(1)
                if (combined.length <= maxChars) combined else dirLabel
            }
            else -> HudRenderPolicy.tripleRoadLabel(
                activeInstruction(), state.roadName, state.underpass, state.underpassName, state.highwayEntry,
                state.structureKind, state.structureName, state.locationLabel
            )
        }
        val roadRect = HudRenderPolicy.tripleRoadRect(w, h, state.mapOnRight)
        val transitStopLabelShown = HudRenderPolicy.tripleTransitStopLabel(state.transitStopInfo, state.travelMode, state.iconMode).isNotBlank()
        // v0.85 (TRIPLE-ROAD-SIGN-BOX-01): 차량 길안내(도착 전)에서 우측 안내 글자는 **도로표지판 스타일 상자**로 그린다 —
        //   속이 빈 얇은 테두리 + 방향 화살표 + 거리 + 짧은 방면명 1~2줄(실주행·모의주행 공통). 상자는 tripleRoadRect 안에만 머문다.
        val signDistRaw = effectiveStepDistance()
        val signPrecise = if (isDriving() && !isWalkingHud()) {
            com.rokid.hud.shared.guide.GpsPrecisionPolicy.hudDistanceText(signDistRaw, state.speed * 3.6f, state.accuracy)
        } else ""
        val signDistance = (signPrecise.ifBlank { formatDistance(signDistRaw) }).replace(" ", "")
        // v0.99 (#9): 고속도로 출구 문맥이면 출구명 + 공식 지역 방면을 함께 — 방면은 같은 chooseDirectionName SSOT
        val hwyExitCtx = com.rokid.hud.shared.guide.TurnDirectionLabelPolicy.isHighwayExitContext(
            activeInstruction(), activeManeuver(), state.highwayGuideKind, state.highwayGuide
        )
        val roadSignSpec = if (isDriving() && !isWalkingHud() && !arrived && !transitStopLabelShown && !eyeMinimal) {
            com.rokid.hud.shared.guide.TripleRoadSignPolicy.build(
                // v0.93 (#1): 도식 구간에서는 표지판 화살표·리본과 같은 방향 SSOT(schematic.arrowManeuver)를 쓴다
                maneuver = if (schematic != null) schematic.arrowManeuver else iconManeuver, distanceText = signDistance,
                dirLabel = dirLabel, roadName = state.roadName, fallbackText = roadText,
                ref = state.roadRef,
                // v0.92 (#2): IC 출구 이름(`부평IC 출구` 등)이 있으면 방면보다 우선 — 지어내지 않고 안내문에서만
                icLabel = com.rokid.hud.shared.guide.DoubleJctPolicy.exitLabel(activeInstruction()),
                // v0.92 (#3): 행정명칭 현행화 좌표 가드
                lat = state.latitude, lng = state.longitude,
                // v0.99 (#9): 고속도로 출구에서는 공식 지역 방면(`계양 방향`)을 둘째 줄에 병기
                areaLabel = if (hwyExitCtx) dirLabel else ""
            )
        } else null
        if (gantryOn && gantryBoard != null) {
            // v0.87: 문형(갠트리) — 회전·도로 줄 자리를 대신한다(상단 v0.71 이정표는 중복 억제)
            drawTripleGantry(canvas, w, h, gantryBoard, gantryChainOn)
        } else if (!transitTimelineOn) {
        if (roadSignSpec != null && roadSignSpec.hasContent()) {
            drawTripleRoadSignBox(canvas, roadRect, roadSignSpec)
        } else {
            val roadPaint = ringPaint().apply {
                color = hudBrightGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = if (transitStopLabelShown) HudRenderPolicy.TRIPLE_TRANSIT_STOP_TEXT_SIZE else HudRenderPolicy.TRIPLE_ROAD_TEXT_SIZE
                textAlign = Paint.Align.CENTER
            }
            if (roadText.isNotBlank()) {
                // v0.74 (CENTERFIT-01): 말줄임 대신 가운데 32% 폭에 들어오게 글자 크기를 자동 축소한다
                val roadFit = fitTextToWidth(roadText, roadPaint, roadRect[2] - roadRect[0], 0.62f)
                canvas.drawText(
                    roadFit,
                    cx, roadRect[3] - 5f, roadPaint
                )
            }
        }
        }

        // 4) 배지 줄 — 경고 한 줄(과속·카메라·보호구역…), 고속도로 · 진입 주의
        val badges = ArrayList<String>(3)
        val warn = warningBanner()
        // v6.0 G5-03: 3분할 배지 줄에서는 핵심 토큰을 앞에 둔 축약 문구를 쓴다
        if (warn != null && !(warn.priority == HudRenderPolicy.WARNING_PRIORITY_TOLLGATE && tollLine.isNotBlank())) {
            badges.add(HudRenderPolicy.tripleCompactWarning(warn.text))
        }
        // v5.0: 급커브·사고다발 주의 배지 — 더 급한 경고가 없을 때 배지 줄에 띄운다
        if (warn == null) {
            val caution = HudRenderPolicy.tripleCautionBadge(state.cautionText, state.cautionDistM)
            if (caution.isNotBlank()) badges.add(caution)
        }
        // v0.93 (#1): 다음 톨게이트 거리가 실제로 있을 때만 TG 보조 배지 (없으면 미노출, 추정 금지)
        if (isDriving() && !eyeMinimal) {
            val tg = com.rokid.hud.shared.guide.HighwaySchematicPolicy.tgBadge(state.tollDistM)
            if (tg.isNotBlank()) badges.add(tg)
        }
        val hw = HudRenderPolicy.locationBadgeText(state.locationLabel, state.roadClass, state.roadName, state.highwayGuide)
        if (hw.isNotBlank() && hw != warn?.text) badges.add(hw)
        // v0.78 (TOLLGATE-LANE-01): 요금소 500m 안 — 하이패스 차로 확인 · 30km/h 배지를 함께 띄운다
        // v0.93 (#1): 도식이 상단 자리를 쓰는 구간에서는 이 배지를 생략한다(하단 통행료 줄·TG 배지로 안내)
        if (warn == null && isDriving() && !schematicOn && HudRenderPolicy.tripleShowsTollCue(state.tollName, state.tollDistM)) {
            badges.add(com.rokid.hud.shared.guide.TollgateCuePolicy.CUE_HIPASS + " " + com.rokid.hud.shared.guide.TollgateCuePolicy.CUE_SPEED)
        }
        // v0.70 (휴게소-01): 전방 고속도로 휴게소 이름·남은 거리 배지 (예: ☕ 횡성휴게소 1.2km)
        if (state.restAreaText.isNotBlank()) badges.add(state.restAreaText)
        // v0.69 (8): 출발 단계에서는 출발지 상세 명칭을 배지로 표시한다
        // v0.77 (CLEAR-DEPART-TEXT-01): 출발을 마치면(turnCleared) 이 배지도 지운다
        if (state.currentStepIndex == 0 && state.originDetail.isNotBlank() && !state.turnCleared) badges.add("출발 ${state.originDetail}")
        if (warn == null && HudRenderPolicy.isHighwayCaution(state.highwayEntry)) badges.add("진입 주의")
        // v0.71 (EYE-01): 직선 최소 표시 구간에서는 배지 줄도 숨긴다
        if (eyeMinimal) badges.clear()
        if (badges.isNotEmpty()) {
            val badgeRow = HudRenderPolicy.tripleBadgeRect(w, h, state.mapOnRight)
            val measure = ringPaint().apply {
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = HudRenderPolicy.TRIPLE_BADGE_TEXT_SIZE
            }
            val rowW = badgeRow[2] - badgeRow[0]
            val fitted = badges.map { truncateText(it, measure, rowW - 2 * HudRenderPolicy.TRIPLE_BADGE_PAD_X) }
            val rects = HudRenderPolicy.tripleBadgeRects(w, h, fitted, state.mapOnRight)
            val blinkOn = (System.currentTimeMillis() / 600L) % 2L == 0L
            for (i in rects.indices) {
                val r = rects[i]
                val isWarnBadge = warn != null && i == 0
                val inverted = isWarnBadge && warn!!.blinking && blinkOn
                val bp = ringPaint().apply {
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    textSize = HudRenderPolicy.TRIPLE_BADGE_TEXT_SIZE
                    textAlign = Paint.Align.LEFT
                }
                if (inverted) {
                    canvas.drawRect(r[0], r[1], r[2], r[3], overspeedBgPaint)
                    bp.color = Color.BLACK
                } else {
                    canvas.drawRoundRect(r[0], r[1], r[2], r[3], 3f, 3f, roadBadgePaint)
                    bp.color = hudBrightGreen
                }
                canvas.drawText(fitted[i], r[0] + HudRenderPolicy.TRIPLE_BADGE_PAD_X, r[3] - 4.5f, bp)
            }
            if (warn != null && warn.blinking) postInvalidateDelayed(600L)
        }

        // 5) v3.2: 가까운 다다음 회전 예고 — `이어서 110m ↰` (화살표는 글자가 아니라 도형)
        // v0.76 (CENTER-CLEAR-TURN-01): 회전을 마친 직후에는 다음 회전이 이미 중앙 화살표다 — 예고를 숨긴다.
        if (!arrived && !gantryOn && !transitTimelineOn && com.rokid.hud.shared.guide.CenterTurnClearPolicy.shouldShowNextTurnPreview(
                state.turnCleared, state.nextTurnManeuver, state.nextTurnDistM
            ) && !HudRenderPolicy.tripleShowsDoubleJct(state.doubleJct) && !camChip
        ) {
            drawTripleNextTurnPreview(canvas, w, h)
        }
    }

    /** v0.77 (WALK-TRANSIT-DEMO-ICON-01 ③): 승차 수단 그림 — 가운데 안내 화살표 자리·미니맵 내 차 자리 공용. */
    private fun drawTransitVehicleGlyph(canvas: Canvas, cx: Float, cy: Float, size: Float, kind: String) {
        when (kind) {
            "subway" -> drawTripleSubwayIcon(canvas, cx, cy, size)
            "train" -> drawTripleTrainIcon(canvas, cx, cy, size)
            else -> drawTripleBusIcon(canvas, cx, cy, size)
        }
    }

    /**
     * v0.76 (TRANSIT-BOARD-ICON-01): 승차 중 수단 그림 — 버스면 버스모양, 지하철이면 지하철모양, 기차면 기차모양.
     * 가운데 구역 맨 윗줄(차선 화살표 자리)에 크게 그린다.
     */
    private fun drawTripleTransitVehicleIcon(canvas: Canvas, w: Float, h: Float) {
        val kind = HudRenderPolicy.tripleTransitVehicleKind(state.transitVehicle)
        if (kind.isEmpty()) return
        val r = HudRenderPolicy.tripleTransitVehicleRect(w, h, state.mapOnRight)
        val cx = (r[0] + r[2]) / 2f
        val cy = (r[1] + r[3]) / 2f
        val size = HudRenderPolicy.TRIPLE_TRANSIT_VEHICLE_SIZE * HudRenderPolicy.tripleCenterScale(w, h)
        when (kind) {
            "subway" -> drawTripleSubwayIcon(canvas, cx, cy, size)
            "train" -> drawTripleTrainIcon(canvas, cx, cy, size)
            else -> drawTripleBusIcon(canvas, cx, cy, size)
        }
    }

    /**
     * v0.73 (CENTER-01): 가운데 구역 맨 아래 보조 줄 — **중간 경유 지점 이름**을 글자로 표시.
     * 폰이 실제 경로 스텝에서만 만든 `state.viaPoints` 를 그대로 쓴다(지어낸 이름 없음).
     * 빈 문자열이면 그리지 않고 false 를 돌려준다(호출부가 대중교통 배너로 폴백).
     */
    private fun drawTripleViaPoints(canvas: Canvas, w: Float, h: Float): Boolean {
        val text = HudRenderPolicy.tripleViaLabel(state.viaPoints)
        if (text.isBlank()) return false
        val r = HudRenderPolicy.tripleTransitArrivalRect(w, h, state.mapOnRight)
        val scale = HudRenderPolicy.tripleCenterScale(w, h)
        val p = ringPaint().apply {
            color = hudGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 12f * scale
            textAlign = Paint.Align.CENTER
        }
        val fitted = fitTextToWidth(text, p, r[2] - r[0], 0.62f)
        if (fitted.isBlank()) return false
        val cy = (r[1] + r[3]) / 2f
        canvas.drawText(fitted, (r[0] + r[2]) / 2f, cy - (p.descent() + p.ascent()) / 2f, p)
        return true
    }

    /**
     * v3.5: 대중교통 실시간 도착 한 줄 — `72번 · 3분 후 도착` / `1호선 인천행 · 2분 후`.
     * 가운데 구역 맨 아래(다다음 회전 예고 아래·상태줄 위)에 밝은 초록 굵게 그린다.
     */
    private fun drawTripleTransitArrival(canvas: Canvas, w: Float, h: Float) {
        // v5.3: 승차 안내(`🚏 … 72번 버스 탑승`)가 있으면 그것을 먼저, 없으면 실시간 도착 한 줄
        val text = HudRenderPolicy.tripleTransitBannerText(state.transitBoardText, state.transitArrivalText)
        if (!HudRenderPolicy.tripleShowsTransitArrival(text)) return
        val r = HudRenderPolicy.tripleTransitArrivalRect(w, h, state.mapOnRight)
        val scale = HudRenderPolicy.tripleCenterScale(w, h)
        val p = ringPaint().apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            // v5.3: 승차 배너처럼 긴 글은 줄 안에 들어오게 크기를 줄인다
            textSize = HudRenderPolicy.tripleTransitBannerTextSize(text) * scale
            textAlign = Paint.Align.CENTER
        }
        val fitted = fitTextToWidth(text, p, r[2] - r[0], 0.62f)
        val cy = (r[1] + r[3]) / 2f
        canvas.drawText(fitted, (r[0] + r[2]) / 2f, cy - (p.descent() + p.ascent()) / 2f, p)
    }

    /**
     * v5.0: 신호등 배지 한 줄 — `[▲ 진행 12s]` / `[■ 정지 25s]` / `[● 황색]`.
     * 안경은 단색 녹색만 표시하므로 색 대신 아이콘+남은 초로 구분한다(대중교통 도착 줄과 같은 자리).
     */
    private fun drawTripleSignalBadge(canvas: Canvas, w: Float, h: Float) {
        // v0.82 (#12): 방향/라벨(직진·좌회전·3현시) 병기 + 왼쪽 칸 빈 슬롯(etaDuration) 자리로 이동 — 카메라 칩과 동시 표시 가능
        val text = HudRenderPolicy.tripleSignalBadgeWithLabel(state.signalState, state.signalRemainSec, state.signalEstimated, state.signalLabel)
        if (text.isBlank()) return
        val r = HudRenderPolicy.tripleSignalBadgeRect(w, h)
        val scale = HudRenderPolicy.tripleLeftVScale(w, h)
        val cx = (r[0] + r[2]) / 2f
        val cy = (r[1] + r[3]) / 2f
        val p = ringPaint().apply {
            color = hudMapGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = HudRenderPolicy.TRIPLE_SIGNAL_TEXT_SIZE * scale
            textAlign = Paint.Align.CENTER
        }
        // 어두운 바탕 상자 + 밝은 글자 — 왼쪽 칸 슬롯 안에서만 그린다(가로 넘침은 글자 축소로 맞춘다)
        val fitted = fitTextToWidth(text, p, r[2] - r[0] - 8f, 0.62f)
        val tw = (p.measureText(fitted) + 10f).coerceAtMost(r[2] - r[0])
        val boxH = (r[3] - r[1]) - 2f
        canvas.drawRoundRect(cx - tw / 2f, cy - boxH / 2f, cx + tw / 2f, cy + boxH / 2f, 3f, 3f, roadBadgePaint)
        canvas.drawText(fitted, cx, cy - (p.descent() + p.ascent()) / 2f, p)
    }

    /**
     * v5.0: 아치형 터널 입구 포털 그래픽 — `∩` 아치 외곽 + 내부 원근 선 + 진행 화살표.
     * 글자만이 아니라 한눈에 터널 입구임을 알 수 있게 도형으로 그린다(단색 녹색 #00FF66).
     */
    // ── v0.87 (CONFUSING-TWO-LAYER-ICON-01): C · 솔리드 실루엣 지형물 아이콘 ──────────────────────────
    // 레퍼런스 downloads/balni-navi-style-C-solid.png — 순수 #000000 바탕, 고대비 녹색 면 채움 + 검정 네거티브 컷아웃 화살표.
    // 모든 도형은 tripleTunnelPortalRect 안에만 머문다.

    /** 지금 상태의 솔리드 실루엣 스펙 — 옆길 음성 안내면 화살표도 옆길(음성·그림 동기화). */
    private fun solidStructureSpec(): com.rokid.hud.shared.guide.StructureSolidIconPolicy.IconSpec? =
        com.rokid.hud.shared.guide.StructureSolidIconPolicy.resolve(
            structureKind = state.structureKind,
            underpass = state.underpass,
            highwayEntry = state.highwayEntry,
            highwayGuideSide = state.highwayGuideSide,
            maneuver = activeManeuver(),
            instruction = activeInstruction(),
            roadName = state.roadName
        )

    private fun solidGreen(): Paint = ringPaint().apply {
        style = Paint.Style.FILL
        color = com.rokid.hud.shared.guide.StructureSolidIconPolicy.SOLID_FILL_COLOR
    }

    private fun solidDimGreen(): Paint = ringPaint().apply {
        style = Paint.Style.FILL
        color = hudGreen
        alpha = 110
    }

    private fun solidBlack(): Paint = ringPaint().apply {
        style = Paint.Style.FILL
        color = com.rokid.hud.shared.guide.StructureSolidIconPolicy.CUTOUT_COLOR
    }

    /** 컷아웃 화살표(검정) — [cx],[cy] 중심, 높이 [h], [rotDeg] 회전. v0.88: 비교 도식용 [widthScale] 폭 배율. */
    private fun drawSolidCutoutArrow(canvas: Canvas, cx: Float, cy: Float, h: Float, rotDeg: Float = 0f, widthScale: Float = 0.78f) {
        val pts = com.rokid.hud.shared.guide.StructureSolidIconPolicy.cutoutArrowPoints()
        val half = h / 2f
        canvas.save()
        canvas.rotate(rotDeg, cx, cy)
        val p = ringPath()
        var i = 0
        while (i < pts.size) {
            val x = cx + pts[i] * half * widthScale
            val y = cy + pts[i + 1] * half
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            i += 2
        }
        p.close()
        canvas.drawPath(p, solidBlack())
        canvas.restore()
    }

    /** 녹색 솔리드 화살표(위쪽) — 옆길 강조용. [cx],[cy] 중심, [h] 높이. */
    private fun drawSolidGreenArrow(canvas: Canvas, cx: Float, cy: Float, h: Float) {
        val pts = com.rokid.hud.shared.guide.StructureSolidIconPolicy.cutoutArrowPoints()
        val half = h / 2f
        val p = ringPath()
        var i = 0
        while (i < pts.size) {
            val x = cx + pts[i] * half * 0.78f
            val y = cy + pts[i + 1] * half
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            i += 2
        }
        p.close()
        canvas.drawPath(p, solidGreen())
    }

    /** v0.88 (STRUCTURE-COMPARE-SOLID-C-01): 흐린 녹색 솔리드 화살표(비진행 쪽) — [cx],[cy] 중심, [h] 높이. */
    private fun drawSolidDimGreenArrow(canvas: Canvas, cx: Float, cy: Float, h: Float) {
        val pts = com.rokid.hud.shared.guide.StructureSolidIconPolicy.cutoutArrowPoints()
        val half = h / 2f
        val p = ringPath()
        var i = 0
        while (i < pts.size) {
            val x = cx + pts[i] * half * 0.78f
            val y = cy + pts[i + 1] * half
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            i += 2
        }
        p.close()
        canvas.drawPath(p, solidDimGreen())
    }

    /**
     * v0.90 (#4 UNDERPASS-OVERPASS-SIDE-CLARITY-01): 진입 그림 옆의 **흐린 옆길 힌트 화살표** —
     * 진입 시 옆길 화살표를 생략하지 않고 흐리게만 표시한다(흑·녹 2색만 사용).
     */
    private fun drawSolidSideHintArrow(canvas: Canvas, cx: Float, cy: Float, h: Float) {
        val pts = com.rokid.hud.shared.guide.StructureSolidIconPolicy.cutoutArrowPoints()
        val half = h / 2f
        val p = ringPath()
        var i = 0
        while (i < pts.size) {
            val x = cx + pts[i] * half * 0.78f
            val y = cy + pts[i + 1] * half
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            i += 2
        }
        p.close()
        val paint = ringPaint().apply {
            style = Paint.Style.FILL
            color = com.rokid.hud.shared.guide.StructureSolidIconPolicy.SOLID_FILL_COLOR
            alpha = com.rokid.hud.shared.guide.StructureSolidIconPolicy.SIDE_HINT_ALPHA
        }
        canvas.drawPath(p, paint)
    }

    /** v0.90 (#4): 금지(비진행) 갈래 X 표시 — **검정 컷아웃만** 사용(별도 경고색 금지, 흑·녹 2색). */
    private fun drawSolidCutoutX(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        val paint = ringPaint().apply {
            style = Paint.Style.STROKE
            strokeWidth = (size * 0.24f).coerceAtLeast(1.6f)
            strokeCap = Paint.Cap.ROUND
            color = com.rokid.hud.shared.guide.StructureSolidIconPolicy.CUTOUT_COLOR
        }
        val hh = size / 2f
        canvas.drawLine(cx - hh, cy - hh, cx + hh, cy + hh, paint)
        canvas.drawLine(cx + hh, cy - hh, cx - hh, cy + hh, paint)
    }

    // ── v0.93 (#1 HWY-TMAP-SIGNBOARD-SCHEMATIC-01): TMAP식 굵은 분기·합류·터널 도식 + 반전 배지 ──

    /** 지금 상태가 고속·지하차도·고가 도식 구간인지 — 방향 SSOT(좌/우)는 HighwaySchematicPolicy 하나가 정한다. */
    private fun schematicNow(): com.rokid.hud.shared.guide.HighwaySchematicPolicy.Schematic? {
        if (!isDriving() || isWalkingHud()) return null
        return com.rokid.hud.shared.guide.HighwaySchematicPolicy.resolve(
            highwayGuideKind = state.highwayGuideKind, highwayEntry = state.highwayEntry,
            highwayGuideSide = state.highwayGuideSide, underpass = state.underpass,
            structureKind = state.structureKind, maneuver = tripleCenterManeuver()
        )
    }

    /** v0.93 (#1): 속 채운 반전 배지 — 밝은 면 + 검정 링 + 검정 글자(단색 녹색 LED 대비 극대화). */
    private fun drawInvertedBadge(canvas: Canvas, left: Float, top: Float, w: Float, h: Float, text: String) {
        if (w < 4f || h < 4f || text.isBlank()) return
        val bg = ringPaint().apply { style = Paint.Style.FILL; color = hudBrightGreen }
        canvas.drawRoundRect(left, top, left + w, top + h, 3.2f, 3.2f, bg)
        val ring = ringPaint().apply { style = Paint.Style.STROKE; strokeWidth = 1.2f; color = Color.BLACK; alpha = 255 }
        canvas.drawRoundRect(left + 1.5f, top + 1.5f, left + w - 1.5f, top + h - 1.5f, 2.2f, 2.2f, ring)
        val tp = ringPaint().apply {
            color = Color.BLACK
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = h * 0.62f
            textAlign = Paint.Align.CENTER
        }
        tp.textSize = HudRenderPolicy.fitTextSize(tp.textSize, tp.measureText(text), w - 5f, 0.45f)
        canvas.drawText(text, left + w / 2f, top + h / 2f - (tp.descent() + tp.ascent()) / 2f, tp)
    }

    /**
     * v0.93 (#1): **TMAP식 굵은 도식** — 메인 기동 칸(큰 도식, `withBadge=true`)과 표지판 카드 왼쪽 글리프
     * (`withBadge=false`, 초소형)가 **같은 함수·같은 방향 SSOT** 를 쓴다. `[l,t,r,b]` 상자 안에만 머문다.
     *
     * 발니님 손그림 확정(2026-12-31 21:41): 지하차도 진입(`underpass_in`)의 비선택 지상 옆길은
     * **화살표·라벨·가운데 점선 없이, 진입 차로 오른쪽 외곽선과 같은 기울기(평행)의 외곽선 2줄만** 그린다.
     */
    private fun drawHighwaySchematic(
        canvas: Canvas,
        l: Float, t: Float, r: Float, b: Float,
        s: com.rokid.hud.shared.guide.HighwaySchematicPolicy.Schematic,
        withBadge: Boolean
    ) {
        val bw = r - l
        val bh = b - t
        if (bw < 6f || bh < 6f || !s.active) return
        val u = (bh / 50f).coerceIn(0.28f, 1.35f)
        val cx = (l + r) / 2f
        val bottom = b
        val top = t
        val badgeOnLeft = s.side >= 0
        val gcx = cx + if (withBadge) (if (badgeOnLeft) 10f * u else -10f * u) else 0f
        val hw = bw * 0.30f
        val bright = ringPaint().apply {
            style = Paint.Style.STROKE; strokeWidth = com.rokid.hud.shared.guide.HighwaySchematicPolicy.STROKE_SOLID * u
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = hudBrightGreen
        }
        val ramp = ringPaint().apply {
            style = Paint.Style.STROKE; strokeWidth = com.rokid.hud.shared.guide.HighwaySchematicPolicy.STROKE_RAMP * u
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = hudBrightGreen
        }
        val dim = ringPaint().apply {
            style = Paint.Style.STROKE; strokeWidth = com.rokid.hud.shared.guide.HighwaySchematicPolicy.STROKE_DIM * u
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = hudGreen; alpha = 120
        }
        val divider = ringPaint().apply {
            style = Paint.Style.STROKE; strokeWidth = com.rokid.hud.shared.guide.HighwaySchematicPolicy.STROKE_DIVIDER * u
            color = hudGreen; alpha = 80
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(3.2f * u + 0.6f, 3.0f * u + 0.6f), 0f)
        }
        val fill = ringPaint().apply { style = Paint.Style.FILL; color = hudBrightGreen }
        val headDim = ringPaint().apply { style = Paint.Style.FILL; color = hudGreen; alpha = 130 }
        val head = com.rokid.hud.shared.guide.HighwaySchematicPolicy.ARROWHEAD * u
        when (s.kind) {
            com.rokid.hud.shared.guide.HighwaySchematicPolicy.KIND_HWY_ENTER -> {
                // 본선(비선택)은 흐리게: 두 차선 + 가운데 점선
                val m1 = gcx - hw * 0.30f
                val m2 = gcx + hw * 0.30f
                canvas.drawLine(m1, bottom, m1, top, dim)
                canvas.drawLine(m2, bottom, m2, top, dim)
                canvas.drawLine(gcx, bottom, gcx, top, divider)
                // 진입 램프(선택) — 밝고 굵게 본선 가운데로 합류
                val sx = gcx + s.side * hw * 1.05f
                val rampPath = ringPath().apply {
                    moveTo(sx, bottom)
                    cubicTo(sx, bottom - bh * 0.38f, gcx + s.side * hw * 0.10f, bottom - bh * 0.52f, gcx, top + head + 1f)
                }
                canvas.drawPath(rampPath, ramp)
                forkArrowHead(canvas, gcx, top + head + 1f, 0f, -1f, head, fill)
            }
            com.rokid.hud.shared.guide.HighwaySchematicPolicy.KIND_HWY_EXIT -> {
                // 본선(비선택) — 흐린 직진 화살 (계속 가는 길)
                val mx = gcx - s.side * hw * 0.34f
                canvas.drawLine(mx - hw * 0.22f, bottom, mx - hw * 0.22f, top + head * 0.5f, dim)
                canvas.drawLine(mx + hw * 0.22f, bottom, mx + hw * 0.22f, top + head * 0.5f, dim)
                canvas.drawLine(mx, bottom, mx, top + head, dim)
                forkArrowHead(canvas, mx, top + head, 0f, -1f, head * 0.78f, headDim)
                // 출구 램프(선택) — 본선 아래에서 바깥 위로 발산
                val ex = gcx + s.side * hw * 0.74f
                val rampPath = ringPath().apply {
                    moveTo(mx + s.side * hw * 0.16f, bottom)
                    cubicTo(mx + s.side * hw * 0.20f, bottom - bh * 0.34f, gcx + s.side * hw * 0.40f, bottom - bh * 0.44f, ex, top + head + 1f)
                }
                canvas.drawPath(rampPath, ramp)
                forkArrowHead(canvas, ex, top + head + 1f, s.side * 0.72f, -1f, head, fill)
            }
            com.rokid.hud.shared.guide.HighwaySchematicPolicy.KIND_HWY_MERGE -> {
                // 두 차로가 위에서 하나로 — 우리 차로(선택) 밝게, 옆 차로 흐리게
                val ox = gcx - s.side * hw * 0.55f
                canvas.drawLine(ox, bottom, gcx, top + head + 1f, dim)
                val our = gcx + s.side * hw * 0.55f
                val mergePath = ringPath().apply {
                    moveTo(our, bottom)
                    cubicTo(our, bottom - bh * 0.40f, gcx + s.side * hw * 0.20f, bottom - bh * 0.52f, gcx, top + head + 1f)
                }
                canvas.drawPath(mergePath, ramp)
                forkArrowHead(canvas, gcx, top + head + 1f, 0f, -1f, head, fill)
            }
            com.rokid.hud.shared.guide.HighwaySchematicPolicy.KIND_UNDERPASS_IN -> {
                // 터널 입구 아치(∩) + 안으로 들어가는 굵은 ↑ (뒤로 가는 ↓ 금지)
                val aw = hw * 0.72f
                val baseY = bottom - bh * 0.04f
                val springY = top + bh * 0.46f
                val leftBot = gcx - aw * 1.10f
                val rightBot = gcx + aw * 1.10f
                val outerArch = ringPath().apply {
                    moveTo(leftBot, baseY)
                    lineTo(gcx - aw, springY)
                    cubicTo(gcx - aw, top + bh * 0.04f, gcx + aw, top + bh * 0.04f, gcx + aw, springY)
                    lineTo(rightBot, baseY)
                }
                canvas.drawPath(outerArch, ringPaint().apply {
                    style = Paint.Style.STROKE; strokeWidth = 4.4f * u; strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND; color = hudBrightGreen
                })
                val innerArch = ringPath().apply {
                    moveTo(gcx - aw * 0.68f, baseY)
                    lineTo(gcx - aw * 0.62f, springY)
                    cubicTo(gcx - aw * 0.62f, top + bh * 0.20f, gcx + aw * 0.62f, top + bh * 0.20f, gcx + aw * 0.62f, springY)
                    lineTo(gcx + aw * 0.68f, baseY)
                }
                canvas.drawPath(innerArch, dim)
                // 앞으로(↑) 터널 안으로 들어가는 굵은 화살표
                canvas.drawLine(gcx, baseY, gcx, top + bh * 0.46f, ramp)
                forkArrowHead(canvas, gcx, top + bh * 0.46f, 0f, -1f, head, fill)
                // ★ 발니님 손그림 확정: 비선택 지상 옆길은 화살표·라벨·가운데 점선 없이
                //   진입 차로 오른쪽 외곽선과 같은 기울기(평행)로 나란히 올라가는 외곽선 2줄만.
                val dx = (gcx + aw) - rightBot
                val dy = springY - baseY
                val len = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(0.001f)
                val nx = -dy / len
                val ny = dx / len
                for (k in 1..com.rokid.hud.shared.guide.HighwaySchematicPolicy.UNDERPASS_ENTRY_SIDE_LINES) {
                    val off = (3.0f + (k - 1) * 3.2f) * u
                    canvas.drawLine(rightBot + nx * off, baseY + ny * off, gcx + aw + nx * off, springY + ny * off, dim)
                }
            }
            com.rokid.hud.shared.guide.HighwaySchematicPolicy.KIND_UNDERPASS_SIDE -> {
                // 비선택 지하차도(흐린 아치 + 흐린 ↓) — 반대쪽
                val ux = gcx - s.side * hw * 0.72f
                val aw = hw * 0.56f
                val springY = top + bh * 0.34f
                val arch = ringPath().apply {
                    moveTo(ux - aw * 1.10f, bottom - bh * 0.06f)
                    lineTo(ux - aw * 0.86f, springY + bh * 0.16f)
                    cubicTo(ux - aw * 0.86f, springY, ux + aw * 0.86f, springY, ux + aw * 0.86f, springY + bh * 0.16f)
                    lineTo(ux + aw * 1.10f, bottom - bh * 0.06f)
                }
                canvas.drawPath(arch, dim)
                canvas.drawLine(ux, springY + bh * 0.26f, ux, bottom - bh * 0.24f, dim)
                forkArrowHead(canvas, ux, bottom - bh * 0.24f, 0f, 1f, head * 0.60f, headDim)
                // 선택 = 지상 옆길: 굵은 ↗ (35°) 화살표
                val sx = gcx + s.side * hw * 0.16f
                val ex = gcx + s.side * hw * 0.72f
                val rampPath = ringPath().apply {
                    moveTo(sx, bottom)
                    cubicTo(sx, bottom - bh * 0.30f, ex - s.side * hw * 0.30f, top + bh * 0.52f, ex, top + bh * 0.36f)
                }
                canvas.drawPath(rampPath, ramp)
                val ang = Math.toRadians(35.0)
                forkArrowHead(
                    canvas, ex, top + bh * 0.36f,
                    s.side * kotlin.math.sin(ang).toFloat(), -kotlin.math.cos(ang).toFloat(), head, fill
                )
            }
            com.rokid.hud.shared.guide.HighwaySchematicPolicy.KIND_OVERPASS_IN -> {
                // 상판(밝은 막대) + 교각(흐림) + 왼쪽 아래에서 올라와 상판을 지나 ↑
                val deckY = top + bh * 0.34f
                val deckH = 4.8f * u
                val deckL = gcx - hw * 0.20f
                val deckR = gcx + hw * 1.00f
                canvas.drawRoundRect(deckL, deckY, deckR, deckY + deckH, 1.6f, 1.6f, fill)
                val p1 = gcx + hw * 0.30f
                val p2 = gcx + hw * 0.70f
                canvas.drawRect(p1, deckY + deckH, p1 + 2.4f * u, bottom - 2.4f * u, dim)
                canvas.drawRect(p2, deckY + deckH, p2 + 2.4f * u, bottom - 2.4f * u, dim)
                // 비선택 지상 도로(흐린 점선 + 흐린 →)
                canvas.drawLine(deckL, bottom - 1.6f * u, deckR, bottom - 1.6f * u, divider)
                forkArrowHead(canvas, deckR - 2f * u, bottom - 1.6f * u, 1f, 0f, head * 0.5f, headDim)
                // 선택 램프: 아래 왼쪽에서 올라와 상판 위로
                val rx0 = gcx - hw * 0.86f
                val rx1 = gcx - hw * 0.16f
                val rampPath = ringPath().apply {
                    moveTo(rx0, bottom - 1.6f * u)
                    cubicTo(rx0, bottom - bh * 0.44f, rx1, bottom - bh * 0.52f, rx1, deckY + deckH + 2f)
                }
                canvas.drawPath(rampPath, ramp)
                canvas.drawLine(rx1, deckY + deckH + 2f, rx1, top + head + 1f, ramp)
                forkArrowHead(canvas, rx1, top + head + 1f, 0f, -1f, head, fill)
            }
            com.rokid.hud.shared.guide.HighwaySchematicPolicy.KIND_OVERPASS_SIDE -> {
                // 비선택 고가: 흐린 상판 + 교각(위쪽)
                val deckY = top + bh * 0.18f
                val deckH = 4.6f * u
                canvas.drawRoundRect(gcx - hw * 1.02f, deckY, gcx + hw * 1.02f, deckY + deckH, 1.6f, 1.6f, dim)
                val p1 = gcx - hw * 0.72f
                val p2 = gcx + hw * 0.58f
                canvas.drawRect(p1, deckY + deckH, p1 + 2.4f * u, bottom - 3f * u, dim)
                canvas.drawRect(p2, deckY + deckH, p2 + 2.4f * u, bottom - 3f * u, dim)
                // 선택 = 아래 지상길: 굵은 직진 ↑
                canvas.drawLine(gcx, bottom, gcx, top + bh * 0.64f, ramp)
                forkArrowHead(canvas, gcx, top + bh * 0.64f, 0f, -1f, head, fill)
            }
        }
        if (withBadge) {
            val latin = s.badge.length <= 2 && s.badge.all { it.code < 128 }
            val badgeW = (if (latin) 24f else 29f) * u
            val badgeH = 16f * u
            val bx = if (badgeOnLeft) l + 0.5f * u else r - badgeW - 0.5f * u
            drawInvertedBadge(canvas, bx, t + 0.5f * u, badgeW, badgeH, s.badge)
        }
    }

    /**
     * v0.93 (#1): 메인 칸에 큰 도식이 올라가면 위쪽 중복 미니 그림 자리에 **실제 도로 위험·주의 데이터(결빙 등)가
     * 있을 때만** 삼각 주의 아이콘 + 구간명 + 남은 거리(반전 박스·숫자 가운데 정렬)를 그린다(추정 금지).
     */
    private fun drawTripleSchematicHazardStrip(
        canvas: Canvas, w: Float, h: Float,
        hazard: com.rokid.hud.shared.guide.HighwaySchematicPolicy.Hazard
    ) {
        val r = HudRenderPolicy.tripleTunnelPortalRect(w, h, state.mapOnRight)
        val u = HudRenderPolicy.tripleCenterScale(w, h)
        val cy = (r[1] + r[3]) / 2f
        val triH = (r[3] - r[1]) - 4f
        val triW = triH * 0.95f
        val tl = r[0] + 2f
        val tri = ringPath().apply {
            moveTo(tl + triW / 2f, cy - triH / 2f)
            lineTo(tl + triW, cy + triH / 2f)
            lineTo(tl, cy + triH / 2f)
            close()
        }
        canvas.drawPath(tri, ringPaint().apply {
            style = Paint.Style.STROKE; strokeWidth = 2.6f; color = hudBrightGreen; strokeJoin = Paint.Join.ROUND
        })
        val ex = tl + triW / 2f
        val ep = ringPaint().apply { style = Paint.Style.FILL; color = hudBrightGreen }
        canvas.drawRoundRect(ex - 1.5f, cy - triH * 0.10f, ex + 1.5f, cy + triH * 0.20f, 1.2f, 1.2f, ep)
        canvas.drawCircle(ex, cy + triH * 0.31f, 1.7f, ep)
        // 구간명(실제 데이터 문구) — 그 아래 반전 박스에 남은 거리 숫자 가운데 정렬
        val textLeft = tl + triW + 5f
        val maxW = r[2] - textLeft - 1f
        val namePaint = ringPaint().apply {
            color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 11.5f * u; textAlign = Paint.Align.LEFT
        }
        val name = fitTextToWidth(hazard.text, namePaint, maxW, 0.62f)
        canvas.drawText(name, textLeft, cy - 3.5f * u, namePaint)
        val boxW = minOf(maxW, 58f * u)
        val boxTop = cy + 1f
        val boxH = 15.5f * u
        canvas.drawRoundRect(textLeft, boxTop, textLeft + boxW, boxTop + boxH, 2.5f, 2.5f,
            ringPaint().apply { style = Paint.Style.FILL; color = hudBrightGreen })
        val numPaint = ringPaint().apply {
            color = Color.BLACK; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 12f * u; textAlign = Paint.Align.CENTER
        }
        val num = com.rokid.hud.shared.guide.HighwaySchematicPolicy.hazardDistanceLabel(hazard.distM)
        numPaint.textSize = HudRenderPolicy.fitTextSize(numPaint.textSize, numPaint.measureText(num), boxW - 5f, 0.6f)
        canvas.drawText(num, textLeft + boxW / 2f, boxTop + boxH / 2f - (numPaint.descent() + numPaint.ascent()) / 2f, numPaint)
    }

    // ── v0.93 (#2 BOTTOM-ONLY-PERSPECTIVE-LANE-01): 하단 전용 원근 3차선 유도 리본 모드 ──

    /**
     * 원근 3차선 모드로 자동 전환할지 — `⚙️ 설정`이 `항상 3분할`이면 절대 켜지지 않고,
     * 고속 IC/JC·진입/진출·지하/고가·헷갈리는 다차로 분기에서만 켜진다(구간을 지나면 자동으로 3분할 복귀).
     */
    private fun perspectiveModeActive(): Boolean {
        if (!state.perspectiveLaneAuto) return false
        if (!isDriving() || isWalkingHud() || isArrivedScreen() || state.instruction.isBlank()) return false
        if (state.indoorParking || !state.v5ExtrasEnabled) return false
        if (eyeMinimalNow()) return false
        // v0.94: 고가도로·지하차도·고속 진입(및 출구 직후 연속 회전)은 우측 칸 전용 POV 도식이 우선한다
        if (rightPovNow() != null) return false
        return com.rokid.hud.shared.guide.PerspectiveLanePolicy.autoTrigger(
            highwayGuideKind = state.highwayGuideKind, highwayEntry = state.highwayEntry,
            underpass = state.underpass, structureKind = state.structureKind,
            lanePublic = state.lanePublic, laneTurns = state.laneTurns,
            maneuver = tripleCenterManeuver(), distToNextStep = effectiveStepDistance(),
            speedKmh = (state.speed * 3.6f).toDouble(), nextTurnCaution = state.nextTurnCaution
        )
    }

    /** v0.93 (#2): 원근 모드 공용 — 표지판 카드·리본·차로 화살표가 함께 쓰는 방향 SSOT 기동 */
    private fun perspectiveSsotManeuver(): String {
        val sch = if (state.v5ExtrasEnabled) schematicNow() else null
        return sch?.arrowManeuver ?: tripleCenterManeuver()
    }

    private fun drawPerspectiveZone(canvas: Canvas, w: Float, h: Float) {
        val maneuver = perspectiveSsotManeuver()
        val spec = com.rokid.hud.shared.guide.PerspectiveLanePolicy.buildLaneSpec(
            lanePublic = state.lanePublic, laneTurns = state.laneTurns,
            maneuver = maneuver, laneDestinations = state.laneDestinations
        )
        drawPerspectiveRoad(canvas, w, h, spec)
        // v0.97 (#3 `v0.97-MAP-LANDMARK-APARTMENT-ICON-01`): 하단 교차로 영역(compact 회전 차선)에만
        //   주요 아파트 픽토그램 + 축약 이름 최대 2곳(상단 순검정 유지 · 속도/카드/화살표와 겹침 0).
        if (spec.compact) drawPerspectiveApartmentChips(canvas, w, h)
        drawPerspectiveCard(canvas, w, h, spec)
        // 조건부 TG 보조 배지 — 실제 다음 톨게이트 거리가 있을 때만
        val tg = com.rokid.hud.shared.guide.HighwaySchematicPolicy.tgBadge(state.tollDistM)
        if (tg.isNotBlank()) {
            val tr = HudRenderPolicy.perspTgRect(w, h, state.batteryBottom)
            val border = ringPaint().apply { style = Paint.Style.STROKE; strokeWidth = 1.5f; color = hudGreen }
            canvas.drawRoundRect(tr[0], tr[1], tr[2], tr[3], 3f, 3f, border)
            val tp = ringPaint().apply {
                color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = (tr[3] - tr[1]) * 0.68f; textAlign = Paint.Align.CENTER
            }
            tp.textSize = HudRenderPolicy.fitTextSize(tp.textSize, tp.measureText(tg), tr[2] - tr[0] - 6f, 0.6f)
            canvas.drawText(tg, (tr[0] + tr[2]) / 2f, (tr[1] + tr[3]) / 2f - (tp.descent() + tp.ascent()) / 2f, tp)
        }
        // 차선 요약(공개 차선 자료 있을 때만 — 지어내지 않는다)
        if (state.lanePublic) {
            val summary = HudRenderPolicy.tripleLaneSummaryLabel(state.laneTurns, state.laneManeuver(), state.laneOffset)
            if (summary.isNotBlank()) {
                val lr = HudRenderPolicy.perspLaneLabelRect(w, h, state.batteryBottom)
                val lp = ringPaint().apply {
                    color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    textSize = (lr[3] - lr[1]) * 0.86f; textAlign = Paint.Align.CENTER
                }
                canvas.drawText(
                    fitTextToWidth(summary, lp, lr[2] - lr[0], 0.62f),
                    (lr[0] + lr[2]) / 2f, lr[3] - 2.5f, lp
                )
            }
        }
        // 2단 `이어서 ○○` / 주의요망 예고 — 실제 다음 회전이 있을 때만
        val chain = HudRenderPolicy.tripleChainNextText(state.nextTurnDistM, state.nextTurnManeuver, state.nextTurnInstruction)
        if (chain.isNotBlank() && !state.turnCleared) {
            val cr = HudRenderPolicy.perspChainRect(w, h, state.batteryBottom)
            val base = if (state.nextTurnCaution) "주의요망 · $chain" else chain
            val cp = ringPaint().apply {
                color = if (state.nextTurnCaution) hudBrightGreen else hudGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = (cr[3] - cr[1]) * 0.72f; textAlign = Paint.Align.CENTER
            }
            canvas.drawText(
                fitTextToWidth(base, cp, cr[2] - cr[0], 0.50f),
                (cr[0] + cr[2]) / 2f, cr[3] - 2f, cp
            )
        }
    }

    /**
     * v0.93 (#2): **원근 3차선 도로 + 밝게 채운 추천 차로 리본 + 1~3차로 화살표** — 가운데 구역(하단 띠 안)에만 그린다.
     * 리본이 휘는 쪽·각 차로 화살표·표지판 카드 화살표는 모두 [PerspectiveLanePolicy.LaneSpec] 하나(SSOT)를 쓴다.
     * 노면 목적지 글자는 무료 API 가 실제 제공(`laneDestinations`)할 때만 그린다.
     */
    private fun drawPerspectiveRoad(
        canvas: Canvas, w: Float, h: Float,
        spec: com.rokid.hud.shared.guide.PerspectiveLanePolicy.LaneSpec
    ) {
        val r = HudRenderPolicy.perspRoadRect(w, h)
        // v0.96 (#2 `v0.96-TURN-LANE-CURVED-SHORT-RIBBON-01`): 회전 임박(좌/우/유턴)이면 긴 직선 사다리꼴 대신
        //   **짧은 3차로 진입 스트립 + 교차로 도식(+) + 굵은 곡선 화살표**로 그린다.
        if (spec.compact) {
            drawCompactTurnLane(canvas, r, spec)
            return
        }
        val l = r[0]; val rt = r[2]; val top = r[1]; val bottom = r[3]
        val cx = (l + rt) / 2f
        val vx = cx + spec.side * 12f
        // v0.95 (#5 SHORT-TURN-LANE-HIGHLIGHT-01): 회전 임박 모드에서는 각 차선을 짧게 압축한다
        val compact = spec.compact
        val vy = if (compact) bottom - (bottom - top) * 0.52f else top + 16f
        val laneW = minOf((rt - l) * 0.30f, 58f)
        val bottomXs = FloatArray(4) { i -> cx + (i - 1.5f) * laneW }
        val topXs = FloatArray(4) { i -> vx + (i - 1.5f) * 3.4f }
        val edge = ringPaint().apply {
            style = Paint.Style.STROKE; strokeWidth = if (compact) 2.0f else 2.2f; color = hudGreen
            alpha = if (compact) 150 else 200
            strokeCap = Paint.Cap.ROUND
        }
        val dash = ringPaint().apply {
            style = Paint.Style.STROKE; strokeWidth = 1.6f; color = hudGreen; alpha = if (compact) 85 else 120
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(6f, 5f), 0f)
        }
        // 차로 바깥 가장자리 2줄 + 차로 구분 점선 2줄
        canvas.drawLine(bottomXs[0], bottom, topXs[0], vy, edge)
        canvas.drawLine(bottomXs[3], bottom, topXs[3], vy, edge)
        if (!compact) {
            canvas.drawLine(bottomXs[1], bottom, topXs[1], vy, dash)
            canvas.drawLine(bottomXs[2], bottom, topXs[2], vy, dash)
        }
        // 밝게 채운 추천(회전) 차로 리본 — 회전 임박 모드에서는 회전 차선 하나만 진하게
        val ri = spec.ribbonIndex.coerceIn(0, 2)
        val ribbon = ringPath().apply {
            moveTo(bottomXs[ri], bottom)
            lineTo(topXs[ri], vy)
            lineTo(topXs[ri + 1], vy)
            lineTo(bottomXs[ri + 1], bottom)
            close()
        }
        canvas.drawPath(ribbon, ringPaint().apply { style = Paint.Style.FILL; color = hudBrightGreen })
        // 1~3차로 화살표 + (실제 제공 시에만) 노면 목적지 글자
        val arrowY = bottom - 18f
        val t = ((bottom - arrowY) / (bottom - vy).coerceAtLeast(1f)).coerceIn(0f, 1f)
        for (i in 0 until 3) {
            val xa = bottomXs[i] + (topXs[i] - bottomXs[i]) * t
            val xb = bottomXs[i + 1] + (topXs[i + 1] - bottomXs[i + 1]) * t
            val lcx = (xa + xb) / 2f
            val code = spec.laneArrows.getOrElse(i) { "" }
            if (code.isNotBlank()) {
                if (i == ri) {
                    drawTripleLaneShape(canvas, lcx, arrowY, code, Color.BLACK, if (compact) 5.6f else 4.4f)
                } else {
                    drawTripleLaneShape(canvas, lcx, arrowY, code, hudGreen.let { alphaScale(it, if (compact) 0.35f else 0.75f) }, if (compact) 2.0f else 2.4f)
                }
            }
            val dest = spec.laneDestinations.getOrElse(i) { "" }
            if (dest.isNotBlank()) {
                val dp = ringPaint().apply {
                    color = if (i == ri) Color.BLACK else hudGreen
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    textSize = 10.5f; textAlign = Paint.Align.CENTER
                }
                val fit = truncateText(dest, dp, (xb - xa) - 2f)
                canvas.drawText(fit, lcx, arrowY - 24f, dp)
            }
        }
    }

    /**
     * v0.96 (#2 `v0.96-TURN-LANE-CURVED-SHORT-RIBBON-01`): **회전 임박 compact 회전 차선 모드** —
     * 하단에 **짧은 3차로 진입 스트립**만 압축해 두고, 그 위에 **간단한 교차로 도식(십자 `+`)**을 먼저 표시한 뒤
     * 실제 안내 방향(`spec.arrowCode` — 좌 `L` · 우 `R` · 유턴 `U`, 표지판 카드와 같은 SSOT)의
     * **굵은 곡선 화살표**가 교차로 출구로 나가게 그린다. 비활성 차선은 짧고 흐리게.
     *
     * 유턴 필수 디테일: 아치와 세로선을 **단일 연속 `Path`**로 잇고, 왼쪽에 **중앙선 + 반대 차로(유턴 복귀 공간)**를
     * 함께 그려 화살표가 빈 공간이 아니라 실제 복귀 차로 안으로 내려오게 한다.
     */
    private fun drawCompactTurnLane(
        canvas: Canvas, r: FloatArray,
        spec: com.rokid.hud.shared.guide.PerspectiveLanePolicy.LaneSpec
    ) {
        val l = r[0]; val rt = r[2]; val top = r[1]; val bottom = r[3]
        val rw = rt - l; val rh = bottom - top
        val cx = (l + rt) / 2f
        val arrow = spec.arrowCode.ifBlank { "L" }
        // v0.97 (#1 `v0.97-SMOOTH-TURN-ARROW-AND-LANE-ICON-01`): 방향 SSOT 코드 → 부드러운 단일 곡선 기하
        val kind = com.rokid.hud.shared.guide.SmoothTurnArrowPolicy.kindOf(arrow)
            ?: com.rokid.hud.shared.guide.SmoothTurnArrowPolicy.Kind.LEFT
        val uturn = kind == com.rokid.hud.shared.guide.SmoothTurnArrowPolicy.Kind.UTURN
        val leftTurn = kind == com.rokid.hud.shared.guide.SmoothTurnArrowPolicy.Kind.LEFT
        // 유턴은 왼쪽에 반대 차로(복귀 공간)까지 4차로 폭이 필요해 조금 좁힌다
        val laneW = if (uturn) minOf(rw / 4.7f, 42f) else minOf(rw / 4.1f, 48f)
        val stripH = rh * 0.30f
        val stripTop = bottom - stripH
        // 하단 짧은 3차로 진입 스트립 (위로 갈수록 0.88 배로 살짝 좁아진다)
        val bx = FloatArray(4) { i -> cx + (i - 1.5f) * laneW }
        val tx = FloatArray(4) { i -> cx + (i - 1.5f) * laneW * 0.88f }
        // 교차로 도식(십자 +) — 위쪽 영역 가운데
        val roadTopHalfW = laneW * 1.34f
        val leftTopX = cx - roadTopHalfW
        val rightTopX = cx + roadTopHalfW
        val crossY = top + rh * 0.38f
        val crossHalfH = laneW * 0.46f

        val edge = ringPaint().apply {
            style = Paint.Style.STROKE; strokeWidth = 2.0f; color = hudGreen; alpha = 155
            strokeCap = Paint.Cap.ROUND
        }
        val dim = ringPaint().apply {
            style = Paint.Style.STROKE; strokeWidth = 1.5f; color = hudGreen; alpha = 85
            strokeCap = Paint.Cap.ROUND
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(6f, 5f), 0f)
        }
        val bright = ringPaint().apply { style = Paint.Style.FILL; color = hudBrightGreen }

        // 1) 세로 도로 바깥 가장자리 2줄 — 하단 스트립에서 위 교차로까지
        canvas.drawLine(bx[0], bottom, leftTopX, top, edge)
        canvas.drawLine(bx[3], bottom, rightTopX, top, edge)

        // 2) 유턴: 왼쪽에 중앙선 + 반대 차로(복귀 공간)
        val oppLBottom = bx[0] - laneW
        val oppLTop = leftTopX - laneW * 0.88f
        if (uturn) {
            canvas.drawLine(oppLBottom, bottom, oppLTop, top, edge) // 반대 차로 바깥 가장자리
            canvas.drawLine(bx[0], bottom, leftTopX, top, ringPaint().apply {
                style = Paint.Style.STROKE; strokeWidth = 2.2f; color = hudGreen; alpha = 200
            }) // 중앙선
        }

        // 3) 교차로 도식 — 가로 도로 2줄 (십자 +)
        canvas.drawLine(l + 1f, crossY - crossHalfH, rt - 1f, crossY - crossHalfH, edge)
        canvas.drawLine(l + 1f, crossY + crossHalfH, rt - 1f, crossY + crossHalfH, edge)

        // 4) 짧은 스트립 차로 구분 점선 (압축된 하단에만)
        canvas.drawLine(bx[1], bottom, tx[1], stripTop, dim)
        canvas.drawLine(bx[2], bottom, tx[2], stripTop, dim)

        // 5) 밝게 채운 추천(회전) 차로 스트립 조각
        val ri = spec.ribbonIndex.coerceIn(0, 2)
        val ribbon = ringPath().apply {
            moveTo(bx[ri], bottom); lineTo(tx[ri], stripTop)
            lineTo(tx[ri + 1], stripTop); lineTo(bx[ri + 1], bottom); close()
        }
        canvas.drawPath(ribbon, bright)

        // 6) 1~3차로 화살표 — 비활성 차선은 짧고 흐리게 (추천 차선은 6-1 의 부드러운 검정 화살표 하나만)
        val glyphY = bottom - 16f
        for (i in 0 until 3) {
            if (i == ri) continue
            val code = spec.laneArrows.getOrElse(i) { "" }
            if (code.isBlank()) continue
            val lcx = (bx[i] + bx[i + 1]) / 2f
            drawTripleLaneShape(canvas, lcx, glyphY, code, hudGreen.let { alphaScale(it, 0.35f) }, 2.0f)
        }

        // 6-1) v0.97 (#1): 초록 강조 차선 박스 안 — 중복 `|` 세로 막대를 없애고, 카드 아이콘과 같은 곡선 비율의
        //      부드러운 단일 곡선 회전 화살표 하나만 검정으로 정중앙에 그린다.
        val boxCx = (bx[ri] + bx[ri + 1] + tx[ri] + tx[ri + 1]) / 4f
        val boxCy = (bottom + stripTop) / 2f
        drawSmoothArrowFitted(
            canvas, boxCx, boxCy, laneW * 0.66f, stripH * 0.74f,
            kind, Color.BLACK, (laneW * 0.12f).coerceAtLeast(2.4f)
        )

        // 7) 굵고 매끄러운 곡선 화살표 — 추천 차로에서 출발해 교차로 출구로 나간다
        val sx = (tx[ri] + tx[ri + 1]) / 2f
        if (uturn) {
            // 반대 차로 중심 x(y) — 위에서 아래로 살짝 기울어진 복귀 차로
            fun oppCenter(y: Float): Float {
                val t = ((y - top) / (bottom - top)).coerceIn(0f, 1f)
                val topC = (oppLTop + leftTopX) / 2f
                val botC = (oppLBottom + bx[0]) / 2f
                return topC * (1f - t) + botC * t
            }
            val apexY = top + rh * 0.06f
            val ox = oppCenter(crossY)
            val downY = bottom - 14f
            val arrowStroke = ringPaint().apply {
                style = Paint.Style.STROKE; strokeWidth = 6.4f; color = hudBrightGreen
                strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
            }
            // **단일 연속 Path**: 스트립 → 교차로 → 아치(위로 솟음) → 반대 차로 복귀 → 아래로
            val path = ringPath().apply {
                moveTo(sx, stripTop)
                lineTo(sx, crossY)
                cubicTo(sx, apexY, ox, apexY, ox, crossY)
                lineTo(oppCenter(downY), downY)
            }
            canvas.drawPath(path, arrowStroke)
            val dx = oppCenter(downY) - ox
            val dy = downY - crossY
            val deg = Math.toDegrees(kotlin.math.atan2(dy.toDouble(), dx.toDouble())).toFloat()
            drawCompactArrowHead(canvas, oppCenter(downY), downY, deg, 12f)
        } else {
            // v0.97 (#1): 좌/우회전 — 3차 베지어 1개의 매끄러운 단일 곡선(시작 수직 → 끝 수평) + 큰 삼각 화살촉.
            val exitX = if (leftTurn) l + 6f else rt - 6f
            val geo = com.rokid.hud.shared.guide.SmoothTurnArrowPolicy.geometry(kind)
            // 단위 상자 좌표를 실제 픽셀로: startX→sx · tipX→exitX · startY→stripTop · endY→crossY
            val scaleX = (sx - exitX) / (geo.startX - geo.tipX)
            val scaleY = (stripTop - crossY) / (geo.startY - geo.endY)
            val originX = sx - geo.startX * scaleX
            val originY = stripTop - geo.startY * scaleY
            drawSmoothArrowOnBox(canvas, originX, originY, scaleX, scaleY, kind, hudBrightGreen, 6.4f)
        }
    }

    /**
     * v0.97 (#1 `v0.97-SMOOTH-TURN-ARROW-AND-LANE-ICON-01`): 단위 상자(0..1) 기하 하나를
     * `X = originX + v*scaleX`, `Y = originY + v*scaleY` 로 화면에 그린다 — **단일 연속 베지어 곡선**
     * 줄기(strokeCap/Join ROUND) + 큰 삼각 화살촉(FILL). 좌·우·유턴이 모두 이 함수 하나(SSOT)를 쓴다.
     */
    private fun drawSmoothArrowOnBox(
        canvas: Canvas, originX: Float, originY: Float, scaleX: Float, scaleY: Float,
        kind: com.rokid.hud.shared.guide.SmoothTurnArrowPolicy.Kind, color: Int, strokePx: Float
    ) {
        val geo = com.rokid.hud.shared.guide.SmoothTurnArrowPolicy.geometry(kind)
        fun X(v: Float) = originX + v * scaleX
        fun Y(v: Float) = originY + v * scaleY
        val stroke = ringPaint().apply {
            style = Paint.Style.STROKE; this.color = color; strokeWidth = strokePx
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val path = ringPath().apply {
            moveTo(X(geo.startX), Y(geo.startY))
            if (kind == com.rokid.hud.shared.guide.SmoothTurnArrowPolicy.Kind.UTURN) {
                lineTo(X(geo.startX), Y(geo.archY))
                cubicTo(X(geo.c1x), Y(geo.c1y), X(geo.c2x), Y(geo.c2y), X(geo.endX), Y(geo.archY))
                lineTo(X(geo.endX), Y(geo.endY))
            } else {
                cubicTo(X(geo.c1x), Y(geo.c1y), X(geo.c2x), Y(geo.c2y), X(geo.endX), Y(geo.endY))
            }
        }
        canvas.drawPath(path, stroke)
        val hp = geo.headPoints()
        val head = ringPath().apply {
            moveTo(X(hp[0]), Y(hp[1]))
            lineTo(X(hp[2]), Y(hp[3]))
            lineTo(X(hp[4]), Y(hp[5]))
            close()
        }
        canvas.drawPath(head, ringPaint().apply { style = Paint.Style.FILL; this.color = color })
    }

    /** v0.97 (#1): 카드 아이콘·차선 박스 안에 같은 곡선 비율을 유지한 채 가로 [maxW] × 세로 [maxH] 안에 맞춰 그린다. */
    private fun drawSmoothArrowFitted(
        canvas: Canvas, cx: Float, cy: Float, maxW: Float, maxH: Float,
        kind: com.rokid.hud.shared.guide.SmoothTurnArrowPolicy.Kind, color: Int, strokePx: Float
    ) {
        val b = com.rokid.hud.shared.guide.SmoothTurnArrowPolicy.bounds(kind)
        val bw = (b[2] - b[0]).coerceAtLeast(1e-3f)
        val bh = (b[3] - b[1]).coerceAtLeast(1e-3f)
        val s = minOf(maxW / bw, maxH / bh)
        val originX = cx - ((b[0] + b[2]) / 2f) * s
        val originY = cy - ((b[1] + b[3]) / 2f) * s
        drawSmoothArrowOnBox(canvas, originX, originY, s, s, kind, color, strokePx)
    }

    /** v0.96 (#2): 굵은 곡선 화살표 끝 삼각 화살촉 — [dirDeg] 0=오른쪽 · 90=아래 · 180=왼쪽. */
    private fun drawCompactArrowHead(canvas: Canvas, x: Float, y: Float, dirDeg: Float, size: Float) {
        val rad = Math.toRadians(dirDeg.toDouble())
        val ux = kotlin.math.cos(rad).toFloat()
        val uy = kotlin.math.sin(rad).toFloat()
        val bxp = x - ux * size
        val byp = y - uy * size
        val px = -uy * size * 0.62f
        val py = ux * size * 0.62f
        val p = ringPath().apply {
            moveTo(x, y); lineTo(bxp + px, byp + py); lineTo(bxp - px, byp - py); close()
        }
        canvas.drawPath(p, ringPaint().apply { style = Paint.Style.FILL; color = hudBrightGreen })
    }

    /**
     * v0.97 (#3): **안경 HUD 하단 교차로 영역 아파트 칩** — `state.landmarks` 중 실제 OSM 아파트(kind=apartment)
     * 에서 가장 가까운 최대 2곳을 고른다([ApartmentPoiPolicy.selectForHud]). 단색 녹색 건물 픽토그램 +
     * 축약 이름([ApartmentLabelShortener]). 자리([HudRenderPolicy.apartmentHudRect])는 하단 띠 안의
     * 교차로 위쪽 빈 공간이라 상단 순검정·속도·카드·화살표와 겹치지 않는다.
     */
    private fun drawPerspectiveApartmentChips(canvas: Canvas, w: Float, h: Float) {
        val chips = com.rokid.hud.shared.guide.ApartmentPoiPolicy.selectForHud(
            state.landmarks, state.latitude, state.longitude
        )
        if (chips.isEmpty()) return
        val s = HudRenderPolicy.tripleCenterScale(w, h)
        val stroke = ringPaint().apply {
            color = hudBrightGreen; style = Paint.Style.STROKE; strokeWidth = 1.35f
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val fill = ringPaint().apply { color = hudBrightGreen; style = Paint.Style.FILL }
        for ((i, chip) in chips.take(HudRenderPolicy.APARTMENT_HUD_MAX).withIndex()) {
            val r = HudRenderPolicy.apartmentHudRect(w, h, i)
            val cy = (r[1] + r[3]) / 2f
            val iconH = (r[3] - r[1]) * 0.74f
            val iconW = iconH * 0.86f
            drawApartmentPictogram(canvas, r[0] + iconW / 2f, cy, iconH, stroke, fill)
            val tp = ringPaint().apply {
                color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = 10f * s; textAlign = Paint.Align.LEFT
            }
            val tx = r[0] + iconW + 3f * s
            val maxW = r[2] - tx
            if (maxW > 8f) {
                val label = fitTextToWidth(chip.label, tp, maxW, 0.72f)
                canvas.drawText(label, tx, cy - (tp.descent() + tp.ascent()) / 2f, tp)
            }
        }
    }

    /** v0.97 (#3): 단색 녹색 아파트 건물 픽토그램 — 낮은 동 + 높은 동 2실루엣, 층별 창문, 바닥선. */
    private fun drawApartmentPictogram(
        canvas: Canvas, cx: Float, cy: Float, h: Float, stroke: Paint, fill: Paint
    ) {
        val w = h * 0.86f
        val left = cx - w / 2f; val right = cx + w / 2f
        val top = cy - h / 2f; val bottom = cy + h / 2f
        val tw = w * 0.46f
        // 왼쪽 낮은 동 · 오른쪽 높은 동
        canvas.drawRoundRect(left, top + h * 0.24f, left + tw, bottom, 0.6f, 0.6f, stroke)
        canvas.drawRoundRect(right - tw, top, right, bottom, 0.6f, 0.6f, stroke)
        // 층별 창문 점 2개씩 (실제 건물 그림)
        val r = (h * 0.075f).coerceAtLeast(0.7f)
        for (k in 0 until 3) {
            val y = bottom - h * (0.20f + k * 0.23f)
            if (y > top + h * 0.34f) {
                canvas.drawCircle(left + tw * 0.30f, y, r, fill)
                canvas.drawCircle(left + tw * 0.70f, y, r, fill)
            }
            canvas.drawCircle(right - tw * 0.30f, y, r, fill)
            canvas.drawCircle(right - tw * 0.70f, y, r, fill)
        }
        // 바닥선
        canvas.drawLine(left - h * 0.05f, bottom, right + h * 0.05f, bottom, stroke)
    }

    /** v0.93 (#2): 속 채운 반전 표지판 카드 — 방향(SSOT)·거리·방면명 1~2줄 */
    private fun drawPerspectiveCard(
        canvas: Canvas, w: Float, h: Float,
        spec: com.rokid.hud.shared.guide.PerspectiveLanePolicy.LaneSpec
    ) {
        val cr = HudRenderPolicy.perspCardRect(w, h, state.batteryBottom)
        val left = cr[0]; val top = cr[1]; val right = cr[2]; val bottom = cr[3]
        val s = HudRenderPolicy.tripleCenterScale(w, h)
        canvas.drawRoundRect(left, top, right, bottom, 4f, 4f,
            ringPaint().apply { style = Paint.Style.FILL; color = hudBrightGreen })
        // 거리·방면명 문구 (기존 표지 정책과 같은 단일 출처)
        val rawDist = effectiveStepDistance()
        val precise = if (isDriving() && !isWalkingHud()) {
            com.rokid.hud.shared.guide.GpsPrecisionPolicy.hudDistanceText(rawDist, state.speed * 3.6f, state.accuracy)
        } else ""
        val signDistance = (precise.ifBlank { formatDistance(rawDist) }).replace(" ", "")
        val dirLabel = com.rokid.hud.shared.guide.TurnDirectionLabelPolicy.screenLabel(
            activeInstruction(), state.roadName,
            (if (state.turnCleared) "" else state.landmark).ifBlank { state.nextLandmark }, state.destName,
            state.latitude, state.longitude,
            // v0.96 (#4): OSM 차로 목적지(laneDestinations) 속 신도시·권역 지명도 실제 값만 보탠다
            extraNames = state.laneDestinations,
            // v0.99 (#9): 고속도로 출구 문맥 — 공식 지역 방면 우선
            isHighwayExit = com.rokid.hud.shared.guide.TurnDirectionLabelPolicy.isHighwayExitContext(
                activeInstruction(), activeManeuver(), state.highwayGuideKind, state.highwayGuide
            )
        )
        val structureLabel = HudRenderPolicy.tripleStructureLabel(state.structureKind, state.structureName)
        val fallbackText = when {
            HudRenderPolicy.tripleHighwayGuideLabel(state.highwayGuide).isNotBlank() ->
                HudRenderPolicy.tripleHighwayGuideLabel(state.highwayGuide)
            structureLabel.isNotBlank() -> structureLabel
            else -> HudRenderPolicy.tripleRoadLabel(
                activeInstruction(), state.roadName, state.underpass, state.underpassName, state.highwayEntry,
                state.structureKind, state.structureName, state.locationLabel
            )
        }
        val signSpec = com.rokid.hud.shared.guide.TripleRoadSignPolicy.build(
            maneuver = spec.cardManeuver, distanceText = signDistance,
            dirLabel = dirLabel, roadName = state.roadName, fallbackText = fallbackText,
            ref = state.roadRef,
            icLabel = com.rokid.hud.shared.guide.DoubleJctPolicy.exitLabel(activeInstruction()),
            lat = state.latitude, lng = state.longitude
        )
        val row1Cy = top + 24f * s
        val arrowSize = 34f * s
        val ax = left + 8f * s + arrowSize / 2f
        // v0.97 (#1 `v0.97-SMOOTH-TURN-ARROW-AND-LANE-ICON-01`): 우측 반전 카드 아이콘(↰/↱/⤴)도
        //   초록 강조 차선 박스·교차로 곡선 화살표와 **같은 부드러운 단일 곡선 비율**(SSOT)로 그린다.
        val cardKind = com.rokid.hud.shared.guide.SmoothTurnArrowPolicy.kindOf(spec.arrowCode)
        if (cardKind != null) {
            drawSmoothArrowFitted(
                canvas, ax, row1Cy, arrowSize * 0.94f, arrowSize * 0.94f,
                cardKind, Color.BLACK, (arrowSize * 0.15f).coerceAtLeast(2.2f)
            )
        } else {
            drawManeuverArrow(canvas, ax, row1Cy, arrowSize * 0.92f, spec.cardManeuver, color = Color.BLACK, weight = 1.25f, bold = true)
        }
        val textLeft = ax + arrowSize / 2f + 4f * s
        val maxW = (right - 6f * s - textLeft).coerceAtLeast(8f)
        val distPaint = ringPaint().apply {
            color = Color.BLACK; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 30f * s; textAlign = Paint.Align.LEFT
        }
        if (signSpec.distance.isNotBlank()) {
            distPaint.textSize = HudRenderPolicy.fitTextSize(distPaint.textSize, distPaint.measureText(signSpec.distance), maxW, 0.55f)
            canvas.drawText(signSpec.distance, textLeft, row1Cy - (distPaint.descent() + distPaint.ascent()) / 2f, distPaint)
        }
        val lines = signSpec.nameLines.take(2)
        if (lines.isNotEmpty()) {
            val np = ringPaint().apply {
                color = Color.BLACK; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = 14.5f * s; textAlign = Paint.Align.CENTER
            }
            val cx = (left + right) / 2f
            val wMax = right - left - 12f * s
            val cy1 = top + (if (lines.size == 1) 68f else 60f) * s
            val cy2 = top + 80f * s
            val fit0 = fitTextToWidth(lines[0], np, wMax, 0.62f)
            canvas.drawText(fit0, cx, cy1 - (np.descent() + np.ascent()) / 2f, np)
            if (lines.size >= 2) {
                val fit1 = fitTextToWidth(lines[1], np, wMax, 0.62f)
                canvas.drawText(fit1, cx, cy2 - (np.descent() + np.ascent()) / 2f, np)
            }
        }
    }

    // ── v0.94 (#1~#4 RIGHT-COLUMN POV SCHEMATIC): 우측 칸 전용 운전석 시점(POV) 도식 ──
    //  발니님 최종 선택(2027-01-01 08:18): **하단 3분할 유지**(좌 속도/ETA + 중앙 미니 지도 고정) →
    //  고가도로 진입 · 지하차도 진입 · 고속도로 진입 · 고속도로 출구 직후 연속 회전 구간에서만
    //  **우측 칸**이 POV 도식 + 시설 이름(탄력 글씨)으로 바뀐다 → 폰이 상태를 지우면 자동으로 원래 3분할 복귀.
    //  확정 시안: downloads/balni_v0_94_sim/sim_right_only_01~04.

    /** 지금 우측 칸을 POV 도식으로 바꿔야 하는지 — null 이면 평상시 하단 3분할 일반 안내 */
    private fun rightPovNow(): com.rokid.hud.shared.guide.RightPovPolicy.Pov? {
        if (!isDriving() || isWalkingHud() || isArrivedScreen() || state.instruction.isBlank()) return null
        if (state.indoorParking || !state.v5ExtrasEnabled) return null
        if (eyeMinimalNow()) return null
        return com.rokid.hud.shared.guide.RightPovPolicy.resolve(
            highwayGuideKind = state.highwayGuideKind, highwayGuide = state.highwayGuide,
            highwayGuideSide = state.highwayGuideSide, highwayEntry = state.highwayEntry,
            underpass = state.underpass, underpassName = state.underpassName,
            structureKind = state.structureKind, structureName = state.structureName,
            instruction = state.instruction, maneuver = tripleCenterManeuver(),
            roadName = state.roadName,
            nextTurnManeuver = state.nextTurnManeuver, nextTurnInstruction = state.nextTurnInstruction,
            nextTurnDistM = state.nextTurnDistM, distToNextStep = effectiveStepDistance(),
            speedKmh = (state.speed * 3.6f).toDouble(),
            // v0.95 (#3): 방금 지나간 회전(turnCleared)이면 지난 출구로 연속 회전 도식을 띄우지 않는다
            exitStepPassed = state.turnCleared
        )
    }

    /** v0.98 (#4): 지금 헷갈리는 구간 중앙 확장을 켜야 하는지 — null 이면 평상시 하단 3분할 */
    private fun confusingExpandNow(): com.rokid.hud.shared.guide.ConfusingRoadExpandPolicy.Expand? {
        if (!isDriving() || isWalkingHud() || isArrivedScreen() || state.instruction.isBlank()) return null
        if (state.indoorParking || !state.v5ExtrasEnabled) return null
        if (eyeMinimalNow()) return null
        return com.rokid.hud.shared.guide.ConfusingRoadExpandPolicy.resolve(
            highwayGuideKind = state.highwayGuideKind, highwayGuide = state.highwayGuide,
            highwayGuideSide = state.highwayGuideSide, highwayEntry = state.highwayEntry,
            underpass = state.underpass, underpassName = state.underpassName,
            structureKind = state.structureKind, structureName = state.structureName,
            instruction = state.instruction, maneuver = tripleCenterManeuver(),
            roadName = state.roadName,
            nextTurnManeuver = state.nextTurnManeuver, nextTurnInstruction = state.nextTurnInstruction,
            nextTurnDistM = state.nextTurnDistM, distToNextStep = effectiveStepDistance(),
            speedKmh = (state.speed * 3.6f).toDouble(),
            exitStepPassed = state.turnCleared,
            // v0.99 (#3): 공식 IC/JC 인덱스 근접 출구명 보강 · v0.99 (#6): 톨게이트 접근 확장
            lat = state.latitude, lng = state.longitude,
            tollgateName = if (state.tollName.isNotBlank() && state.tollDistM in 1..500) state.tollName else "",
            tollgateDistM = state.tollDistM
        )
    }

    /** v0.98 (#4): 중앙 확장 레이어 — y 0.50h ~ 하단 띠 위. 단색 녹색 벡터 원근 도식만(가로등·가드레일·배경 지형 없음). */
    private fun drawConfusingMidExpand(
        canvas: Canvas, w: Float, h: Float,
        e: com.rokid.hud.shared.guide.ConfusingRoadExpandPolicy.Expand
    ) {
        val r = HudRenderPolicy.confusingExpandRect(w, h)
        val top = r[1]; val bottom = r[3]; val mh = bottom - top
        if (mh < 20f) return
        // 이 구간만 검정으로 비운다(위쪽 0~48% 는 손대지 않는다 — 상단 이정표·간판은 이 모드에서 그리지 않는다)
        canvas.drawRect(r[0], r[1], r[2], r[3], ringPaint().apply { color = Color.BLACK; style = Paint.Style.FILL })
        val cx = w / 2f
        val bright = hudBrightGreen
        val dim = hudGreen
        val K = com.rokid.hud.shared.guide.ConfusingRoadExpandPolicy
        when (e.kind) {
            K.KIND_TUNNEL -> {
                // 원근 도로 + 가운데 녹색 카펫 + 터널 아치 2겹 + 이름/거리(실데이터만)
                val roadTop = top + mh * 0.30f
                val halfBot = w * 0.30f
                val halfTop = w * 0.045f
                val road = ringPath().apply {
                    moveTo(cx - halfBot, bottom); lineTo(cx - halfTop, roadTop)
                    lineTo(cx + halfTop, roadTop); lineTo(cx + halfBot, bottom); close()
                }
                canvas.drawPath(road, povPaint(dim, 55, 0f, fill = true))
                povPolyline(canvas, listOf(floatArrayOf(cx - halfBot, bottom), floatArrayOf(cx - halfTop, roadTop)), povPaint(dim, 150, 2.2f))
                povPolyline(canvas, listOf(floatArrayOf(cx + halfBot, bottom), floatArrayOf(cx + halfTop, roadTop)), povPaint(dim, 150, 2.2f))
                // 가운데 녹색 카펫
                val carpet = ringPath().apply {
                    moveTo(cx - halfBot * 0.42f, bottom); lineTo(cx - halfTop * 0.55f, roadTop + mh * 0.12f)
                    lineTo(cx + halfTop * 0.55f, roadTop + mh * 0.12f); lineTo(cx + halfBot * 0.42f, bottom); close()
                }
                canvas.drawPath(carpet, povPaint(bright, 120, 0f, fill = true))
                // 진행 화살촉 2개(∧) — 앞으로 들어가는 방향
                for ((t, sz) in listOf(0.55f to 1.0f, 0.82f to 1.35f)) {
                    val y = roadTop + (bottom - roadTop) * t
                    val hw = (halfTop + (halfBot - halfTop) * t) * 0.42f * sz
                    povPolyline(canvas, listOf(floatArrayOf(cx - hw, y + hw * 0.7f), floatArrayOf(cx, y), floatArrayOf(cx + hw, y + hw * 0.7f)), povPaint(bright, 255, 5.2f))
                }
                // 터널 아치 2겹
                val archW = halfBot * 0.66f
                val archBot = roadTop + mh * 0.16f
                val archTop = top + mh * 0.04f
                for ((inset, alpha) in listOf(0f to 235, 0.16f to 120)) {
                    val aw = archW * (1f - inset)
                    val path = ringPath().apply {
                        moveTo(cx - aw, archBot)
                        cubicTo(cx - aw, archTop - mh * 0.02f, cx + aw, archTop - mh * 0.02f, cx + aw, archBot)
                    }
                    canvas.drawPath(path, povPaint(bright, alpha, 3.2f))
                }
                // 옆 지형 대신 얇은 원근 안내선 2줄
                povPolyline(canvas, listOf(floatArrayOf(cx - halfBot * 1.45f, bottom), floatArrayOf(cx - halfTop * 1.8f, roadTop + mh * 0.1f)), povPaint(dim, 90, 1.6f))
                povPolyline(canvas, listOf(floatArrayOf(cx + halfBot * 1.45f, bottom), floatArrayOf(cx + halfTop * 1.8f, roadTop + mh * 0.1f)), povPaint(dim, 90, 1.6f))
                val label = listOfNotNull(
                    e.name.takeIf { it.isNotBlank() },
                    if (e.showsDist) K.distanceLabel(e.distM) else null
                ).joinToString(" · ")
                if (label.isNotBlank()) drawMidExpandLabel(canvas, cx, roadTop + mh * 0.10f, label, bright)
            }
            K.KIND_IC_FORK -> {
                val mirror = e.side < 0
                val b = PovBox(floatArrayOf(r[0] + 6f, top + 2f, r[2] - 6f, bottom - 2f), 220f, 100f, mirror)
                // v1.01 (#4 `v1.01-HWY-EXIT-CONNECTED-FORK-01`): 본선 도로바닥에서 램프 도로바닥이 바로 갈라지는
                //   **Y형 일체형 도식** — 흐린 본선 카펫(왼쪽) + 밝은 램프 카펫(오른쪽)이 고어 지점에서 이어진다.
                // 1) 흐린 직진 본선 카펫(사다리꼴 채움) + 외곽선 2줄 + 가운데 점선
                val mainBody = ringPath().apply {
                    moveTo(b.x(24f), b.y(100f)); lineTo(b.x(46f), b.y(10f))
                    lineTo(b.x(80f), b.y(10f)); lineTo(b.x(98f), b.y(100f)); close()
                }
                canvas.drawPath(mainBody, povPaint(dim, 42, 0f, fill = true))
                povPolyline(canvas, listOf(b.p(24f, 100f), b.p(46f, 10f)), povPaint(dim, 150, b.sz(2.4f)))
                povPolyline(canvas, listOf(b.p(98f, 100f), b.p(80f, 10f)), povPaint(dim, 150, b.sz(2.4f)))
                val dash = povPaint(dim, 110, b.sz(1.6f))
                dash.pathEffect = android.graphics.DashPathEffect(floatArrayOf(b.sz(4.2f), b.sz(3.6f)), 0f)
                povPolyline(canvas, listOf(b.p(61f, 100f), b.p(63f, 10f)), dash)
                // 2) 램프 카펫(선택) — 본선 오른쪽 가장자리 고어(y≈78)에서 바로 갈라져 올라간다(Y 일체)
                val rampLeftCtrl = listOf(
                    floatArrayOf(93f, 78f), floatArrayOf(102f, 66f), floatArrayOf(118f, 52f), floatArrayOf(138f, 40f),
                    floatArrayOf(160f, 30f), floatArrayOf(182f, 23f)
                )
                val rampRightCtrl = listOf(
                    floatArrayOf(108f, 100f), floatArrayOf(122f, 84f), floatArrayOf(144f, 64f), floatArrayOf(166f, 47f),
                    floatArrayOf(188f, 34f), floatArrayOf(206f, 25f)
                )
                val rampLeft = povSpline(rampLeftCtrl, 6).map { b.p(it[0], it[1]) }
                val rampRight = povSpline(rampRightCtrl, 6).map { b.p(it[0], it[1]) }
                val rampFill = ringPath().apply {
                    moveTo(rampLeft[0][0], rampLeft[0][1])
                    for (i in 1 until rampLeft.size) lineTo(rampLeft[i][0], rampLeft[i][1])
                    for (i in rampRight.size - 1 downTo 0) lineTo(rampRight[i][0], rampRight[i][1])
                    close()
                }
                canvas.drawPath(rampFill, povPaint(bright, 78, 0f, fill = true))
                povPolyline(canvas, rampRight, povPaint(dim, 185, b.sz(2.2f)))
                povPolyline(canvas, rampLeft, povPaint(dim, 130, b.sz(1.8f)))
                // 3) 본선 내부에서 출발하는 테이퍼드 리본 화살표(밑 넓음 → 촉으로 가늘어짐)
                val arrowCtrl = listOf(
                    floatArrayOf(82f, 97f), floatArrayOf(94f, 82f), floatArrayOf(110f, 66f), floatArrayOf(130f, 52f),
                    floatArrayOf(152f, 39f), floatArrayOf(174f, 30f), floatArrayOf(198f, 22f)
                )
                val arrow = povSpline(arrowCtrl, 7).map { b.p(it[0], it[1]) }
                povFilledArrow(canvas, arrow, bright, b.sz(11.5f), b.sz(25f), b.sz(17f), halo = true)
                // 굵고 간결한 내부 쉐브론 2개(어두운 컷) — 광학 떨림·눈부심 완화
                drawCarpetChevrons(canvas, arrow, count = 2, size = b.sz(8.5f), strokeW = b.sz(2.8f), color = Color.BLACK)
                // 4) 표지판식 방면 배지 — `부평IC 480m · 계양 ↗` (거리 숫자 크게)
                val areaName = midExpandAreaName()
                val parts = com.rokid.hud.shared.guide.MidExpandVisualPolicy.icForkSign(
                    e.exitName, e.distM, areaName, e.side
                )
                if (parts.isNotEmpty()) {
                    drawMidExpandSignLabel(canvas, if (mirror) w * 0.30f else w * 0.70f, K.labelCenterY(top), parts, bright)
                }
            }
            K.KIND_UNDERPASS_SIDE, K.KIND_OVERPASS_BELOW -> {
                val mirror = e.side < 0
                val b = PovBox(floatArrayOf(r[0] + 6f, top + 2f, r[2] - 6f, bottom - 2f), 220f, 100f, mirror)
                if (e.kind == K.KIND_UNDERPASS_SIDE) {
                    // v1.01 (#2 `v1.01-UNDERPASS-SUNKEN-GEOMETRY-01`): 내려가는 지하차도(썬큰 포털) —
                    //   상판 가로 슬래브 + 난간 + 사선 옹벽 + 안쪽으로 좁아지는 깊이 리브 + 원형 `×` 진입금지.
                    drawSunkenUnderpassPortal(canvas, b, e.name)
                    // v0.99 (#11 `v0.99-UNDERPASS-SIDE-ARROW-CURVE-01`): 지하차도 안에 진행 화살표 0개.
                    //   옆길 화살표는 중앙(지하차도 방향)에서 수직 상승 출발 → 부드러운 단일 베지어로 우측(좌측은 대칭) 옆길로 휘어 빠진다.
                    // v1.00 (#4 `v1.00-UNDERPASS-SIDE-LEFT-DOUBLE-MIRROR-01`): PovBox(mirror = side < 0) 가 이미 X축을 대칭한다.
                    //   여기에 side=-1 을 또 넘기면 이중 반전(+1)되어 중앙 화살표가 아치 안(우측)으로 그려졌다 —
                    //   로컬 점열은 항상 오른쪽 옆길(side = 1) 기하로 고정하고 미러링은 PovBox 만 담당한다(하단 3분할·POV 와 동일).
                    val arrow = underpassSideArrowPts(side = 1, lw = 220f, lh = 100f, topInset = 12f).map { b.p(it[0], it[1]) }
                    // v1.01 (#1): 노면 카펫 은은한 발광 + 테이퍼드 리본 화살표 + 굵은 내부 쉐브론 2개
                    drawRoadCarpet(canvas, arrow, bright, alpha = 58, wStart = b.sz(23f), wEnd = b.sz(15f))
                    povPolyline(canvas, povOffsetPolyline(arrow, b.sz(5f), rightHand = false), povPaint(dim, 120, b.sz(1.8f)))
                    povFilledArrow(canvas, arrow, bright, b.sz(12f), b.sz(24f), b.sz(17f), halo = true)
                    drawCarpetChevrons(canvas, arrow, count = 2, size = b.sz(6.5f), strokeW = b.sz(2.4f), color = Color.BLACK)
                    val label = listOf("옆길", if (e.showsDist) K.distanceLabel(e.distM) else "").filter { it.isNotBlank() }.joinToString(" ")
                    drawMidExpandLabel(canvas, if (mirror) w * 0.30f else w * 0.70f, K.labelCenterY(top), if (mirror) "$label ↖" else "$label ↗", bright)
                } else {
                    // 고가 아래길: 흐린 상판(위) + 아래 지상길 밝은 직진 화살표
                    povPolyline(canvas, listOf(b.p(10f, 40f), b.p(210f, 30f)), povPaint(dim, 150, b.sz(3.0f)))
                    povPolyline(canvas, listOf(b.p(10f, 52f), b.p(210f, 42f)), povPaint(dim, 110, b.sz(1.8f)))
                    val ctrl = listOf(floatArrayOf(108f, 100f), floatArrayOf(108f, 76f), floatArrayOf(110f, 58f), floatArrayOf(112f, 44f))
                    val curve = povBezier(ctrl[0], ctrl[1], ctrl[2], ctrl[3], 24)
                    povFilledArrow(canvas, curve.map { b.p(it[0], it[1]) }, bright, b.sz(12f), b.sz(24f), b.sz(15f), halo = true)
                    val label = listOf("아래길", if (e.showsDist) K.distanceLabel(e.distM) else "").filter { it.isNotBlank() }.joinToString(" ")
                    drawMidExpandLabel(canvas, w / 2f, K.labelCenterY(top), "$label ↑", bright)
                }
            }
            K.KIND_TOLLGATE -> {
                // v0.99 (#6 `v0.99-EX-TOLLGATE-LOCATION-BUNDLE-01`): 고속도로 영업소(톨게이트) 접근 — 차단기 바 + 진행 화살표
                val b = PovBox(floatArrayOf(r[0] + 6f, top + 2f, r[2] - 6f, bottom - 2f), 220f, 100f, false)
                // 차단기 바(가로 막대) + 기둥
                povPolyline(canvas, listOf(b.p(52f, 48f), b.p(198f, 36f)), povPaint(bright, 255, b.sz(4.2f)))
                povPolyline(canvas, listOf(b.p(40f, 100f), b.p(46f, 46f)), povPaint(dim, 170, b.sz(2.0f)))
                povPolyline(canvas, listOf(b.p(66f, 100f), b.p(70f, 51f)), povPaint(dim, 170, b.sz(2.0f)))
                povPolyline(canvas, listOf(b.p(18f, 100f), b.p(26f, 30f)), povPaint(dim, 90, b.sz(1.6f)))
                povPolyline(canvas, listOf(b.p(196f, 100f), b.p(190f, 44f)), povPaint(dim, 90, b.sz(1.6f)))
                // 진행 화살표(아래 → 위, 차단기 아래 통과)
                val curve = povBezier(b.p(112f, 100f), b.p(112f, 84f), b.p(112f, 66f), b.p(112f, 40f), 24)
                povFilledArrow(canvas, curve, bright, b.sz(12f), b.sz(24f), b.sz(17f), halo = true)
                val label = listOf(e.name.takeIf { it.isNotBlank() }, if (e.showsDist) K.distanceLabel(e.distM) else null)
                    .filter { !it.isNullOrBlank() }.joinToString(" · ")
                if (label.isNotBlank()) drawMidExpandLabel(canvas, w / 2f, K.labelCenterY(top), label, bright)
            }
            K.KIND_EXIT_CHAIN -> {
                val mirror = e.side < 0
                val b = PovBox(floatArrayOf(r[0] + 6f, top + 2f, r[2] - 6f, bottom - 2f), 220f, 100f, mirror)
                // 흐린 본선(왼쪽 직진)
                povPolyline(canvas, listOf(b.p(18f, 100f), b.p(34f, 24f)), povPaint(dim, 140, b.sz(2.4f)))
                povPolyline(canvas, listOf(b.p(38f, 100f), b.p(46f, 44f)), povPaint(dim, 140, b.sz(2.4f)))
                // v1.01 (#5 `v1.01-EXIT-CHAIN-SMOOTH-SCURVE-01`): 날카로운 `<` 부메랑 대신 **완만한 2단 C/S 곡선**
                //   (출구로 올라갔다가 큰 반지름으로 부드럽게 되꺾음). v0.99 (#1): 곡선 최상단은 라벨 박스 아래(y ≥ 38 로컬).
                val opposite = e.turnSide * e.side < 0
                //   v1.01: 화살촉 반폭(≈13)까지 라벨 박스 아래로 — 곡선 상단을 로컬 y ≥ 38 로 내렸다
                val ctrl = if (opposite) listOf(
                    floatArrayOf(100f, 100f), floatArrayOf(116f, 90f), floatArrayOf(136f, 81f), floatArrayOf(156f, 72f),
                    floatArrayOf(176f, 63f), floatArrayOf(189f, 53f), floatArrayOf(186f, 44f), floatArrayOf(168f, 40f),
                    floatArrayOf(140f, 39f), floatArrayOf(106f, 40f), floatArrayOf(70f, 42f), floatArrayOf(36f, 44f),
                    floatArrayOf(12f, 46f)
                ) else listOf(
                    floatArrayOf(100f, 100f), floatArrayOf(116f, 90f), floatArrayOf(136f, 81f), floatArrayOf(156f, 72f),
                    floatArrayOf(178f, 60f), floatArrayOf(196f, 48f), floatArrayOf(210f, 36f)
                )
                val curve = povSpline(ctrl, 8).map { b.p(it[0], it[1]) }
                // 노면 카펫(은은한 발광) + 바깥 외곽선
                drawRoadCarpet(canvas, curve, bright, alpha = 58, wStart = b.sz(21f), wEnd = b.sz(13f))
                povPolyline(canvas, povOffsetPolyline(curve, b.sz(11f), rightHand = true), povPaint(dim, 110, b.sz(1.8f)))
                povFilledArrow(canvas, curve, bright, b.sz(12f), b.sz(26f), b.sz(17f), halo = true)
                drawCarpetChevrons(canvas, curve, count = 2, size = b.sz(6.5f), strokeW = b.sz(2.4f), color = Color.BLACK)
                // ①/② 순서 배지 — 겹침 0px (MidExpandVisualPolicy.badgeRects)
                val mv = com.rokid.hud.shared.guide.MidExpandVisualPolicy
                val badge1 = mv.firstBadge(e.side)
                val badge2 = mv.secondBadge(e.turnSide)
                if (badge1.isNotBlank()) {
                    val rects = mv.badgeRects(w, top, bottom, e.side, badge1, badge2)
                    val texts = listOf(badge1, badge2)
                    for (i in rects.indices) {
                        val br = rects[i]
                        canvas.drawRoundRect(br[0], br[1], br[2], br[3], 4.5f, 4.5f, ringPaint().apply { style = Paint.Style.FILL; color = Color.BLACK })
                        canvas.drawRoundRect(br[0], br[1], br[2], br[3], 4.5f, 4.5f, ringPaint().apply { style = Paint.Style.STROKE; strokeWidth = 1.5f; color = bright })
                        val bp = ringPaint().apply {
                            color = bright; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                            textSize = mv.BADGE_TEXT_SIZE; textAlign = Paint.Align.CENTER
                        }
                        bp.textSize = HudRenderPolicy.fitTextSize(bp.textSize, bp.measureText(texts[i]), (br[2] - br[0]) - 8f, 0.7f)
                        canvas.drawText(texts[i], (br[0] + br[2]) / 2f, (br[1] + br[3]) / 2f - (bp.descent() + bp.ascent()) / 2f, bp)
                    }
                }
                val turnLabel = when { e.turnSide < 0 -> "곧 좌회전"; e.turnSide > 0 -> "곧 우회전"; else -> "" }
                val label = listOf(e.exitName.takeIf { it.isNotBlank() }?.let { "${it} 출구" }.orEmpty(), turnLabel)
                    .filter { it.isNotBlank() }.joinToString(" → ")
                if (label.isNotBlank()) drawMidExpandLabel(canvas, if (mirror) w * 0.33f else w * 0.67f, K.labelCenterY(top), label, bright)
            }
        }
    }

    /** v0.98 (#4): 중앙 확장 레이어 라벨 박스 — 단색 녹색 테두리 + 검정 배경(실데이터 문구만). */
    private fun drawMidExpandLabel(canvas: Canvas, cx: Float, cy: Float, text: String, tint: Int) {
        val p = ringPaint().apply {
            color = tint; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 15.5f; textAlign = Paint.Align.CENTER
        }
        val tw = p.measureText(text)
        val padX = 8f; val boxH = 24f
        val l = (cx - tw / 2f - padX).coerceAtLeast(4f)
        val r = (cx + tw / 2f + padX).coerceAtMost(canvas.width - 4f)
        val t = cy - boxH / 2f; val b = cy + boxH / 2f
        canvas.drawRoundRect(l, t, r, b, 5f, 5f, ringPaint().apply { color = Color.BLACK; style = Paint.Style.FILL })
        canvas.drawRoundRect(l, t, r, b, 5f, 5f, ringPaint().apply {
            color = tint; style = Paint.Style.STROKE; strokeWidth = 1.6f
        })
        canvas.drawText(text, (l + r) / 2f, cy - (p.descent() + p.ascent()) / 2f, p)
    }

    /** v1.01 (#4): 중앙 확장 IC/JC 분기·요약 카드가 쓰는 방면 지명(실데이터만, 없으면 빈 문자열). */
    private fun midExpandAreaName(): String = com.rokid.hud.shared.guide.TurnDirectionLabelPolicy.nameOnly(
        com.rokid.hud.shared.guide.TurnDirectionLabelPolicy.screenLabel(
            activeInstruction(), state.roadName, state.landmark, state.destName, state.latitude, state.longitude,
            extraNames = state.laneDestinations,
            isHighwayExit = com.rokid.hud.shared.guide.TurnDirectionLabelPolicy.isHighwayExitContext(
                activeInstruction(), activeManeuver(), state.highwayGuideKind, state.highwayGuide
            )
        )
    )

    /**
     * v1.01 (#4 `v1.01-HWY-EXIT-CONNECTED-FORK-01`): **표지판식 방면 배지** — `부평IC 480m · 계양 ↗`.
     * 거리 숫자([MidExpandVisualPolicy.DIST_TEXT_SCALE] 배)를 크게 강조하고 이름·방면은 한 줄에 나란히 둔다.
     * 상자 높이·중심은 기존 [drawMidExpandLabel] 과 같은 `labelCenterY(top)` 기준(상단 띠 y 0.50h 아래).
     */
    private fun drawMidExpandSignLabel(
        canvas: Canvas, cx: Float, cy: Float,
        parts: List<com.rokid.hud.shared.guide.MidExpandVisualPolicy.Part>, tint: Int
    ) {
        if (parts.isEmpty()) return
        val mv = com.rokid.hud.shared.guide.MidExpandVisualPolicy
        val base = 15.5f
        val paints = parts.map { p ->
            val size = when (p.kind) {
                "dist" -> base * mv.DIST_TEXT_SCALE
                "area", "arrow" -> 13.5f
                else -> base
            }
            ringPaint().apply {
                color = tint
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = size; textAlign = Paint.Align.LEFT
            }
        }
        val widths = FloatArray(parts.size)
        val gaps = FloatArray(parts.size)
        var contentW = 0f
        for (i in parts.indices) {
            widths[i] = paints[i].measureText(parts[i].text)
            gaps[i] = when {
                i == 0 -> 0f
                parts[i].kind == "dist" -> 6f
                parts[i].kind == "arrow" -> 5f
                else -> 15f // `·` 들어가는 자리
            }
            contentW += widths[i] + gaps[i]
        }
        val padX = 9f; val boxH = 26f
        var l = cx - contentW / 2f - padX
        var r = cx + contentW / 2f + padX
        if (l < 4f) { r += 4f - l; l = 4f }
        if (r > canvas.width - 4f) { l -= r - (canvas.width - 4f); r = canvas.width - 4f }
        val t = cy - boxH / 2f; val b = cy + boxH / 2f
        canvas.drawRoundRect(l, t, r, b, 5f, 5f, ringPaint().apply { color = Color.BLACK; style = Paint.Style.FILL })
        canvas.drawRoundRect(l, t, r, b, 5f, 5f, ringPaint().apply { color = tint; style = Paint.Style.STROKE; strokeWidth = 1.8f })
        var x = l + (r - l - contentW) / 2f
        val dot = ringPaint().apply {
            color = tint; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = base; textAlign = Paint.Align.CENTER
        }
        for (i in parts.indices) {
            if (parts[i].kind == "area" && gaps[i] > 0f) {
                canvas.drawText("·", x + gaps[i] / 2f, cy - (dot.descent() + dot.ascent()) / 2f, dot)
            }
            x += gaps[i]
            val p = paints[i]
            canvas.drawText(parts[i].text, x, cy - (p.descent() + p.ascent()) / 2f, p)
            x += widths[i]
        }
    }

    /** v1.01 (#1): 곡선 중심선을 따라 [wStart]→[wEnd] 폭으로 채우는 노면 카펫(은은한 발광). */
    private fun drawRoadCarpet(canvas: Canvas, pts: List<FloatArray>, color: Int, alpha: Int, wStart: Float, wEnd: Float) {
        if (pts.size < 2) return
        val n = pts.size
        val left = ArrayList<FloatArray>(n)
        val right = ArrayList<FloatArray>(n)
        for (i in 0 until n) {
            val a = pts[if (i == 0) 0 else i - 1]
            val b = pts[if (i == n - 1) n - 1 else i + 1]
            var tx = b[0] - a[0]; var ty = b[1] - a[1]
            val len = kotlin.math.hypot(tx.toDouble(), ty.toDouble()).toFloat().coerceAtLeast(0.0001f)
            tx /= len; ty /= len
            val nx = -ty; val ny = tx
            val t = i.toFloat() / (n - 1).coerceAtLeast(1)
            val hw = (wStart + (wEnd - wStart) * t) * 0.5f
            left.add(floatArrayOf(pts[i][0] + nx * hw, pts[i][1] + ny * hw))
            right.add(floatArrayOf(pts[i][0] - nx * hw, pts[i][1] - ny * hw))
        }
        val path = ringPath().apply {
            moveTo(left[0][0], left[0][1])
            for (i in 1 until n) lineTo(left[i][0], left[i][1])
            for (i in n - 1 downTo 0) lineTo(right[i][0], right[i][1])
            close()
        }
        canvas.drawPath(path, povPaint(color, alpha, 0f, fill = true))
    }

    /**
     * v1.01 (#1): 카펫/리본 화살표 안쪽의 **굵고 매끄러운 쉐브론**(가운데 방향 `>` 꺾쇠)을 [count] 개만 그린다.
     * 잘게 쪼개지 않고 2개만 두어 주행 중 광학 떨림·눈부심을 막는다. 화살촉 구간(끝 24%)은 피한다.
     */
    private fun drawCarpetChevrons(
        canvas: Canvas, pts: List<FloatArray>, count: Int, size: Float, strokeW: Float, color: Int
    ) {
        if (pts.size < 3 || count <= 0) return
        val n = pts.size
        val cum = FloatArray(n)
        for (i in 1 until n) {
            cum[i] = cum[i - 1] + kotlin.math.hypot((pts[i][0] - pts[i - 1][0]).toDouble(), (pts[i][1] - pts[i - 1][1]).toDouble()).toFloat()
        }
        val total = cum[n - 1]
        if (total < 8f) return
        val fracs = if (count == 1) floatArrayOf(0.42f) else floatArrayOf(0.30f, 0.50f)
        val paint = povPaint(color, 255, strokeW)
        for (k in 0 until minOf(count, fracs.size)) {
            val d = total * fracs[k]
            var i = 0
            while (i < n - 2 && cum[i + 1] < d) i++
            val seg = (cum[i + 1] - cum[i]).coerceAtLeast(0.0001f)
            val t = ((d - cum[i]) / seg).coerceIn(0f, 1f)
            val x = pts[i][0] + (pts[i + 1][0] - pts[i][0]) * t
            val y = pts[i][1] + (pts[i + 1][1] - pts[i][1]) * t
            var ux = pts[i + 1][0] - pts[i][0]; var uy = pts[i + 1][1] - pts[i][1]
            val ul = kotlin.math.hypot(ux.toDouble(), uy.toDouble()).toFloat().coerceAtLeast(0.0001f)
            ux /= ul; uy /= ul
            val qx = -uy; val qy = ux
            val tipX = x + ux * size * 0.45f; val tipY = y + uy * size * 0.45f
            val bx = x - ux * size * 0.55f; val by = y - uy * size * 0.55f
            povPolyline(canvas, listOf(
                floatArrayOf(bx + qx * size * 0.72f, by + qy * size * 0.72f),
                floatArrayOf(tipX, tipY),
                floatArrayOf(bx - qx * size * 0.72f, by - qy * size * 0.72f)
            ), paint)
        }
    }

    /**
     * v1.01 (#2 `v1.01-UNDERPASS-SUNKEN-GEOMETRY-01`): **내려가는 지하차도(썬큰 포털)** —
     * 상판 가로 슬래브 + 난간 + 사선 옹벽 + 안쪽으로 좁아지는 깊이 리브 2겹 + 원형 `×` 진입금지.
     * 비선택(진행하지 않는 길) 실루엣이므로 모두 흐린 녹지(alpha ≤ 195)로만 그린다(밝은 진행 화살표 0).
     */
    private fun drawSunkenUnderpassPortal(
        canvas: Canvas, b: PovBox, name: String,
        boxW: Float = com.rokid.hud.shared.guide.SunkenUnderpassPolicy.BOX_W,
        boxH: Float = com.rokid.hud.shared.guide.SunkenUnderpassPolicy.BOX_H
    ) {
        val P = com.rokid.hud.shared.guide.SunkenUnderpassPolicy
        val g = hudBrightGreen
        val cx = P.CX
        // 로컬 220×100 기하를 상자 크기(220×100 또는 POV 172×89)에 맵핑
        val kx = boxW / P.BOX_W
        val ky = boxH / P.BOX_H
        val k = (kx + ky) / 2f
        fun q(x: Float, y: Float): FloatArray = b.p(x * kx, y * ky)
        fun sw(v: Float): Float = b.sz(v * k)
        // v1.01: 모든 포털 요소를 반투명 레이어(alpha 0.70)에 합성해 그린다 — 겹치는 선이 쌓여도 최대 178 을 넘지 않아
        //   비선택 실루엣(밝은 진행 화살표 아님)이 화살표보다 밝아지지 않는다.
        val layer = Paint().apply { alpha = (255 * 0.70f).toInt() }
        canvas.saveLayer(null, layer)
        // 1) 내려간 몸통(상판 아래 → 지면) 어두운 채움
        val pit = ringPath().apply {
            val a = q(cx - P.WALL_TOP_HALF, P.DECK_BOTTOM); moveTo(a[0], a[1])
            val b2 = q(cx + P.WALL_TOP_HALF, P.DECK_BOTTOM); lineTo(b2[0], b2[1])
            val c2 = q(cx + P.WALL_BOT_HALF, P.GROUND_Y); lineTo(c2[0], c2[1])
            val d2 = q(cx - P.WALL_BOT_HALF, P.GROUND_Y); lineTo(d2[0], d2[1])
            close()
        }
        canvas.drawPath(pit, povPaint(g, 60, 0f, fill = true))
        // 2) 깊이 리브 2겹 — 안쪽으로 좁아지는 사다리꼴(아래로 내려가는 깊이감)
        for (band in P.DEPTH_BANDS) {
            val hw = band[0]; val ty = band[1]
            povPolyline(canvas, listOf(q(cx - hw, ty), q(cx + hw, ty)), povPaint(g, 165, sw(1.6f)))
            povPolyline(canvas, listOf(q(cx - hw, ty), q(cx - (hw - 4f), P.GROUND_Y)), povPaint(g, 165, sw(1.6f)))
            povPolyline(canvas, listOf(q(cx + hw, ty), q(cx + (hw - 4f), P.GROUND_Y)), povPaint(g, 165, sw(1.6f)))
        }
        // 3) 사선 옹벽 2줄(상판 아래 → 지면 안쪽으로 좁아짐) + 지면선
        povPolyline(canvas, listOf(
            q(P.leftWallX(P.DECK_BOTTOM), P.DECK_BOTTOM), q(P.leftWallX(P.GROUND_Y), P.GROUND_Y)
        ), povPaint(g, 255, sw(2.6f)))
        povPolyline(canvas, listOf(
            q(P.rightWallX(P.DECK_BOTTOM), P.DECK_BOTTOM), q(P.rightWallX(P.GROUND_Y), P.GROUND_Y)
        ), povPaint(g, 255, sw(2.6f)))
        povPolyline(canvas, listOf(
            q(cx - P.DECK_HALF - 2f, P.GROUND_Y), q(cx + P.DECK_HALF + 2f, P.GROUND_Y)
        ), povPaint(g, 205, sw(1.8f)))
        // 4) 상판 가로 슬래브 + 난간(가로 난간살 + 세로 기둥 5개)
        val deckMid = (P.DECK_TOP + P.DECK_BOTTOM) / 2f
        povPolyline(canvas, listOf(q(cx - P.DECK_HALF, deckMid), q(cx + P.DECK_HALF, deckMid)), povPaint(g, 255, sw(5.4f)))
        val railY = P.DECK_TOP - P.RAIL_H
        povPolyline(canvas, listOf(q(cx - P.DECK_HALF + 2f, railY), q(cx + P.DECK_HALF - 2f, railY)), povPaint(g, 225, sw(1.6f)))
        for (k2 in 0..4) {
            val rx = cx - P.DECK_HALF + 4f + k2 * (2f * P.DECK_HALF - 8f) / 4f
            povPolyline(canvas, listOf(q(rx, railY), q(rx, P.DECK_TOP)), povPaint(g, 225, sw(1.4f)))
        }
        // 5) 원형 `×` 진입금지 표시(굵은 원 + X)
        val xc = q(P.X_CX, P.X_CY)
        canvas.drawCircle(xc[0], xc[1], sw(P.X_R), povPaint(g, 255, sw(2.6f)))
        val d = P.X_R * 0.60f
        povPolyline(canvas, listOf(q(P.X_CX - d, P.X_CY - d), q(P.X_CX + d, P.X_CY + d)), povPaint(g, 255, sw(2.5f)))
        povPolyline(canvas, listOf(q(P.X_CX + d, P.X_CY - d), q(P.X_CX - d, P.X_CY + d)), povPaint(g, 255, sw(2.5f)))
        // 6) 이름 — 난간 위 작은 글씨(라벨 박스 아래·겹침 0)
        if (name.isNotBlank()) {
            val tp = ringPaint().apply {
                color = g; alpha = 245; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textAlign = Paint.Align.CENTER; textSize = sw(9.5f)
            }
            tp.textSize = HudRenderPolicy.fitTextSize(tp.textSize, tp.measureText(name), sw(76f), 0.6f)
            val np = q(cx, railY - 3.5f)
            canvas.drawText(name, np[0], np[1], tp)
        }
        canvas.restore()
    }

    /**
     * v1.01 (#4): 중앙 확장 중 하단 우측(안내 칸)의 **간결한 2줄 요약 카드** —
     * 중복 대형 거리·표지판 카드·POV 도식을 대신해 시선을 중앙 도식 한 곳으로 모은다.
     */
    private fun drawTripleMidExpandSummaryCard(
        canvas: Canvas, w: Float, h: Float, e: com.rokid.hud.shared.guide.ConfusingRoadExpandPolicy.Expand
    ) {
        val mv = com.rokid.hud.shared.guide.MidExpandVisualPolicy
        val lines = mv.summaryLines(e, midExpandAreaName()).filter { it.isNotBlank() }
        if (lines.isEmpty()) return
        val z = HudRenderPolicy.tripleGuideZone(w, h, state.mapOnRight)
        val s = HudRenderPolicy.tripleCenterScale(w, h)
        val left = z[0] + 3f
        val right = z[2] - 3f
        val top = z[1] + (4f + (if (state.batteryBottom && !state.mapOnRight) HudRenderPolicy.POV_BATTERY_OFFSET else 0f)) * s
        val bottom = z[1] + 118f * s
        canvas.drawRoundRect(left, top, right, bottom, 6f, 6f, ringPaint().apply { style = Paint.Style.FILL; color = Color.BLACK })
        canvas.drawRoundRect(left, top, right, bottom, 6f, 6f, ringPaint().apply { style = Paint.Style.STROKE; strokeWidth = 1.6f; color = hudGreen })
        val innerW = (right - left) - 10f
        val lineH = (bottom - top) * 0.36f
        var cy = top + (bottom - top) * 0.30f
        for ((i, text) in lines.withIndex()) {
            val p = ringPaint().apply {
                color = if (i == 0) hudBrightGreen else hudGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = (if (i == 0) 15.5f else 12.5f) * s
                textAlign = Paint.Align.CENTER
            }
            val fit = fitTextToWidth(text, p, innerW, 0.55f)
            canvas.drawText(fit, (left + right) / 2f, cy - (p.descent() + p.ascent()) / 2f, p)
            cy += lineH
        }
        // v1.01 (#4): 톨게이트 거리 보조 배지(`TG 487m`)는 요약 카드와 같은 안내 칸의 배지 줄에 유지한다(실데이터만).
        val tg = com.rokid.hud.shared.guide.HighwaySchematicPolicy.tgBadge(state.tollDistM)
        if (tg.isNotBlank()) {
            val row = HudRenderPolicy.tripleBadgeRect(w, h, state.mapOnRight)
            val tp = ringPaint().apply {
                color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 11.5f * s
            }
            val bw = (tp.measureText(tg) + 14f * s).coerceAtMost(row[2] - row[0])
            val bh = (row[3] - row[1])
            val bl = (row[0] + row[2]) / 2f - bw / 2f
            drawInvertedBadge(canvas, bl, row[1], bw, bh, tg)
        }
    }

    /** v0.94: 우측 칸 POV 도식 — 하단 3분할의 우측(안내) 칸만 대신 그린다(좌 속도/ETA·중앙 지도는 그대로). */
    private fun drawTripleRightPovZone(canvas: Canvas, w: Float, h: Float, pov: com.rokid.hud.shared.guide.RightPovPolicy.Pov) {
        if (pov.kind == com.rokid.hud.shared.guide.RightPovPolicy.KIND_EXIT_CHAIN) {
            drawPovExitChain(canvas, w, h, pov)
            return
        }
        drawPovDiagram(canvas, HudRenderPolicy.povDiagramRect(w, h, state.mapOnRight, state.batteryBottom), pov)
        drawPovDistance(canvas, w, h, pov)
        drawPovName(canvas, w, h, pov)
    }

    /** v0.94: 로컬 좌표(0..lw, 0..lh) → 상자 r 안(비율 유지·가운데 정렬). 왼쪽 진행이면 좌우 대칭(미러). */
    private inner class PovBox(val r: FloatArray, val lw: Float, val lh: Float, val mirror: Boolean) {
        val s: Float = minOf((r[2] - r[0]) / lw, (r[3] - r[1]) / lh)
        val ox: Float = r[0] + ((r[2] - r[0]) - lw * s) / 2f
        val oy: Float = r[1] + ((r[3] - r[1]) - lh * s) / 2f
        fun x(v: Float): Float = ox + (if (mirror) lw - v else v) * s
        fun y(v: Float): Float = oy + v * s
        fun p(x: Float, y: Float): FloatArray = floatArrayOf(x(x), y(y))
        fun sz(v: Float): Float = v * s
    }

    private fun povPaint(color: Int, alpha: Int, strokeW: Float, fill: Boolean = false): Paint =
        ringPaint().apply {
            style = if (fill) Paint.Style.FILL else Paint.Style.STROKE
            if (!fill) strokeWidth = strokeW
            strokeCap = if (fill) Paint.Cap.BUTT else Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.color = color
            this.alpha = alpha
        }

    private fun povPolyline(canvas: Canvas, pts: List<FloatArray>, paint: Paint) {
        if (pts.size < 2) return
        val p = ringPath().apply {
            moveTo(pts[0][0], pts[0][1])
            for (i in 1 until pts.size) lineTo(pts[i][0], pts[i][1])
        }
        canvas.drawPath(p, paint)
    }

    private fun povBezier(p0: FloatArray, p1: FloatArray, p2: FloatArray, p3: FloatArray, n: Int = 36): List<FloatArray> {
        val out = ArrayList<FloatArray>(n + 1)
        for (i in 0..n) {
            val t = i.toFloat() / n
            val mt = 1f - t
            out.add(
                floatArrayOf(
                    mt * mt * mt * p0[0] + 3f * mt * mt * t * p1[0] + 3f * mt * t * t * p2[0] + t * t * t * p3[0],
                    mt * mt * mt * p0[1] + 3f * mt * mt * t * p1[1] + 3f * mt * t * t * p2[1] + t * t * t * p3[1]
                )
            )
        }
        return out
    }

    private fun povQuad(p0: FloatArray, p1: FloatArray, p2: FloatArray, n: Int = 24): List<FloatArray> {
        val out = ArrayList<FloatArray>(n + 1)
        for (i in 0..n) {
            val t = i.toFloat() / n
            val mt = 1f - t
            out.add(
                floatArrayOf(
                    mt * mt * p0[0] + 2f * mt * t * p1[0] + t * t * p2[0],
                    mt * mt * p0[1] + 2f * mt * t * p1[1] + t * t * p2[1]
                )
            )
        }
        return out
    }

    /** Catmull-Rom 스플라인 — 손그림 좌표 몇 개를 매끄러운 곡선 점열로(굵은 곡선 화살표용) */
    private fun povSpline(ctrl: List<FloatArray>, perSeg: Int = 8): List<FloatArray> {
        if (ctrl.size < 2) return ctrl
        val out = ArrayList<FloatArray>(ctrl.size * perSeg)
        for (i in 0 until ctrl.size - 1) {
            val p0 = ctrl[(i - 1).coerceAtLeast(0)]
            val p1 = ctrl[i]
            val p2 = ctrl[i + 1]
            val p3 = ctrl[(i + 2).coerceAtMost(ctrl.size - 1)]
            for (k in 0 until perSeg) {
                val t = k.toFloat() / perSeg
                val t2 = t * t
                val t3 = t2 * t
                val x = 0.5f * ((2f * p1[0]) + (-p0[0] + p2[0]) * t + (2f * p0[0] - 5f * p1[0] + 4f * p2[0] - p3[0]) * t2 + (-p0[0] + 3f * p1[0] - 3f * p2[0] + p3[0]) * t3)
                val y = 0.5f * ((2f * p1[1]) + (-p0[1] + p2[1]) * t + (2f * p0[1] - 5f * p1[1] + 4f * p2[1] - p3[1]) * t2 + (-p0[1] + 3f * p1[1] - 3f * p2[1] + p3[1]) * t3)
                out.add(floatArrayOf(x, y))
            }
        }
        out.add(ctrl.last().copyOf())
        return out
    }

    /** 폴리라인을 진행 방향 기준 오른쪽(또는 왼쪽)으로 [dist] 만큼 평행 이동한 점열(흐린 바깥 외곽선용) */
    private fun povOffsetPolyline(pts: List<FloatArray>, dist: Float, rightHand: Boolean = true): List<FloatArray> {
        val n = pts.size
        if (n < 2) return emptyList()
        val out = ArrayList<FloatArray>(n)
        for (i in 0 until n) {
            val a = pts[if (i == 0) 0 else i - 1]
            val b = pts[if (i == n - 1) n - 1 else i + 1]
            var tx = b[0] - a[0]
            var ty = b[1] - a[1]
            val len = kotlin.math.hypot(tx.toDouble(), ty.toDouble()).toFloat()
            if (len < 0.0001f) { out.add(floatArrayOf(pts[i][0], pts[i][1])); continue }
            tx /= len; ty /= len
            val nx = -ty
            val ny = tx
            val k = if (rightHand) 1f else -1f
            out.add(floatArrayOf(pts[i][0] + nx * dist * k, pts[i][1] + ny * dist * k))
        }
        return out
    }

    /**
     * v0.99 (#11 `v0.99-UNDERPASS-SIDE-ARROW-CURVE-01`): 지하차도 옆길 화살표 로컬 점열 —
     * [com.rokid.hud.shared.guide.UnderpassSideArrowPolicy] 단일 연속 베지어(중앙 수직 상승 → 옆길 곡선)를
     * 로컬 상자(0..lw, 0..lh)에 매핑한다. [side] −1 이면 좌우 대칭.
     */
    private fun underpassSideArrowPts(side: Int, lw: Float, lh: Float, topInset: Float = 0f, n: Int = 32): List<FloatArray> {
        val g = com.rokid.hud.shared.guide.UnderpassSideArrowPolicy.sample(side, n)
        val y0 = topInset; val y1 = lh
        return g.map { floatArrayOf(it[0] * lw, y0 + it[1] * (y1 - y0)) }
    }

    /** 곡선 중심선을 따라 양쪽으로 [w0]→[w1] 반폭 밴드(고가도로 Deck 외곽선 2줄) */
    private fun povBandEdges(center: List<FloatArray>, w0: Float, w1: Float): Pair<List<FloatArray>, List<FloatArray>> {
        val n = center.size
        val lo = ArrayList<FloatArray>(n)
        val hi = ArrayList<FloatArray>(n)
        for (i in 0 until n) {
            val a = center[if (i == 0) 0 else i - 1]
            val b = center[if (i == n - 1) n - 1 else i + 1]
            var tx = b[0] - a[0]
            var ty = b[1] - a[1]
            val len = kotlin.math.hypot(tx.toDouble(), ty.toDouble()).toFloat().coerceAtLeast(0.0001f)
            tx /= len; ty /= len
            val nx = -ty
            val ny = tx
            val w = w0 + (w1 - w0) * i.toFloat() / (n - 1).coerceAtLeast(1)
            lo.add(floatArrayOf(center[i][0] + nx * w, center[i][1] + ny * w))
            hi.add(floatArrayOf(center[i][0] - nx * w, center[i][1] - ny * w))
        }
        return Pair(lo, hi)
    }

    /**
     * v1.01 (#1 `v1.01-TAPERED-RIBBON-ARROW-01`): **테이퍼드 리본 화살표** — 밑이 넓고 화살촉 쪽으로
     * 자연스럽게 가늘어지는 채운 리본 몸통 + 살짝 파인 쉐브론 화살촉. v1.00 까지의 균일 캡슐형(둥근
     * 시작점이 허공에 뜨고 화살촉이 둔탁하던 모양)을 대신한다.
     * [pts] 중심선을 따라 [shaftW] → [shaftW]×[taper] 로 가늘어지고, 끝에 [headLen] × [headW] 쉐브론 촉.
     * [halo] 를 켜면 바깥에 검정 테두리를 깔아 흐린 선 위를 지날 때도 또렷하게 분리된다.
     */
    private fun povFilledArrow(
        canvas: Canvas, pts: List<FloatArray>, color: Int,
        shaftW: Float, headW: Float, headLen: Float, halo: Boolean = false, alpha: Int = 255,
        taper: Float = 0.72f
    ) {
        if (pts.size < 2) return
        var total = 0f
        for (i in 0 until pts.size - 1) {
            total += kotlin.math.hypot((pts[i + 1][0] - pts[i][0]).toDouble(), (pts[i + 1][1] - pts[i][1]).toDouble()).toFloat()
        }
        if (total <= headLen + 1f) return
        val baseAt = total - headLen
        // 누적 길이·접선 — 리본 몸통 다각형과 화살촉 밑변을 만든다
        val cum = FloatArray(pts.size)
        for (i in 1 until pts.size) {
            cum[i] = cum[i - 1] + kotlin.math.hypot((pts[i][0] - pts[i - 1][0]).toDouble(), (pts[i][1] - pts[i - 1][1]).toDouble()).toFloat()
        }
        fun pointAt(d: Float): FloatArray {
            if (d <= 0f) return floatArrayOf(pts[0][0], pts[0][1])
            if (d >= total) return floatArrayOf(pts.last()[0], pts.last()[1])
            var i = 0
            while (i < pts.size - 2 && cum[i + 1] < d) i++
            val seg = (cum[i + 1] - cum[i]).coerceAtLeast(0.0001f)
            val t = ((d - cum[i]) / seg).coerceIn(0f, 1f)
            return floatArrayOf(pts[i][0] + (pts[i + 1][0] - pts[i][0]) * t, pts[i][1] + (pts[i + 1][1] - pts[i][1]) * t)
        }
        val basePt = pointAt(baseAt)
        val tip = pts.last()
        var dx = tip[0] - basePt[0]
        var dy = tip[1] - basePt[1]
        val dl = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(0.001f)
        dx /= dl; dy /= dl
        val px = -dy
        val py = dx
        // 몸통 중심선: 시작 … 화살촉 밑변까지
        val center = ArrayList<FloatArray>()
        for (i in pts.indices) {
            if (cum[i] >= baseAt) break
            center.add(pts[i])
        }
        center.add(basePt)
        // 테이퍼드 리본 다각형(왼쪽 가장자리 + 오른쪽 가장자리 역순)
        val n = center.size
        val leftPts = ArrayList<FloatArray>(n)
        val rightPts = ArrayList<FloatArray>(n)
        for (i in 0 until n) {
            val a = center[if (i == 0) 0 else i - 1]
            val b = center[if (i == n - 1) n - 1 else i + 1]
            var tx = b[0] - a[0]
            var ty = b[1] - a[1]
            val len = kotlin.math.hypot(tx.toDouble(), ty.toDouble()).toFloat().coerceAtLeast(0.0001f)
            tx /= len; ty /= len
            val nx = -ty
            val ny = tx
            val t = if (n <= 1) 0f else i.toFloat() / (n - 1)
            val hw = shaftW * 0.5f * (1f + (taper - 1f) * t)
            leftPts.add(floatArrayOf(center[i][0] + nx * hw, center[i][1] + ny * hw))
            rightPts.add(floatArrayOf(center[i][0] - nx * hw, center[i][1] - ny * hw))
        }
        val ribbon = ringPath().apply {
            moveTo(leftPts[0][0], leftPts[0][1])
            for (i in 1 until n) lineTo(leftPts[i][0], leftPts[i][1])
            for (i in n - 1 downTo 0) lineTo(rightPts[i][0], rightPts[i][1])
            close()
        }
        // 쉐브론 화살촉(밑변이 살짝 파인 4각형) — halo 는 같은 모양을 조금 키워 검정으로 먼저 깐다
        fun headPath(scaleW: Float, shift: Float): Path {
            val bw = headW * 0.5f * scaleW
            val tipX = tip[0] + dx * shift; val tipY = tip[1] + dy * shift
            val notchX = basePt[0] + dx * (headLen * 0.20f) - dx * shift * 0.5f
            val notchY = basePt[1] + dy * (headLen * 0.20f) - dy * shift * 0.5f
            return ringPath().apply {
                moveTo(tipX, tipY)
                lineTo(basePt[0] + px * bw, basePt[1] + py * bw)
                lineTo(notchX, notchY)
                lineTo(basePt[0] - px * bw, basePt[1] - py * bw)
                close()
            }
        }
        if (halo) {
            val hw = shaftW * 0.42f
            // 리본 외곽 검정 테두리(굵은 검정 스트로크 + 리본보다 넓은 검정 화살촉)
            povPolyline(canvas, center, povPaint(Color.BLACK, 255, shaftW + hw))
            canvas.drawPath(headPath(1f + (hw / headW.coerceAtLeast(1f)), hw * 0.25f), povPaint(Color.BLACK, 255, 0f, fill = true))
        }
        canvas.drawPath(ribbon, povPaint(color, alpha, 0f, fill = true))
        canvas.drawPath(headPath(1f, 0f), povPaint(color, alpha, 0f, fill = true))
    }

    /** 속을 비운 둥근 터널 포털 아치(윗모서리만 둥글게) — 아래는 트여 있다 */
    private fun povPortalPoints(b: PovBox, x0: Float, x1: Float, ytop: Float, ybot: Float, r: Float): List<FloatArray> {
        val pts = ArrayList<FloatArray>()
        pts.add(b.p(x0, ybot))
        for (i in 0..10) {
            val a = Math.PI - (Math.PI / 2.0) * i / 10.0
            pts.add(b.p(x0 + r + r * kotlin.math.cos(a).toFloat(), ytop + r - r * kotlin.math.sin(a).toFloat()))
        }
        pts.add(b.p(x1 - r, ytop))
        for (i in 1..10) {
            val a = Math.PI / 2.0 - (Math.PI / 2.0) * i / 10.0
            pts.add(b.p(x1 - r + r * kotlin.math.cos(a).toFloat(), ytop + r - r * kotlin.math.sin(a).toFloat()))
        }
        pts.add(b.p(x1, ybot))
        return pts
    }

    /** v0.94 (#1~#3): POV 도식 한 장 — 고가도로 / 지하차도 / 고속도로 진입(좌우 대칭 SSOT) + v0.95 옆길·아래길 */
    private fun drawPovDiagram(canvas: Canvas, r: FloatArray, pov: com.rokid.hud.shared.guide.RightPovPolicy.Pov) {
        when (pov.kind) {
            com.rokid.hud.shared.guide.RightPovPolicy.KIND_OVERPASS -> drawPovOverpass(canvas, r)
            com.rokid.hud.shared.guide.RightPovPolicy.KIND_UNDERPASS -> drawPovUnderpass(canvas, r)
            com.rokid.hud.shared.guide.RightPovPolicy.KIND_HWY_ENTRY -> drawPovHwyEntry(canvas, r, pov.side)
            com.rokid.hud.shared.guide.RightPovPolicy.KIND_UNDERPASS_SIDE -> drawPovUnderpassSide(canvas, r, pov.side)
            com.rokid.hud.shared.guide.RightPovPolicy.KIND_OVERPASS_BELOW -> drawPovOverpassBelow(canvas, r)
        }
    }

    /**
     * v0.95 (#4·#9 UNDERPASS-SIDE-ARROW-EMPHASIS-01): **지하차도 옆길 POV** —
     * 지하차도 아치·진입 화살표는 흐리게(dim), 옆길 방향 화살표(오른쪽 ↗ / 왼쪽 ↖)만 굵고 진하게(`hudBrightGreen`).
     * [side] 로 좌우를 미러한다(SSOT).
     */
    private fun drawPovUnderpassSide(canvas: Canvas, r: FloatArray, side: Int) {
        val b = PovBox(r, 172f, 89f, side < 0)
        val bright = hudBrightGreen
        val dim = povPaint(hudGreen, 120, b.sz(2.4f))
        // 1) 흐린 지하차도 — v1.01 (#2 `v1.01-UNDERPASS-SUNKEN-GEOMETRY-01`): 중앙 확장과 같은 **썬큰 포털**(상판·난간·사선 옹벽·깊이 리브·원형 ×)
        //    v0.99 (#11 `v0.99-UNDERPASS-SIDE-ARROW-CURVE-01`): 아치 안쪽 진행 화살표(↑) 없음 — 지하차도는 비진행(흐린 실루엣)만.
        drawSunkenUnderpassPortal(canvas, b, "", boxW = 172f, boxH = 89f)
        // 2) 옆길 외곽선 2줄(흐림) + **중앙(지하차도 방향)에서 수직 상승 출발 → 부드러운 곡선으로 옆길(↗/↖)로 휘어 빠지는**
        //    단일 연속 베지어 화살표(UnderpassSideArrowPolicy · ROUND cap/join).
        val sideLine = povPaint(hudGreen, 165, b.sz(2.6f))
        povPolyline(canvas, listOf(b.p(122f, 88f), b.p(106f, 55f)), sideLine)
        povPolyline(canvas, listOf(b.p(164f, 88f), b.p(134f, 55f)), sideLine)
        // PovBox(mirror = side < 0) 가 좌우를 대칭하므로 로컬 도식은 항상 오른쪽 옆길( side=+1 ) 기하로 그린다.
        val arrowLocal = underpassSideArrowPts(side = 1, lw = 172f, lh = 89f, topInset = 3f, n = 36)
        val arrow = arrowLocal.map { b.p(it[0], it[1]) }
        drawRoadCarpet(canvas, arrow, bright, alpha = 58, wStart = b.sz(18f), wEnd = b.sz(12f))
        povPolyline(canvas, povOffsetPolyline(arrow, b.sz(4.5f), rightHand = false), povPaint(hudGreen, 120, b.sz(1.8f)))
        povFilledArrow(canvas, arrow, bright, b.sz(12f), b.sz(26f), b.sz(20f), halo = true)
        drawCarpetChevrons(canvas, arrow, count = 2, size = b.sz(6f), strokeW = b.sz(2.2f), color = Color.BLACK)
    }

    /**
     * v0.95 (#4·#9): **고가 아래길 POV** — 고가 진입(Deck·진입 화살표)은 흐리게(dim),
     * 아래 지상길의 굵은 직진 화살표만 진하게(`hudBrightGreen`) 그린다.
     */
    private fun drawPovOverpassBelow(canvas: Canvas, r: FloatArray) {
        val b = PovBox(r, 172f, 89f, false)
        val bright = hudBrightGreen
        val dim = povPaint(hudGreen, 115, b.sz(2.4f))
        val center = povBezier(floatArrayOf(44f, 80f), floatArrayOf(50f, 47f), floatArrayOf(88f, 21f), floatArrayOf(168f, 14f), 60)
            .map { b.p(it[0], it[1]) }
        val band = povBandEdges(center, b.sz(26f), b.sz(8f))
        val groundY = b.y(68f)
        // 대각선 Deck(흐림) + 교각 2개(흐림)
        for ((t, pw) in listOf(0.645f to 12f, 0.82f to 10.5f)) {
            val idx = (t * (center.size - 1)).toInt().coerceIn(0, center.size - 1)
            val px = band.first[idx][0]
            val top = band.first[idx][1] - b.sz(1.5f)
            val half = b.sz(pw) / 2f
            val pOut = povPaint(hudGreen, 140, b.sz(2.4f))
            povPolyline(canvas, listOf(floatArrayOf(px - half, top), floatArrayOf(px - half, groundY)), pOut)
            povPolyline(canvas, listOf(floatArrayOf(px + half, top), floatArrayOf(px + half, groundY)), pOut)
        }
        povPolyline(canvas, band.second, dim)
        povPolyline(canvas, band.first, dim)
        val cut = (0.62f * (center.size - 1)).toInt().coerceAtLeast(2)
        povFilledArrow(canvas, center.subList(0, cut + 1), hudGreen, b.sz(8f), b.sz(17f), b.sz(13f), alpha = 100)
        // 아래 지상길: 흐린 외곽선 2줄 + 굵고 진한 직진 화살표
        povPolyline(canvas, listOf(b.p(52f, 88f), b.p(66f, 66f)), povPaint(hudGreen, 165, b.sz(2.6f)))
        povPolyline(canvas, listOf(b.p(120f, 88f), b.p(108f, 66f)), povPaint(hudGreen, 165, b.sz(2.6f)))
        povFilledArrow(canvas, listOf(b.p(86f, 84f), b.p(86f, 62f)), bright, b.sz(13.5f), b.sz(28f), b.sz(22f), halo = true)
    }

    /**
     * v0.94 (#1 OVERPASS-POV-PERSPECTIVE-01): **고가도로 진입 운전석 시점** — 교각 2개 위로 올라가는
     * 굵은 고가 Deck(외곽선 2줄 · 가드레일 세로 살 없음) + Deck 을 따라 상승하는 밝은 곡선 화살표 +
     * 흐린 아래길(지상) 분리선 2줄. 하단 3버튼(←↑→) 없음.
     */
    private fun drawPovOverpass(canvas: Canvas, r: FloatArray) {
        val b = PovBox(r, 172f, 89f, false)
        val bright = hudBrightGreen
        // 1) 흐린 지상(아래길) 분리선 2줄
        povPolyline(canvas, listOf(b.p(92f, 68f), b.p(168f, 68f)), povPaint(hudGreen, 135, b.sz(2.0f)))
        povPolyline(canvas, listOf(b.p(104f, 79f), b.p(168f, 79f)), povPaint(hudGreen, 58, b.sz(1.8f)))
        // 2) 램프/Deck 중심선 + 반폭 밴드(굵은 외곽선 2줄 — 세로 살 없음)
        val centerLocal = povBezier(floatArrayOf(44f, 80f), floatArrayOf(50f, 47f), floatArrayOf(88f, 21f), floatArrayOf(168f, 14f), 60)
        val center = centerLocal.map { b.p(it[0], it[1]) }
        val band = povBandEdges(center, b.sz(26f), b.sz(8f))
        val edgeLo = band.first
        val edgeHi = band.second
        // 3) 교각 2개 — Deck 아래쪽 에지에서 지면(y=68)까지(어두운 채움 + 밝은 외곽)
        val groundY = b.y(68f)
        for ((t, pw) in listOf(0.645f to 12f, 0.82f to 10.5f)) {
            val idx = (t * (center.size - 1)).toInt().coerceIn(0, center.size - 1)
            val px = edgeLo[idx][0]
            val top = edgeLo[idx][1] - b.sz(1.5f)
            val half = b.sz(pw) / 2f
            canvas.drawRect(px - half, top, px + half, groundY, ringPaint().apply { style = Paint.Style.FILL; color = Color.rgb(0, 62, 25) })
            val pOut = povPaint(bright, 255, b.sz(3.2f))
            povPolyline(canvas, listOf(floatArrayOf(px - half, top), floatArrayOf(px - half, groundY)), pOut)
            povPolyline(canvas, listOf(floatArrayOf(px + half, top), floatArrayOf(px + half, groundY)), pOut)
            povPolyline(canvas, listOf(floatArrayOf(px - half, groundY), floatArrayOf(px + half, groundY)), pOut)
        }
        // 4) Deck 굵은 외곽선 2줄
        povPolyline(canvas, edgeHi, povPaint(bright, 255, b.sz(3.6f)))
        povPolyline(canvas, edgeLo, povPaint(bright, 255, b.sz(3.6f)))
        // 5) 밝게 채운 위쪽 곡선 진입 화살표 — Deck 중심선을 따라 상승
        val cut = (0.62f * (center.size - 1)).toInt().coerceAtLeast(2)
        povFilledArrow(canvas, center.subList(0, cut + 1), bright, b.sz(12.5f), b.sz(25f), b.sz(20f), halo = true)
    }

    /**
     * v0.94 (#2 UNDERPASS-POV-PERSPECTIVE-01): **지하차도 진입 운전석 시점** — 정면 수평~살짝 아래로
     * 마감한 굵은 터널 아치 2겹 + 터널 안으로 들어가는 밝은 ↑ 화살표.
     * ★ 발니님 손그림 확정: 오른쪽 지상 옆길은 **가운데 점선·화살표·라벨 없이 평행 외곽선 2줄만**.
     */
    private fun drawPovUnderpass(canvas: Canvas, r: FloatArray) {
        val b = PovBox(r, 172f, 89f, false)
        val bright = hudBrightGreen
        val thick = povPaint(bright, 255, b.sz(3.6f))
        // 진입 차로 외곽선 2줄
        povPolyline(canvas, listOf(b.p(22f, 88f), b.p(43f, 55f)), thick)
        povPolyline(canvas, listOf(b.p(137f, 88f), b.p(116f, 55f)), thick)
        // ★ 오른쪽 지상 옆길: 진입 차로 오른쪽 외곽선과 평행한 외곽선 2줄만(점선·화살표·라벨 없음)
        val sidePaint = povPaint(hudGreen, 205, b.sz(3.0f))
        val sideLines = com.rokid.hud.shared.guide.HighwaySchematicPolicy.UNDERPASS_ENTRY_SIDE_LINES
        val sideStart = 152.5f
        val sideGap = 15.5f
        for (k in 0 until sideLines) {
            val dxTop = (k * sideGap) * (21f / 33f)
            povPolyline(
                canvas,
                listOf(b.p(sideStart + k * sideGap, 88f), b.p(131.5f + dxTop, 55f)),
                sidePaint
            )
        }
        // 터널 아치(바깥 포털 → 안쪽 포털, 정면 수평 마감~살짝 아래)
        povPolyline(canvas, povPortalPoints(b, 33f, 126f, 13f, 55f, 22f), povPaint(bright, 255, b.sz(4.2f)))
        povPolyline(canvas, povPortalPoints(b, 43f, 116f, 24f, 55f, 14f), povPaint(bright, 255, b.sz(3.0f)))
        // 포털 발치 연결
        povPolyline(canvas, listOf(b.p(33f, 55f), b.p(43f, 55f)), thick)
        povPolyline(canvas, listOf(b.p(116f, 55f), b.p(126f, 55f)), thick)
        // 밝게 채운 ↑ 진입 화살표
        povFilledArrow(canvas, listOf(b.p(80f, 81f), b.p(80f, 39f)), bright, b.sz(14f), b.sz(33f), b.sz(21f), halo = false)
    }

    /**
     * v0.94 (#3 HWY-ENTRY-POV-PERSPECTIVE-01): **고속도로 진입 운전석 시점** — 직진 본선(흐린 화살표) +
     * 밝고 굵은 램프 진입 곡선 화살표 + 작은 도로변 미니 표지판 `IN`.
     * 방향은 [side] 하나(SSOT) — 왼쪽 진입이면 좌우 대칭(미러)으로 그린다.
     */
    private fun drawPovHwyEntry(canvas: Canvas, r: FloatArray, side: Int) {
        val b = PovBox(r, 172f, 89f, side < 0)
        val bright = hudBrightGreen
        val dim1 = povPaint(hudGreen, 135, b.sz(3.4f))
        // 본선 왼쪽 외곽선
        povPolyline(canvas, listOf(b.p(4f, 86f), b.p(54f, 16f)), dim1)
        // 본선 차선 점선(흐림)
        val dash = povPaint(hudGreen, 135, b.sz(2.0f))
        dash.pathEffect = android.graphics.DashPathEffect(floatArrayOf(b.sz(5.0f), b.sz(4.6f)), 0f)
        povPolyline(canvas, listOf(b.p(34f, 89f), b.p(60f, 16f)), dash)
        // 고어 라인(본선 오른쪽 → 고어 포인트 → 본선 우측 외곽선)
        povPolyline(canvas, listOf(b.p(92f, 89f), b.p(80f, 48f)), dim1)
        povPolyline(canvas, listOf(b.p(80f, 48f), b.p(65f, 16f)), povPaint(hudGreen, 135, b.sz(3.0f)))
        // 램프 안쪽 외곽선(고어에서 오른쪽 위로) + 램프 바깥쪽 외곽선(아래 오른쪽 → 오른쪽 위)
        val rampIn = povQuad(b.p(80f, 48f), b.p(98f, 32f), b.p(140f, 21f), 24) + listOf(b.p(168f, 18f))
        povPolyline(canvas, rampIn, povPaint(bright, 255, b.sz(3.4f)))
        povPolyline(canvas, povBezier(b.p(132f, 89f), b.p(130f, 68f), b.p(138f, 47f), b.p(169f, 30f), 30), povPaint(bright, 255, b.sz(3.4f)))
        // 본선 직진 흐린 화살표 2개(계속 가는 길)
        povFilledArrow(canvas, listOf(b.p(28.7f, 67f), b.p(40.8f, 45f)), hudGreen.let { alphaScale(it, 0.53f) }, b.sz(8.2f), b.sz(15f), b.sz(12f))
        povFilledArrow(canvas, listOf(b.p(63.7f, 67f), b.p(64.1f, 45f)), hudGreen.let { alphaScale(it, 0.34f) }, b.sz(8.2f), b.sz(16f), b.sz(12f))
        // 밝고 굵은 램프 진입 곡선 화살표
        povFilledArrow(
            canvas, povBezier(b.p(111f, 82f), b.p(108f, 63f), b.p(116f, 44f), b.p(149f, 31f), 30),
            bright, b.sz(12f), b.sz(25f), b.sz(20f), halo = true
        )
        // 작은 도로변 미니 표지판 `IN` — 기둥 + 받침 + 둥근 사각 테두리 + 글자
        val signL = b.x(150f); val signR = b.x(170.5f)
        val signT = b.y(47f); val signB = b.y(64f)
        val sl = minOf(signL, signR); val sr = maxOf(signL, signR)
        povPolyline(canvas, listOf(b.p(160.2f, 64f), b.p(160.2f, 81f)), povPaint(bright, 255, b.sz(2.4f)))
        povPolyline(canvas, listOf(b.p(155f, 82f), b.p(165.5f, 82f)), povPaint(bright, 255, b.sz(2.4f)))
        canvas.drawRoundRect(sl, signT, sr, signB, b.sz(3f), b.sz(3f), ringPaint().apply { style = Paint.Style.FILL; color = Color.BLACK })
        canvas.drawRoundRect(sl, signT, sr, signB, b.sz(3f), b.sz(3f), povPaint(bright, 255, b.sz(2.2f)))
        val tp = ringPaint().apply {
            color = bright; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = b.sz(11.5f); textAlign = Paint.Align.CENTER
        }
        tp.textSize = HudRenderPolicy.fitTextSize(tp.textSize, tp.measureText("IN"), (sr - sl) - b.sz(3f), 0.6f)
        canvas.drawText("IN", (sl + sr) / 2f, (signT + signB) / 2f - (tp.descent() + tp.ascent()) / 2f, tp)
    }

    /** v0.94 (#1~#3): 거리 글자(`300m`) — 도식 아래 가운데 */
    private fun drawPovDistance(canvas: Canvas, w: Float, h: Float, pov: com.rokid.hud.shared.guide.RightPovPolicy.Pov) {
        if (!pov.showsDist) return
        val r = HudRenderPolicy.povDistanceRect(w, h, state.mapOnRight, state.batteryBottom)
        val txt = com.rokid.hud.shared.guide.RightPovPolicy.distanceLabel(pov.distM)
        if (txt.isEmpty()) return
        val p = ringPaint().apply {
            color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = (r[3] - r[1]) * 0.96f; textAlign = Paint.Align.CENTER
        }
        p.textSize = HudRenderPolicy.fitTextSize(p.textSize, p.measureText(txt), (r[2] - r[0]) - 2f, 0.55f)
        canvas.drawText(txt, (r[0] + r[2]) / 2f, (r[1] + r[3]) / 2f - (p.descent() + p.ascent()) / 2f, p)
    }

    /**
     * v0.94 (#1~#3): **시설 이름만 탄력 글씨 크기** — 짧은(2~4자)·보통(5~8자)·긴(10자+) 이름 모두
     * [com.rokid.hud.shared.guide.RightPovLabelPolicy] 가 고른 크기·1~2줄로 상자 안에 가득 차게 그린다.
     * 실측 폭이 상자를 넘으면 한 번 더 비율 축소(넘침·잘림 0px). 실제 데이터가 없으면 아무것도 그리지 않는다.
     */
    private fun drawPovName(canvas: Canvas, w: Float, h: Float, pov: com.rokid.hud.shared.guide.RightPovPolicy.Pov) {
        if (!pov.showsName) return
        val r = HudRenderPolicy.povNameRect(w, h, state.mapOnRight, state.batteryBottom)
        val boxW = r[2] - r[0]
        val boxH = r[3] - r[1]
        if (boxW <= 2f || boxH <= 2f) return
        val fitted = com.rokid.hud.shared.guide.RightPovLabelPolicy.fit(pov.name, boxW, boxH)
        if (fitted.lines.isEmpty()) return
        val p = ringPaint().apply {
            color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        var size = fitted.size
        p.textSize = size
        val widest = fitted.lines.maxOf { p.measureText(it) }
        if (widest > boxW) {
            size = com.rokid.hud.shared.guide.RightPovLabelPolicy.shrinkToWidth("", widest, size, boxW)
            p.textSize = size
        }
        val lineH = size * com.rokid.hud.shared.guide.RightPovLabelPolicy.LINE_GAP
        val blockH = lineH * fitted.lines.size
        var cy = (r[1] + r[3]) / 2f - blockH / 2f + lineH / 2f
        for (line in fitted.lines) {
            canvas.drawText(line, (r[0] + r[2]) / 2f, cy - (p.descent() + p.ascent()) / 2f, p)
            cy += lineH
        }
    }

    /** v0.94 (#4): 둥근 사각 테두리 안 회전 화살표 아이콘 — 줄1 출구(램프) · 줄2 연속 회전 */
    private fun drawPovBoxedArrow(canvas: Canvas, left: Float, top: Float, size: Float, leftTurn: Boolean, color: Int, alpha: Int) {
        if (size < 6f) return
        canvas.drawRoundRect(left, top, left + size, top + size, size * 0.22f, size * 0.22f, povPaint(color, alpha, (size * 0.085f).coerceAtLeast(1.4f)))
        val dir = if (leftTurn) -1f else 1f
        val cx = left + size / 2f
        val cy = top + size / 2f
        val shaft = povPaint(color, alpha, size * 0.14f)
        val sx = cx - dir * size * 0.16f
        val bendY = cy - size * 0.06f
        val p = ringPath().apply {
            moveTo(sx, cy + size * 0.30f)
            lineTo(sx, bendY + size * 0.02f)
            quadTo(sx, bendY - size * 0.12f, sx + dir * size * 0.10f, bendY - size * 0.12f)
            lineTo(cx + dir * size * 0.14f, bendY - size * 0.12f)
        }
        canvas.drawPath(p, shaft)
        val tipX = cx + dir * size * 0.34f
        val ty = bendY - size * 0.12f
        val head = ringPath().apply {
            moveTo(tipX, ty)
            lineTo(tipX - dir * size * 0.20f, ty - size * 0.16f)
            lineTo(tipX - dir * size * 0.20f, ty + size * 0.16f)
            close()
        }
        canvas.drawPath(head, povPaint(color, alpha, 0f, fill = true))
    }

    /**
     * v0.94 (#4 EXIT-THEN-TURN-CHAIN-POV-01): **고속도로 출구 직후 연속 회전** 우측 칸 통합 도식.
     * 위 2줄 `[↱] {출구명} {거리}` / `[↰] {방면명}` (실데이터만, 폭에 맞춰 탄력 크기) +
     * 아래 흐린 본선 직진 + 고어 삼각형 + 한 줄로 이어진 굵은 출구→연속회전 곡선 화살표.
     * 방향은 `side`(출구 좌/우) · `turnSide`(다음 회전 좌/우) SSOT — 왼쪽 출구는 좌우 대칭.
     */
    private fun drawPovExitChain(canvas: Canvas, w: Float, h: Float, pov: com.rokid.hud.shared.guide.RightPovPolicy.Pov) {
        val s = HudRenderPolicy.tripleCenterScale(w, h)
        // ── 줄 1: [↱] 부평IC 300m (출구명 + 거리, 아는 값만) ──
        val r1 = HudRenderPolicy.povChainLine1Rect(w, h, state.mapOnRight, state.batteryBottom)
        val line1 = com.rokid.hud.shared.guide.RightPovPolicy.exitLine(pov.exitName, pov.distM)
        if (line1.isNotEmpty()) {
            val h1 = r1[3] - r1[1]
            val icon = minOf(h1, 26f * s)
            drawPovBoxedArrow(canvas, r1[0], r1[1] + (h1 - icon) / 2f, icon, pov.side < 0, hudBrightGreen, 255)
            val tx = r1[0] + icon + 4f * s
            val p = ringPaint().apply {
                color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = h1 * 0.94f; textAlign = Paint.Align.LEFT
            }
            val fit = fitTextToWidth(line1, p, (r1[2] - tx - 2f * s).coerceAtLeast(10f), 0.55f)
            canvas.drawText(fit, tx, (r1[1] + r1[3]) / 2f - (p.descent() + p.ascent()) / 2f, p)
        }
        // ── 줄 2: [↰] 부평방면 (다음 회전 방면명 — 실데이터 있을 때만) ──
        if (pov.showsDirection) {
            val r2 = HudRenderPolicy.povChainLine2Rect(w, h, state.mapOnRight, state.batteryBottom)
            val h2 = r2[3] - r2[1]
            val icon = minOf(h2, 22f * s)
            drawPovBoxedArrow(canvas, r2[0], r2[1] + (h2 - icon) / 2f, icon, pov.turnSide < 0, hudGreen, 235)
            val tx = r2[0] + icon + 4f * s
            val p = ringPaint().apply {
                color = hudGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = h2 * 0.96f; textAlign = Paint.Align.LEFT
            }
            // v1.01 (#5): 하단 우측 라벨 여백·축약 정리 — 긴 방면명은 `방면` 접미를 먼저 떼고,
            //   오른쪽 여백(2f·s)을 남긴 폭 안에서 글자 축소 → 그래도 넘치면 말줄임(빡빡함 제거)
            val maxW2 = (r2[2] - tx - 2f * s).coerceAtLeast(10f)
            var name2 = pov.directionName.trim()
            if (name2.endsWith("방면") && p.measureText(name2) * 0.62f > maxW2) name2 = name2.removeSuffix("방면").trimEnd()
            val fit = fitTextToWidth(name2, p, maxW2, 0.62f)
            canvas.drawText(fit, tx, (r2[1] + r2[3]) / 2f - (p.descent() + p.ascent()) / 2f, p)
        }
        // ── 도식: 흐린 본선(직진) + 고어 삼각형 + 굵은 출구→연속회전 곡선 화살표 ──
        drawPovExitChainDiagram(canvas, HudRenderPolicy.povChainDiagramRect(w, h, state.mapOnRight, state.batteryBottom), pov)
    }

    /**
     * v0.94 (#4): 출구→연속회전 통합 곡선 도식. 로컬 120×114(출구=오른쪽 기준)로 그리고
     * `side < 0` 이면 좌우 대칭(미러). 다음 회전이 출구와 **반대쪽**이면 위에서 되꺾는 고리형(시안),
     * **같은 쪽**이면 바깥으로 이어지는 곡선형으로 자동 생성한다(추정 금지 — maneuver/nextManeuver SSOT).
     */
    private fun drawPovExitChainDiagram(canvas: Canvas, r: FloatArray, pov: com.rokid.hud.shared.guide.RightPovPolicy.Pov) {
        val b = PovBox(r, 120f, 114f, pov.side < 0)
        val bright = hudBrightGreen
        // 1) 흐린 본선 — 좌우 외곽선 2줄 + 가운데 점선 + 위쪽 직진 꺾쇠(∧)
        val mainPaint = povPaint(hudGreen, 150, b.sz(2.6f))
        povPolyline(canvas, listOf(b.p(1f, 110f), b.p(11f, 2f)), mainPaint)
        povPolyline(canvas, listOf(b.p(32f, 110f), b.p(25f, 2f)), mainPaint)
        val dash = povPaint(hudGreen, 120, b.sz(2.0f))
        dash.pathEffect = android.graphics.DashPathEffect(floatArrayOf(b.sz(6f), b.sz(6f)), 0f)
        povPolyline(canvas, listOf(b.p(16.5f, 108f), b.p(16.2f, 4f)), dash)
        povPolyline(canvas, listOf(b.p(11.5f, 19f), b.p(19.5f, 1f), b.p(27f, 19f)), povPaint(hudGreen, 150, b.sz(2.6f)))
        // 2) 고어 삼각형(흐린 테두리)
        val gore = ringPath().apply {
            moveTo(b.x(37f), b.y(18f)); lineTo(b.x(37f), b.y(50f)); lineTo(b.x(55f), b.y(34f)); close()
        }
        canvas.drawPath(gore, povPaint(hudGreen, 130, b.sz(2.0f)))
        // 3) 굵은 출구→연속회전 곡선 화살표 (로컬 좌표 → 스플라인 → 장치 좌표)
        val opposite = pov.turnSide * pov.side < 0
        val ctrlLocal: List<FloatArray> = if (opposite) {
            // 출구와 반대쪽 회전: 오른쪽으로 나가 위에서 되꺾어 왼쪽으로 (시안 모양)
            listOf(
                floatArrayOf(26f, 112f), floatArrayOf(30f, 101f), floatArrayOf(36f, 91f), floatArrayOf(45f, 82f),
                floatArrayOf(56f, 74f), floatArrayOf(68f, 66f), floatArrayOf(80f, 58f), floatArrayOf(90f, 50f),
                floatArrayOf(96f, 42f), floatArrayOf(99f, 34f), floatArrayOf(99f, 27f), floatArrayOf(96f, 21f),
                floatArrayOf(90f, 16f), floatArrayOf(82f, 13f), floatArrayOf(72f, 12f), floatArrayOf(60f, 12f),
                floatArrayOf(50f, 12f), floatArrayOf(44f, 12f)
            )
        } else {
            // 출구와 같은 쪽 회전: 오른쪽으로 나가 바깥 위로 이어지는 곡선
            listOf(
                floatArrayOf(26f, 112f), floatArrayOf(30f, 101f), floatArrayOf(36f, 91f), floatArrayOf(45f, 82f),
                floatArrayOf(56f, 74f), floatArrayOf(68f, 66f), floatArrayOf(80f, 58f), floatArrayOf(90f, 50f),
                floatArrayOf(98f, 42f), floatArrayOf(104f, 34f), floatArrayOf(109f, 26f), floatArrayOf(113f, 17f)
            )
        }
        val local = povSpline(ctrlLocal, 6)
        // 흐린 바깥 외곽선(램프 바깥 경계) — 화살표 중심선을 진행 오른쪽으로 평행 이동
        val outerLocal = povOffsetPolyline(local, 13f, rightHand = true)
        val outerPts = outerLocal.subList(1, (outerLocal.size - 6).coerceAtLeast(3)).map { b.p(it[0], it[1]) }
        povPolyline(canvas, outerPts, povPaint(hudGreen, 120, b.sz(1.8f)))
        povFilledArrow(canvas, local.map { b.p(it[0], it[1]) }, bright, b.sz(11f), b.sz(24f), b.sz(14f), halo = true)
    }

    private fun drawTripleTunnelPortal(canvas: Canvas, w: Float, h: Float) {
        val r = HudRenderPolicy.tripleTunnelPortalRect(w, h, state.mapOnRight)
        val cx = (r[0] + r[2]) / 2f
        val top = r[1] + 1f
        val bottom = r[3] - 1f
        val halfH = (bottom - top) / 2f
        val outerR = minOf(halfH, (r[2] - r[0]) * 0.24f)
        val archTop = top
        val baseY = bottom
        // 1) 바깥 아치(반원+기둥) — 녹색 솔리드. Path(FILL)로 두껍게 채운다.
        val outer = ringPath().apply {
            moveTo(cx - outerR, baseY)
            lineTo(cx - outerR, archTop + outerR)
            arcTo(RectF(cx - outerR, archTop, cx + outerR, archTop + 2f * outerR), 180f, 180f, false)
            lineTo(cx + outerR, baseY)
            close()
        }
        canvas.drawPath(outer, solidGreen())
        // 2) 안쪽 검정 컷아웃 아치 — 아치 두께를 남기고 파낸다
        val thick = (outerR * 0.42f).coerceAtLeast(5f)
        val innerR = outerR - thick
        val innerBase = baseY
        val innerTop = archTop + thick
        val inner = ringPath().apply {
            moveTo(cx - innerR, innerBase)
            lineTo(cx - innerR, innerTop + innerR)
            arcTo(RectF(cx - innerR, innerTop, cx + innerR, innerTop + 2f * innerR), 180f, 180f, false)
            lineTo(cx + innerR, innerBase)
            close()
        }
        canvas.drawPath(inner, solidBlack())
        // 3) 안쪽 녹색 화살표 — 터널 안으로
        val arrowH = innerR * 1.45f
        drawSolidGreenArrow(canvas, cx, innerTop + innerR + arrowH * 0.30f, arrowH)
    }

    /**
     * v0.87 (CONFUSING-TWO-LAYER-ICON-01): **지하차도 진입 — C · 솔리드 실루엣**.
     * 위 둥근 상판 바 + 아래 사다리꼴 몸통(녹색 면) + 가운데 검정 컷아웃 화살표(위) — 레퍼런스 1번째 타일.
     */


    // ── v6.7: 지하차도 그림 · 이동식 카메라 · 갈림길 전용 도형 · 고속도로 이정표 · 톨게이트 한 줄 ──

    /**
     * v0.80 (ROAD-STRUCTURE-ICONS-01): **지하차도 진입 그림** — **둥근 아치형(∩) 지하차도 입구**.
     * 지면선 + 굵은 둥근 아치 + 안쪽 원근 아치 + 위(▲) 화살표로 한눈에 지하차도임을 보여 준다.
     */
    private fun drawTripleUnderpassPortal(canvas: Canvas, w: Float, h: Float) {
        val r = HudRenderPolicy.tripleTunnelPortalRect(w, h, state.mapOnRight)
        val cx = (r[0] + r[2]) / 2f
        val top = r[1] + 1f
        val bottom = r[3] - 1f
        val halfW = minOf((r[2] - r[0]) * 0.36f, (bottom - top) * 0.90f)
        val barH = (bottom - top) * 0.24f
        val bodyTop = top + barH + 2.5f
        // 1) 상판 바(둥근 사각, 녹색)
        canvas.drawRoundRect(cx - halfW * 1.02f, top, cx + halfW * 1.02f, top + barH, barH * 0.34f, barH * 0.34f, solidGreen())
        // 2) 사다리꼴 몸통(녹색)
        val body = ringPath().apply {
            moveTo(cx - halfW * 0.84f, bodyTop)
            lineTo(cx + halfW * 0.84f, bodyTop)
            lineTo(cx + halfW, bottom)
            lineTo(cx - halfW, bottom)
            close()
        }
        canvas.drawPath(body, solidGreen())
        // 3) 가운데 검정 컷아웃 화살표(위)
        val arrowH = (bottom - bodyTop) * 0.82f
        drawSolidCutoutArrow(canvas, cx, bodyTop + (bottom - bodyTop) * 0.52f, arrowH)
        // 4) v0.90 (#4): 진입 그림에도 옆길 화살표를 **흐리게** 표시 — 진입(밝은 본선 화살표) vs 옆길(흐린 화살표) 구분
        if (com.rokid.hud.shared.guide.StructureSolidIconPolicy.entryShowsDimSideArrow(solidStructureSpec())) {
            drawSolidSideHintArrow(canvas, cx + halfW * 1.30f, bodyTop + (bottom - bodyTop) * 0.52f, arrowH * 0.62f)
        }
    }

    /**
     * v0.87 (CONFUSING-TWO-LAYER-ICON-01): **고가도로 진입 — C · 솔리드 실루엣**.
     * 오른쪽 상판 + 왼쪽에서 올라가는 사선 램프 + 두 교각(녹색 면) + 컷아웃 화살표.
     */


    /**
     * v0.80 (SIGNAL-SPEED-CAM-ICON-01): **단속카메라 그림 아이콘** — `#00FF66` 단색 안경 시야에서 한눈에 구분되게
     *  - `signal_cam`: 신호위반 단속카메라 — 신호등(3구) + 카메라 몸통·렌즈
     *  - `speed_cam`: 과속 단속카메라 — 카메라 몸통·렌즈 + 속도선(과속) 표시
     * @param size 아이콘 전체 한 변(px)
     */
    private fun drawCameraKindGlyph(canvas: Canvas, cx: Float, cy: Float, size: Float, kind: String) {
        val stroke = ringPaint().apply {
            color = hudBrightGreen; style = Paint.Style.STROKE; strokeWidth = kotlin.math.max(1.2f, size * 0.08f)
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val fill = ringPaint().apply { color = hudBrightGreen; style = Paint.Style.FILL }
        val half = size / 2f
        val top = cy - half
        val left = cx - half
        if (kind == "signal_cam") {
            // 신호등(왼쪽 절반): 둥근 세로 몸통 + 3개 등(가운데만 채움 — 현재 신호 강조) + 꼭지
            val tl = left + size * 0.06f
            val tr = left + size * 0.44f
            val tt = top + size * 0.02f
            val tb = cy + half
            canvas.drawRoundRect(tl, tt, tr, tb, size * 0.12f, size * 0.12f, stroke)
            canvas.drawLine((tl + tr) / 2f, tt, (tl + tr) / 2f, tt - size * 0.12f, stroke)
            val r = (tr - tl) * 0.24f
            val rcx = (tl + tr) / 2f
            canvas.drawCircle(rcx, tt + (tb - tt) * 0.24f, r, stroke)
            canvas.drawCircle(rcx, tt + (tb - tt) * 0.50f, r, fill)
            canvas.drawCircle(rcx, tt + (tb - tt) * 0.76f, r, stroke)
            // 카메라 몸통(오른쪽 절반): 몸통 + 렌즈 + 상단 돌출부
            val cl = left + size * 0.48f
            val cr = left + size * 0.96f
            val ct = cy - size * 0.16f
            val cb = cy + size * 0.22f
            canvas.drawRoundRect(cl, ct, cr, cb, size * 0.08f, size * 0.08f, stroke)
            canvas.drawRoundRect(cl + (cr - cl) * 0.24f, ct - size * 0.12f, cl + (cr - cl) * 0.62f, ct + size * 0.03f, size * 0.04f, size * 0.04f, fill)
            canvas.drawCircle((cl + cr) / 2f, (ct + cb) / 2f, size * 0.12f, fill)
            // 받침대
            canvas.drawLine((cl + cr) / 2f, cb, (cl + cr) / 2f, cb + size * 0.16f, stroke)
        } else {
            // 과속 단속카메라: 카메라 몸통 + 렌즈 + 상단 돌출부 + 속도선 두 줄(빠른 흐름 표시)
            val cl = left + size * 0.30f
            val cr = left + size * 0.98f
            val ct = cy - size * 0.18f
            val cb = cy + size * 0.26f
            canvas.drawRoundRect(cl, ct, cr, cb, size * 0.08f, size * 0.08f, stroke)
            canvas.drawRoundRect(cl + (cr - cl) * 0.26f, ct - size * 0.13f, cl + (cr - cl) * 0.64f, ct + size * 0.03f, size * 0.04f, size * 0.04f, fill)
            canvas.drawCircle(cl + (cr - cl) * 0.52f, (ct + cb) / 2f, size * 0.14f, fill)
            // 받침대
            canvas.drawLine(cl + (cr - cl) * 0.52f, cb, cl + (cr - cl) * 0.52f, cb + size * 0.16f, stroke)
            // 속도선(왼쪽 두 줄) — 과속카메라임을 구분
            canvas.drawLine(left + size * 0.02f, cy - size * 0.08f, left + size * 0.22f, cy - size * 0.08f, stroke)
            canvas.drawLine(left + size * 0.08f, cy + size * 0.14f, left + size * 0.22f, cy + size * 0.14f, stroke)
        }
    }

    /** v0.81 (CAM-ICON-VISIBLE-BANNER-01): 전방 단속카메라 경고 칩을 띄우는가 — 차량(또는 안전운전) 중 1..CAMERA_ALERT_RANGE_M. */
    private fun cameraAlertChipActive(): Boolean =
        isDriving() && !state.indoorParking &&
            HudRenderPolicy.cameraChipActive(state.cameraDistM, CAMERA_ALERT_RANGE_M)

    /**
     * v0.81 (CAM-ICON-VISIBLE-BANNER-01): **화면 하단 우측 카메라 경고 칩**.
     *
     * 발니님 요청(2026-12-26 14:38·14:43): `"과속카메라 경고를 상단이 아닌 화면 하단 우선으로 옮겨줘. 카메라그림만 표시해.(신호.과속) 글자 작게하구 알림과함께 몇m거리와.
     * -기존 길게쓴 단속 글자표시는 삭제하구"`.
     *
     * 기존의 긴 문구(`! 200m 전방 과속단속 · 제한 60`)를 없애고 **큼직한 카메라 그림 아이콘 + 작은 `(신호)`/`(과속)`/`(신호·과속)` 글자 + `N m` 거리**만 띄운다.
     * 3분할에서는 안내 구역 맨 아래(다다음 예고·대중교통 도착 줄 자리)에, 다른 레이아웃에서는 화면 오른쪽 아래 모서리에 그린다.
     * `tripleCameraPoint` null 여부(경로선 없음·카메라 좌표 모름)와 무관하게 표시되고, `cameraDistM=-1`(통과)이면 즉시 사라진다.
     */
    private fun drawCameraAlertChip(canvas: Canvas, w: Float, h: Float, mode: MapLayoutMode) {
        if (!cameraAlertChipActive()) return
        val triple = mode == MapLayoutMode.BOTTOM_TRIPLE
        val r = if (triple) HudRenderPolicy.tripleCameraChipRect(w, h, state.mapOnRight)
        else HudRenderPolicy.cornerCameraChipRect(w, h)
        val ch = r[3] - r[1]
        // 바탕 — 지도·글자 위에 겹쳐도 읽히게 검정 + 밝은 테두리
        val bg = ringPaint().apply { style = Paint.Style.FILL; color = Color.BLACK; alpha = 242 }
        canvas.drawRoundRect(r[0], r[1], r[2], r[3], 5f, 5f, bg)
        val border = ringPaint().apply {
            style = Paint.Style.STROKE; strokeWidth = 1.8f; color = hudBrightGreen
        }
        canvas.drawRoundRect(r[0], r[1], r[2], r[3], 5f, 5f, border)
        // ① 큼직한 카메라 그림 아이콘 — 칩 높이를 거의 채운다(종류별: 신호위반 카메라 / 과속 카메라)
        val iconSize = ch * 0.84f
        val iconCx = r[0] + 3f + iconSize / 2f
        val iconCy = (r[1] + r[3]) / 2f
        val iconKind = com.rokid.hud.shared.guide.CameraKindPolicy.iconKind(
            if (state.cameraIsMobile) com.rokid.hud.shared.guide.CameraKindPolicy.MOBILE else state.cameraKind
        )
        drawCameraKindGlyph(canvas, iconCx, iconCy, iconSize, iconKind)
        // ② 오른쪽: 작은 종류 글자 `(신호)`/`(과속)`/`(신호·과속)` + 큰 거리 `N m`
        val textLeft = iconCx + iconSize / 2f + 4f
        val textMaxW = (r[2] - 3f - textLeft).coerceAtLeast(1f)
        val k = (ch / HudRenderPolicy.CAMERA_CHIP_H).coerceIn(0.78f, 1.2f)
        val kindText = HudRenderPolicy.cameraChipKindLabel(state.cameraKind, state.cameraIsMobile)
        val kindPaint = ringPaint().apply {
            color = hudGreen
            typeface = Typeface.MONOSPACE
            textSize = 11f * k
            textAlign = Paint.Align.LEFT
        }
        val kindFit = truncateText(kindText, kindPaint, textMaxW)
        val distText = HudRenderPolicy.cameraChipDistanceLabel(state.cameraDistM)
        val distPaint = ringPaint().apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 20f * k
            textAlign = Paint.Align.LEFT
        }
        distPaint.textSize = HudRenderPolicy.fitTextSize(distPaint.textSize, distPaint.measureText(distText), textMaxW, 0.6f)
        val line1Y = r[1] + ch * 0.34f
        val line2Y = r[1] + ch * 0.78f
        canvas.drawText(kindFit, textLeft, line1Y - (kindPaint.descent() + kindPaint.ascent()) / 2f, kindPaint)
        canvas.drawText(distText, textLeft, line2Y - (distPaint.descent() + distPaint.ascent()) / 2f, distPaint)
    }

    /** v6.7 (2): 음성 제보한 **이동식 카메라 그림** + `이동식 카메라 제보됨` 한 줄 — 가운데 구역 맨 위. */
    private fun drawTripleMobileCameraNotice(canvas: Canvas, w: Float, h: Float) {
        val r = HudRenderPolicy.tripleTunnelPortalRect(w, h, state.mapOnRight)
        val cx = (r[0] + r[2]) / 2f
        val cy = (r[1] + r[3]) / 2f
        val label = HudRenderPolicy.tripleMobileCameraNoticeText(true)
        val tp = ringPaint().apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 14f
            textAlign = Paint.Align.LEFT
        }
        val iw = 28f
        val ih = 22f
        val gap = 8f
        val textW = tp.measureText(label)
        val total = iw + gap + textW
        val sx = cx - total / 2f
        // 카메라 몸통 + 렌즈 + 상단 돌출부 + 삼각대
        val stroke = ringPaint().apply {
            style = Paint.Style.STROKE; strokeWidth = 2f; strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND; color = hudBrightGreen
        }
        val fill = ringPaint().apply { style = Paint.Style.FILL; color = hudBrightGreen }
        canvas.drawRoundRect(sx, cy - ih * 0.36f, sx + iw, cy + ih * 0.36f, 3.5f, 3.5f, stroke)
        canvas.drawRoundRect(sx + iw * 0.30f, cy - ih * 0.55f, sx + iw * 0.64f, cy - ih * 0.30f, 2f, 2f, fill)
        canvas.drawCircle(sx + iw * 0.50f, cy, ih * 0.20f, fill)
        canvas.drawLine(sx + iw * 0.50f, cy + ih * 0.36f, sx + iw * 0.36f, cy + ih * 0.66f, stroke)
        canvas.drawLine(sx + iw * 0.50f, cy + ih * 0.36f, sx + iw * 0.64f, cy + ih * 0.66f, stroke)
        canvas.drawText(label, sx + iw + gap, cy - (tp.descent() + tp.ascent()) / 2f, tp)
    }

    /** v6.7 (6): 갈림길 공통 그리기 도구 — 밝은 선 + 채운 화살촉. */
    private fun forkStroke(color: Int, width: Float): Paint {
        // v0.70 (D-2): 노면 유도선 단색 #00FF66 4단 밝기 — 내 갈래(밝은색)=100%, 나머지 갈래/구분선(hudMapGreen)=40%
        val p = if (color == hudMapGreen) forkDimPaint else forkBrightPaint
        p.color = color
        p.strokeWidth = width
        p.pathEffect = null
        p.alpha = if (color == hudMapGreen) {
            com.rokid.hud.shared.guide.HudBrightnessTokens.alphaOf(com.rokid.hud.shared.guide.HudBrightnessTokens.OTHER_BRANCH)
        } else 255
        return p
    }
    private fun forkFill(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; style = Paint.Style.FILL
    }
    private fun forkArrowHead(canvas: Canvas, x: Float, y: Float, dx: Float, dy: Float, size: Float, paint: Paint) {
        val len = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(0.001f)
        val ux = dx / len * size; val uy = dy / len * size
        val px = -uy * 0.62f; val py = ux * 0.62f
        val head = ringPath().apply {
            moveTo(x + ux, y + uy)
            lineTo(x - ux * 0.25f + px, y - uy * 0.25f + py)
            lineTo(x - ux * 0.25f - px, y - uy * 0.25f - py)
            close()
        }
        canvas.drawPath(head, paint)
    }

    /**
     * v6.7 (6): **고속도로 진입 그림** — 본선 두 줄 사이로 램프가 합류하는 도형.
     * 강조할 램프는 채운 두꺼운 선으로 그린다.
     */
    private fun drawTripleHighwayEntryGraphic(canvas: Canvas, w: Float, h: Float, kind: com.rokid.hud.shared.guide.LaneForkKind) {
        val r = HudRenderPolicy.tripleTunnelPortalRect(w, h, state.mapOnRight)
        val cx = (r[0] + r[2]) / 2f
        val top = r[1] + 2f
        val bottom = r[3] - 1f
        val side = when (state.highwayGuideSide) {
            "right" -> 1
            "left" -> -1
            // v0.70 (LA-14): 좌우 문구가 없으면 국내 고속 진입로 기본은 오른쪽(+1) — 예전에는 왼쪽 고정이었다
            else -> com.rokid.hud.shared.guide.LaneForkPolicy.sideFor(activeManeuver(), state.highwayEntry, state.underpass).let { if (it == 0) 1 else it }
        }
        val laneGap = 16f
        val mainX1 = cx - laneGap / 2f
        val mainX2 = cx + laneGap / 2f
        val dim = forkStroke(hudMapGreen, 2f)
        // 본선 좌우 차선 (위·아래로 길게)
        canvas.drawLine(mainX1, bottom, mainX1, top, dim)
        canvas.drawLine(mainX2, bottom, mainX2, top, dim)
        // 중앙 점선
        val dash = forkStroke(hudMapGreen, 1.3f).apply { alpha = com.rokid.hud.shared.guide.HudBrightnessTokens.alphaOf(com.rokid.hud.shared.guide.HudBrightnessTokens.DIVIDER); pathEffect = android.graphics.DashPathEffect(floatArrayOf(3f, 4f), 0f) }
        canvas.drawLine(cx, bottom, cx, top, dash)
        // 진입 램프: 아래쪽 옆에서 올라와 본선 가운데에 합류하는 막대 + 화살촉
        val sx = cx + side * (laneGap * 1.7f)
        val ex = cx + side * (laneGap * 0.15f)
        val ramp = ringPath().apply {
            moveTo(sx, bottom)
            cubicTo(sx, bottom - (bottom - top) * 0.30f, ex, bottom - (bottom - top) * 0.42f, ex, top + 5f)
        }
        canvas.drawPath(ramp, forkStroke(hudBrightGreen, 4.2f))
        forkArrowHead(canvas, ex, top + 3f, 0f, -1f, 8f, forkFill(hudBrightGreen))
        // v0.80 (ROAD-STRUCTURE-ICONS-01): 고속도로 방패 표지(둥근 방패 + ⌃⌃) — 한눈에 고속도로임을 알린다
        drawHighwayShieldGlyph(canvas, r[0] + 11f, top + 10f, 18f)
    }

    /**
     * v0.82 (#9 HIGHWAY-CAUTION-GUARD-01): **고속도로 진입 주의 비교 도식** — 경로는 일반도로(옆길)인데 바로 옆에
     * 고속도로 진입 램프가 있다. 흐린 램프(합류부)에 X, 우리 길은 밝은 직진 화살표 + `! 고속도로 진입 주의`.
     */
    private fun drawTripleHighwayCautionGraphic(canvas: Canvas, w: Float, h: Float) {
        val r = HudRenderPolicy.tripleTunnelPortalRect(w, h, state.mapOnRight)
        val cx = (r[0] + r[2]) / 2f
        val top = r[1] + 2f
        val bottom = r[3] - 9f
        val side = when (state.highwayGuideSide) {
            "left" -> -1f
            "right" -> 1f
            else -> com.rokid.hud.shared.guide.LaneForkPolicy.sideFor(activeManeuver(), state.highwayEntry, state.underpass).let { if (it == 0) 1f else it.toFloat() }
        }
        val dim = forkStroke(hudMapGreen, 1.8f).apply { alpha = 170 }
        val bright = forkStroke(hudBrightGreen, 3.8f)
        val fill = forkFill(hudBrightGreen)
        val xp = forkStroke(hudBrightGreen, 1.6f)
        // 1) 흐린 고속 진입 램프 — 위쪽으로 합류하는 차로(우리가 타지 않는 길)
        val rx = cx + side * 20f
        canvas.drawLine(rx - 5f, bottom, rx - 5f, top + 10f, dim)
        canvas.drawLine(rx + 5f, bottom, rx + 5f, top + 10f, dim)
        val ramp = ringPath().apply {
            moveTo(rx, bottom)
            cubicTo(rx, bottom - (bottom - top) * 0.35f, cx + side * 10f, top + (bottom - top) * 0.5f, cx + side * 6f, top + 4f)
        }
        canvas.drawPath(ramp, dim)
        // 램프 X — 여기로 들어가면 안 된다
        canvas.drawLine(rx - 4f, top + 14f, rx + 4f, top + 22f, xp)
        canvas.drawLine(rx + 4f, top + 14f, rx - 4f, top + 22f, xp)
        // 2) 우리 길(일반도로 옆길) — 밝은 직진 화살표
        val gx = cx - side * 16f
        canvas.drawLine(gx, bottom, gx, top + 4f, bright)
        forkArrowHead(canvas, gx, top + 1f, 0f, -1f, 8f, fill)
        val tp = ringPaint().apply {
            color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 8.5f; textAlign = Paint.Align.CENTER
        }
        val label = "! 고속도로 진입 주의"
        canvas.drawText(fitTextToWidth(label, tp, r[2] - r[0] - 2f, 0.62f), cx, r[3] - 1f, tp)
    }

    /** v6.7 (6): **고속도로 출구 그림** — 본선 두 줄에서 램프가 옆으로 갈라져 나가는 도형. */
    private fun drawTripleHighwayExitGraphic(canvas: Canvas, w: Float, h: Float, kind: com.rokid.hud.shared.guide.LaneForkKind) {
        val r = HudRenderPolicy.tripleTunnelPortalRect(w, h, state.mapOnRight)
        val cx = (r[0] + r[2]) / 2f
        val top = r[1] + 2f
        val bottom = r[3] - 1f
        val side = when (state.highwayGuideSide) {
            "left" -> -1
            "right" -> 1
            else -> com.rokid.hud.shared.guide.LaneForkPolicy.sideFor(activeManeuver(), state.highwayEntry, state.underpass).let { if (it == 0) 1 else it }
        }
        val laneGap = 16f
        val mainX1 = cx - laneGap / 2f
        val mainX2 = cx + laneGap / 2f
        val dim = forkStroke(hudMapGreen, 2f)
        canvas.drawLine(mainX1, bottom, mainX1, top, dim)
        canvas.drawLine(mainX2, bottom, mainX2, top, dim)
        val dash = forkStroke(hudMapGreen, 1.3f).apply { alpha = com.rokid.hud.shared.guide.HudBrightnessTokens.alphaOf(com.rokid.hud.shared.guide.HudBrightnessTokens.DIVIDER); pathEffect = android.graphics.DashPathEffect(floatArrayOf(3f, 4f), 0f) }
        canvas.drawLine(cx, bottom, cx, top, dash)
        // v0.82 (#7 HIGHWAY-EXIT-GRAPHIC-FIX-01): 출구 램프는 본선 가장자리 **아래(가까운 곳)** 에서 시작해
        //   위쪽 **바깥으로 발산**해야 한다 — 예전에는 바깥 아래에서 본선 위로 합류하는 진입(합류) 모양으로 거꾸로 그렸다.
        val edgeX = if (side < 0) mainX1 else mainX2
        val startY = bottom - (bottom - top) * 0.18f
        val ex = cx + side * (laneGap * 1.8f)
        val ramp = ringPath().apply {
            moveTo(edgeX, bottom)
            cubicTo(edgeX, bottom - (bottom - top) * 0.34f, ex - side * laneGap * 0.5f, startY - (bottom - top) * 0.26f, ex, top + 4f)
        }
        canvas.drawPath(ramp, forkStroke(hudBrightGreen, 4.2f))
        forkArrowHead(canvas, ex, top + 2f, side * 0.25f, -1f, 8f, forkFill(hudBrightGreen))
        // v0.80 (ROAD-STRUCTURE-ICONS-01): 고속도로 방패 표지(둥근 방패 + ⌃⌃)
        drawHighwayShieldGlyph(canvas, r[0] + 11f, top + 10f, 18f)
    }

    /** v6.7 (6): 합류(merge) 그림 — 두 차로가 위쪽에서 하나로 합쳐지는 Y자. */
    private fun drawTripleMergeGraphic(canvas: Canvas, w: Float, h: Float, kind: com.rokid.hud.shared.guide.LaneForkKind) {
        val r = HudRenderPolicy.tripleTunnelPortalRect(w, h, state.mapOnRight)
        val cx = (r[0] + r[2]) / 2f
        // v0.70 (화살표-04): 합류 좌우를 문구·안내 방향에 맞춘다(왼쪽 합류면 그림도 왼쪽에서 합류)
        val mergeSide = when (state.highwayGuideSide) {
            "left" -> -1
            "right" -> 1
            else -> com.rokid.hud.shared.guide.LaneForkPolicy.sideFor(activeManeuver(), state.highwayEntry, state.underpass).let { if (it == 0) 1 else it }
        }
        if (mergeSide < 0) {
            canvas.save()
            canvas.translate(cx, 0f); canvas.scale(-1f, 1f); canvas.translate(-cx, 0f)
        }
        val top = r[1] + 2f
        val bottom = r[3] - 1f
        val gap = 14f
        val dim = forkStroke(hudMapGreen, 2f)
        canvas.drawLine(cx - gap / 2f, bottom, cx - gap / 2f, top, hudMapGreen.let { forkStroke(it, 2.5f) })
        val merge = ringPath().apply {
            moveTo(cx + gap * 1.5f, bottom)
            cubicTo(cx + gap * 1.5f, bottom - (bottom - top) * 0.35f, cx + gap * 0.5f, top + (bottom - top) * 0.36f, cx + gap * 0.15f, top + (bottom - top) * 0.2f)
        }
        canvas.drawPath(merge, forkStroke(hudBrightGreen, 3.6f))
        forkArrowHead(canvas, cx + gap * 0.15f, top + (bottom - top) * 0.18f, -0.2f, -1f, 7f, forkFill(hudBrightGreen))
        canvas.drawLine(cx + gap * 0.15f, bottom, cx + gap * 0.15f, top, forkStroke(hudBrightGreen, 3f))
        if (mergeSide < 0) canvas.restore()
    }

    /** v6.7 (6): 고가도로 진입 그림 — 지상 위로 올라가는 다리(교각 달린 덮개) + 위 방향 화살표. */
    private fun drawTripleOverpassGraphic(canvas: Canvas, w: Float, h: Float, kind: com.rokid.hud.shared.guide.LaneForkKind) {
        val r = HudRenderPolicy.tripleTunnelPortalRect(w, h, state.mapOnRight)
        val cx = (r[0] + r[2]) / 2f
        val top = r[1] + 2f
        val bottom = r[3] - 2f
        val halfW = minOf((r[2] - r[0]) * 0.40f, 58f)
        val deckY = top + (bottom - top) * 0.30f
        val deckH = (bottom - top) * 0.14f
        val g = solidGreen()
        // 1) 왼쪽 지면에서 상판으로 올라가는 사선 램프(솔리드 삼각형)
        val ramp = ringPath().apply {
            moveTo(cx - halfW, bottom)
            lineTo(cx - halfW * 0.42f, bottom)
            lineTo(cx + halfW * 0.20f, deckY + deckH)
            lineTo(cx - halfW * 0.30f, deckY + deckH)
            close()
        }
        canvas.drawPath(ramp, g)
        // 2) 상판(녹색 둥근 막대)
        canvas.drawRoundRect(cx - halfW * 0.24f, deckY, cx + halfW, deckY + deckH, 2f, 2f, g)
        // 3) 교각 두 개 + 지면선
        canvas.drawRect(cx + halfW * 0.02f, deckY + deckH, cx + halfW * 0.18f, bottom, g)
        canvas.drawRect(cx + halfW * 0.52f, deckY + deckH, cx + halfW * 0.68f, bottom, g)
        canvas.drawRect(cx - halfW, bottom - 2.5f, cx + halfW, bottom, g)
        // 4) 상판 위 검정 컷아웃 화살표(위)
        val arrowH = deckH * 2.1f
        drawSolidCutoutArrow(canvas, cx + halfW * 0.54f, deckY + deckH * 0.20f, arrowH)
        // 5) 램프 위 작은 상승 꺾쇠(녹색)
        val ch = forkStroke(hudBrightGreen, 2.4f)
        for (k in 0..1) {
            val ax = cx - halfW * (0.84f - k * 0.12f)
            val ay = bottom - (bottom - deckY) * (0.20f + k * 0.20f)
            canvas.drawLine(ax, ay, ax + 9f, ay - 6f, ch)
            canvas.drawLine(ax + 9f, ay - 6f, ax + 1f, ay - 10f, ch)
        }
        // 6) v0.90 (#4): 고가 진입 그림에도 옆길(지상) 화살표를 **흐리게** 표시
        if (com.rokid.hud.shared.guide.StructureSolidIconPolicy.entryShowsDimSideArrow(solidStructureSpec())) {
            drawSolidSideHintArrow(canvas, cx + halfW * 1.26f, bottom - (bottom - top) * 0.30f, (bottom - top) * 0.40f)
        }
    }

    /**
     * v0.87 (CONFUSING-TWO-LAYER-ICON-01): **대교 — C · 솔리드 실루엣**.
     * 상판 + 두 주탑 + 케이블 삼각형(녹색 면) + 상판 위 컷아웃 화살표.
     */


    /**
     * v0.80 (ROAD-STRUCTURE-ICONS-01): **다리(교량) 그림** — 수면선 위 상판 + 두 교각 + 사장 케이블(부챗살)로
     * `#00FF66` 단색에서도 한눈에 다리임을 알아보게 그린다.
     */
    private fun drawTripleBridgeGraphic(canvas: Canvas, w: Float, h: Float) {
        val r = HudRenderPolicy.tripleTunnelPortalRect(w, h, state.mapOnRight)
        val cx = (r[0] + r[2]) / 2f
        val top = r[1] + 3f
        val bottom = r[3] - 3f
        val deckY = top + (bottom - top) * 0.56f
        val halfW = minOf((r[2] - r[0]) * 0.42f, 58f)
        val g = solidGreen()
        val towerH = (deckY - top).coerceAtLeast(10f)
        // 1) 케이블 사장 삼각형 두 개(녹색 면)
        for (s in listOf(-1f, 1f)) {
            val tx = cx + s * halfW * 0.48f
            val tri = ringPath().apply {
                moveTo(tx, top)
                lineTo(tx + s * halfW * 0.44f, deckY)
                lineTo(tx - s * halfW * 0.06f, deckY)
                close()
            }
            canvas.drawPath(tri, g)
        }
        // 2) 상판(녹색 막대)
        canvas.drawRoundRect(cx - halfW, deckY, cx + halfW, deckY + (bottom - top) * 0.13f, 2f, 2f, g)
        // 3) 두 주탑(상판 위) + 교각(아래)
        for (tx in listOf(cx - halfW * 0.48f, cx + halfW * 0.48f)) {
            canvas.drawRect(tx - 2.2f, top, tx + 2.2f, deckY, g)
            canvas.drawRect(tx - 2.2f, deckY + 4f, tx + 2.2f, bottom, g)
        }
        // 4) 수면선
        canvas.drawRect(cx - halfW, bottom - 1.8f, cx + halfW, bottom, g)
        // 5) 상판 가운데 검정 컷아웃 화살표(위)
        drawSolidCutoutArrow(canvas, cx, deckY - towerH * 0.10f, towerH * 0.70f)
    }

    /**
     * v0.87 (CONFUSING-TWO-LAYER-ICON-01 · 옆길 동기화): **고가 옆길 — C · 솔리드 실루엣**.
     * 반대쪽 고가 실루엣은 흐린 녹색, 우리 경로인 지상 옆길은 밝은 녹색 솔리드 + 화살표.
     * 옆길 안내 좌우는 [StructureSolidIconPolicy.resolve] 의 highlightSide(음성과 동기)를 따른다.
     */


    /**
     * v0.80 (ROAD-STRUCTURE-ICONS-01): **고속도로 방패(노선 표지) 그림** — 둥근 방패 안에 위 화살표 두 겹(⌃⌃).
     * 고속도로 진입·출구 그림 왼쪽 위에 작은 표지로 붙여 한눈에 고속도로 상황임을 알린다.
     */
    private fun drawHighwayShieldGlyph(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        val stroke = ringPaint().apply {
            color = hudBrightGreen; style = Paint.Style.STROKE; strokeWidth = kotlin.math.max(1.4f, size * 0.09f)
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val half = size / 2f
        // 방패: 위는 둥근 지붕, 아래는 뾰족한 라운드 삼각
        val shield = ringPath().apply {
            moveTo(cx, cy - half)
            cubicTo(cx + half * 0.9f, cy - half * 0.8f, cx + half, cy - half * 0.1f, cx + half, cy + half * 0.1f)
            cubicTo(cx + half * 0.8f, cy + half * 0.7f, cx + half * 0.3f, cy + half * 0.9f, cx, cy + half)
            cubicTo(cx - half * 0.3f, cy + half * 0.9f, cx - half * 0.8f, cy + half * 0.7f, cx - half, cy + half * 0.1f)
            cubicTo(cx - half, cy - half * 0.1f, cx - half * 0.9f, cy - half * 0.8f, cx, cy - half)
            close()
        }
        canvas.drawPath(shield, stroke)
        // 위 화살표 두 겹(⌃⌃) — 고속도로 상행 표지
        val aw = size * 0.26f
        for (k in 0..1) {
            val ay = cy + size * (0.10f + k * 0.24f)
            val chev = ringPath().apply {
                moveTo(cx - aw, ay)
                lineTo(cx, ay - size * 0.22f)
                lineTo(cx + aw, ay)
            }
            canvas.drawPath(chev, stroke)
        }
    }

    /**
     * v0.69 (4): **고가도로 옆길 그림** — 고가 상판·교각은 흐리게 반대편에 두고, 지상 옆길(측도)로
     * 진행하는 밝고 굵은 화살표를 강조한다. `고가도로 진입`(drawTripleOverpassGraphic, 위로 올라가는 도형)과
     * 명확히 구분된다.
     */
    private fun drawTripleOverpassSideGraphic(canvas: Canvas, w: Float, h: Float, kind: com.rokid.hud.shared.guide.LaneForkKind) {
        val r = HudRenderPolicy.tripleTunnelPortalRect(w, h, state.mapOnRight)
        val cx = (r[0] + r[2]) / 2f
        val top = r[1] + 2f
        val bottom = r[3] - 2f
        val spec = solidStructureSpec()
        val side = when {
            spec?.arrowPath == com.rokid.hud.shared.guide.StructureSolidIconPolicy.ArrowPath.SIDE && spec.highlightSide != 0 -> spec.highlightSide
            else -> when (state.highwayGuideSide) {
                "left" -> -1
                "right" -> 1
                else -> com.rokid.hud.shared.guide.LaneForkPolicy.sideFor(activeManeuver(), state.highwayEntry, state.underpass).let { if (it == 0) 1 else it }
            }
        }
        // 1) 반대쪽 고가 실루엣(흐린 녹색 컷아웃 — 수정: 흐림)
        val ox = cx - side * 24f
        val deckY = top + (bottom - top) * 0.30f
        canvas.drawRoundRect(ox - 17f, deckY, ox + 17f, deckY + 6f, 2f, 2f, solidDimGreen())
        canvas.drawRect(ox - 12f, deckY + 6f, ox - 6f, bottom, solidDimGreen())
        canvas.drawRect(ox + 6f, deckY + 6f, ox + 12f, bottom, solidDimGreen())
        // 2) 우리 경로 = 지상 옆길 — 밝은 녹색 솔리드 화살표
        val gx = cx + side * 22f
        canvas.drawRect(gx - side * 11f, bottom - 3f, gx + side * 11f, bottom, solidDimGreen())
        drawSolidGreenArrow(canvas, gx, (top + bottom) / 2f + 1f, (bottom - top) * 0.86f)
    }

    /**
     * v0.87 (CONFUSING-TWO-LAYER-ICON-01 · 옆길 동기화): **지하차도 옆길 — C · 솔리드 실루엣**.
     * 반대쪽 지하차도 실루엣은 흐린 녹색, 우리 경로인 지상 옆길은 밝은 녹색 솔리드 화살표.
     * `underpass == side(오른쪽)/side_left(왼쪽)` 와 highlightSide 를 일치시킨다(음성·그림 동기).
     */


    /**
     * v0.69 (7): **지하차도 옆길(지상 측도) 그림** — 반대편은 지면 아래로 내려가는 지하차도 입구(흐리게),
     * 우리 경로는 지상을 따라가는 밝고 굵은 화살표. `지하차도 진입`(drawTripleUnderpassPortal)과 구분된다.
     */
    private fun drawTripleUnderpassSideGraphic(canvas: Canvas, w: Float, h: Float, kind: com.rokid.hud.shared.guide.LaneForkKind) {
        val r = HudRenderPolicy.tripleTunnelPortalRect(w, h, state.mapOnRight)
        val cx = (r[0] + r[2]) / 2f
        val top = r[1] + 2f
        val bottom = r[3] - 2f
        val spec = solidStructureSpec()
        val side = when {
            state.underpass == "side_left" -> -1
            state.underpass == "side" -> 1
            spec?.arrowPath == com.rokid.hud.shared.guide.StructureSolidIconPolicy.ArrowPath.SIDE && spec.highlightSide != 0 -> spec.highlightSide
            else -> 1
        }
        // 1) 반대쪽 지하차도 실루엣(흐린 녹색 — 상판 바 + 사다리꼴)
        val ux = cx - side * 24f
        val barH = (bottom - top) * 0.18f
        canvas.drawRoundRect(ux - 16f, top + (bottom - top) * 0.22f, ux + 16f, top + (bottom - top) * 0.22f + barH, 2f, 2f, solidDimGreen())
        val body = ringPath().apply {
            moveTo(ux - 13f, top + (bottom - top) * 0.22f + barH + 2f)
            lineTo(ux + 13f, top + (bottom - top) * 0.22f + barH + 2f)
            lineTo(ux + 16f, bottom)
            lineTo(ux - 16f, bottom)
            close()
        }
        canvas.drawPath(body, solidDimGreen())
        // 2) 우리 경로 = 지상 옆길 — v0.99 (#11): 아치 안 진행 화살표 0개.
        //    중앙(지하차도 방향)에서 위로 직진 출발하다 부드러운 곡선(UnderpassSideArrowPolicy 단일 베지어)으로
        //    우측 옆길(side_left 는 좌우 대칭)로 휘어 빠져나가는 밝은 녹색 화살표.
        val gx = cx + side * 22f
        canvas.drawRect(gx - side * 11f, bottom - 3f, gx + side * 11f, bottom, solidDimGreen())
        val u0 = com.rokid.hud.shared.guide.UnderpassSideArrowPolicy.geometry(side).startX
        val spanPx = 68f
        val perUnit = spanPx / 0.508f
        val arrowPts = com.rokid.hud.shared.guide.UnderpassSideArrowPolicy.sample(side, 32).map { u ->
            floatArrayOf(ux + (u[0] - u0) * perUnit, top + 2f + u[1] * (bottom - top - 4f))
        }
        povFilledArrow(canvas, arrowPts, hudBrightGreen, (bottom - top) * 0.12f, (bottom - top) * 0.26f, (bottom - top) * 0.20f, halo = false)
    }


    // ── v0.78: 회전교차로 출구 도식 · 고속 2연속 분기 도식 · 교차로 비교 도식 · 요금소 하이패스 큐 ──

    /**
     * v0.78 (ROUNDABOUT-DIAGRAM-01): **회전교차로 출구 번호 도식** — 반시계 링 + 출구 1..N 번호,
     * 내 출구까지의 밝은 호와 굵은 화살촉. `lanePublic` 과 무관하게(공개 차선 자료 없이) 그린다.
     */
    private fun drawTripleRoundaboutDiagram(canvas: Canvas, w: Float, h: Float, exitNumber: Int) {
        if (exitNumber !in 1..20) return
        val r = HudRenderPolicy.tripleRoundaboutRect(w, h, state.mapOnRight)
        val cx = (r[0] + r[2]) / 2f
        val cy = (r[1] + r[3]) / 2f - (r[3] - r[1]) * 0.02f
        val count = com.rokid.hud.shared.guide.RoundaboutDiagramPolicy.exitCount(exitNumber)
        // v0.87 (ROUNDABOUT-SMALL-DIAGRAM-GUARD-01): 480×380 소형 화면 반지름·출구번호 넘침 가드
        val lay = com.rokid.hud.shared.guide.RoundaboutDiagramPolicy.layout(r[2] - r[0], r[3] - r[1], count)
        val radius = lay.radius
        val ring = ringPaint().apply {
            color = hudMapGreen; style = Paint.Style.STROKE; strokeWidth = lay.ringStrokePx; strokeCap = Paint.Cap.ROUND
        }
        canvas.drawCircle(cx, cy, radius, ring)
        // 내 출구까지 반시계 호 — 밝고 굵게(진입 90° 에서 음수 스윕)
        val sweep = com.rokid.hud.shared.guide.RoundaboutDiagramPolicy.routeSweepDeg(exitNumber, count)
        val arc = ringPaint().apply {
            color = hudBrightGreen; style = Paint.Style.STROKE; strokeWidth = lay.arcStrokePx; strokeCap = Paint.Cap.ROUND
        }
        val box = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
        canvas.drawArc(box, 90f, -sweep, false, arc)
        // 출구 가지 + 번호
        val num = ringPaint().apply {
            color = hudGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = lay.numberTextPx; textAlign = Paint.Align.CENTER
        }
        val tick = ringPaint().apply {
            color = hudMapGreen; style = Paint.Style.STROKE; strokeWidth = lay.ringStrokePx * 0.8f; strokeCap = Paint.Cap.ROUND
        }
        val tickBright = ringPaint().apply {
            color = hudBrightGreen; style = Paint.Style.STROKE; strokeWidth = lay.arcStrokePx * 0.65f; strokeCap = Paint.Cap.ROUND
        }
        for (i in 1..count) {
            val deg = com.rokid.hud.shared.guide.RoundaboutDiagramPolicy.exitAngleDeg(i, count)
            val rad = Math.toRadians(deg.toDouble())
            val dx = kotlin.math.cos(rad).toFloat(); val dy = kotlin.math.sin(rad).toFloat()
            val target = com.rokid.hud.shared.guide.RoundaboutDiagramPolicy.isTarget(i, exitNumber)
            canvas.drawLine(cx + dx * radius, cy + dy * radius, cx + dx * (radius + lay.tickLen), cy + dy * (radius + lay.tickLen), if (target) tickBright else tick)
            val tx = cx + dx * lay.numberRadius; val ty = cy + dy * lay.numberRadius
            num.color = if (target) hudBrightGreen else hudGreen
            canvas.drawText("$i", tx, ty - (num.descent() + num.ascent()) / 2f, num)
        }
        // 진입 화살표(아래 → 링) + 내 출구 화살촉
        val entry = ringPaint().apply { color = hudBrightGreen; style = Paint.Style.FILL }
        forkArrowHead(canvas, cx, cy + radius - 1f, 0f, -1f, lay.tickLen + 1f, entry)
        val tRad = Math.toRadians(com.rokid.hud.shared.guide.RoundaboutDiagramPolicy.exitAngleDeg(exitNumber, count).toDouble())
        val tx = cx + kotlin.math.cos(tRad).toFloat() * radius
        val ty = cy + kotlin.math.sin(tRad).toFloat() * radius
        forkArrowHead(canvas, tx, ty, kotlin.math.cos(tRad).toFloat(), kotlin.math.sin(tRad).toFloat(), lay.tickLen + 1f, entry)
        // 중심에 `N번째 출구`
        val lp = ringPaint().apply {
            color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = lay.centerTextPx; textAlign = Paint.Align.CENTER
        }
        val label = com.rokid.hud.shared.guide.RoundaboutDiagramPolicy.label(exitNumber)
        canvas.drawText(fitTextToWidth(label, lp, radius * 1.9f, 0.7f), cx, cy - (lp.descent() + lp.ascent()) / 2f, lp)
    }

    /**
     * v0.86 (ROUNDABOUT-ROUTE-SHIELD-OSM-01): **번호 없는 회전교차로 도식 폴백** —
     * 출구 번호를 모르면 `max(3, N)` 처럼 출구 수·번호를 지어내지 않고, 링 + 진입 화살표 + `회전` 글자만 그린다.
     * (출구 번호 1~20 이 있으면 기존 [drawTripleRoundaboutDiagram] 이 번호·목표 출구 강조를 그린다.)
     */
    private fun drawTripleRoundaboutNumberlessDiagram(canvas: Canvas, w: Float, h: Float) {
        val r = HudRenderPolicy.tripleRoundaboutRect(w, h, state.mapOnRight)
        val cx = (r[0] + r[2]) / 2f
        val cy = (r[1] + r[3]) / 2f - (r[3] - r[1]) * 0.02f
        val lay = com.rokid.hud.shared.guide.RoundaboutDiagramPolicy.layout(r[2] - r[0], r[3] - r[1], 4)
        val radius = lay.radius
        val ring = ringPaint().apply {
            color = hudMapGreen; style = Paint.Style.STROKE; strokeWidth = lay.ringStrokePx; strokeCap = Paint.Cap.ROUND
        }
        canvas.drawCircle(cx, cy, radius, ring)
        // 진입 화살표(아래 → 링)만 — 출구 번호·목표 출구 호는 그리지 않는다
        val entry = ringPaint().apply { color = hudBrightGreen; style = Paint.Style.FILL }
        forkArrowHead(canvas, cx, cy + radius - 1f, 0f, -1f, lay.tickLen + 1f, entry)
        val lp = ringPaint().apply {
            color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = lay.centerTextPx; textAlign = Paint.Align.CENTER
        }
        canvas.drawText(
            fitTextToWidth(HudRenderPolicy.ROUNDABOUT_NUMBERLESS_LABEL, lp, radius * 1.9f, 0.7f),
            cx, cy - (lp.descent() + lp.ascent()) / 2f, lp
        )
    }

    /**
     * v0.78 (DOUBLE-JCT-DIAGRAM-01): **고속 2연속 분기(JCT/IC) 도식** — 굵은 경로가 첫 진출을 지나
     * 이어서 N m 뒤 두 번째 분기로 꺾이는 2단 도식 + 출구·거리 라벨 + 흐린 대안 경로.
     */
    private fun drawTripleDoubleJctDiagram(canvas: Canvas, w: Float, h: Float, j: com.rokid.hud.shared.guide.DoubleJct) {
        val r = HudRenderPolicy.tripleDoubleJctRect(w, h, state.mapOnRight)
        val cx = (r[0] + r[2]) / 2f
        val top = r[1] + 2f
        val bottom = r[3] - 8f
        val midY = top + (bottom - top) * 0.46f
        val dim = forkStroke(hudMapGreen, 1.8f)
        val bright = forkStroke(hudBrightGreen, 4.2f)
        // 본선(대안) 흐리게 위로 통과
        canvas.drawLine(cx - 5f, bottom, cx - 5f, top, dim)
        canvas.drawLine(cx + 5f, bottom, cx + 5f, top, dim)
        // 1단계: 아래 → 중앙 분기점 → 옆 진출
        val s1 = if (j.firstSide == "left") -1f else 1f
        val s2 = if (j.secondSide == "left") -1f else 1f
        val exit1X = cx + s1 * 28f
        val exit2X = cx + s2 * 22f
        val path = ringPath().apply {
            moveTo(cx, bottom)
            lineTo(cx, midY + 4f)
            cubicTo(cx, midY - 4f, exit1X, midY - 2f, exit1X, midY - 14f)
            lineTo(exit1X, midY - 16f)
            cubicTo(exit1X, midY - 26f, exit2X, midY - 22f, exit2X, top + 8f)
        }
        canvas.drawPath(path, bright)
        forkArrowHead(canvas, cx, bottom - 1f, 0f, -1f, 7f, forkFill(hudBrightGreen))
        forkArrowHead(canvas, exit2X, top + 5f, (exit2X - exit1X) * 0.02f, -1f, 8f, forkFill(hudBrightGreen))
        // 2단계 대안 갈래 흐리게
        canvas.drawLine(cx - s2 * 14f, midY - 18f, cx - s2 * 24f, top + 4f, dim)
        // 라벨: 1단계 출구 · 이어서 N m · 2단계 출구
        val tp = ringPaint().apply {
            color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 8.5f; textAlign = Paint.Align.CENTER
        }
        val l1 = com.rokid.hud.shared.guide.DoubleJctPolicy.diagramBottomLabel(j)
        // v0.82 (#15 DOUBLE-JCT-GAP-LABEL-FIX-01): 위 = 이어지는 2단계 출구 + `이어서 N m`(간격 거리 유지),
        //   아래 = 지금 1단계 진출. 예전에는 l1 을 위에 l2 를 아래에 그려 위아래가 뒤집혀 있었고, 두 출구 이름이 다 있으면 간격 거리가 사라졌다.
        val gapText = com.rokid.hud.shared.guide.DoubleJctPolicy.gapLabel(j)
        val topText = if (j.secondLabel.isNotBlank()) "${j.secondLabel} · $gapText" else gapText
        canvas.drawText(truncateText(topText, tp, r[2] - r[0] - 4f), cx, top + tp.textSize + 1f, tp)
        tp.color = hudGreen
        canvas.drawText(truncateText(l1, tp, r[2] - r[0] - 4f), cx, r[3] - 1.5f, tp)
    }

    /**
     * v0.82 (#4 CONFUSING-FORK-NATIONWIDE-DIAGRAM-01): **헷갈리는 연속 진입로·고위험 분기 전용 도식** —
     * 단색 `#00FF66`으로 `첫째 통과 → 둘째 우측 진입` 화살표 두 단계 + 틀린 갈래 X(`잘못 진입 주의`)를 그린다.
     * 구조(고속 연속·지하차도·고가·대교)는 [com.rokid.hud.shared.guide.ConfusingForkPolicy] 가 공개 데이터(경로 스텝·OSM)로 판정한다.
     */
    private fun drawTripleConfusingForkDiagram(canvas: Canvas, w: Float, h: Float, f: com.rokid.hud.shared.guide.ConfusingForkPolicy.ConfusingFork) {
        val r = HudRenderPolicy.tripleTunnelPortalRect(w, h, state.mapOnRight)
        val cx = (r[0] + r[2]) / 2f
        val top = r[1] + 2f
        val bottom = r[3] - 9f
        val midY = top + (bottom - top) * 0.50f
        val dim = forkStroke(hudMapGreen, 1.8f)
        val bright = forkStroke(hudBrightGreen, 3.8f)
        val fill = forkFill(hudBrightGreen)
        // 본선(직진) 흐리게
        canvas.drawLine(cx, bottom, cx, top, dim)
        // v0.84 (STRAIGHT-FORK-DIAGRAM-01): 둘째가 직진(본선 vs 측도)이면 본선 직진 화살표 + 흐린 옆길 갈래 전용 도식
        //   (예전 `secondSide==""`을 우측 꺾임 + 좌측 X 로 그려 글·그림이 어긋났다)
        if (f.secondSide.isEmpty()) {
            val side = if (f.firstSide == "left") -1f else 1f
            // 본선 직진 — 굵고 밝은 화살표
            canvas.drawLine(cx, bottom, cx, top + 6f, bright)
            forkArrowHead(canvas, cx, top + 2f, 0f, -1f, 8f, fill)
            // 옆길(측도) — 흐린 갈래 + 잘못 진입 X
            val branchX = cx + side * 26f
            canvas.drawLine(cx, midY + 4f, branchX, top + 8f, dim)
            val xp = forkStroke(hudBrightGreen, 1.6f)
            canvas.drawLine(branchX - 3f, midY - 4f, branchX + 3f, midY + 2f, xp)
            canvas.drawLine(branchX + 3f, midY - 4f, branchX - 3f, midY + 2f, xp)
            val stp = ringPaint().apply {
                color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = 8.5f; textAlign = Paint.Align.CENTER
            }
            val slabel = "! " + f.label
            canvas.drawText(fitTextToWidth(slabel, stp, r[2] - r[0] - 2f, 0.62f), cx, r[3] - 1f, stp)
            return
        }
        val s1 = if (f.firstSide == "left") -1f else if (f.firstSide == "right") 1f else 0f
        val s2 = if (f.secondSide == "left") -1f else 1f
        // 1단계 — 아래에서 올라와 첫째 갈래로 꺾어지는 화살표
        if (s1 != 0f) {
            val ex1 = cx + s1 * 20f
            canvas.drawLine(cx, bottom, cx, midY + 6f, bright)
            canvas.drawLine(cx, midY + 6f, ex1, midY - 2f, bright)
            forkArrowHead(canvas, ex1, midY - 3f, s1 * 0.6f, -0.8f, 6f, fill)
        }
        // 2단계 — 위쪽에서 이어지는 분기로 발산하는 밝은 화살표
        val ex2 = cx + s2 * 24f
        canvas.drawLine(cx, midY, cx, top + 14f, bright)
        canvas.drawLine(cx, top + 14f, ex2, top + 6f, bright)
        forkArrowHead(canvas, ex2, top + 5f, s2 * 0.6f, -0.8f, 7f, fill)
        // 틀린 갈래 X — 잘못 진입 주의
        val wrongX = cx - s2 * 18f
        val xp = forkStroke(hudBrightGreen, 1.6f)
        canvas.drawLine(wrongX - 3f, midY - 6f, wrongX + 3f, midY, xp)
        canvas.drawLine(wrongX + 3f, midY - 6f, wrongX - 3f, midY, xp)
        val tp = ringPaint().apply {
            color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 8.5f; textAlign = Paint.Align.CENTER
        }
        val label = "! " + f.label
        canvas.drawText(fitTextToWidth(label, tp, r[2] - r[0] - 2f, 0.62f), cx, r[3] - 1f, tp)
    }

    /** v0.78 (JUNCTION-COMPARE-01): 교차로 비교 도식 분기. */
    private fun drawTripleJunctionCompare(canvas: Canvas, w: Float, h: Float, kind: String) {
        when (kind) {
            com.rokid.hud.shared.guide.JunctionComparePolicy.KIND_UNDERPASS_SPLIT -> drawTripleUnderpassCompare(canvas, w, h)
            // v0.82 (#14 OVERPASS-COMPARE-SIDE-01): 좌우 인자 — 안내 방향(좌/우)에 맞춰 강조 경로 쪽을 그린다
            com.rokid.hud.shared.guide.JunctionComparePolicy.KIND_OVERPASS_SPLIT -> drawTripleOverpassCompare(
                canvas, w, h,
                com.rokid.hud.shared.guide.JunctionComparePolicy.overpassHighlightLeft(activeManeuver(), activeInstruction())
            )
            com.rokid.hud.shared.guide.JunctionComparePolicy.KIND_Y_FORK -> drawTripleYForkGraphic(canvas, w, h)
            com.rokid.hud.shared.guide.JunctionComparePolicy.KIND_FIVE_WAY -> drawTripleFiveWayDiagram(canvas, w, h)
        }
    }

    /**
     * v0.80 (ROAD-STRUCTURE-ICONS-01): 지하차도 vs 지상 옆길 비교 — 지하차도 입구를 **둥근 아치형(∩)** 으로 그려
     * 한눈에 "지하차도"임을 알아보게 한다. 진입 금지 쪽 아치에는 X, 우리 경로인 지상 옆길은 굵고 밝은 화살표.
     */
    private fun drawTripleUnderpassCompare(canvas: Canvas, w: Float, h: Float) {
        val r = HudRenderPolicy.tripleJunctionCompareRect(w, h, state.mapOnRight)
        // v0.88 (STRUCTURE-COMPARE-SOLID-C-01): C · 솔리드 실루엣 통일 — 순수 #000000 바탕,
        //   고대비 녹색 면 채움 + 검정 컷아웃 화살표. 강조 쪽(우리 경로=지상 옆길)은 밝게, 비진행 쪽(지하차도)은 흐리게.
        canvas.drawRect(r[0], r[1], r[2], r[3], solidBlack())
        val cx = (r[0] + r[2]) / 2f
        val top = r[1] + 2f
        val bottom = r[3] - 9f
        val hgt = (bottom - top).coerceAtLeast(12f)
        val leftSide = com.rokid.hud.shared.guide.JunctionComparePolicy.underpassSideIsLeft(state.underpass)
        val side = if (leftSide) -1f else 1f
        // 1) 비진행 쪽 — v1.01 (#3 `v1.01-UNDERPASS-COMPARE-CONSISTENCY-01`): 상자형 포털 → **사선 옹벽으로 내려가는
        //    지하차도(×)** — 상판 슬래브 + 사선 옹벽 몸통 + 안쪽으로 좁아지는 깊이 리브 2줄 + 원형 `×` 진입금지.
        val ux = cx - side * 30f
        val halfW = 16f
        val barH = hgt * 0.20f
        canvas.drawRoundRect(
            ux - halfW * 1.12f, top, ux + halfW * 1.12f, top + barH,
            barH * 0.30f, barH * 0.30f, solidDimGreen()
        )
        val bodyTop = top + barH + 1.5f
        val body = ringPath().apply {
            moveTo(ux - halfW * 0.94f, bodyTop)
            lineTo(ux + halfW * 0.94f, bodyTop)
            lineTo(ux + halfW * 0.62f, bottom)
            lineTo(ux - halfW * 0.62f, bottom)
            close()
        }
        canvas.drawPath(body, solidDimGreen())
        // 깊이 리브 2줄(검정 컷) — 위에서 아래로 좁아지는 사다리꼴 깊이감
        val cutColor = com.rokid.hud.shared.guide.StructureSolidIconPolicy.CUTOUT_COLOR
        val ribPaint = ringPaint().apply {
            style = Paint.Style.STROKE; strokeWidth = 1.4f; color = cutColor; strokeCap = Paint.Cap.ROUND
        }
        for (depth in listOf(0.30f, 0.54f)) {
            val ry = bodyTop + (bottom - bodyTop) * depth
            val rw = halfW * (0.94f - 0.32f * depth) - 2f
            canvas.drawLine(ux - rw, ry, ux + rw, ry, ribPaint)
        }
        // v0.99 (#11): 지하차도 안 진행 화살표 0 — **원형 `×` 진입금지**만(흑·녹 2색 컷아웃)
        if (com.rokid.hud.shared.guide.StructureSolidIconPolicy.forbiddenUsesOnlyTwoColorCutout()) {
            val xCy = bodyTop + (bottom - bodyTop) * 0.62f
            val xR = minOf(hgt * 0.22f, 9.5f)
            canvas.drawCircle(ux, xCy, xR, ringPaint().apply {
                style = Paint.Style.STROKE; strokeWidth = 1.8f; color = cutColor
            })
            drawSolidCutoutX(canvas, ux, xCy, xR * 1.10f)
        }
        // 2) 우리 경로 — 지상 옆길: v1.99 지하차도 방향에서 출발해 곡선으로 옆길로 휘어 빠지는 단일 연속 화살표
        //    v1.01 (#3): 바닥 옆길 `↗` 곡선 — 포털 바닥 옆 모서리에서 출발한다.
        val sideSign = if (side < 0f) -1 else 1
        val gx = ux + sideSign * (halfW * 0.62f + 12f)
        canvas.drawRoundRect(gx - 12f, bottom - 3f, gx + 12f, bottom, 1.5f, 1.5f, solidGreen())
        val u0c = com.rokid.hud.shared.guide.UnderpassSideArrowPolicy.geometry(sideSign).startX
        val perUnitC = 74f / 0.508f
        val arrowPts = com.rokid.hud.shared.guide.UnderpassSideArrowPolicy.sample(sideSign, 32).map { u ->
            floatArrayOf(
                ux + sideSign * (halfW * 0.62f) + (u[0] - u0c) * perUnitC,
                top + 2f + u[1] * (bottom - top - 4f)
            )
        }
        povFilledArrow(canvas, arrowPts, hudBrightGreen, hgt * 0.13f, hgt * 0.28f, hgt * 0.22f, halo = false)
        val arrowH = (hgt - 6f).coerceAtLeast(8f)
        val tp = ringPaint().apply {
            color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 8.5f; textAlign = Paint.Align.CENTER
        }
        val label = com.rokid.hud.shared.guide.JunctionComparePolicy.underpassCompareLabel(state.underpass)
        canvas.drawText(fitTextToWidth(label, tp, r[2] - r[0] - 2f, 0.65f), cx, r[3] - 1f, tp)
    }

    /** v0.78: 고가 위 vs 지상 아래 갈림 비교 — 강조 쪽은 밝고 굵게, 반대쪽은 흐리게.
     *  v0.82 (#14): [highlightLeft] — 강조(우리 경로) 쪽을 왼쪽에 그릴지. 한 갈래로 합쳐 사문 분기를 정리했다. */
    private fun drawTripleOverpassCompare(canvas: Canvas, w: Float, h: Float, highlightLeft: Boolean = false) {
        val r = HudRenderPolicy.tripleJunctionCompareRect(w, h, state.mapOnRight)
        // v0.88 (STRUCTURE-COMPARE-SOLID-C-01): C · 솔리드 실루엣 통일 — 순수 #000000 바탕,
        //   고대비 녹색 면 채움 + 검정 컷아웃 화살표. 강조 쪽(우리 경로)은 밝게, 비진행 쪽은 흐리게.
        canvas.drawRect(r[0], r[1], r[2], r[3], solidBlack())
        val cx = (r[0] + r[2]) / 2f
        val top = r[1] + 2f
        val bottom = r[3] - 9f
        val hgt = (bottom - top).coerceAtLeast(12f)
        val highlightTop = com.rokid.hud.shared.guide.JunctionComparePolicy.overpassHighlight(state.structureKind) == "top"
        val ourSide = if (highlightLeft) -1f else 1f
        val gx = cx - ourSide * 32f   // 지상 도로
        val ox = cx + ourSide * 32f   // 고가 상판 위 통행로
        val deckY = top
        val deckH = (hgt * 0.38f).coerceAtLeast(9f)
        val deckPaint = if (highlightTop) solidGreen() else solidDimGreen()
        // 1) 고가 상판(녹색 둥근 막대) + 두 교각 — 강조 쪽이면 밝게, 아니면 흐리게
        canvas.drawRoundRect(cx - 58f, deckY, cx + 58f, deckY + deckH, 2f, 2f, deckPaint)
        canvas.drawRect(cx - 54f, deckY + deckH, cx - 46f, bottom, deckPaint)
        canvas.drawRect(cx + 46f, deckY + deckH, cx + 54f, bottom, deckPaint)
        // 2) 고가 위 경로 — 상판 안 검정 컷아웃 화살표(위)
        drawSolidCutoutArrow(canvas, ox, deckY + deckH * 0.50f, deckH * 1.05f, widthScale = 1.15f)
        // 3) 지상 경로 — 지면 막대 + 화살표. 우리 경로면 밝은 녹색, 아니면 흐린 녹색(상판 아래로 지나간다)
        val groundTop = deckY + deckH + 1f
        val groundH = (bottom - 3f - groundTop).coerceAtLeast(6f)
        val arrowCy = groundTop + groundH / 2f
        if (highlightTop) {
            canvas.drawRoundRect(gx - 13f, bottom - 2.5f, gx + 13f, bottom, 1.2f, 1.2f, solidDimGreen())
            drawSolidDimGreenArrow(canvas, gx, arrowCy, groundH)
            // v0.90 (#4): 비진행(금지) 지상 갈래 — 검정 컷아웃 X 만
            if (com.rokid.hud.shared.guide.StructureSolidIconPolicy.forbiddenUsesOnlyTwoColorCutout()) {
                drawSolidCutoutX(canvas, gx, arrowCy, 7.5f)
            }
        } else {
            canvas.drawRoundRect(gx - 13f, bottom - 2.5f, gx + 13f, bottom, 1.2f, 1.2f, solidGreen())
            drawSolidGreenArrow(canvas, gx, arrowCy, groundH)
        }
        val tp = ringPaint().apply {
            color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 8.5f; textAlign = Paint.Align.CENTER
        }
        val label = com.rokid.hud.shared.guide.JunctionComparePolicy.overpassCompareLabel(state.structureKind)
        canvas.drawText(fitTextToWidth(label, tp, r[2] - r[0] - 2f, 0.65f), cx, r[3] - 1f, tp)
    }

    /** v0.78: 시골길 Y자 갈림 — 두 갈래를 각도 있게 그리되 내 갈래만 밝고 굵게, 다른 갈래는 흐리게. */
    private fun drawTripleYForkGraphic(canvas: Canvas, w: Float, h: Float) {
        val r = HudRenderPolicy.tripleJunctionCompareRect(w, h, state.mapOnRight)
        val cx = (r[0] + r[2]) / 2f
        val top = r[1] + 2f
        val bottom = r[3] - 9f
        val forkY = top + (bottom - top) * 0.52f
        val side = com.rokid.hud.shared.guide.JunctionComparePolicy.yForkSide(activeManeuver(), activeInstruction())
        val leftBright = side != "right"
        val rightBright = side != "left"
        val dim = forkStroke(hudMapGreen, 2f).apply { alpha = 170 }
        val bright = forkStroke(hudBrightGreen, 4.2f)
        val fill = forkFill(hudBrightGreen)
        // 줄기
        canvas.drawLine(cx, bottom, cx, forkY, bright)
        // 왼쪽 갈래(약 30°)
        val lx = cx - 28f
        canvas.drawLine(cx, forkY, lx, top + 6f, if (leftBright) bright else dim)
        if (leftBright) forkArrowHead(canvas, lx, top + 4f, -0.5f, -1f, 8f, fill)
        // 오른쪽 갈래(약 30°)
        val rx = cx + 28f
        canvas.drawLine(cx, forkY, rx, top + 6f, if (rightBright) bright else dim)
        if (rightBright) forkArrowHead(canvas, rx, top + 4f, 0.5f, -1f, 8f, fill)
        val tp = ringPaint().apply {
            color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 8.5f; textAlign = Paint.Align.CENTER
        }
        val label = com.rokid.hud.shared.guide.JunctionComparePolicy.yForkLabel(activeManeuver(), activeInstruction())
        canvas.drawText(fitTextToWidth(label, tp, r[2] - r[0] - 2f, 0.65f), cx, r[3] - 1f, tp)
    }

    /** v0.78: 다지(5거리) 대각선 교차로 — 네 방향 팔(10시/12시/2시/3시) + 진입 팔, 내 회전 팔만 굵게. */
    private fun drawTripleFiveWayDiagram(canvas: Canvas, w: Float, h: Float) {
        val r = HudRenderPolicy.tripleJunctionCompareRect(w, h, state.mapOnRight)
        val cx = (r[0] + r[2]) / 2f
        val cy = (r[1] + r[3]) / 2f - 3f
        val len = minOf((r[3] - r[1]) * 0.36f, (r[2] - r[0]) * 0.27f)
        val arms = com.rokid.hud.shared.guide.JunctionComparePolicy.fiveWayArms()
        val hi = com.rokid.hud.shared.guide.JunctionComparePolicy.fiveWayHighlightIndex(activeManeuver(), activeInstruction())
        val dim = forkStroke(hudMapGreen, 1.8f).apply { alpha = 170 }
        val bright = forkStroke(hudBrightGreen, 3.8f)
        val fill = forkFill(hudBrightGreen)
        // 진입 팔(아래)
        canvas.drawLine(cx, cy + len, cx, cy, if (hi < 0) bright else dim)
        val num = ringPaint().apply {
            color = hudGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 8f; textAlign = Paint.Align.CENTER
        }
        for (i in arms.indices) {
            val a = arms[i]
            val rad = Math.toRadians((a.degFromNorth - 90f).toDouble())
            val dx = kotlin.math.cos(rad).toFloat(); val dy = kotlin.math.sin(rad).toFloat()
            val ex = cx + dx * len; val ey = cy + dy * len
            val isHi = i == hi
            canvas.drawLine(cx, cy, ex, ey, if (isHi) bright else dim)
            if (isHi) forkArrowHead(canvas, ex, ey, dx, dy, 7f, fill)
            num.color = if (isHi) hudBrightGreen else hudGreen
            canvas.drawText(a.clockLabel, cx + dx * (len + 8f), cy + dy * (len + 8f) - (num.descent() + num.ascent()) / 2f, num)
        }
        val tp = ringPaint().apply {
            color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 8.5f; textAlign = Paint.Align.CENTER
        }
        val label = com.rokid.hud.shared.guide.JunctionComparePolicy.fiveWayLabel(activeManeuver(), activeInstruction())
        canvas.drawText(fitTextToWidth(label, tp, r[2] - r[0] - 2f, 0.65f), cx, r[3] - 1f, tp)
    }

    /**
     * v0.78 (TOLLGATE-LANE-01): **요금소 하이패스·30km/h 큐 배너** — 가운데 맨 위 그림 자리에
     * 하이패스 차로 확인 · 30km/h 를 또렷하게 보여 준다(차로 번호는 API 가 없으면 지어내지 않는다).
     */
    private fun drawTripleTollCueBanner(canvas: Canvas, w: Float, h: Float) {
        val r = HudRenderPolicy.tripleTollCueRect(w, h, state.mapOnRight)
        val cx = (r[0] + r[2]) / 2f
        val cy = (r[1] + r[3]) / 2f
        val text = HudRenderPolicy.tripleTollCueText(state.tollName, state.tollDistM)
        if (text.isBlank()) return
        // 게이트 모양 간단한 그림(차단기 + 차선 두 줄)
        val gate = ringPaint().apply {
            color = hudBrightGreen; style = Paint.Style.STROKE; strokeWidth = 2f; strokeCap = Paint.Cap.ROUND
        }
        val gx = cx - 34f
        canvas.drawLine(gx - 10f, cy - 8f, gx - 10f, cy + 8f, gate)
        canvas.drawLine(gx - 10f, cy - 7f, gx + 10f, cy - 10f, gate)
        canvas.drawLine(gx, cy + 8f, gx, cy + 2f, gate)
        val tp = ringPaint().apply {
            color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 10f; textAlign = Paint.Align.LEFT
        }
        val fitted = fitTextToWidth(text, tp, r[2] - r[0] - 64f, 0.62f)
        canvas.drawText(fitted, cx - 14f, cy - (tp.descent() + tp.ascent()) / 2f, tp)
        val sub = ringPaint().apply {
            color = hudGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textSize = 7.5f; textAlign = Paint.Align.CENTER
        }
        canvas.drawText("차로 번호는 안내하지 않습니다", cx, r[3] - 1f, sub)
    }

    /**
     * v6.7 (7): **고속도로 이정표** — 우측 상단(배터리·알림 칩 아래, 3분할 띠 위)에
     * 전방 주요 IC/JC 최대 3줄 + 남은 거리를 오른쪽 정렬로 그린다(`JC 공항신도시JC 9.8km`).
     * 폰이 실제 경로 스텝에서만 보내므로 데이터가 없으면 아무것도 그리지 않는다.
     */
    private fun drawTripleHighwaySignboard(canvas: Canvas, w: Float, h: Float) {
        val lines = HudRenderPolicy.highwaySignboardLines(state.highwayAheads)
        if (lines.isEmpty()) return
        // v0.87 (TOP-BOARD-CROSS-OVERLAP-01): 상단 v0.71 이정표지판과 교차 겹침 0 — 둘 다 있으면 이정표지판 아래로 내린다
        val gantryOn = HudRenderPolicy.tripleGantryActive(
            state.signBoard, isDriving(), state.instruction.isNotBlank() && isArrivedScreen(),
            eyeMinimalNow(), state.indoorParking, isWalkingHud()
        )
        val board = com.rokid.hud.shared.guide.SignBoardPolicy.decode(state.signBoard)
        val signSlots = if (!gantryOn && board != null && state.instruction.isNotBlank() && !isWalkingHud()) board.slots.size else 0
        val r = HudRenderPolicy.topBoardsLayout(w, h, signSlots, lines.size, gantryOn).highway ?: return
        val bg = ringPaint().apply {
            style = Paint.Style.FILL; color = Color.BLACK; alpha = 200
        }
        canvas.drawRoundRect(r[0] - 4f, r[1] - 2f, r[2], r[3] + 1f, 4f, 4f, bg)
        val edge = ringPaint().apply {
            style = Paint.Style.FILL; color = hudMapGreen; alpha = 170
        }
        canvas.drawRect(r[0] - 4f, r[1] - 2f, r[0] - 2f, r[3] + 1f, edge)
        val tp = ringPaint().apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = HudRenderPolicy.HIGHWAY_SIGNBOARD_TEXT_SIZE
            textAlign = Paint.Align.RIGHT
        }
        for (i in lines.indices) {
            val baseY = r[1] + i * HudRenderPolicy.HIGHWAY_SIGNBOARD_LINE_H + HudRenderPolicy.HIGHWAY_SIGNBOARD_TEXT_SIZE + 1f
            val fitted = truncateText(lines[i], tp, (r[2] - r[0]) - 4f)
            canvas.drawText(fitted, r[2] - 2f, baseY, tp)
        }
    }

    /** v6.7 (5): 톨게이트 500m 안 — 가운데 구역 맨 아래 줄에 차종별 예상 통행료 + 출처 꼬리표를 그린다. */
    private fun drawTripleTollLine(canvas: Canvas, w: Float, h: Float, text: String) {
        val r = HudRenderPolicy.tripleTransitArrivalRect(w, h, state.mapOnRight)
        val scale = HudRenderPolicy.tripleCenterScale(w, h)
        val p = ringPaint().apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = HudRenderPolicy.TRIPLE_TOLL_LINE_TEXT_SIZE * scale
            textAlign = Paint.Align.CENTER
        }
        // v0.89 (#7): 통행료 한 줄이 잘리지 않게 말줄임 대신 폭에 맞춰 글자 크기를 줄인다
        val fitted = fitTextToWidth(text, p, r[2] - r[0], 0.72f)
        val cy = (r[1] + r[3]) / 2f
        canvas.drawText(fitted, (r[0] + r[2]) / 2f, cy - (p.descent() + p.ascent()) / 2f, p)
    }

    /** v0.87 (GANTRY-OVERHEAD-SIGN-01): 지금 눈피로 최소표시(직선 최소) 상태인가 — 상단 이정표 중복 억제·문형 가드 공용. */
    private fun eyeMinimalNow(): Boolean = com.rokid.hud.shared.guide.EyeComfortPolicy.minimalStraight(
        state.eyeMode, tripleCenterManeuver(), state.distToNextStep, (state.speed * 3.6f).toDouble(), eyeHasUpcomingEvent()
    )

    /**
     * v0.87 (GANTRY-OVERHEAD-SIGN-01 · GANTRY-HIGHLIGHT-THEME-01): **하단 3분할 우측 단색 녹색 선화 문형(갠트리) 도로표지판**.
     * - 헤더: 중앙 안내 화살표(SSOT [tripleCenterManeuver]) + 남은 거리 + 노선번호 방패(있으면)
     * - 패널: 갈래 2~3개 — 진행 갈래는 1.4px `hudBrightGreen` 테두리·굵은 화살표, 비진행 갈래는 ≥1.0px `hudGreen` 테두리·얇은 화살표
     * - 글자는 [GantrySignTextPolicy.fit] 로 갈래 수별 크기 사다리·공식 약칭·사업 충돌 방지 적용(영문 ETA 금지)
     * - 보조줄(`이어서 Nm`) 단일 소유자 — 문형 활성 중에는 맨 아래 예고 줄을 그리지 않는다
     */
    private fun drawTripleGantry(
        canvas: Canvas,
        w: Float,
        h: Float,
        board: com.rokid.hud.shared.guide.SignBoard,
        chain: Boolean
    ) {
        val hr = HudRenderPolicy.tripleGantryHeaderRect(w, h, state.mapOnRight)
        val pr = HudRenderPolicy.tripleGantryPanelRect(w, h, state.mapOnRight)
        val sr = HudRenderPolicy.tripleGantrySubRect(w, h, state.mapOnRight)
        val cwScale = HudRenderPolicy.tripleCenterWidthScale(w, state.mapOnRight).coerceIn(0.75f, 1f)
        val s = HudRenderPolicy.tripleCenterScale(w, h)
        // ── 헤더: 화살표(SSOT) + 거리 ──
        val rawDist = effectiveStepDistance()
        val precise = if (isDriving() && !isWalkingHud()) {
            com.rokid.hud.shared.guide.GpsPrecisionPolicy.hudDistanceText(rawDist, state.speed * 3.6f, state.accuracy)
        } else ""
        val distText = (precise.ifBlank { formatDistance(rawDist) }).replace(" ", "")
        val hCy = (hr[1] + hr[3]) / 2f
        val arrowSize = (hr[3] - hr[1]).coerceAtLeast(10f)
        drawManeuverArrow(canvas, hr[0] + arrowSize / 2f + 1f, hCy, arrowSize, tripleCenterManeuver(), color = hudBrightGreen, weight = 1.25f, bold = true)
        val dp = ringPaint().apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = com.rokid.hud.shared.guide.HudReadabilityFloorPolicy.textPx(15f * s, com.rokid.hud.shared.guide.EyeComfortPolicy.isDim(state.eyeMode), nightNow(), inTunnelNow())
            textAlign = Paint.Align.LEFT
        }
        val distLeft = hr[0] + arrowSize + 4f
        // 노선번호 방패(OSM ref) — 헤더가 한 줄일 때만(방패는 1줄일 때만 — GANTRY-HIGHLIGHT-THEME-01)
        val refText = state.roadRef.trim()
        val shieldSize = if (refText.isBlank()) 0f else (hr[3] - hr[1] - 1f).coerceIn(10f, 16f)
        val maxDistW = (hr[2] - distLeft - if (refText.isBlank()) 0f else shieldSize + 3f).coerceAtLeast(10f)
        val fittedDist = fitTextToWidth(distText, dp, maxDistW, 0.7f)
        canvas.drawText(fittedDist, distLeft, hCy - (dp.descent() + dp.ascent()) / 2f, dp)
        if (refText.isNotBlank()) drawRouteRefShield(canvas, hr[2] - shieldSize / 2f, hCy, shieldSize, refText)
        // ── 패널: 갈래 n개 ──
        val slots = board.slots.take(com.rokid.hud.shared.guide.SignBoardPolicy.MAX_SLOTS)
        val n = slots.size.coerceAtLeast(1)
        val gap = com.rokid.hud.shared.guide.GantrySignTextPolicy.PANEL_GAP * cwScale
        val panelOuter = ((pr[2] - pr[0]) - gap * (n - 1)) / n
        val activeIdx = board.activeIndex.coerceIn(0, n - 1)
        // v0.89 (#3): 문형 안내표지판의 내 갈래도 `○○ 방향` — 이름은 기존 축약 규칙으로 줄이되 `방향` 접미는 보존한다
        val fittedLabels = com.rokid.hud.shared.guide.GantrySignTextPolicy.fitBranches(slots.map { it.title }, n)
        val gantryArea = com.rokid.hud.shared.guide.GantrySignTextPolicy.textAreaWidth(n)
        val gantryFloor = com.rokid.hud.shared.guide.GantrySignTextPolicy.floorTextSize(n)
        val labels = fittedLabels.mapIndexed { i, lbl ->
            if (i != activeIdx || slots[i].title.isBlank()) return@mapIndexed lbl
            val cand = com.rokid.hud.shared.guide.TurnDirectionLabelPolicy.toScreen(lbl.text)
            if (com.rokid.hud.shared.guide.GantrySignTextPolicy.widthPx(cand, lbl.textSize) <= gantryArea) {
                lbl.copy(text = cand)
            } else {
                // 이름을 줄여 `○○ 방향` 이 패널 폭에 들어가게 한다(접미가 앞 글자를 먹지 않게)
                val budgetEm = (gantryArea / gantryFloor - com.rokid.hud.shared.guide.GantrySignTextPolicy.widthEm(" 방향")).coerceAtLeast(1.5f)
                val (short, step) = com.rokid.hud.shared.guide.GantrySignTextPolicy.abbreviate(slots[i].title, budgetEm)
                val t = if (short.isBlank()) "" else "$short 방향"
                if (t.isNotBlank() && com.rokid.hud.shared.guide.GantrySignTextPolicy.widthPx(t, gantryFloor) <= gantryArea + 0.01f) {
                    lbl.copy(text = t, textSize = gantryFloor, step = "$step+dir")
                } else lbl
            }
        }
        val floor = com.rokid.hud.shared.guide.HudReadabilityFloorPolicy.strokePx(
            1.0f, com.rokid.hud.shared.guide.EyeComfortPolicy.isDim(state.eyeMode), nightNow(), inTunnelNow()
        )
        for (i in 0 until n) {
            val slot = slots[i]
            val active = i == activeIdx
            val left = pr[0] + i * (panelOuter + gap)
            val right = left + panelOuter
            val border = ringPaint().apply {
                style = Paint.Style.STROKE
                strokeWidth = if (active) maxOf(1.4f, floor) else floor
                color = if (active) hudBrightGreen else hudGreen
                strokeJoin = Paint.Join.ROUND
            }
            canvas.drawRoundRect(left, pr[1], right, pr[3], 4f, 4f, border)
            val scx = (left + right) / 2f
            val arrowM = when (slot.dir) {
                "L" -> "left"; "R" -> "right"; "U" -> "uturn"; else -> "straight"
            }
            val aSize = minOf((pr[3] - pr[1]) * 0.46f, panelOuter * 0.34f)
            drawManeuverArrow(
                canvas, scx, pr[1] + (pr[3] - pr[1]) * 0.26f, aSize, arrowM,
                color = if (active) hudBrightGreen else hudGreen,
                weight = if (active) 1.4f else 1.0f, bold = active
            )
            val label = labels[i]
            val tp = ringPaint().apply {
                color = if (active) hudBrightGreen else hudGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = maxOf(label.textSize * cwScale, floor + 6.5f)
                textAlign = Paint.Align.CENTER
            }
            val titleY = pr[1] + (pr[3] - pr[1]) * 0.68f
            if (label.text.isNotBlank()) {
                val fit = fitTextToWidth(label.text, tp, panelOuter - 4f, 0.72f)
                canvas.drawText(fit, scx, titleY - (tp.descent() + tp.ascent()) / 2f, tp)
            }
            // 보조 지명(있으면 작게)
            val sub = com.rokid.hud.shared.guide.TripleRoadSignPolicy.cleanName(slot.sub1)
            if (sub.isNotBlank()) {
                val sp = ringPaint().apply {
                    color = if (active) hudGreen else hudDimGreen
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
                    textSize = maxOf(7.0f * cwScale, floor + 5.5f)
                    textAlign = Paint.Align.CENTER
                }
                val sfit = fitTextToWidth(sub, sp, panelOuter - 4f, 0.7f)
                canvas.drawText(sfit, scx, pr[3] - 3.5f, sp)
            }
        }
        // ── 보조줄: 연속 갈림길 2단 선화 또는 `이어서 Nm` (단일 소유자) ──
        val subCy = (sr[1] + sr[3]) / 2f
        val subP = ringPaint().apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = maxOf(10.5f * cwScale, floor + 7f)
            textAlign = Paint.Align.LEFT
        }
        if (chain && state.nextTurnManeuver.isNotBlank()) {
            // 2단 선화: 지금 갈래 → 점선 연결 → `이어서 좌회전`(또는 `이어서 Nm`) + 다음 갈래 화살표
            val base = HudRenderPolicy.tripleChainNextText(state.nextTurnDistM, state.nextTurnManeuver, state.nextTurnInstruction)
            val arrow = (sr[3] - sr[1]).coerceAtLeast(9f)
            val gap2 = 4f
            val txt = fitTextToWidth(base, subP, sr[2] - sr[0] - arrow * 2 - gap2 * 2, 0.65f)
            val tw = subP.measureText(txt)
            val groupW = arrow + gap2 + tw + gap2 + arrow
            val startX = (sr[0] + sr[2]) / 2f - groupW / 2f
            // 1단계(지금) 화살표
            drawManeuverArrow(canvas, startX + arrow / 2f, subCy, arrow, tripleCenterManeuver(), color = hudBrightGreen, weight = 1.3f)
            // 점선 연결
            val dash = ringPaint().apply {
                style = Paint.Style.STROKE; color = hudGreen; strokeWidth = maxOf(1.0f, floor)
                pathEffect = android.graphics.DashPathEffect(floatArrayOf(2.4f, 2.4f), 0f)
            }
            val l1 = startX + arrow + 1f
            canvas.drawLine(l1, subCy, startX + arrow + gap2, subCy, dash)
            canvas.drawText(txt, startX + arrow + gap2, subCy - (subP.descent() + subP.ascent()) / 2f, subP)
            val l2 = startX + arrow + gap2 + tw + 1f
            canvas.drawLine(l2, subCy, l2 + gap2 - 1f, subCy, dash)
            drawManeuverArrow(canvas, startX + groupW - arrow / 2f, subCy, arrow, state.nextTurnManeuver, color = hudBrightGreen, weight = 1.3f)
        } else if (com.rokid.hud.shared.guide.CenterTurnClearPolicy.shouldShowNextTurnPreview(
                state.turnCleared, state.nextTurnManeuver, state.nextTurnDistM
            ) && state.nextTurnDistM in 0..HudRenderPolicy.TRIPLE_NEXT_TURN_MAX_M
        ) {
            val base = HudRenderPolicy.tripleChainNextText(state.nextTurnDistM, state.nextTurnManeuver, state.nextTurnInstruction)
            val arrow = (sr[3] - sr[1]).coerceAtLeast(9f)
            val gap2 = 4f
            val txt = fitTextToWidth(base, subP, sr[2] - sr[0] - arrow - gap2, 0.65f)
            val tw = subP.measureText(txt)
            val groupW = tw + gap2 + arrow
            val startX = (sr[0] + sr[2]) / 2f - groupW / 2f
            canvas.drawText(txt, startX, subCy - (subP.descent() + subP.ascent()) / 2f, subP)
            drawManeuverArrow(canvas, startX + tw + gap2 + arrow / 2f, subCy, arrow, state.nextTurnManeuver, hudBrightGreen, weight = 1.3f)
        } else {
            // 남는 보조 정보 — 차선 요약(`우측 1차로 유지`)이 있으면 작게
            val laneLbl = HudRenderPolicy.tripleLaneSummaryLabel(state.laneTurns, state.laneManeuver(), state.laneOffset)
            if (laneLbl.isNotBlank()) {
                val lp = ringPaint().apply {
                    color = hudGreen
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    textSize = maxOf(9.5f * cwScale, floor + 6f)
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(fitTextToWidth(laneLbl, lp, sr[2] - sr[0], 0.65f), (sr[0] + sr[2]) / 2f, subCy - (lp.descent() + lp.ascent()) / 2f, lp)
            }
        }
    }

    /**
     * v0.87 (TRANSIT-RIGHT-PANEL-STOPS-01): **대중교통 승차 중 우측 칸** — 수단 아이콘 + 자동 크기 역명 헤더,
     * 아래에 `이전 → ● 현재(강조) → 다음 → … N정거장 … → 하차` 슬라이딩 세로 타임라인.
     * 하차 2정거장 전부터 하차 역명을 강조한다(실주행·모의주행 공통).
     */
    private fun drawTripleTransitTimelinePanel(
        canvas: Canvas,
        w: Float,
        h: Float,
        stops: com.rokid.hud.shared.guide.TransitTimelinePolicy.Stops
    ) {
        val hr = HudRenderPolicy.tripleTransitHeaderRect(w, h, state.mapOnRight)
        val tr = HudRenderPolicy.tripleTransitTimelineRect(w, h, state.mapOnRight)
        val s = HudRenderPolicy.tripleCenterScale(w, h)
        val cwScale = HudRenderPolicy.tripleCenterWidthScale(w, state.mapOnRight).coerceIn(0.75f, 1f)
        val floor = com.rokid.hud.shared.guide.HudReadabilityFloorPolicy.strokePx(
            1.0f, com.rokid.hud.shared.guide.EyeComfortPolicy.isDim(state.eyeMode), nightNow(), inTunnelNow()
        )
        // ── 헤더: 수단 아이콘 + 현재 역/정류장 이름(자동 크기) ──
        val kind = HudRenderPolicy.tripleTransitVehicleKind(state.transitVehicle).ifBlank {
            when (state.iconMode.trim().lowercase()) {
                "bus" -> "bus"; "subway" -> "subway"; "train" -> "train"; else -> "bus"
            }
        }
        val iconSize = (hr[3] - hr[1]) * 0.72f
        val iconCx = hr[0] + iconSize / 2f + 1f
        val hCy = (hr[1] + hr[3]) / 2f
        drawTransitVehicleGlyph(canvas, iconCx, hCy, iconSize, kind)
        val curName = com.rokid.hud.shared.guide.TransitTimelinePolicy.shortenName(
            stops.names.getOrNull(stops.current.coerceIn(0, stops.names.size - 1)).orEmpty()
        )
        val textLeft = hr[0] + iconSize + 5f
        val maxNameW = (hr[2] - textLeft).coerceAtLeast(12f)
        val nameBase = 13f * s
        val nameSize = com.rokid.hud.shared.guide.TransitTimelinePolicy.fitTextSize(curName, maxNameW, nameBase, 8f * s)
        val np = ringPaint().apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = nameSize
            textAlign = Paint.Align.LEFT
        }
        canvas.drawText(curName, textLeft, hCy - (np.descent() + np.ascent()) / 2f, np)
        // ── 타임라인 ──
        val rowCount = 5
        val rowRects = HudRenderPolicy.tripleTransitRowRects(w, h, rowCount, state.mapOnRight)
        val glyphW = 10f * cwScale
        val rowTextW = (tr[2] - tr[0] - glyphW).coerceAtLeast(10f)
        val rows = com.rokid.hud.shared.guide.TransitTimelinePolicy.layoutRows(
            stops, rowTextW, 10.5f * s * cwScale, 7.5f * s, maxRows = rowCount
        )
        // 세로 연결선
        val lineX = tr[0] + glyphW * 0.45f
        val linePaint = ringPaint().apply {
            color = hudGreen; style = Paint.Style.STROKE; strokeWidth = maxOf(1.0f, floor * 0.8f)
        }
        if (rows.size >= 2) canvas.drawLine(lineX, rowRects[0][1] + 3f, lineX, rowRects[rows.size - 1][3] - 3f, linePaint)
        for (i in rows.indices) {
            val row = rows[i]
            val rr = rowRects.getOrElse(i) { rowRects.last() }
            val cy = (rr[1] + rr[3]) / 2f
            val strong = row.emphasized
            val gp = ringPaint().apply {
                color = if (strong) hudBrightGreen else hudGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = row.textSize
                textAlign = Paint.Align.CENTER
            }
            val glyph = com.rokid.hud.shared.guide.TransitTimelinePolicy.glyph(row.kind)
            canvas.drawText(glyph, lineX, cy - (gp.descent() + gp.ascent()) / 2f, gp)
            val tp = ringPaint().apply {
                color = if (strong) hudBrightGreen else hudGreen
                typeface = if (strong) Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) else Typeface.MONOSPACE
                textSize = row.textSize
                textAlign = Paint.Align.LEFT
            }
            val label = when (row.kind) {
                com.rokid.hud.shared.guide.TransitTimelinePolicy.RowKind.ALIGHT -> "하차 · ${row.text}"
                com.rokid.hud.shared.guide.TransitTimelinePolicy.RowKind.CURRENT -> "현재 · ${row.text}"
                else -> row.text
            }
            val fitted = fitTextToWidth(label, tp, rowTextW, 0.72f)
            canvas.drawText(fitted, tr[0] + glyphW, cy - (tp.descent() + tp.ascent()) / 2f, tp)
        }
    }

    /**
     * v3.2: 다다음 회전 예고 한 줄(`이어서 110m ↰`) — 가운데 구역 맨 아래(배지 줄 아래).
     * 현재 회전을 지나 400m 안에 바로 이어지는 회전이 있을 때만 폰이 값을 보내 준다.
     */
    private fun drawTripleNextTurnPreview(canvas: Canvas, w: Float, h: Float) {
        val nr = HudRenderPolicy.tripleNextTurnRect(w, h, state.mapOnRight)
        val caution = state.nextTurnCaution
        // v6.8 (A-07): 연속 회전(헷갈리는 구간) — 가운데 칸 맨 아래에 `주의요망` 경고 + 진한(굵은·밝은) 방향 표시
        // v0.92 (#2): 다음 기동을 알면 `이어서 ○○` 표지로 승격 — 모르면 기존 `이어서 120m`
        val chainLabel = HudRenderPolicy.tripleChainNextText(state.nextTurnDistM, state.nextTurnManeuver, state.nextTurnInstruction)
        val base = if (caution) "주의요망 · $chainLabel" else chainLabel
        val tp = ringPaint().apply {
            color = if (caution) hudBrightGreen else hudGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = if (caution) HudRenderPolicy.TRIPLE_NEXT_TURN_TEXT_SIZE else HudRenderPolicy.TRIPLE_NEXT_TURN_TEXT_SIZE
            textAlign = Paint.Align.LEFT
        }
        val arrow = if (caution) HudRenderPolicy.TRIPLE_NEXT_TURN_ARROW + 3f else HudRenderPolicy.TRIPLE_NEXT_TURN_ARROW
        val gap = 4f
        val text = fitTextToWidth(base, tp, nr[2] - nr[0] - arrow - gap, 0.62f)
        val textW = tp.measureText(text)
        val groupW = textW + gap + arrow
        val startX = (nr[0] + nr[2]) / 2f - groupW / 2f
        val cy = (nr[1] + nr[3]) / 2f
        if (caution) {
            // 경고 배지 뒤 어두운 바탕 상자 — 다른 줄과 겹치지 않게 이 줄 안에서만
            canvas.drawRoundRect(startX - 3f, cy - (nr[3] - nr[1]) / 2f + 1f, startX + groupW + 3f, cy + (nr[3] - nr[1]) / 2f - 1f, 3f, 3f, roadBadgePaint)
        }
        canvas.drawText(text, startX, cy - (tp.descent() + tp.ascent()) / 2f, tp)
        drawManeuverArrow(canvas, startX + textW + gap + arrow / 2f, cy, arrow, state.nextTurnManeuver, hudBrightGreen,
            weight = if (caution) 1.5f else 1.3f)
    }

    /** 가운데 맨 위 — v3.2: 차선 요약 라벨(`오른쪽 1개 차로`) + 차선 화살표 열 + 권장 차선 밑줄 바. */
    private fun drawTripleLaneArrows(canvas: Canvas, w: Float, h: Float) {
        // v0.73 (LANE-01): 검증된 공개 차선 자료가 있을 때만 차선별 화살표를 그린다 — 자료가 없으면 회전 화살표 기본 안내만.
        if (!state.lanePublic) return
        val codes = HudRenderPolicy.tripleLaneCodes(state.laneTurns)
        if (codes.isEmpty()) return
        // v5.9 (1): 차선 안내도 속도별 탄력 거리 안에서만 표시 — 몇 km 전부터 일찍 띄우지 않는다.
        if (!HudRenderPolicy.tripleLaneVisible(state.laneTurns, effectiveStepDistance(), state.speed * 3.6f)) return
        // v6.1 N-03: 차선 강조·요약 라벨은 탄력 턴 게이트 전 원래 방향(rawManeuver)을 쓴다 —
        // 50km/h·80m 좌회전에서 턴 게이트(62.5m)가 straight 로 덮어도 차선 강조 'L' 유지
        val maneuverForLanes = state.laneManeuver()
        val emphasis = HudRenderPolicy.laneEmphasisCodes(state.laneTurns, maneuverForLanes)
        // 0) v3.2: 차선 화살표 바로 위 1줄 요약 라벨 — v3.6: 직진 안내면 `모든 차로 직진`/`직진 가능 차로`
        // v0.83 (TRIPLE-LANE-LABEL-OFFSET-01): 7차선 이상 절단 offset 을 넘겨 차선 번호·문구를 원본 기준으로 맞춘다
        val label = HudRenderPolicy.tripleLaneSummaryLabel(state.laneTurns, maneuverForLanes, state.laneOffset)
        if (label.isNotBlank()) {
            // v0.84 (TRIPLE-LANE-LABEL-WIDTH-01): 배터리가 상단(기본)이면 차선 라벨이 하단 우측 구역 폭까지 전체를 쓴다
            val lr = HudRenderPolicy.tripleLaneLabelRect(w, h, state.mapOnRight, state.batteryBottom)
            val lp = ringPaint().apply {
                color = hudBrightGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = HudRenderPolicy.TRIPLE_LANE_LABEL_TEXT_SIZE
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(
                fitTextToWidth(label, lp, lr[2] - lr[0], 0.62f),
                (lr[0] + lr[2]) / 2f, lr[3] - 3f, lp
            )
        }
        val row = HudRenderPolicy.tripleLaneRowRect(w, h, codes.size, state.mapOnRight)
        for (i in codes.indices) {
            val cell = HudRenderPolicy.tripleLaneCellRect(row, i, codes.size)
            val ccx = (cell[0] + cell[2]) / 2f
            val ccy = (cell[1] + cell[3]) / 2f
            val active = HudRenderPolicy.tripleLaneActiveFor(codes[i], maneuverForLanes)
            val shape = HudRenderPolicy.tripleLaneShapeFor(codes[i], maneuverForLanes)
            // v0.89 (#1): 빈 칸(`-`)은 추측 화살표를 그리지 않는다
            if (shape.isBlank()) continue
            val eyeDim = com.rokid.hud.shared.guide.EyeComfortPolicy.isDim(state.eyeMode)
            if (active && eyeDim) {
                // v0.71 (EYE-01): 절전·야간·장시간에는 채움 박스 대신 얇은 테두리 + 밝은 화살표(픽셀 켜짐 면적↓)
                val edgePaint = ringPaint().apply {
                    style = Paint.Style.STROKE; strokeWidth = 1.4f; color = tripleLaneActiveColor
                }
                canvas.drawRoundRect(cell[0] + 1.5f, cell[1] + 1f, cell[2] - 1.5f, cell[3] - 4f, 4f, 4f, edgePaint)
                drawTripleLaneShape(canvas, ccx, ccy - 1.5f, shape, tripleLaneActiveColor, HudRenderPolicy.TRIPLE_LANE_ACTIVE_STROKE + 0.4f)
            } else if (active) {
                // v6.7 (3): 진행 방향 차선은 **채움**으로 명확히 강조 — 밝은 초록 상자 안에 어두운(배경색) 화살표를 그린다
                //   (단색 #00FF66 에서 밝기·굵기·채움 세 가지로 비활성 차선과 구분된다)
                val fillPaint = ringPaint().apply {
                    style = Paint.Style.FILL; color = tripleLaneActiveColor
                }
                canvas.drawRoundRect(cell[0] + 1.5f, cell[1] + 1f, cell[2] - 1.5f, cell[3] - 4f, 4f, 4f, fillPaint)
                drawTripleLaneShape(canvas, ccx, ccy - 1.5f, shape, Color.BLACK, HudRenderPolicy.TRIPLE_LANE_ACTIVE_STROKE + 0.4f)
            } else {
                val color = tripleLaneInactiveColor
                val strokeW = HudRenderPolicy.TRIPLE_LANE_INACTIVE_STROKE
                drawTripleLaneShape(canvas, ccx, ccy, shape, color, strokeW)
            }
        }
        // v3.2: 권장(진입 가능) 차선 아래 굵은 밝은 초록 밑줄 바 — 이어진 차선은 하나로 이은 바
        val barPaint = ringPaint().apply {
            color = tripleLaneActiveColor
            style = Paint.Style.FILL
        }
        for (bar in HudRenderPolicy.tripleLaneUnderlineRects(w, h, emphasis, state.mapOnRight)) {
            canvas.drawRoundRect(bar[0], bar[1], bar[2], bar[3], 1.5f, 1.5f, barPaint)
        }
    }

    /**
     * 차선 화살표 한 칸 — 글자가 아니라 도형(기둥 + 삼각 화살촉).
     * v3.6: `SR`(직진+우회전) 같은 복합 코드는 두 화살표를 작게 나란히 그린다 — `↑↱`.
     */
    private fun drawTripleLaneShape(
        canvas: Canvas, cx: Float, cy: Float, shape: String, color: Int, strokeW: Float
    ) {
        val chars = com.rokid.hud.shared.guide.LaneGuidePolicy.cellChars(shape)
        val list = if (chars.isEmpty()) listOf("S") else chars
        if (list.size == 1) {
            drawTripleLaneShapeUnit(canvas, cx, cy, list[0], color, strokeW, 1f)
            return
        }
        val scale = 0.62f
        val spacing = 5.8f
        val startX = cx - spacing * (list.size - 1) / 2f
        list.forEachIndexed { i, c ->
            drawTripleLaneShapeUnit(canvas, startX + spacing * i, cy, c, color, strokeW, scale)
        }
    }

    /** 한 방향 화살표를 (cx,cy) 기준으로 [scale] 만큼 줄여 그린다. */
    private fun drawTripleLaneShapeUnit(
        canvas: Canvas, cx: Float, cy: Float, shape: String, color: Int, strokeW: Float, scale: Float
    ) {
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(scale, scale)
        val stroke = ringPaint().apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = strokeW
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val fill = ringPaint().apply {
            this.color = color
            style = Paint.Style.FILL
        }
        val path = ringPath()
        val head = ringPath()
        when (shape) {
            "L", "R" -> {
                val s = if (shape == "L") -1f else 1f
                path.moveTo(-s * 5f, 10f)
                path.lineTo(-s * 5f, -1f)
                path.lineTo(s * 4f, -1f)
                canvas.drawPath(path, stroke)
                head.moveTo(s * 11f, -1f)
                head.lineTo(s * 2.5f, -7.5f)
                head.lineTo(s * 2.5f, 5.5f)
                head.close()
                canvas.drawPath(head, fill)
            }
            "U" -> {
                path.moveTo(5f, 10f)
                path.lineTo(5f, -4f)
                path.lineTo(-4f, -4f)
                path.lineTo(-4f, 2f)
                canvas.drawPath(path, stroke)
                head.moveTo(-4f, 9f)
                head.lineTo(-9f, 1f)
                head.lineTo(1f, 1f)
                head.close()
                canvas.drawPath(head, fill)
            }
            else -> { // "S" 직진
                path.moveTo(0f, 10f)
                path.lineTo(0f, -5f)
                canvas.drawPath(path, stroke)
                head.moveTo(0f, -11f)
                head.lineTo(-6f, -2f)
                head.lineTo(6f, -2f)
                head.close()
                canvas.drawPath(head, fill)
            }
        }
        canvas.restore()
    }

    /**
     * 오른쪽 구역 — 초미니 경로 지도 (v4.6 TMAP 스타일 강화).
     *
     * - 도로 위계: 타일 단선 위에 낮은 알파 케이싱 + 밝은 코어의 **이중 리본** 경로선, 경로 진행 방향 화살표(▲).
     * - 지하차도·터널: 경로선 좌우 **점선 벽 가이드**.
     * - 고가·분기·진출·합류·고속도로 진입: 다음 회전 지점 앞 **강조 꺾쇠(`>>`)**.
     * - 다음 회전: 밝은 원 + 중심 점 / 단속카메라: 링 + 제한속도 숫자.
     * - 자차: Heading-Up 유지, 초록 헤일로 + 17px 삼각형 + 앞쪽 방향 V.
     * 중앙 AR(상단 2/3)은 전혀 건드리지 않는다 — 모든 요소는 [HudRenderPolicy.tripleMapRect] 안으로 자른다.
     */
    private fun drawTripleMiniMap(canvas: Canvas, w: Float, h: Float) {
        val r = HudRenderPolicy.tripleMapRect(w, h, state.mapOnRight)
        val left = r[0]
        val top = r[1]
        val mw = r[2] - r[0]
        val mh = r[3] - r[1]
        canvas.save()
        canvas.clipRect(left, top, left + mw, top + mh)
        canvas.drawRect(left, top, left + mw, top + mh, mapBackgroundPaint)
        if (state.latitude == 0.0 && state.longitude == 0.0) {
            val p = Paint(smallTextPaint).apply { textAlign = Paint.Align.CENTER; textSize = 11f }
            canvas.drawText("GPS 대기", left + mw / 2f, top + mh / 2f, p)
            canvas.restore()
            return
        }
        val cx0 = left + mw / 2f
        val cy0 = top + mh / 2f
        // v3.8: 도보 구간이면 초미니 지도도 보행자 근접 반경으로 자동 확대
        // v0.74 (WALKMAP-01): 자전거도 도보와 같은 고배율 미니맵(줌 19 · 건물 윤곽 포함)을 쓴다 —
        //   차량(줌 16, 반경 약 254m)보다 훨씬 가까워 보행로·자전거도로·골목이 한눈에 보인다.
        val walking = isWalkingHud()
        val bikeMap = HudRenderPolicy.tripleMapBicycle(state.travelMode, state.iconMode)
        val pedestrian = walking || bikeMap
        // v0.89 (#11): 자전거 미니맵은 줌 17·0.9배(≈110m) — 도보(줌 19·0.6배)와 분리
        val zoom = HudRenderPolicy.tripleMapZoomFor(state.travelMode, state.iconMode)
        // v0.73 (MINIMAP-01): 지상·램프·지하차도 접근 중에는 미니맵을 +20% 더 당긴다
        val approach = if (state.v5ExtrasEnabled) HudRenderPolicy.tripleApproachZoomActive(
            state.dynamicZoom, state.underpass, state.structureKind, state.highwayEntry, state.highwayGuideKind
        ) else false
        // v0.81 (MAP-SPEED-AUTO-ZOOM-01): 차량 속도 3구간 자동 확대·축소 — 저속 확대(×1.22) · 중속 기준 · 고속 축소(×0.86).
        //   속도 구간은 히스테리시스(±5km/h), 배율은 부드럽게 보간 — 교차로 확대(JunctionAutoZoomPolicy)와는 우선순위 결합(큰 쪽).
        // v0.89 (#11): 자전거는 속도 자동 확대 허용(도보만 제외)
        if (!pedestrian || bikeMap) {
            val st = com.rokid.hud.shared.guide.SpeedAutoZoomPolicy.nextTier((state.speed * 3.6f).toDouble(), speedZoomTier)
            speedZoomTier = st
            val target = com.rokid.hud.shared.guide.SpeedAutoZoomPolicy.zoomFactor(st)
            speedZoomFactorNow += (target - speedZoomFactorNow) * 0.18f
        }
        val scale = HudRenderPolicy.tripleMapScaleFor(
            state.travelMode, state.iconMode,
            if (state.v5ExtrasEnabled) state.dynamicZoom else 0f, approach, state.junctionZoom, speedZoomFactorNow
        )
        // v0.80 (MAP-CENTER-ON-CAR-01): 카메라 중심을 내 차 위치에 고정 — 권장 차선 이동분(carLaneShiftPx)만큼
        //   내 차 화살표를 옮기는 대신 **지도를 반대로 옮겨** 미니맵 정중앙이 항상 내 차가 되게 한다.
        val arrowNowMs0 = android.os.SystemClock.elapsedRealtime()
        arrowDtMsForCenter = if (carArrowDrawMs > 0L) (arrowNowMs0 - carArrowDrawMs).coerceIn(1L, 500L) else 16L
        carArrowDrawMs = arrowNowMs0
        val targetShift = com.rokid.hud.shared.guide.MyCarArrowPolicy.fadeByTurnDistance(
            com.rokid.hud.shared.guide.MyCarArrowPolicy.laneShiftPx(
                state.laneTurns, state.effectiveManeuver(), scale = scale.coerceAtMost(1f)
            ), state.distToNextStep
        )
        carLaneShiftPx += (targetShift - carLaneShiftPx) * 0.25f
        if (kotlin.math.abs(carLaneShiftPx) < 0.15f) carLaneShiftPx = 0f
        val camShiftX = com.rokid.hud.shared.guide.MapCenterPolicy.cameraShiftX(carLaneShiftPx)
        // 지도(타일·경로·표식)는 (cx, cy) 를 중심으로 그린다 — 내 차는 (cx0, cy0) 정중앙에 따로 그린다.
        val cx = cx0 + camShiftX
        val cy = cy0
        val n = (1 shl zoom).toDouble()
        val fracX = (state.longitude + 180.0) / 360.0 * n
        val latRad = Math.toRadians(state.latitude)
        val fracY = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / Math.PI) / 2.0 * n
        val gpxX = fracX * TILE_SIZE
        val gpxY = fracY * TILE_SIZE

        canvas.save()
        canvas.rotate(-mapRotationDeg, cx, cy)
        // v3.8: 도보는 건물 윤곽까지(majorOnly=false), 차량·대중교통은 도로 단선만(majorOnly=true)
        drawTiles(canvas, cx, cy, gpxX, gpxY, mw, mh, n, zoom, majorOnly = !pedestrian, scale = scale)
        if (state.waypoints.size >= 2) {
            val wps = state.waypoints
            // v3.8: 도보 구간은 점선(•••), 승차·차량 구간은 굵은 실선으로 그린다
            val mask = RouteStylePolicy.walkingSegmentsFor(state.walkRanges, wps.size, state.travelMode)
            val hasWalk = mask.any { it }
            val xs = FloatArray(wps.size)
            val ys = FloatArray(wps.size)
            for (i in wps.indices) {
                val wp = wps[i]
                val wfX = (wp.longitude + 180.0) / 360.0 * n
                val wLat = Math.toRadians(wp.latitude)
                val wfY = (1.0 - ln(tan(wLat) + 1.0 / cos(wLat)) / Math.PI) / 2.0 * n
                xs[i] = ((wfX * TILE_SIZE - gpxX) * scale + cx).toFloat()
                ys[i] = ((wfY * TILE_SIZE - gpxY) * scale + cy).toFloat()
            }
            // v4.6: 지하차도·터널 — 경로선 좌우 점선 벽 가이드(리본 아래에 그린다)
            if (HudRenderPolicy.tripleShowsUnderpassWalls(state.underpass, state.structureKind)) {
                HudRenderPolicy.offsetPolyline(xs, ys, HudRenderPolicy.TRIPLE_UNDERPASS_WALL_OFFSET)?.let { sides ->
                    drawDashedPolyline(canvas, sides.left)
                    drawDashedPolyline(canvas, sides.right)
                }
            }
            if (!hasWalk) {
                val path = ringPath()
                path.moveTo(xs[0], ys[0])
                for (i in 1 until wps.size) path.lineTo(xs[i], ys[i])
                // v0.90 (#15): 회전 임박(≤80m)이면 경로 리본을 더 굵게 강조(밝은 #00FF66 유지)
                val turnBold = isDriving() && HudRenderPolicy.tripleTurnImminentBold(state.distToNextStep, (state.speed * 3.6f).toDouble())
                tripleRouteCasingPaint.strokeWidth = HudRenderPolicy.tripleRouteCasingStroke(turnBold)
                tripleRouteCorePaint.strokeWidth = HudRenderPolicy.tripleRouteCoreStroke(turnBold)
                // v4.6: 이중 리본 — 낮은 알파 케이싱 + 밝은 코어
                canvas.drawPath(path, tripleRouteCasingPaint)
                canvas.drawPath(path, tripleRouteCorePaint)
                // v5.9 (8) → v0.81 (MINIMAP-CONGESTION-LINE-CUT-01): 실시간 교통 혼잡 구간 — 단색 HUD 에서는 **경로선(#00FF66)을 지우지 않는**
                //   방식으로 구분한다. 예전처럼 검정(#001809) 점선을 더 굵게 덮어 안내선이 중간에 끊겨 사라져 보이던 문제 수정.
                //   서행=넓은 반투명 헤일로 · 지체/정체=바깥 이중 옥곽선 + 경로선 위 **밝은 점선 헤일로**(색은 항상 #00FF66 계열).
                if (state.travelMode != "walking" && state.trafficRanges.isNotBlank()) {
                    val levels = com.rokid.hud.shared.guide.TrafficInfoPolicy.decodeRanges(state.trafficRanges, wps.size - 1)
                    val congestedPaint = ringPaint().apply {
                        style = Paint.Style.STROKE
                        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
                    }
                    val coreStroke = HudRenderPolicy.TRIPLE_MAP_ROUTE_CORE_STROKE
                    val haloRgb = com.rokid.hud.shared.guide.MinimapCongestionStylePolicy.haloRgb()
                    val rCh = (haloRgb shr 16) and 0xFF
                    val gCh = (haloRgb shr 8) and 0xFF
                    val bCh = haloRgb and 0xFF
                    var si = 0
                    while (si < levels.size) {
                        val lv = levels[si]
                        if (!com.rokid.hud.shared.guide.MinimapCongestionStylePolicy.isCongested(lv)) { si++; continue }
                        var sj = si
                        while (sj + 1 < levels.size && levels[sj + 1] == lv) sj++
                        val segPath = ringPath()
                        segPath.moveTo(xs[si], ys[si])
                        for (k in si + 1..sj + 1) segPath.lineTo(xs[k], ys[k])
                        // 1) 바깥 옥곽선(헤일로) — 경로선 바깥으로 넓게 깔아 굵기로 혼잡을 보여 준다(경로선을 덮지 않는다)
                        val outerStroke = com.rokid.hud.shared.guide.MinimapCongestionStylePolicy.outerHaloStroke(lv, coreStroke)
                        congestedPaint.pathEffect = null
                        congestedPaint.color = Color.argb(
                            com.rokid.hud.shared.guide.MinimapCongestionStylePolicy.outerHaloAlpha(lv), rCh, gCh, bCh
                        )
                        congestedPaint.strokeWidth = outerStroke
                        canvas.drawPath(segPath, congestedPaint)
                        // 2) 지체·정체는 바깥 옥곽선을 한 겹 더 그린다(이중 옥곽선)
                        if (com.rokid.hud.shared.guide.MinimapCongestionStylePolicy.doubleOutline(lv)) {
                            congestedPaint.color = Color.argb(90, rCh, gCh, bCh)
                            congestedPaint.strokeWidth = outerStroke +
                                2f * com.rokid.hud.shared.guide.MinimapCongestionStylePolicy.secondOutlineExtra(lv)
                            canvas.drawPath(segPath, congestedPaint)
                        }
                        // 3) 밝은 점선 헤일로 — 경로선 위에 가늘게 얹는 #00FF66 점선(경로선 자체는 그대로 보인다)
                        com.rokid.hud.shared.guide.MinimapCongestionStylePolicy.dottedDashIntervals(lv)?.let { dash ->
                            congestedPaint.color = Color.argb(
                                com.rokid.hud.shared.guide.MinimapCongestionStylePolicy.dottedHaloAlpha(lv), rCh, gCh, bCh
                            )
                            congestedPaint.strokeWidth =
                                com.rokid.hud.shared.guide.MinimapCongestionStylePolicy.dottedHaloStroke(lv, coreStroke)
                            congestedPaint.pathEffect = android.graphics.DashPathEffect(dash, 0f)
                            canvas.drawPath(segPath, congestedPaint)
                        }
                        si = sj + 1
                    }
                }
            } else {
                val solid = ringPath()
                val dots = ringPath()
                var solidFirst = true
                var dotsFirst = true
                for (i in 0 until wps.size - 1) {
                    if (mask.getOrElse(i) { false }) {
                        solidFirst = true
                        if (dotsFirst) { dots.moveTo(xs[i], ys[i]); dotsFirst = false }
                        dots.lineTo(xs[i + 1], ys[i + 1])
                    } else {
                        dotsFirst = true
                        if (solidFirst) { solid.moveTo(xs[i], ys[i]); solidFirst = false }
                        solid.lineTo(xs[i + 1], ys[i + 1])
                    }
                }
                canvas.drawPath(solid, tripleRouteCasingPaint)
                canvas.drawPath(solid, tripleRouteCorePaint)
                canvas.drawPath(dots, tripleWalkPaint)
            }
            // v4.6: 경로 진행 방향 화살표(▲) — 회전된 지도 좌표계 안에서 진행 방위로 회전해 그린다
            //       다음 회전 마커 바로 앞(30m 안)은 비워 강조 원·꺾쇠와 겹치지 않게 한다.
            val turnKnown = state.turnLat != 0.0 || state.turnLng != 0.0
            for (arrow in HudRenderPolicy.tripleRouteArrows(
                state.waypoints, state.latitude, state.longitude, walking = pedestrian
            )) {
                if (turnKnown && HudRenderPolicy.distanceM(arrow.lat, arrow.lng, state.turnLat, state.turnLng) < 30.0) continue
                val ax = (((arrow.lng + 180.0) / 360.0 * n) * TILE_SIZE - gpxX).toFloat() * scale + cx
                val aLat = Math.toRadians(arrow.lat)
                val aFy = (1.0 - ln(tan(aLat) + 1.0 / cos(aLat)) / Math.PI) / 2.0 * n
                val ay = ((aFy * TILE_SIZE - gpxY) * scale + cy).toFloat()
                drawTripleRouteArrow(canvas, ax, ay, arrow.bearingDeg.toFloat())
            }
            // v0.98 (#5 A3): 주변 대형 건물(5층↑) 흐린 외곽선 — 하단 미니맵·도보 전용(상단 50% 순검정 유지)
            drawTriplePlaceOutline(canvas, state.nearbyOutline, gpxX, gpxY, n, scale, cx, cy, hudGreen)
            // v0.69 (8): 출발·도착 건물 윤곽(외곽선) — OSM building 폴리곤
            drawTriplePlaceOutline(canvas, state.destOutline, gpxX, gpxY, n, scale, cx, cy, hudBrightGreen)
            drawTriplePlaceOutline(canvas, state.originOutline, gpxX, gpxY, n, scale, cx, cy, hudGreen)
        }
        canvas.restore()

        // 다음 회전(신호) 강조 원 + 중심 점 — 회전을 푼 화면 좌표
        HudRenderPolicy.tripleSignalPoint(state.turnLat, state.turnLng)?.let { pt ->
            val s = projectToScreen(pt[0], pt[1], gpxX, gpxY, n, scale, cx, cy)
            // 경로선 위에 놓인 점·원이 묻히지 않게 바탕을 어둡게 비운다
            canvas.drawCircle(s[0], s[1], 3.6f, tripleMarkerNotchPaint)
            canvas.drawCircle(s[0], s[1], HudRenderPolicy.TRIPLE_TURN_MARKER_RADIUS, tripleTurnRingPaint)
            // v5.9 (7): 회전교차로 안내면 다음 회전 표시를 한 겹 더 큰 고리로 감싸 지도에서도 회전교차로임을 보여 준다.
            if (HudRenderPolicy.isRoundaboutManeuver(state.effectiveManeuver())) {
                canvas.drawCircle(s[0], s[1], HudRenderPolicy.TRIPLE_TURN_MARKER_RADIUS + 3.4f, tripleTurnRingPaint)
            }
            canvas.drawCircle(s[0], s[1], HudRenderPolicy.TRIPLE_TURN_MARKER_DOT, tripleTurnDotPaint)
            // v4.6: 고가·분기·진출·합류·고속도로 진입부 강조 꺾쇠 >> — 회전 뒤 진출 방향으로 진입부를 표시
            if (HudRenderPolicy.tripleShowsEntryChevrons(state.underpass, state.highwayEntry, state.structureKind, state.highwayGuideKind)) {
                val exitHeading = HudRenderPolicy.turnExitHeadingDeg(state.waypoints, state.turnLat, state.turnLng)
                drawTripleEntryChevrons(
                    canvas, cx, cy, s[0], s[1],
                    exitHeading?.let { (it - mapRotationDeg).toFloat() }
                )
            }
        }
        // 전방 단속카메라 — 링 + 제한속도 숫자(모르면 중심 점)
        HudRenderPolicy.tripleCameraPoint(
            state.waypoints, state.latitude, state.longitude, state.cameraDistM
        )?.let { pt ->
            val s = projectToScreen(pt[0], pt[1], gpxX, gpxY, n, scale, cx, cy)
            // v0.80 (SIGNAL-SPEED-CAM-ICON-01): 종류별 **그림 아이콘**(신호위반 단속카메라 / 과속 단속카메라)을 표시한다.
            //   경로선에 묻히지 않게 바탕을 어둡게 비운 뒤 그림을 그리고, 제한속도 숫자는 아이콘 아래에 작게 쓴다.
            val camKind = com.rokid.hud.shared.guide.CameraKindPolicy.iconKind(
                if (state.cameraIsMobile) com.rokid.hud.shared.guide.CameraKindPolicy.MOBILE else state.cameraKind
            )
            canvas.drawCircle(s[0], s[1], HudRenderPolicy.TRIPLE_CAMERA_MARKER_RADIUS - 0.8f, tripleMarkerNotchPaint)
            canvas.drawCircle(s[0], s[1], HudRenderPolicy.TRIPLE_CAMERA_MARKER_RADIUS, tripleCameraRingPaint)
            drawCameraKindGlyph(canvas, s[0], s[1], HudRenderPolicy.TRIPLE_CAMERA_MARKER_RADIUS * 1.42f, camKind)
            val badge = HudRenderPolicy.tripleCameraBadgeText(state.cameraLimitKmh)
            if (badge.isNotEmpty()) {
                val baseline = s[1] + HudRenderPolicy.TRIPLE_CAMERA_MARKER_RADIUS + 7.5f
                canvas.drawText(badge, s[0], baseline, tripleCameraTextPaint)
            }
        }
        drawTripleTransitPois(canvas, gpxX, gpxY, n, scale, cx, cy, left, top, mw, mh)
        // v0.76 (WALK-BUILDING-OUTLINE-01): 도보 얇은 건물 외곽선 + 주요 랜드마크(역·출구 등) 이름
        // v0.83 (MAP-SUBWAY-GOV-ICON-01): 운전 중에도 지하철역·관공서·랜드마크를 작은 아이콘+이름으로 표시(도보와 동일)
        if (walking || isDriving()) drawTripleWalkLandmarks(canvas, gpxX, gpxY, n, scale, cx, cy, left, top, mw, mh)
        // v0.76 (MYCAR-ARROW-HEADING-01): 내 차 화살표 — 길안내 진행 방향(경로 접선)에 맞춰 회전하고
        //   공개 차선 코드가 있으면 권장 차선 쪽으로 부드럽게 이동한다. 저속 정차 중에는 방위를 유지한다.
        val arrowNowMs = android.os.SystemClock.elapsedRealtime()
        val arrowDtMs = if (arrowDtMsForCenter > 0L) arrowDtMsForCenter
            else if (carArrowDrawMs > 0L) (arrowNowMs - carArrowDrawMs).coerceIn(1L, 500L) else 16L
        // v0.85 (IC-EXIT-ARROW-FLIP-FIX-01): 직전 방향과 이어지는 경로 구간만 골라 IC 출구 램프에서의 180° 반전을 막는다
        val tangent = com.rokid.hud.shared.guide.MyCarArrowPolicy.routeTangentHeadingDeg(
            state.waypoints, state.latitude, state.longitude, playerHeadingHoldDeg
        )
        val travelHeading = com.rokid.hud.shared.guide.MyCarArrowPolicy.travelHeadingDeg(
            tangent, state.bearing.toDouble(), state.speed, playerHeadingHoldDeg
        )
        playerHeadingHoldDeg = travelHeading
        val arrowAngle = com.rokid.hud.shared.guide.MyCarArrowPolicy.arrowAngleDeg(
            mapRotationDeg.toDouble(), travelHeading, carArrowAngleDeg, arrowDtMs
        )
        carArrowAngleDeg = arrowAngle
        // v0.80 (MAP-CENTER-ON-CAR-01): 내 차는 미니맵 정중앙에 고정 그린다(차선 이동분은 위에서 지도를 반대로 옮겼다)
        val carCx = com.rokid.hud.shared.guide.MapCenterPolicy.carAnchorX(cx0, carLaneShiftPx)
        // v0.77 (WALK-TRANSIT-DEMO-ICON-01 ③): 대중교통 탑승 중이면 내 차 화살표 자리에 버스·지하철·기차 그림을 그린다
        val rideGlyph = HudRenderPolicy.tripleTransitVehicleKind(state.transitVehicle)
        if (rideGlyph.isNotEmpty()) {
            drawTransitVehicleGlyph(canvas, carCx, cy, HudRenderPolicy.TRIPLE_MAP_CAR_SIZE * 1.35f, rideGlyph)
        } else {
            drawTripleCarArrow(canvas, carCx, cy, HudRenderPolicy.TRIPLE_MAP_CAR_SIZE, arrowAngle.toFloat())
        }
        canvas.restore()
        // v6.3 N-P2-08: 지도 타일 출처 표기(OSM/CARTO ODbL·CC BY-SA) — 미니맵 우하단 6px 한 줄
        try {
            canvas.drawText("© OSM", left + mw - 1.5f, top + mh - 1.5f, mapLabelPaint)
        } catch (_: Exception) {}
    }

    /**
     * v0.86 (ROUNDABOUT-ROUTE-SHIELD-OSM-01): **노선번호 방패** — 작은 방패 테두리 안에 OSM `ref` 숫자(예: `120`).
     * 폰이 보낸 `state.roadRef` 가 있을 때만 도로표지판 상자 오른쪽에 그린다(없으면 그리지 않는다).
     */
    private fun drawRouteRefShield(canvas: Canvas, cx: Float, cy: Float, size: Float, ref: String) {
        val half = size / 2f
        val stroke = ringPaint().apply {
            color = hudGreen; style = Paint.Style.STROKE
            strokeWidth = kotlin.math.max(1.1f, size * 0.09f)
            strokeJoin = Paint.Join.ROUND
        }
        val shield = ringPath().apply {
            moveTo(cx, cy - half)
            cubicTo(cx + half * 0.9f, cy - half * 0.8f, cx + half, cy - half * 0.1f, cx + half, cy + half * 0.1f)
            cubicTo(cx + half * 0.8f, cy + half * 0.7f, cx + half * 0.3f, cy + half * 0.9f, cx, cy + half)
            cubicTo(cx - half * 0.3f, cy + half * 0.9f, cx - half * 0.8f, cy + half * 0.7f, cx - half, cy + half * 0.1f)
            cubicTo(cx - half, cy - half * 0.1f, cx - half * 0.9f, cy - half * 0.8f, cx, cy - half)
            close()
        }
        canvas.drawPath(shield, stroke)
        val tp = ringPaint().apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = size * 0.52f
            textAlign = Paint.Align.CENTER
        }
        val fitted = fitTextToWidth(ref, tp, size * 0.86f, 0.55f)
        canvas.drawText(fitted, cx, cy - (tp.descent() + tp.ascent()) / 2f, tp)
    }

    /**
     * v0.85 (TRIPLE-ROAD-SIGN-BOX-01): **하단 3분할 우측 안내 글자 — 도로표지판 스타일 상자**.
     *
     * [HudRenderPolicy.tripleRoadRect] 안에만 그린다(겹침 0px).
     *  - 속이 빈 얇은 테두리([TripleRoadSignPolicy.BORDER_STROKE_PX] stroke, 채우기 없음) — 단색 녹색 눈부심·번짐 방지
     *  - 왼쪽 방향 화살표 = 중앙 안내 화살표와 같은 방향(v0.85 IC 출구 화살표 뒤집힘 수정과 연동)
     *  - 오른쪽 글자 = `거리 + 짧은 방면명`(2줄 모드에서 방면명이 2줄이면 둘째 줄에 이어 그림)
     */
    private fun drawTripleRoadSignBox(
        canvas: Canvas,
        r: FloatArray,
        spec: com.rokid.hud.shared.guide.TripleRoadSignPolicy.SignSpec
    ) {
        val left = r[0]
        val top = r[1]
        val right = r[2]
        val bottom = r[3]
        val boxH = bottom - top
        val inset = 0.8f
        val border = ringPaint().apply {
            style = Paint.Style.STROKE
            strokeWidth = com.rokid.hud.shared.guide.TripleRoadSignPolicy.BORDER_STROKE_PX
            color = hudGreen
        }
        val rad = com.rokid.hud.shared.guide.TripleRoadSignPolicy.BORDER_RADIUS_PX
        canvas.drawRoundRect(left + inset, top + inset, right - inset, bottom - inset, rad, rad, border)
        // 방향 화살표 — 상자 높이에 맞춘 작은 곡선 화살표(테두리 안에 머문다)
        val arrowSize = (boxH - 5.5f).coerceAtLeast(8f)
        val ax = left + 2.5f + arrowSize / 2f
        val cy = (top + bottom) / 2f
        // v0.93 (#1): 고속·지하·고가 도식 구간에서는 카드 왼쪽 글리프도 같은 초소형 굵은 도식으로 통일한다
        val cardSchematic = if (state.v5ExtrasEnabled && !state.indoorParking) schematicNow() else null
        if (cardSchematic != null) {
            drawHighwaySchematic(
                canvas, left + 2.5f, cy - arrowSize / 2f, left + 2.5f + arrowSize, cy + arrowSize / 2f,
                cardSchematic, withBadge = false
            )
        } else {
            drawManeuverArrow(canvas, ax, cy, arrowSize, spec.arrowManeuver, color = hudBrightGreen, weight = 0.85f)
        }
        // 글자 줄 — 화살표 오른쪽 ~ 상자 오른쪽 안쪽
        val textLeft = ax + arrowSize / 2f + 2.5f
        // v0.86 (ROUNDABOUT-ROUTE-SHIELD-OSM-01): 노선번호(OSM ref)가 있을 때만 상자 오른쪽에 작은 방패를 그린다(없으면 생략)
        val refText = spec.ref.trim()
        val shieldSize = if (refText.isBlank()) 0f else (boxH - 5f).coerceIn(11f, 18f)
        val textRight = right - 3f - if (refText.isBlank()) 0f else shieldSize + 2f
        val maxW = (textRight - textLeft).coerceAtLeast(10f)
        if (refText.isNotBlank()) drawRouteRefShield(canvas, right - 3f - shieldSize / 2f, cy, shieldSize, refText)
        val rows = com.rokid.hud.shared.guide.TripleRoadSignPolicy.textRows(spec, boxH)
        if (rows.isEmpty()) return
        val cwScale = HudRenderPolicy.tripleCenterWidthScale(width.toFloat(), state.mapOnRight).coerceIn(0.75f, 1f)
        // v0.92 (OPT-05 TRIPLE-SIGN-2LINE-SCALE-01): 글자 크기에도 세로 배율 `tripleCenterScale(w,h)` 를 곱한다 —
        //   480×380( s=0.8817 )에서 두 줄 블록(21.5px)이 상자(21.16px)보다 커지던 것 수정.
        val vs = HudRenderPolicy.tripleCenterScale(width.toFloat(), height.toFloat())
        // 가독 하한 픽셀 — 480 기준 10px × 가로·세로 배율. 둘째 줄은 이 하한 이상을 보장한다.
        val floorPx = 10f * cwScale.coerceAtLeast(0.9f) * vs
        if (rows.size >= 2) {
            var base1 = 10.5f * cwScale * vs
            var tp = ringPaint().apply {
                color = hudBrightGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = base1
                textAlign = Paint.Align.LEFT
            }
            var base2 = maxOf(9.5f * cwScale * vs, floorPx)
            var tp2 = ringPaint().apply {
                color = hudGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = base2
                textAlign = Paint.Align.LEFT
            }
            var gap = 1.5f * cwScale * vs
            // 두 줄 블록이 상자를 넘지 않도록 첫째 줄·줄간격만 줄여 맞춘다 — 둘째 줄은 가독 하한(floorPx) 이상 유지
            var totalH = tp.textSize + tp2.textSize + gap
            if (totalH > boxH - 1.5f) {
                var need = totalH - (boxH - 1.5f)
                val cut1 = minOf(need, (tp.textSize - floorPx).coerceAtLeast(0f))
                tp.textSize -= cut1; need -= cut1
                val cutG = minOf(need, (gap - 0.5f).coerceAtLeast(0f))
                gap -= cutG
                totalH = tp.textSize + tp2.textSize + gap
            }
            val fit0 = fitTextToWidth(rows[0], tp, maxW, (floorPx / tp.textSize).coerceAtMost(1f))
            val fit1 = fitTextToWidth(rows[1], tp2, maxW, (floorPx / tp2.textSize).coerceAtMost(1f))
            // v0.91 (#3): 줄간격은 글자 높이 기준 — 두 줄 블록을 상자 세로 가운데에 둔다.
            val blockTop = cy - totalH / 2f
            val c1 = blockTop + tp.textSize / 2f
            val c2 = blockTop + tp.textSize + gap + tp2.textSize / 2f
            canvas.drawText(fit0, textLeft, c1 - (tp.descent() + tp.ascent()) / 2f, tp)
            canvas.drawText(fit1, textLeft, c2 - (tp2.descent() + tp2.ascent()) / 2f, tp2)
        } else {
            val base1 = 11f * cwScale * vs
            val tp = ringPaint().apply {
                color = hudBrightGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = base1
                textAlign = Paint.Align.LEFT
            }
            val fit = fitTextToWidth(rows[0], tp, maxW, (floorPx / base1).coerceAtMost(1f))
            canvas.drawText(fit, textLeft, cy - (tp.descent() + tp.ascent()) / 2f, tp)
        }
    }

    /**
     * v0.76 (TRANSIT-MAP-ICON-01): 대중교통 미니맵의 버스정류장·지하철역 아이콘 —
     * 폰이 실제 경로 정류장 좌표만 `state.transitPois` 로 보낸다. 서로 겹치면 뒤의 것은 건너뛴다.
     */
    private fun drawTripleTransitPois(
        canvas: Canvas, gpxX: Double, gpxY: Double, n: Double, scale: Float,
        cx: Float, cy: Float, left: Float, top: Float, mw: Float, mh: Float
    ) {
        if (state.transitPois.isBlank()) return
        val pois = com.rokid.hud.shared.guide.TransitMapIconPolicy.visible(
            com.rokid.hud.shared.guide.TransitMapIconPolicy.decode(state.transitPois),
            state.latitude, state.longitude, com.rokid.hud.shared.guide.TransitMapIconPolicy.MAP_RADIUS_M
        )
        if (pois.isEmpty()) return
        val occupied = ArrayList<RectF>(pois.size * 2 + 1)
        occupied.add(RectF(cx - 13f, cy - 13f, cx + 13f, cy + 13f))
        // v0.87 (POI-LABEL-CORRIDOR-AVOID-01): 경로선 ±6px·자차·회전 강조 원 회피
        val avoid = com.rokid.hud.shared.guide.PoiCorridorAvoidPolicy
        val routeScreen = ArrayList<FloatArray>(state.waypoints.size)
        for (wp in state.waypoints) routeScreen.add(projectToScreen(wp.latitude, wp.longitude, gpxX, gpxY, n, scale, cx, cy))
        val half = 8.5f
        // v0.77 (WALK-TRANSIT-DEMO-ICON-01 ②): 그림과 함께 정류장·역 **이름**을 작은 글씨로 표시(겹치면 건너뜀)
        val tp = ringPaint().apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 8.5f * HudRenderPolicy.tripleCenterScale(width.toFloat(), height.toFloat()).coerceIn(0.8f, 1f)
        }
        for (p in pois) {
            val s = projectToScreen(p.lat, p.lng, gpxX, gpxY, n, scale, cx, cy)
            if (s[0] < left + half + 1f || s[0] > left + mw - half - 1f || s[1] < top + half + 1f || s[1] > top + mh - half - 1f) continue
            val box = RectF(s[0] - half, s[1] - half, s[0] + half, s[1] + half)
            val label = com.rokid.hud.shared.guide.TransitMapIconPolicy.labelOf(p.name)
            val tw = if (label.isNotBlank()) tp.measureText(label) else 0f
            val onLeft = label.isNotBlank() && s[0] + half + 2f + tw > left + mw - 2f
            val tx = if (onLeft) s[0] - half - 2f else s[0] + half + 2f
            val labelRect = if (label.isBlank()) null else when {
                onLeft -> RectF(tx - tw, s[1] - tp.textSize * 0.6f, s[0] - half - 2f, s[1] + tp.textSize * 0.6f)
                else -> RectF(s[0] + half + 2f, s[1] - tp.textSize * 0.6f, tx + tw, s[1] + tp.textSize * 0.6f)
            }
            if (labelRect != null && (labelRect.left < left + 1f || labelRect.right > left + mw - 1f ||
                    labelRect.top < top + 1f || labelRect.bottom > top + mh - 1f)) continue
            val avoidBox = com.rokid.hud.shared.guide.PoiCorridorAvoidPolicy.Rect(box.left, box.top, box.right, box.bottom)
            if (avoid.hitsCorridor(routeScreen, avoidBox)) continue
            if (labelRect != null && avoid.hitsCorridor(routeScreen, com.rokid.hud.shared.guide.PoiCorridorAvoidPolicy.Rect(labelRect.left, labelRect.top, labelRect.right, labelRect.bottom))) continue
            if (occupied.any { RectF.intersects(it, box) || (labelRect != null && RectF.intersects(it, labelRect)) }) continue
            occupied.add(box)
            labelRect?.let { occupied.add(it) }
            drawTransitPoiGlyph(canvas, s[0], s[1], p.kind)
            if (labelRect != null) {
                tp.textAlign = if (onLeft) Paint.Align.RIGHT else Paint.Align.LEFT
                canvas.drawText(label, tx, s[1] + tp.textSize * 0.36f, tp)
            }
        }
    }

    /** 버스정류장(버스 앞면+기둥 표지) / 지하철역(원형 역 표지+열차 앞면) 단색 `#00FF66` 아이콘. */
    private fun drawTransitPoiGlyph(canvas: Canvas, x: Float, y: Float, kind: String) {
        canvas.drawCircle(x, y, 8.6f, tripleMarkerNotchPaint)
        val p = ringPaint().apply {
            color = hudBrightGreen
            style = Paint.Style.STROKE
            strokeWidth = 1.25f
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        if (kind == com.rokid.hud.shared.guide.TransitMapIconPolicy.KIND_SUBWAY) {
            canvas.drawCircle(x, y, 7.4f, p)
            canvas.drawRoundRect(RectF(x - 3.6f, y - 3.4f, x + 3.6f, y + 2.2f), 1.0f, 1.0f, p)
            canvas.drawLine(x - 2.4f, y - 1.4f, x + 2.4f, y - 1.4f, p)
            canvas.drawCircle(x - 1.9f, y + 2.8f, 0.7f, p)
            canvas.drawCircle(x + 1.9f, y + 2.8f, 0.7f, p)
        } else {
            canvas.drawRoundRect(RectF(x - 4.8f, y - 3.6f, x + 4.8f, y + 1.6f), 1.2f, 1.2f, p)
            canvas.drawLine(x - 3.4f, y - 1.2f, x + 3.4f, y - 1.2f, p)
            canvas.drawCircle(x - 2.8f, y + 3.0f, 0.8f, p)
            canvas.drawCircle(x + 2.8f, y + 3.0f, 0.8f, p)
            canvas.drawLine(x + 5.6f, y - 3.4f, x + 5.6f, y + 3.6f, p)
            canvas.drawCircle(x + 5.6f, y - 4.2f, 1.3f, p)
        }
    }

    /**
     * v0.76 (WALK-BUILDING-OUTLINE-01): 도보 미니맵 랜드마크 이름(역·출구·관공서 등) —
     * `state.landmarks`(폰이 OSM·위키백과에서 고른 실제 주요 지점)에서 가까운 것만 작은 점+이름으로 그린다.
     */
    private fun drawTripleWalkLandmarks(
        canvas: Canvas, gpxX: Double, gpxY: Double, n: Double, scale: Float,
        cx: Float, cy: Float, left: Float, top: Float, mw: Float, mh: Float
    ) {
        val items = com.rokid.hud.shared.guide.WalkMapPolicy.visibleLandmarks(
            state.landmarks, state.latitude, state.longitude
        )
        if (items.isEmpty()) return
        // v0.87 (POI-LABEL-CORRIDOR-AVOID-01): 경로선(±6px)·자차 화살표(15px)·회전 강조 원과 겹치면 놓지 않는다
        val avoid = com.rokid.hud.shared.guide.PoiCorridorAvoidPolicy
        val routeScreen = ArrayList<FloatArray>(state.waypoints.size)
        for (wp in state.waypoints) {
            routeScreen.add(projectToScreen(wp.latitude, wp.longitude, gpxX, gpxY, n, scale, cx, cy))
        }
        val turnScreen = HudRenderPolicy.tripleSignalPoint(state.turnLat, state.turnLng)?.let {
            projectToScreen(it[0], it[1], gpxX, gpxY, n, scale, cx, cy)
        }
        val turnCx = turnScreen?.get(0)
        val turnCy = turnScreen?.get(1)
        val occupied = ArrayList<com.rokid.hud.shared.guide.PoiCorridorAvoidPolicy.Rect>()
        // v0.87 (MAP-SCHOOL-ICONS-LABELS-01): 지도 시설은 **그림(아이콘)만**, 이름 글자는 그리지 않는다.
        // 우선순위: 지하철 > 경찰·소방 > 학교·병원·관공서 > 랜드마크
        fun prio(lm: com.rokid.hud.shared.protocol.LandmarkItem): Int = when (
            com.rokid.hud.shared.guide.MapPoiIconPolicy.category(lm.kind, lm.name)
        ) {
            com.rokid.hud.shared.guide.MapPoiIconPolicy.SUBWAY -> 0
            com.rokid.hud.shared.guide.MapPoiIconPolicy.POLICE -> 1
            com.rokid.hud.shared.guide.MapPoiIconPolicy.FIRE -> 1
            com.rokid.hud.shared.guide.MapPoiIconPolicy.SCHOOL -> 2
            com.rokid.hud.shared.guide.MapPoiIconPolicy.HOSPITAL -> 2
            com.rokid.hud.shared.guide.MapPoiIconPolicy.GOV -> 2
            com.rokid.hud.shared.guide.MapPoiIconPolicy.LANDMARK -> 3
            else -> 9
        }
        val half = 6.5f
        // v0.90 (#15): 운전 중에는 시설 아이콘 밀도를 줄여 **최대 1개**만 — 경로·자차·회전 화살표가 주인공
        val maxIcons = if (isDriving()) 1 else items.size
        var placed = 0
        for (lm in items.sortedBy { prio(it) }) {
            if (placed >= maxIcons) break
            val cat = com.rokid.hud.shared.guide.MapPoiIconPolicy.category(lm.kind, lm.name)
            if (cat.isEmpty()) continue
            val pos = projectToScreen(lm.lat, lm.lng, gpxX, gpxY, n, scale, cx, cy)
            // v0.90 (#2 MAP-LANDMARK-SHORT-LABEL-01): 헷갈리는 분류(경찰·소방·학교·병원·관공서)만 약칭 라벨을 단다
            val label = com.rokid.hud.shared.guide.MapPoiIconPolicy.shortLabel(cat, lm.name)
            val labelPaint = ringPaint().apply {
                color = hudBrightGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = 9.5f
                textAlign = Paint.Align.LEFT
            }
            val labelW = if (label.isNotEmpty()) labelPaint.measureText(label) else 0f
            val spot = avoid.chooseSpot(
                routeScreen, pos[0], pos[1], half = half, occupied = occupied,
                egoCx = cx, egoCy = cy, turnCx = turnCx, turnCy = turnCy,
                left = left, top = top,
                right = left + mw - (if (label.isNotEmpty()) labelW + half + 2f else 0f),
                bottom = top + mh
            ) ?: continue
            occupied.add(avoid.iconRect(spot[0], spot[1], half))
            drawPoiGlyphSmall(canvas, spot[0], spot[1], cat)
            if (label.isNotEmpty()) {
                val tx = spot[0] + half + 1.5f
                canvas.drawText(label, tx, spot[1] - (labelPaint.descent() + labelPaint.ascent()) / 2f, labelPaint)
                // 라벨 박스도 충돌 영역에 넣어 다른 아이콘·라벨이 겹치지 않게 한다
                occupied.add(com.rokid.hud.shared.guide.PoiCorridorAvoidPolicy.Rect(tx - 1f, spot[1] - 5.5f, tx + labelW + 1f, spot[1] + 5.5f))
            }
            placed++
        }
    }

    /**
     * v0.69 (8): 미니맵 위 **건물 윤곽(외곽선)** — 회전된 지도 좌표계 안에서 닫힌 폴리곤을 그린다.
     * 데이터는 폰이 OSM `building` 폴리곤에서만 보낸다(없으면 빈 문자열 → 아무것도 그리지 않는다).
     * v0.76 (WALK-BUILDING-OUTLINE-01): 도보에서는 **면 채움 금지** — 얇은 외곽선으로 연하게만 그린다.
     */
    private fun drawTriplePlaceOutline(
        canvas: Canvas, encoded: String, gpxX: Double, gpxY: Double, n: Double, scale: Float,
        cx: Float, cy: Float, color: Int
    ) {
        // v0.70 (opt P1-5): 외곽선 문자열별 디코드 결과를 캐시하고, Path 대신 arrowPath 를 재사용한다
        // v0.71 (APT-01): 아파트 단지 레이어(대상 동 100% · 경계/가까운 동 40% · 그 밖 22%)를 밝기별로 그린다
        if (encoded != outlineCacheKey) {
            val cachedLayers = outlineCacheByKey[encoded]
            outlineCacheLayers = if (cachedLayers != null) cachedLayers else {
                val layers = com.rokid.hud.shared.guide.PlaceOutlineCodec.decodeLayered(encoded)
                val mapped = layers.map { (lv, pts) ->
                    lv to pts.map { p ->
                        val latRad = Math.toRadians(p[0])
                        floatArrayOf(
                            ((p[1] + 180.0) / 360.0).toFloat(),
                            ((1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / Math.PI) / 2.0).toFloat()
                        )
                    }
                }
                if (outlineCacheByKey.size >= 4) outlineCacheByKey.clear()
                outlineCacheByKey[encoded] = mapped
                mapped
            }
            outlineCacheKey = encoded
        }
        if (outlineCacheLayers.isEmpty()) return
        val path = arrowPath
        for ((lv, pts) in outlineCacheLayers) {
            if (pts.size < 4) continue
            path.reset()
            for ((i, p) in pts.withIndex()) {
                val x = (((p[0].toDouble() * n) * TILE_SIZE - gpxX) * scale + cx).toFloat()
                val y = (((p[1].toDouble() * n) * TILE_SIZE - gpxY) * scale + cy).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            val k = when (lv) { 1 -> 1f; 2 -> 0.40f; else -> 0.22f }
            if (isWalkingHud()) {
                // v0.76: 솔리드 금지 — 얇은 외곽선만, 연하게(경로·내 위치·회전 화살표보다 뒤)
                outlineStrokePaint.color = alphaScale(color, k * com.rokid.hud.shared.guide.WalkMapPolicy.BUILDING_OUTLINE_ALPHA)
                outlineStrokePaint.strokeWidth = com.rokid.hud.shared.guide.WalkMapPolicy.outlineStrokeWidth(lv)
                canvas.drawPath(path, outlineStrokePaint)
            } else {
                outlineFillPaint.color = alphaScale(color, k)
                outlineFillPaint.alpha = (36 * k).toInt().coerceAtLeast(6)
                outlineStrokePaint.color = alphaScale(color, k)
                outlineStrokePaint.strokeWidth = when (lv) { 1 -> 2.0f; 2 -> 1.5f; else -> 1.2f }
                canvas.drawPath(path, outlineFillPaint)
                canvas.drawPath(path, outlineStrokePaint)
            }
        }
    }

    /** v4.6: 경로 위 방향 화살표(▲) — 회전된 지도 좌표계 안에서 [bearingDeg] 방향으로 그린다. */
    private fun drawTripleRouteArrow(canvas: Canvas, x: Float, y: Float, bearingDeg: Float) {
        val s = HudRenderPolicy.TRIPLE_ROUTE_ARROW_SIZE
        canvas.save()
        canvas.rotate(bearingDeg, x, y)
        // 노치(어두운 초록) — 밝은 코어 위에 화살표 모양만큼 휴지를 두어 화살표가 또렷이 보인다
        val n = s * 1.5f
        val notch = routeArrowNotchPath
        notch.reset()
        notch.moveTo(x, y - n)
        notch.lineTo(x - n * 0.78f, y + n * 0.74f)
        notch.lineTo(x, y + n * 0.22f)
        notch.lineTo(x + n * 0.78f, y + n * 0.74f)
        notch.close()
        canvas.drawPath(notch, tripleRouteArrowNotchPaint)
        val p = routeArrowPath
        p.reset()
        p.moveTo(x, y - s)
        p.lineTo(x - s * 0.72f, y + s * 0.7f)
        p.lineTo(x, y + s * 0.25f)
        p.lineTo(x + s * 0.72f, y + s * 0.7f)
        p.close()
        canvas.drawPath(p, tripleRouteArrowPaint)
        canvas.restore()
    }

    /** v4.6: 지하차도·터널 양옆 점선 벽 가이드 한 줄. */
    private fun drawDashedPolyline(canvas: Canvas, pts: List<FloatArray>) {
        if (pts.size < 2) return
        val p = ringPath()
        p.moveTo(pts[0][0], pts[0][1])
        for (i in 1 until pts.size) p.lineTo(pts[i][0], pts[i][1])
        canvas.drawPath(p, tripleUnderpassWallPaint)
    }

    /**
     * v4.6: 고가·분기 진입부 강조 꺾쇠(`>>`) — 회전 지점을 지나 진출 방향(각도 [angleDeg], 화면 기준)으로 2개.
     * [angleDeg] 를 모르면 자차→회전 방향을 따른다.
     */
    private fun drawTripleEntryChevrons(canvas: Canvas, cx: Float, cy: Float, tx: Float, ty: Float, angleDeg: Float?) {
        val angle = angleDeg ?: Math.toDegrees(kotlin.math.atan2((tx - cx).toDouble(), -(ty - cy).toDouble())).toFloat()
        val rad = Math.toRadians(angle.toDouble())
        val ux = kotlin.math.sin(rad).toFloat()
        val uy = -kotlin.math.cos(rad).toFloat()
        val s = HudRenderPolicy.TRIPLE_ENTRY_CHEVRON_SIZE
        val start = HudRenderPolicy.TRIPLE_TURN_MARKER_RADIUS + 3.2f
        val step = HudRenderPolicy.TRIPLE_ENTRY_CHEVRON_GAP
        for (k in 0 until HudRenderPolicy.TRIPLE_ENTRY_CHEVRON_COUNT) {
            val off = start + step * k
            val px = tx + ux * off
            val py = ty + uy * off
            canvas.save()
            canvas.rotate(angle, px, py)
            val path = entryChevronPath
            path.reset()
            path.moveTo(px - s * 0.72f, py + s * 0.62f)
            path.lineTo(px, py - s * 0.2f)
            path.lineTo(px + s * 0.72f, py + s * 0.62f)
            canvas.drawPath(path, tripleChevronNotchPaint)
            canvas.drawPath(path, tripleChevronPaint)
            canvas.restore()
        }
    }

    /**
     * 초미니 지도용 자차 화살표 — [angleDeg] 만큼 돌려 방향을 보여 준다.
     * v4.6: 헤일로(낮은 알파) + 밝은 본체 + 앞쪽 방향 V 로 시인성을 높였다(Heading-Up 유지).
     */
    private fun drawTripleCarArrow(canvas: Canvas, cx: Float, cy: Float, size: Float, angleDeg: Float) {
        canvas.save()
        if (angleDeg != 0f) canvas.rotate(angleDeg, cx, cy)
        val halo = ringPath().apply {
            moveTo(cx, cy - size * 0.74f)
            lineTo(cx - size * 0.56f, cy + size * 0.62f)
            lineTo(cx, cy + size * 0.28f)
            lineTo(cx + size * 0.56f, cy + size * 0.62f)
            close()
        }
        canvas.drawPath(halo, tripleCarHaloPaint)
        val path = ringPath().apply {
            moveTo(cx, cy - size * 0.62f)
            lineTo(cx - size * 0.42f, cy + size * 0.5f)
            lineTo(cx, cy + size * 0.2f)
            lineTo(cx + size * 0.42f, cy + size * 0.5f)
            close()
        }
        canvas.drawPath(path, tripleCarPaint)
        val ns = HudRenderPolicy.TRIPLE_CAR_NOSE_SIZE
        val nose = ringPath().apply {
            moveTo(cx - ns, cy - size * 1.0f)
            lineTo(cx, cy - size * 1.32f)
            lineTo(cx + ns, cy - size * 1.0f)
        }
        canvas.drawPath(nose, tripleCarNosePaint)
        canvas.restore()
    }

    /** v3.0: 하단 3분할 맨 아래 최소 상태줄(1줄, 9px) — 상단 2/3 시야를 가리지 않는다. */
    private fun drawTripleStatusLine(canvas: Canvas, w: Float) {
        val y = height - 4f
        val p = ringPaint().apply {
            typeface = Typeface.MONOSPACE
            textSize = 9f
            textAlign = Paint.Align.LEFT
        }
        // v6.4 지시 1: 하단 상태줄 왼쪽에 짧은 BT 배지(`BT 연결`/`BT 끊김`) — 칸을 채워 경계를 분명히 한다.
        val badge = HudRenderPolicy.tripleLinkBadgeRect(w, height.toFloat())
        val badgeFill = ringPaint().apply {
            style = Paint.Style.FILL
            color = if (state.btConnected) hudGreen else Color.TRANSPARENT
            alpha = if (state.btConnected) 70 else 0
        }
        canvas.drawRoundRect(RectF(badge[0], badge[1], badge[2], badge[3]), 3f, 3f, badgeFill)
        val badgeBorder = ringPaint().apply {
            style = Paint.Style.STROKE; strokeWidth = 1f
            color = if (state.btConnected) hudBrightGreen else hudDimGreen
        }
        canvas.drawRoundRect(RectF(badge[0], badge[1], badge[2], badge[3]), 3f, 3f, badgeBorder)
        val badgePaint = ringPaint().apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 9f
            textAlign = Paint.Align.CENTER
            color = if (state.btConnected) hudBrightGreen else hudDimGreen
        }
        canvas.drawText(
            com.rokid.hud.shared.guide.HudLinkStatusPolicy.btBadge(state.btConnected, state.btHandshakeFailed),
            (badge[0] + badge[2]) / 2f, y, badgePaint
        )
        var x = HudRenderPolicy.TRIPLE_LINK_TEXT_START_X
        p.color = if (state.wifiConnected) hudGreen else hudDimGreen
        val wifi = if (state.wifiConnected) "WiFi:연결" else "WiFi:--"
        canvas.drawText(wifi, x, y, p)
        x += p.measureText(wifi) + 6f
        // v6.2: 배터리 잔량은 상단 우측 16px 로 승격했다 — 하단 9px 줄에서는 뺀다.
        val gps = gpsStatusLabel()
        p.color = if (gps == GPS_BAD) hudBrightGreen else hudDimGreen
        canvas.drawText(gps, x, y, p)
    }

    // ── v5.2 (#9) 배터리 글리프 · (#13) 공사중 그림 아이콘 알림 칩 ──────────────

    /** v5.2 (#9): 단색 녹색 배터리 아이콘 — [left]는 아이콘 왼쪽, [baselineY]는 글자 기준선. */
    private fun drawBatteryGlyph(canvas: Canvas, left: Float, baselineY: Float, color: Int, pct: Int, scale: Float = 1f) {
        val stroke = ringPaint().apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.1f * scale
            this.color = color
        }
        val fill = ringPaint().apply { style = Paint.Style.FILL; this.color = color }
        val top = baselineY - 8.2f * scale
        val bottom = baselineY - 0.6f * scale
        val right = left + 9.4f * scale
        canvas.drawRoundRect(left, top, right, bottom, 1.2f * scale, 1.2f * scale, stroke)
        canvas.drawRect(right, top + 2.0f * scale, right + 1.7f * scale, bottom - 2.0f * scale, fill)
        val level = pct.coerceIn(0, 100) / 100f
        val innerRight = left + 1.4f * scale + (right - left - 2.8f * scale) * level
        if (level > 0f) canvas.drawRect(left + 1.4f * scale, top + 1.4f * scale, innerRight, bottom - 1.4f * scale, fill)
    }

    /**
     * v5.2 (#13): 공사중 등 사용자 도로 알림 칩 — `#00FF66` 단색.
     * 공사중이면 글자 앞에 **공사 그림(바리케이드 + 라바콘)을 Canvas 벡터 도형**으로 그린다.
     */
    /** v0.70 (MC-02): 3분할 외 레이아웃용 이동식 카메라 제보 배너 — 상단 띠 아래 한 줄. */
    private fun drawMobileCameraNoticeBanner(canvas: Canvas, w: Float, h: Float) {
        val text = "\uD83D\uDCF7 이동식 카메라 제보됨"
        val y = CONTENT_TOP + 86f
        val tw = mobileNoticePaint.measureText(text)
        val cx = w / 2f
        val bg = ringPaint().apply { color = Color.BLACK; alpha = 190 }
        canvas.drawRoundRect(cx - tw / 2f - 10f, y - 15f, cx + tw / 2f + 10f, y + 8f, 5f, 5f, bg)
        canvas.drawText(text, cx, y, mobileNoticePaint)
    }

    private fun drawRoadAlertChip(canvas: Canvas, w: Float, h: Float) {
        val kind = state.roadAlertKind.trim()
        if (kind.isEmpty()) return
        // v0.82 (#1 ROAD-ALERT-FIXED-CAM-TOP-TEXT-FIX-01): 고정·이동식·신호 단속 카메라는 상단 글자 칩으로 띄우지 않는다 —
        //   하단 우측 카메라 그림 칩(`drawCameraAlertChip`)으로만 일원화.
        if (HudRenderPolicy.roadAlertIsCameraKind(kind)) return
        val text = HudRenderPolicy.roadAlertChipText(kind, state.roadAlertText, state.roadAlertDistM)
        if (text.isBlank()) return
        val r = HudRenderPolicy.roadAlertChipRect(w, h)
        val isConstruction = HudRenderPolicy.roadAlertShowsConstructionIcon(kind)
        val tp = ringPaint().apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 15f
            textAlign = Paint.Align.LEFT
        }
        val iconW = if (isConstruction) 30f else 0f
        val gap = if (isConstruction) 6f else 0f
        val fitted = truncateText(text, tp, (r[2] - r[0]) - 16f - iconW - gap)
        val tw = tp.measureText(fitted)
        val totalW = iconW + gap + tw
        val cy = (r[1] + r[3]) / 2f
        val startX = (r[0] + r[2]) / 2f - totalW / 2f
        canvas.drawRoundRect(r[0], r[1], r[2], r[3], 5f, 5f, roadBadgePaint)
        if (isConstruction) drawConstructionIcon(canvas, startX, cy, 28f, 20f)
        canvas.drawText(fitted, startX + iconW + gap, cy - (tp.descent() + tp.ascent()) / 2f, tp)
    }

    /**
     * v5.2 (#13): **공사중 그림 아이콘** — 단색 `#00FF66` Canvas 벡터 도형.
     *  - 흰 줄무늬 바리케이드(가로 판 + 대각선 빗금 3개 + 두 다리)
     *  - 앞에 놓인 라바콘(삼각 원뿔 + 밑판 + 가로 띠)
     */
    private fun drawConstructionIcon(canvas: Canvas, left: Float, cy: Float, iw: Float, ih: Float) {
        val stroke = ringPaint().apply {
            style = Paint.Style.STROKE; strokeWidth = 1.8f; strokeCap = Paint.Cap.ROUND; color = hudBrightGreen
        }
        val fill = ringPaint().apply { style = Paint.Style.FILL; color = hudBrightGreen }
        val cut = ringPaint().apply {
            style = Paint.Style.STROKE; strokeWidth = 1.6f; color = Color.BLACK
        }
        val top = cy - ih / 2f
        val barLeft = left + 2f
        val barRight = left + iw
        val barTop = top + 2f
        val barBottom = top + 9f
        // 바리케이드 판 + 빗금 (검은 대각선으로 줄무늬를 낸다)
        canvas.drawRect(barLeft, barTop, barRight, barBottom, fill)
        var sx = barLeft + 3f
        while (sx < barRight - 1f) {
            canvas.drawLine(sx, barBottom - 0.8f, sx + 3f, barTop + 0.8f, cut)
            sx += 6f
        }
        // 두 다리
        canvas.drawLine(barLeft + 3f, barBottom, barLeft + 1f, top + ih, stroke)
        canvas.drawLine(barRight - 3f, barBottom, barRight - 1f, top + ih, stroke)
        // 라바콘 (왼쪽 앞) — 삼각 원뿔 + 밑판 + 가로 띠
        val coneCx = left + 8f
        val coneTop = cy - 1f
        val coneBottom = top + ih + 1f
        val cone = ringPath().apply {
            moveTo(coneCx, coneTop)
            lineTo(coneCx - 5.2f, coneBottom)
            lineTo(coneCx + 5.2f, coneBottom)
            close()
        }
        canvas.drawPath(cone, fill)
        canvas.drawLine(coneCx - 3.2f, coneBottom - 4.2f, coneCx + 3.2f, coneBottom - 4.2f, cut)
        canvas.drawLine(coneCx - 4.6f, coneBottom, coneCx + 4.6f, coneBottom, stroke)
        canvas.drawLine(coneCx + 4f, coneBottom, coneCx - 3f, coneTop + 3f, cut)
    }
}
