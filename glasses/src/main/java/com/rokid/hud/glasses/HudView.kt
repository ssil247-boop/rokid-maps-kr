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

    // ── v4.0: 스무스 AR 애니메이션 엔진 상태 ────────────────────────────────
    /** v4.0: AR 전용 밝은 초록(#00FF66) — 차량 직진 셰브론·차선변경 유도 화살표·도보 AR 공통 */
    private val arGreen = Color.parseColor("#00FF66")
    /** 도보 AR 회전각 평활기 — 목표 각도를 스르륵 따라간다(각도 보간, 16ms 당 약 0.06) */
    private val walkArYawSmoother = ArMotionSmoother(tauMs = HudRenderPolicy.AR_SMOOTH_TAU_MS)
    /** 차량 AR 회전각 평활기 — 차선변경 유도 화살표의 기울기 */
    private val driveArYawSmoother = ArMotionSmoother(tauMs = HudRenderPolicy.AR_SMOOTH_TAU_MS)
    /** 차량 AR 가로 미끄러짐 평활기 — 목표 차로 쪽으로 스르륵 미끄러지듯 이동(조금 더 느긋하게) */
    private val driveArSlideSmoother = ArMotionSmoother(tauMs = HudRenderPolicy.AR_SLIDE_TAU_MS)
    /** v4.3: 안경 카메라 차선 정렬 — 레일 상단 y · 상/하단 반폭 · 중심 오프셋 평활기 */
    private val driveArRailTopSmoother = ArMotionSmoother(tauMs = HudRenderPolicy.AR_SMOOTH_TAU_MS)
    private val driveArRailTopHalfSmoother = ArMotionSmoother(tauMs = HudRenderPolicy.AR_SMOOTH_TAU_MS)
    private val driveArRailBottomHalfSmoother = ArMotionSmoother(tauMs = HudRenderPolicy.AR_SMOOTH_TAU_MS)
    private val driveArRailCenterSmoother = ArMotionSmoother(tauMs = HudRenderPolicy.AR_SLIDE_TAU_MS)

    /**
     * v4.3: 안경 전방 카메라 차선 정렬 추정 — [HudActivity] 가 [GlassesLaneCameraTracker] 로 갱신한다.
     * null 이거나 신뢰도가 0.40 미만이면 기존 폰 보정/기본 사다리꼴 레일로 안전 폴백한다.
     */
    @Volatile
    var cameraLaneFit: LaneFitResult? = null
        set(value) {
            field = value
            postInvalidate()
        }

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
            displayBearingDeg = com.rokid.hud.shared.guide.HeadingUpPolicy.smoothBearingDegDt(
                displayBearingDeg.toDouble(), state.bearing.toDouble(), drawDtMs
            ).toFloat()
        }
        canvas.drawRect(0f, 0f, w, h, bgPaint)
        // v6.3 지시 2: 도착 완료 화면 리디자인 — 체크→도착했습니다→목적지명→요약 줄→친환경 한 줄(전용 화면, 겹침 0)
        if (state.instruction.isNotBlank() && isArrivedScreen()) {
            drawArrivalScreen(canvas, w, h)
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
        // v5.4: 순정 내비 알림 연동 모드 — 하단 3분할 자리에 연동 전용 HUD 를 그린다.
        val mirror = mode == MapLayoutMode.BOTTOM_TRIPLE && HudRenderPolicy.mirrorHudActive(state.mirrorMode)
        when (mode) {
            MapLayoutMode.FULL_SCREEN -> drawFullScreenLayout(canvas, w, h)
            MapLayoutMode.SMALL_CORNER -> drawSmallCornerLayout(canvas, w, h)
            MapLayoutMode.SUMMARY -> drawSummaryLayout(canvas, w, h)
            MapLayoutMode.MINI_BOTTOM -> drawMiniBottomLayout(canvas, w, h)
            MapLayoutMode.MINI_SPLIT -> drawMiniSplitLayout(canvas, w, h)
            // v3.0: 하단 3분할 AR HUD — 상단 2/3 는 완전히 비우고 하단 1/3 만 3열로
            // v5.4: 순정 내비 연동 모드면 연동 전용 HUD(상단 배터리·단속 칩, 가운데 60% 비움/보조 차선, 하단 3분할)
            MapLayoutMode.BOTTOM_TRIPLE -> if (mirror) drawMirrorLayout(canvas, w, h) else drawTripleLayout(canvas, w, h)
        }
        // v3.9: 도보 3분할 중앙 3D AR 화살표 — 도보 안내 중·스위치 ON·실내 아님일 때 정중앙에 원근감 있게
        // (v5.4: 연동 모드면 isWalkArShown() 이 false 를 돌려줘 그리지 않는다)
        if (mode == MapLayoutMode.BOTTOM_TRIPLE) drawWalkArOverlay(canvas, w, h)
        // v4.0: 차량 중앙 AR 안내 — 차량 주행 중·스위치 ON·실내 아님일 때 직진 셰브론/차선변경 유도 화살표
        if (mode == MapLayoutMode.BOTTOM_TRIPLE) drawDriveArOverlay(canvas, w, h)
        // v4.0: 스무스 AR 60fps 루프 — 도보·차량 AR 이 보이는 동안 매 프레임 다시 그린다
        // v4.2: AR 애니메이션 OFF 면 루프를 돌리지 않고 정적으로 고정 표시한다
        if (mode == MapLayoutMode.BOTTOM_TRIPLE && state.arAnimationEnabled &&
            !mirror && (isWalkArShown() || isDriveArShown())) {
            // v6.0 2단계: 적응형 AR 프레임 — 상태 변화가 없으면 15fps, 방금 바뀌었으면 60fps
            val sinceChange = android.os.SystemClock.elapsedRealtime() - lastStateChangeAtMs
            val delay = com.rokid.hud.shared.guide.HudAdaptivePolicy.arFrameDelayMs(sinceChange, true)
            if (delay <= 16L) postInvalidateOnAnimation() else postInvalidateDelayed(delay)
        }
        if (!mirror) {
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
        }
        // v2.24: 도착·중지로 안내가 끝났을 때 잠깐 "경로 안내를 종료했습니다"
        drawGuidanceEndedNotice(canvas, w, h)
        // v5.6: 도착 후 자동 종료 5초 카운트다운 배너 (취소 가능)
        drawAutoExitBanner(canvas, w, h)
        // v6.3 지시 9: 내릴 역 직전 — 느린 테두리 깜박임 + `내리세요` 배너
        drawAlightOverlay(canvas, w, h)
        state.closingMessage?.let { drawClosingMessage(canvas, w, h, it) }
        drawVoiceOverlay(canvas, w, h)
        drawTouchMenu(canvas, w, h)
        if (shifted) canvas.restore()
    }

    /**
     * v5.6: **도착 후 자동 종료 5초 카운트다운 배너** — `#00FF66` 테두리 카드에
     * `도착했습니다 — 5초 후 자동 종료 (취소 가능)` 를 그린다. 폰이 보낸 [HudState.autoExitText] 가 있을 때만.
     */
    private fun drawAutoExitBanner(canvas: Canvas, w: Float, h: Float) {
        val msg = state.autoExitText.trim()
        if (msg.isEmpty()) return
        val r = HudRenderPolicy.autoExitBannerRect(w, h)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.BLACK; alpha = 230 }
        canvas.drawRoundRect(r[0], r[1], r[2], r[3], 8f, 8f, fill)
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.8f; color = hudBrightGreen
        }
        canvas.drawRoundRect(r[0], r[1], r[2], r[3], 8f, 8f, border)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 5f; color = hudBrightGreen
        }
        canvas.drawCircle(cx, cy, r, stroke)
        val check = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 6f; color = hudBrightGreen
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val path = android.graphics.Path().apply {
            moveTo(cx - r * 0.44f, cy + r * 0.02f)
            lineTo(cx - r * 0.12f, cy + r * 0.34f)
            lineTo(cx + r * 0.50f, cy - r * 0.30f)
        }
        canvas.drawPath(path, check)

        val rows = HudRenderPolicy.arrivalTextRects(w, h)
        fun row(rect: FloatArray, text: String, size: Float, bold: Boolean, color: Int) {
            if (text.isBlank()) return
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        if (!state.mirrorMode) drawTopRightBattery(canvas, w)
    }

    // ── v6.3 지시 9: 내릴 역 직전 — 느린 테두리 깜번임 + `내리세요` 배너 ──
    private fun drawAlightOverlay(canvas: Canvas, w: Float, h: Float) {
        val text = state.alightAlert.trim()
        if (text.isEmpty()) return
        val blink = com.rokid.hud.shared.guide.SubwayHudPolicy.blinkOn(System.currentTimeMillis(), true)
        if (blink) {
            val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 4f; color = hudBrightGreen
            }
            val br = HudRenderPolicy.alightBorderRect(w, h)
            canvas.drawRect(br[0], br[1], br[2], br[3], border)
        }
        val r = HudRenderPolicy.alightBannerRect(w, h)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.BLACK; alpha = 235 }
        canvas.drawRoundRect(r[0], r[1], r[2], r[3], 6f, 6f, fill)
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.8f; color = hudBrightGreen
        }
        canvas.drawRoundRect(r[0], r[1], r[2], r[3], 6f, 6f, border)
        val size = 22f * com.rokid.hud.shared.guide.SubwayHudPolicy.textScale(state.subwayTextBig)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val box = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
            val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudBrightGreen
            style = Paint.Style.STROKE
            strokeWidth = 2f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = Path()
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
        if (isWalking()) com.rokid.hud.shared.guide.CenterManeuverPolicy.inferFromInstruction(
            HudRenderPolicy.walkingManeuver(state.maneuver, state.nextManeuver), activeInstruction()
        )
        else com.rokid.hud.shared.guide.ElasticDisplayPolicy.gatedCenterManeuverForDisplay(
            com.rokid.hud.shared.guide.CenterManeuverPolicy.inferFromInstruction(
                state.effectiveManeuver(), state.instruction
            ),
            state.distToNextStep, (state.speed * 3.6f).toDouble()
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
        return com.rokid.hud.shared.guide.CenterManeuverPolicy.alignWithMapDirection(geomAligned, mapExitDelta)
    }

    /** 도보 화면의 안내 문장 — 다음 회전 문장이 있으면 그것을 쓴다. */
    private fun activeInstruction(): String =
        if (isWalking()) HudRenderPolicy.walkingInstruction(state.instruction, state.nextInstruction) else state.instruction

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
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudBrightGreen; style = Paint.Style.STROKE; strokeWidth = 2f
        }
        canvas.drawRoundRect(rect, 9f, 9f, bgPaint)
        canvas.drawRoundRect(rect, 9f, 9f, border)
        drawManeuverArrow(canvas, rect.centerX(), rect.centerY(), rect.width() * 0.68f, activeManeuver())

        val distText = formatDistance(effectiveStepDistance())
        if (distText.isNotBlank()) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 15f
        }
        val titleY = top + 14f
        // v2.15: 실행·대기(안전운전) 화면 상단 제목을 사용자 닉네임 브랜드로 표시한다.
        canvas.drawText(BRAND_TITLE, left, titleY, titlePaint)

        val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudDimGreen; typeface = Typeface.MONOSPACE; textSize = 12f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText(
            if (state.btConnected) "탭: 음성 목적지" else "폰 연결 대기",
            left + w, titleY, hintPaint
        )

        // 2줄: 큰 현재 속도 + 제한속도
        val speedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 40f
        }
        val speedBaseline = titleY + 40f
        canvas.drawText(speedText, left, speedBaseline, speedPaint)
        val speedWidth = speedPaint.measureText(speedText)

        val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudGreen; typeface = Typeface.MONOSPACE; textSize = 18f
        }
        canvas.drawText(unit, left + speedWidth + 8f, speedBaseline - 6f, unitPaint)

        // v2.28: 제한속도는 **동그라미(도로 표지판) 안 숫자**로, 현재 속도 옆에 나란히.
        if (state.speedLimitKmh > 0) {
            val limitVal = if (state.useImperial) (state.speedLimitKmh / 1.60934).roundToInt() else state.speedLimitKmh
            val radius = 21f
            val cx = left + w - radius - 2f
            val cy = speedBaseline - 12f
            val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (over) hudBrightGreen else hudGreen
                style = Paint.Style.STROKE
                strokeWidth = if (over) HudRenderPolicy.SPEED_SIGN_STROKE_BOLD else HudRenderPolicy.SPEED_SIGN_STROKE
            }
            canvas.drawCircle(cx, cy, radius - HudRenderPolicy.SPEED_SIGN_STROKE / 2f, ring)
            val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (over) hudBrightGreen else hudGreen
                typeface = Typeface.create(Typeface.MONOSPACE, if (over) Typeface.BOLD else Typeface.NORMAL)
                textSize = 20f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("$limitVal", cx, cy - (numPaint.descent() + numPaint.ascent()) / 2f, numPaint)
            if (over) postInvalidateDelayed(HudRenderPolicy.SPEED_BLINK_PERIOD_MS)
        }

        // 3줄: 전방 과속카메라 (또는 GPS 대기 안내)
        val camPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        } else if (state.cameraDistM in 1..CAMERA_ALERT_RANGE_M) {
            val what = if (state.cameraIsMobile) "이동식 단속카메라" else "과속카메라"
            val camText = if (state.cameraLimitKmh > 0) {
                "! ${state.cameraDistM}m 전방 $what · 제한 ${state.cameraLimitKmh}"
            } else "! ${state.cameraDistM}m 전방 $what"
            canvas.drawText(truncateText(camText, camPaint, w), left, noteY, camPaint)
        } else if (!hasFix) {
            val waitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = hudDimGreen; typeface = Typeface.MONOSPACE; textSize = 13f
            }
            canvas.drawText("GPS 신호 대기 중", left, noteY, waitPaint)
        }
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
        val speedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
            val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (over && bright) hudBrightGreen else hudGreen
                style = Paint.Style.STROKE
                strokeWidth = if (over && bright) HudRenderPolicy.SPEED_SIGN_STROKE_BOLD
                    else HudRenderPolicy.SPEED_SIGN_STROKE
            }
            canvas.drawCircle(center[0], center[1], radius, ring)
            val limitVal = if (state.speedLimitKmh > 0) {
                if (state.useImperial) (state.speedLimitKmh / 1.60934).roundToInt() else state.speedLimitKmh
            } else null
            val limitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 2f; color = hudBrightGreen
        }
        canvas.drawRect(panelLeft, panelTop, panelRight, panelBottom, border)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 19f
        }
        val bigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 22f
            textAlign = Paint.Align.CENTER
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudGreen; typeface = Typeface.MONOSPACE; textSize = 15f; textAlign = Paint.Align.CENTER
        }
        val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
                val modePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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

    /** v4.0: 도보 중앙 AR 표시 조건 — 그릴지 확인하고, 꺼질 때 평활기를 초기화한다. */
    private fun isWalkArShown(): Boolean {
        // v5.4: 순정 내비 알림 연동 HUD 에서는 자체 중앙 AR 을 그리지 않는다(가운데 60% 비움/보조 차선).
        if (state.mirrorMode) return false
        return HudRenderPolicy.walkArVisible(
            walking = isWalkingHud(),
            switchOn = state.walkArArrow,
            indoorParking = state.indoorParking,
            active = state.walkArActive,
            arrived = isArrivedScreen()
        )
    }

    /**
     * v4.0: 차량 중앙 AR 표시 조건 — 차량 안내 중 · 스위치 ON · 주차장/건물 내 아님 · 도착 아님.
     * v4.3: '필요할 때만 차량 AR 켜기' ON 이면 회전·차선변경·IC/JC 진입 때만 표시한다.
     */
    private fun isDriveArShown(): Boolean {
        if (state.mirrorMode) return false
        return HudRenderPolicy.driveArVisible(
            driving = isDriving(),
            switchOn = state.driveArArrow,
            indoorParking = state.indoorParking,
            active = state.driveArActive,
            arrived = isArrivedScreen(),
            turnOnly = state.arTurnOnlyEnabled,
            turnOnlyNeeded = isDriveArTurnOnlyNeeded()
        )
    }

    /** v4.3: '필요할 때만 차량 AR 켜기' — 지금 차량 AR 이 필요한 순간인가(회전 250m·차선변경·IC/JC 진입). */
    private fun isDriveArTurnOnlyNeeded(): Boolean {
        // v6.0 A2-07: 음성 "직진으로 정정" 같은 AR 방향 보정이 있으면 '필요할 때만' 모드에서도 즉시 표시한다
        if (state.arDirectionOverride.isNotBlank()) return true
        return HudRenderPolicy.driveArTurnOnlyNeeded(
            mode = state.driveArMode,
            maneuver = state.maneuver,
            distToTurnM = effectiveStepDistance(),
            instruction = state.instruction,
            highwayEntry = state.highwayEntry
        )
    }

    /** v4.3: 차량 AR 평활기 모두 초기화(AR 이 숨겨질 때). */
    private fun resetDriveArSmoothers() {
        driveArYawSmoother.reset()
        driveArSlideSmoother.reset()
        driveArRailTopSmoother.reset()
        driveArRailTopHalfSmoother.reset()
        driveArRailBottomHalfSmoother.reset()
        driveArRailCenterSmoother.reset()
    }

    /**
     * v4.2: AR 보간값 — 애니메이션 ON 이면 [ArMotionSmoother] 로 스르륵 따라가고,
     * OFF 면 지연 없이 목표값으로 즉시 스냅(고정 표시)한다.
     */
    private fun smoothAr(smoother: ArMotionSmoother, target: Float, now: Long, angular: Boolean = false): Float {
        if (state.arAnimationEnabled) return smoother.update(target, now, angular = angular)
        smoother.snapTo(if (target.isFinite()) target else 0f, now)
        return smoother.value
    }

    /** v4.0: 원근감 있는 셰브론 패스 — tip 의 x 를 bendX 만큼 옮겨 회전 시 휘어지는 느낌을 준다. */
    private fun arChevronPath(halfW: Float, y: Float, depth: Float, bendX: Float): Path {
        val tipY = y - depth * 1.6f
        return Path().apply {
            moveTo(-halfW, y)
            quadTo((-halfW + bendX) / 2f, (y + tipY) / 2f + depth * 0.12f, bendX, tipY)
            quadTo((halfW + bendX) / 2f, (y + tipY) / 2f + depth * 0.12f, halfW, y)
        }
    }

    /**
     * v4.0: 도보 중앙 스무스 AR — 원근 5중 셰브론이 앞으로 흐르는 펄스로 계속 올라오고,
     * 회전각은 [ArMotionSmoother] 로 스르륵 따라가며 회전 시 셰브론이 그 방향으로 휘어진다.
     * v4.1: 영역을 발앞 보도 높이(y 275~405, 640 기준)로 낮췄다.
     * v4.2: 얇은 선 5중 셰브론 → **두꺼운 입체(이중 테두리 띠) 셰브론** — 가까운 발앞은 크고
     *       두껍고 선명하게, 먼 곳은 작고 얇고 은은하게(2.0초 주기 흐름).
     *       목적지까지 80m 이내면 5중 셰브론 끝 원근 지점에 **원형 타겟 링 + 핀 아이콘**을 띄운다.
     * 정면(±15°)이면 더 밝고 굵게 정면 전진을 강조한다.
     */
    private fun drawWalkArOverlay(canvas: Canvas, w: Float, h: Float) {
        if (!HudRenderPolicy.walkArVisible(
                walking = isWalkingHud(),
                switchOn = state.walkArArrow,
                indoorParking = state.indoorParking,
                active = state.walkArActive,
                arrived = isArrivedScreen()
            )
        ) {
            walkArYawSmoother.reset()
            return
        }
        val now = android.os.SystemClock.uptimeMillis()
        val baseRect = HudRenderPolicy.walkArRect(w, h)
        val baseRh = baseRect[3] - baseRect[1]
        val showPin = HudRenderPolicy.walkArShowDestPin(state.remainingDestDistM)
        // v4.2: 핀 표시 시 상단 핀 영역을 비우고 그 아래에 셰브론을 그린다(겹침 0)
        val r = HudRenderPolicy.walkArChevronRect(w, h, showPin)
        val cx = (r[0] + r[2]) / 2f
        val cy = (r[1] + r[3]) / 2f
        val rw = r[2] - r[0]
        val rh = r[3] - r[1]
        val targetYaw = HudRenderPolicy.walkArYawDeg(state.walkArRelativeBearing)
        val yaw = smoothAr(walkArYawSmoother, targetYaw, now, angular = true)
        val straight = HudRenderPolicy.walkArStraight(state.walkArRelativeBearing)
        // v4.2: AR 애니메이션 OFF 면 펄스 위상을 고정해 셰브론이 흐르지 않고 정적으로 표시된다
        val phase = HudRenderPolicy.arPulsePhase(now, HudRenderPolicy.AR_WALK_PULSE_PERIOD_MS, state.arAnimationEnabled)
        val bend = ArMotionSmoother.bendAmount(yaw, HudRenderPolicy.WALK_AR_MAX_YAW_DEG)

        // v4.2: 목적지 근접(남은 거리 80m 이내) — 5중 셰브론 끝 원근 지점에 원형 타겟 링 + 핀
        if (showPin) drawWalkDestPin(canvas, w, h)

        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(yaw * 0.65f)
        val levels = HudRenderPolicy.AR_CHEVRON_COUNT
        for (i in 0 until levels) {
            // t=0 아래(가까움, 크고 두껍다) → t=1 위(멀음, 작고 얇다) — 앞으로 흐르는 펄스
            val t = ArMotionSmoother.chevronFlowT(phase, i, levels)
            val flowAlpha = ArMotionSmoother.chevronAlpha(phase, i, levels)
            // v4.3: 사인 Ease-In-Out 페이드 — 맨 앞/맨 뒤에서 작아지며 자연스럽게 나타나고 사라진다
            val sizeFade = HudRenderPolicy.chevronSizeFade(flowAlpha)
            val y = HudRenderPolicy.arChevronY(rh, t)
            val halfW = HudRenderPolicy.arChevronHalfWidth(rw, t)
            val depth = HudRenderPolicy.walkArDepth(rh, t) * sizeFade
            val thickness = HudRenderPolicy.walkArBandThickness(baseRh, t) * sizeFade
            val alpha = ((if (straight) 1f else 0.86f) * (0.22f + 0.78f * flowAlpha) *
                HudRenderPolicy.walkArPerspectiveAlpha(t)).coerceIn(0f, 1f)
            val brightness = if (straight) 1f else 0.86f
            drawWalkChevronBand(canvas, halfW, y, depth, halfW * 0.52f * bend, thickness, alpha, brightness)
        }
        canvas.restore()
    }

    /**
     * v4.2: 도보 입체 셰브론 한 개 — 두꺼운 띠(반투명 채움) + 밝은 위·아래 이중 테두리 선 +
     * 아래로 살짝 내려 그린 흐린 바닥 그림자로 입체감을 낸다(안경 단색 #00FF66).
     */
    private fun drawWalkChevronBand(
        canvas: Canvas,
        halfW: Float,
        y: Float,
        depth: Float,
        bendX: Float,
        thickness: Float,
        alpha: Float,
        brightness: Float
    ) {
        val a = alpha.coerceIn(0f, 1f)
        if (a <= 0.01f) return
        val b = brightness.coerceIn(0f, 1f)
        val half = thickness * 0.5f
        val pathCenter = arChevronPath(halfW, y, depth, bendX)
        val pathTop = arChevronPath(halfW, y - half, depth, bendX)
        val pathBottom = arChevronPath(halfW, y + half, depth, bendX)

        // 1) 바닥 그림자 — 띠를 아래로 살짝 내려 흐린 짙은 초록으로(입체감)
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = thickness * 0.9f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = Color.argb((85 * a).toInt(), 0x00, 0x88, 0x44)
        }
        canvas.save()
        canvas.translate(0f, thickness * 0.45f + depth * 0.12f)
        canvas.drawPath(pathCenter, shadow)
        canvas.restore()

        // 2) 띠 채움 — 두꺼운 반투명 띠(가까울수록 진하고 선명)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = thickness
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = Color.argb((150 * a).toInt(), 0x00, 0xFF, 0x66)
        }
        canvas.drawPath(pathCenter, fill)

        // 3) 이중 테두리 — 위 테두리(밝고 굵게) + 아래 테두리(조금 얇게)
        val edgeTop = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1.3f, thickness * 0.24f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = Color.argb((255 * a * b).toInt(), 0x00, 0xFF, 0x66)
        }
        canvas.drawPath(pathTop, edgeTop)
        val edgeBottom = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1.1f, thickness * 0.16f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = Color.argb((190 * a * b).toInt(), 0x00, 0xFF, 0x66)
        }
        canvas.drawPath(pathBottom, edgeBottom)
    }

    /**
     * v4.2: 목적지 근접 표시 — 5중 셰브론 끝 원근 지점에 원형 타겟 링(바닥에 누운 납작한 타원)과
     * 그 위로 꼬리가 아래를 향하는 핀 아이콘을 그린다.
     */
    private fun drawWalkDestPin(canvas: Canvas, w: Float, h: Float) {
        val c = HudRenderPolicy.walkArTargetCenter(w, h)
        val cx = c[0]
        val cy = c[1]
        val ringR = HudRenderPolicy.walkArTargetRingRadius(w, h)
        val pinR = HudRenderPolicy.walkArPinHeadRadius(w, h)
        val rx = ringR
        val ry = ringR * 0.55f

        // 원형 타겟 링 — 바깥 링 + 안쪽 링 + 중심 점
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f
            color = arGreen
        }
        canvas.drawOval(RectF(cx - rx, cy - ry, cx + rx, cy + ry), ringPaint)
        val innerRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.4f
            color = Color.argb(190, 0x00, 0xFF, 0x66)
        }
        canvas.drawOval(RectF(cx - rx * 0.55f, cy - ry * 0.55f, cx + rx * 0.55f, cy + ry * 0.55f), innerRing)
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = arGreen }
        canvas.drawCircle(cx, cy, max(1.8f, ringR * 0.14f), dot)

        // 핀 아이콘 — 머리 원 + 꼬리 삼각형(꼬리 끝이 링 위쪽을 가리킨다) + 가운데 검은 구멍
        val tipY = cy - ry
        val headCy = tipY - pinR * 1.65f
        val pinFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = arGreen }
        canvas.drawCircle(cx, headCy, pinR, pinFill)
        val tail = Path().apply {
            moveTo(cx - pinR * 0.82f, headCy + pinR * 0.48f)
            lineTo(cx, tipY)
            lineTo(cx + pinR * 0.82f, headCy + pinR * 0.48f)
            close()
        }
        canvas.drawPath(tail, pinFill)
        val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.BLACK }
        canvas.drawCircle(cx, headCy, pinR * 0.42f, hole)
    }

    /**
     * v4.0: 차량 중앙 AR 안내 — 직진 유지면 앞으로 흐르는 얇은 #00FF66 원근 3중 셰브론,
     * 차선 변경·회전 진입이면 목표 차로(좌/우) 쪽으로 스르륵 미끄러지며 기울어지는 얇은 윤곽선 유도 화살표.
     * v4.1: 실제 주행 노면/차선 높이(y 285~415, 640 기준)로 낮추고, 셰브론을 5중으로 늘리고,
     *       교차로 직진(`straight`)·좌회전(`turn_left`)·우회전(`turn_right`) 모드와
     *       교차로 통과 후 카메라 차선폭·중심 보정([HudState.laneWidthScale]/[HudState.laneCenterOffset])을 반영한다.
     * v4.2: 노면 영역 양쪽 경계에 **차선폭 사다리꼴 주행 레일(╱   ╲)** 을 그린다 —
     *       직진 유지면 레일 안에 흐르는 5중 셰브론, 교차로 좌·우회전이면 레일 위에
     *       **가로 연속 셰브론(`<<<<<`/`>>>>>`)** 5개가 작은 것에서 큰 것으로 원근감 있게 스르륵 흐르고
     *       레일 안에는 회전 아이콘+남은 거리를 띄운다. 차선변경(`lane_left`/`lane_right`)은
     *       기존 슬라이드·기울기 유도 화살표를 그대로 유지한다.
     */
    private fun drawDriveArOverlay(canvas: Canvas, w: Float, h: Float) {
        if (!HudRenderPolicy.driveArVisible(
                driving = isDriving(),
                switchOn = state.driveArArrow,
                indoorParking = state.indoorParking,
                active = state.driveArActive,
                arrived = isArrivedScreen(),
                turnOnly = state.arTurnOnlyEnabled,
                turnOnlyNeeded = isDriveArTurnOnlyNeeded()
            )
        ) {
            resetDriveArSmoothers()
            return
        }
        val now = android.os.SystemClock.uptimeMillis()
        val r = HudRenderPolicy.driveArRect(w, h)
        val rw = r[2] - r[0]
        val rh = r[3] - r[1]
        // v5.2 (#14): 중앙 AR 화살표 방향을 교차로 안내 방향(3분할 중앙 아이콘과 같은 기준)에 맞춘다.
        // v5.8 (5): 교차로 임박 거리(60m) 전에는 지도상 직진 구간이므로 직진 화살표를 유지한다.
        // v5.8 (6): 안경 원터치+음성 방향 수정값(arDirectionOverride)이 있으면 즉시 그 방향으로 그린다.
        val mode = HudRenderPolicy.driveArModeAlignedToManeuver(
            HudRenderPolicy.normalizeDriveArMode(state.driveArMode, state.driveArLaneDir),
            state.effectiveManeuver(),
            effectiveStepDistance(),
            state.arDirectionOverride,
            // v5.9 (1): 속도별 탄력 화살표 전환 — 지금 주행 속도(km/h)를 넘긴다.
            state.speed * 3.6f
        )
        if (mode == HudRenderPolicy.DriveArMode.OFF) {
            resetDriveArSmoothers()
            return
        }
        // v4.1: 교차로 통과 후 카메라 차선폭·중심 보정 (카메라 OFF·권한 없음이면 1.0/0.0)
        val laneWidthScale = HudRenderPolicy.sanitizeLaneWidthScale(state.laneWidthScale)
        val laneCenterOffset = HudRenderPolicy.sanitizeLaneCenterOffset(state.laneCenterOffset)
        val centerShiftX = HudRenderPolicy.driveArCenterShiftX(rw, laneCenterOffset)
        val baseCx = (r[0] + r[2]) / 2f
        val cx = baseCx + centerShiftX
        val cy = (r[1] + r[3]) / 2f
        val rwScaled = rw * laneWidthScale
        // v4.2: AR 애니메이션 OFF 면 펄스 위상을 고정해 정적으로 표시된다
        val phase = HudRenderPolicy.arPulsePhase(now, HudRenderPolicy.AR_DRIVE_PULSE_PERIOD_MS, state.arAnimationEnabled)
        // v5.8 (8): AR 차선 가이드(사다리꼴 주행 레일·카메라 레일 정렬)를 삭제했다 — 화살표만 그린다.
        if (HudRenderPolicy.driveArIsLaneChange(mode)) {
            // 차선 변경(slight/keep/merge·laneChangeDir) — 목표 차로 쪽으로 미끄러지며 기울어지는 얇은 윤곽선 유도 화살표
            val targetSlide = HudRenderPolicy.driveArSlideFrac(mode) * rw
            val slide = smoothAr(driveArSlideSmoother, targetSlide, now)
            val relBias = state.driveArRelativeBearing.coerceIn(-25f, 25f) * 0.25f
            val targetTilt = HudRenderPolicy.driveArTiltDeg(mode) + relBias
            val tilt = smoothAr(driveArYawSmoother, targetTilt, now, angular = true)
            val breathe = 0.88f + 0.12f * sin(phase * 2f * PI.toFloat())
            val slidePulse = slide + sin(phase * 2f * PI.toFloat()) * rw * 0.02f
            drawDriveLaneChangeArrow(canvas, cx + slidePulse, cy, rwScaled, rh, tilt, 0.85f * breathe)
        } else {
            smoothAr(driveArSlideSmoother, 0f, now)
            val isTurn = HudRenderPolicy.driveArIsTurn(mode)
            val targetYaw = if (isTurn) HudRenderPolicy.driveArTurnYawDeg(mode, state.driveArRelativeBearing) else 0f
            val yaw = smoothAr(driveArYawSmoother, targetYaw, now, angular = true)
            if (isTurn) {
                // v4.2/v4.3: 교차로 좌·우회전 — 가로 연속 셰브론(<<<<< / >>>>>) + 회전 아이콘·남은 거리
                drawDriveTurnChevrons(canvas, w, h, cx, rwScaled, rh, mode, yaw, phase)
                drawDriveTurnInfo(canvas, w, h, cx, mode)
            } else {
                // v4.2/v4.3: 직진 유지 — 흐르는 5중 셰브론 (3.0초 Ease-In-Out)
                canvas.save()
                canvas.translate(cx, cy)
                val levels = HudRenderPolicy.AR_CHEVRON_COUNT
                for (i in 0 until levels) {
                    val t = ArMotionSmoother.chevronFlowT(phase, i, levels)
                    val flowAlpha = ArMotionSmoother.chevronAlpha(phase, i, levels)
                    // v4.3: 사인 Ease-In-Out 페이드 — 맨 앞/맨 뒤에서 작아지며 자연스럽게 나타나고 사라진다
                    val sizeFade = HudRenderPolicy.chevronSizeFade(flowAlpha)
                    val y = r[1] + rh * (0.80f - t * 0.56f) - cy
                    val halfW = HudRenderPolicy.driveArHalfWidth(rwScaled, t, laneWidthScale)
                    val depth = rh * (0.14f - t * 0.045f) * sizeFade
                    val strokeW = (2.4f - t * 0.6f) * sizeFade
                    val alpha = (0.20f + 0.80f * flowAlpha).coerceIn(0f, 1f)
                    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = strokeW
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                        color = Color.argb((255 * alpha).toInt(), 0, 0xFF, 0x66)
                    }
                    canvas.drawPath(arChevronPath(halfW, y, depth, 0f), stroke)
                }
                canvas.restore()
            }
        }
    }

    /**
     * v4.2: 교차로 좌·우회전 가로 연속 셰브론(`<<<<<` / `>>>>>`) — 흐름 t(0=가까운 쪽 큰 것 →
     * 1=먼 쪽 작은 것)로 5개가 나란히 스르륵 흘러 회전 방향을 가리킨다.
     * 회전각 평활값(yaw)으로 가로 줄을 살짝 기울여 회전 느낌을 부드럽게 준다.
     */
    private fun drawDriveTurnChevrons(
        canvas: Canvas,
        w: Float,
        h: Float,
        cx: Float,
        rwScaled: Float,
        rh: Float,
        mode: HudRenderPolicy.DriveArMode,
        yaw: Float,
        phase: Float
    ) {
        val dir = if (mode == HudRenderPolicy.DriveArMode.TURN_LEFT) -1f else 1f
        val rowCy = HudRenderPolicy.driveTurnRowCenterY(w, h)
        val levels = HudRenderPolicy.DRIVE_TURN_CHEVRON_COUNT
        canvas.save()
        canvas.translate(cx, rowCy)
        canvas.rotate(yaw * 0.12f)
        for (i in 0 until levels) {
            val t = ArMotionSmoother.chevronFlowT(phase, i, levels)
            val flowAlpha = ArMotionSmoother.chevronAlpha(phase, i, levels)
            // v4.3: 사인 Ease-In-Out 페이드 — 가로 셰브론도 맨 앞/맨 뒤에서 작아지며 자연스럽게 나타나고 사라진다
            val sizeFade = HudRenderPolicy.chevronSizeFade(flowAlpha)
            val x = HudRenderPolicy.driveTurnChevronX(0f, rwScaled, mode, t)
            val scale = HudRenderPolicy.driveTurnChevronScale(t)
            val halfH = HudRenderPolicy.driveTurnChevronHalfHeight(rh, scale * sizeFade)
            val halfW = HudRenderPolicy.driveTurnChevronHalfWidth(rwScaled, scale * sizeFade)
            val alpha = (0.18f + 0.82f * flowAlpha).coerceIn(0f, 1f)
            val chevron = Path().apply {
                moveTo(x - dir * halfW, -halfH)
                lineTo(x + dir * halfW, 0f)
                lineTo(x - dir * halfW, halfH)
            }
            val band = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 6.2f * scale * sizeFade
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = Color.argb((90 * alpha).toInt(), 0x00, 0xFF, 0x66)
            }
            val core = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2.6f * scale * sizeFade
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = Color.argb((255 * alpha).toInt(), 0x00, 0xFF, 0x66)
            }
            canvas.drawPath(chevron, band)
            canvas.drawPath(chevron, core)
        }
        canvas.restore()
    }

    /** v4.2: 레일 안 회전 아이콘 + 남은 거리 — `↰ 80m` / `↱ 120m` (거리 미상이면 아이콘만) */
    private fun drawDriveTurnInfo(
        canvas: Canvas,
        w: Float,
        h: Float,
        cx: Float,
        mode: HudRenderPolicy.DriveArMode
    ) {
        val infoY = HudRenderPolicy.driveTurnInfoCenterY(w, h)
        val maneuver = if (mode == HudRenderPolicy.DriveArMode.TURN_LEFT) "left" else "right"
        val dist = effectiveStepDistance()
        val distText = if (dist >= 0.0) formatDistance(dist).replace(" ", "") else ""
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = arGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 20f
            textAlign = Paint.Align.LEFT
        }
        val iconSize = 22f
        val gap = 7f
        val textW = if (distText.isBlank()) 0f else textPaint.measureText(distText)
        val groupW = iconSize + if (textW > 0f) gap + textW else 0f
        val startX = cx - groupW / 2f
        drawManeuverArrow(canvas, startX + iconSize / 2f, infoY, iconSize, maneuver, arGreen)
        if (textW > 0f) {
            canvas.drawText(
                distText,
                startX + iconSize + gap,
                infoY - (textPaint.descent() + textPaint.ascent()) / 2f,
                textPaint
            )
        }
    }

    /**
     * v4.0: 차선변경 유도 화살표 — 목표 차로 쪽으로 기울어진(rotate) 얇은 윤곽선 화살표.
     * 운전 시야를 가리지 않도록 채우지 않고 테두리만 그리며 흐르는 점선 중심선을 함께 둔다.
     */
    private fun drawDriveLaneChangeArrow(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        rw: Float,
        rh: Float,
        tiltDeg: Float,
        alphaBase: Float
    ) {
        val a = alphaBase.coerceIn(0f, 1f)
        val pivotY = cy + rh * 0.30f
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = Color.argb((255 * a).toInt(), 0, 0xFF, 0x66)
        }
        val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.2f
            strokeCap = Paint.Cap.ROUND
            color = Color.argb((150 * a).toInt(), 0, 0xFF, 0x66)
            pathEffect = DashPathEffect(floatArrayOf(7f, 7f), 0f)
        }
        val shaftHalf = rw * 0.085f
        val shaftBottom = rh * 0.40f
        val neckY = -rh * 0.22f
        val tipY = -rh * 0.46f
        val headHalf = rw * 0.20f
        val arrow = Path().apply {
            moveTo(0f, tipY)
            lineTo(headHalf, neckY)
            lineTo(shaftHalf, neckY)
            lineTo(shaftHalf, shaftBottom)
            lineTo(-shaftHalf, shaftBottom)
            lineTo(-shaftHalf, neckY)
            lineTo(-headHalf, neckY)
            close()
        }
        val centerLine = Path().apply {
            moveTo(0f, shaftBottom - rh * 0.04f)
            lineTo(0f, neckY)
        }
        canvas.save()
        canvas.translate(cx, pivotY)
        canvas.rotate(tiltDeg)
        canvas.translate(0f, -rh * 0.30f)
        canvas.drawPath(arrow, outline)
        canvas.drawPath(centerLine, inner)
        canvas.restore()
    }

    /** v3.9: 3분할 HUD 에서 음성 제보를 듣는 동안 상단 가운데에 띄우는 작은 배너(시야를 가리지 않음). */
    private fun drawTripleVoiceReportBanner(canvas: Canvas, w: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 16f
            textAlign = Paint.Align.CENTER
        }
        val text = HudRenderPolicy.VOICE_FIELD_REPORT_TITLE
        val bw = minOf(w - 24f, p.measureText(text) + 28f)
        val rect = RectF((w - bw) / 2f, 20f, (w + bw) / 2f, 52f)
        canvas.drawRoundRect(rect, 6f, 6f, bgPaint)
        canvas.drawRoundRect(rect, 6f, 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 16f
            textAlign = Paint.Align.LEFT
        }
        val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE; textSize = 10f; color = hudDimGreen; textAlign = Paint.Align.CENTER
        }
        val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val msgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = if (triple) 15f else 18f
            textAlign = Paint.Align.CENTER
            color = hudBrightGreen
        }
        val boxH = if (triple) 26f else 30f
        val rect: RectF
        if (triple) {
            val m = HudRenderPolicy.tripleManeuverRect(w, h)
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
                val checkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = hudGreen; typeface = Typeface.MONOSPACE; textSize = 22f
                }
                val arrivedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
                val extra = listOfNotNull(
                    state.landmark.takeIf { it.isNotBlank() }?.let { "$it 앞" },
                    state.transitStopInfo.takeIf { it.isNotBlank() },
                    if (state.sectionRemainingM >= 0) "구간단속 ${formatDistance(state.sectionRemainingM.toDouble())}" +
                        (if (state.sectionAvgKmh > 0f) " 평균${state.sectionAvgKmh.roundToInt()}" else "")
                    else if (state.cameraDistM in 1..CAMERA_ALERT_RANGE_M)
                        (if (state.cameraIsMobile) "이동식 카메라 " else "카메라 ") + "${state.cameraDistM}m" else null
                ).joinToString(" · ")
                if (extra.isNotBlank()) {
                    val extraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 20f
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
            val chainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudBrightGreen; typeface = Typeface.MONOSPACE; textSize = 15f
        }
        val detailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudGreen; typeface = Typeface.MONOSPACE; textSize = 13f
        }
        val distPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
            fracX * TILE_SIZE + sin(Math.toRadians(displayBearingDeg.toDouble())) * aheadWorld
        } else fracX * TILE_SIZE
        val gpxY = if (aheadPx > 0f) {
            fracY * TILE_SIZE - cos(Math.toRadians(displayBearingDeg.toDouble())) * aheadWorld
        } else fracY * TILE_SIZE

        // Rotate map so heading points up
        canvas.save()
        canvas.rotate(-displayBearingDeg, cx, cy)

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
        val b = Math.toRadians(displayBearingDeg.toDouble())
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
        val bearingRad = Math.toRadians(displayBearingDeg.toDouble())
        val cosB = cos(bearingRad).toFloat()
        val sinB = sin(bearingRad).toFloat()
        val occupied = ArrayList<RectF>(MAX_LANDMARK_LABELS + 1)
        // 내 위치 화살표 자리를 먼저 차지해 라벨이 화살표를 덮지 않게 한다.
        occupied.add(RectF(cx - 20f, cy + aheadPx - 22f, cx + 20f, cy + aheadPx + 20f))
        val halfText = landmarkTextPaint.textSize * 0.5f
        for (lm in items.take(MAX_LANDMARK_LABELS)) {
            if (lm.name.isBlank()) continue
            val fracX = (lm.lng + 180.0) / 360.0 * n
            val latRad = Math.toRadians(lm.lat)
            val fracY = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / Math.PI) / 2.0 * n
            val dx = ((fracX * TILE_SIZE - gpxX) * scale).toFloat()
            val dy = ((fracY * TILE_SIZE - gpxY) * scale).toFloat()
            val sx = cx + dx * cosB + dy * sinB
            val sy = cy - dx * sinB + dy * cosB
            if (sx < left + 6f || sx > left + w - 6f || sy < top + 6f || sy > top + h - 6f) continue

            val labelW = landmarkTextPaint.measureText(lm.name)
            // 이름은 기본으로 오른쪽에, 지도 오른쪽 끝을 넘으면 왼쪽에 붙인다.
            val onLeftSide = sx + 7f + labelW > left + w - 3f
            val textLeft = if (onLeftSide) sx - 7f else sx + 7f
            val labelRect = if (onLeftSide) {
                RectF(textLeft - labelW, sy - halfText - 2f, sx + 4f, sy + halfText + 2f)
            } else {
                RectF(sx - 4f, sy - halfText - 2f, textLeft + labelW, sy + halfText + 2f)
            }
            if (labelRect.left < left + 2f || labelRect.right > left + w - 2f) continue
            if (labelRect.top < top + 2f || labelRect.bottom > top + h - 2f) continue
            if (occupied.any { RectF.intersects(it, labelRect) }) continue
            occupied.add(labelRect)

            landmarkMarkerPath.reset()
            landmarkMarkerPath.moveTo(sx, sy - 4f)
            landmarkMarkerPath.lineTo(sx + 4f, sy)
            landmarkMarkerPath.lineTo(sx, sy + 4f)
            landmarkMarkerPath.lineTo(sx - 4f, sy)
            landmarkMarkerPath.close()
            canvas.drawPath(landmarkMarkerPath, landmarkMarkerPaint)

            landmarkTextPaint.textAlign = if (onLeftSide) Paint.Align.RIGHT else Paint.Align.LEFT
            canvas.drawText(lm.name, textLeft, sy + landmarkTextPaint.textSize * 0.36f, landmarkTextPaint)
        }
    }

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
                cameraDistM = if (driving) state.cameraDistM else -1,
                cameraLimitKmh = if (driving) state.cameraLimitKmh else -1,
                cameraIsMobile = driving && state.cameraIsMobile,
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
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 16f
            textAlign = Paint.Align.LEFT
        }
        val label = truncateText(warning.text, p, rect[2] - rect[0] - 14f)
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val bearingRad = Math.toRadians(displayBearingDeg.toDouble())
        val cosB = cos(bearingRad).toFloat()
        val sinB = sin(bearingRad).toFloat()
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
                canvas.drawRect(rect, Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
                    canvas.drawBitmap(bmp, null, tileDestRect, tilePaint)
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
            val path = Path()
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
        val solid = Path()
        val walk = Path()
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
        val travel = if (displayBearingDeg.isFinite() && displayBearingDeg != 0f) {
            displayBearingDeg.toDouble()
        } else {
            HudRenderPolicy.routeTangentHeadingDeg(
                state.waypoints, state.latitude, state.longitude
            ) ?: displayBearingDeg.toDouble()
        }
        val turnKnown = state.turnLat != 0.0 || state.turnLng != 0.0
        val exit = if (turnKnown) {
            HudRenderPolicy.turnExitHeadingDeg(state.waypoints, state.turnLat, state.turnLng)
        } else null
        return HudRenderPolicy.playerArrowAngleDeg(
            mapBearingDeg = displayBearingDeg.toDouble(),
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
        val arrowPath = Path().apply {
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
        canvas.rotate(-displayBearingDeg, cx, cy)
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
            val arrivedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 24f
                textAlign = Paint.Align.CENTER
            }
            val checkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = hudGreen; typeface = Typeface.MONOSPACE; textSize = 28f
                textAlign = Paint.Align.CENTER
            }
            val cx = left + maxWidth / 2
            canvas.drawText("\u2713", cx, top + 24f, checkPaint)
            canvas.drawText("목적지에 도착했습니다!", cx, top + 52f, arrivedPaint)
            // v0.69 (8): 도착지 상세 명칭(건물명·관공서명·주차장명 + 행정동)
            if (state.destDetail.isNotBlank()) {
                val detailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
            val statusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
            val stopPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 14f
            }
            canvas.drawText(truncateText(stopLine, stopPaint, maxWidth), left, y, stopPaint)
            y += 16f
        }
        // v2.25: 경고 한 줄(어린이보호구역·단속카메라·구간단속·과속) — 전체화면은 하단 밴드가 담당한다.
        if (showWarningLine) {
            val warnText = warningBanner()?.text
            if (!warnText.isNullOrBlank()) {
                val camPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = hudBrightGreen; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = 14f
                }
                canvas.drawText(truncateText(warnText, camPaint, maxWidth), left, y, camPaint)
                y += 16f
            }
        }
        if (hasLandmark) {
            // 회전 지점 대표 상점/건물 — 작은 원 표시 + 이름
            val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hudBrightGreen; style = Paint.Style.FILL }
            canvas.drawCircle(left + 4f, y - 5f, 3f, dot)
            val lmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 12f
        }
        val box = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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

    /** v3.8: 지금 화면이 도보 구간인가 — travelMode 가 walking 이거나 구간 아이콘(icM)이 도보일 때. */
    private fun isWalkingHud(): Boolean =
        isWalking() || HudRenderPolicy.tripleMapWalking(state.travelMode, state.iconMode)

    // v2.25: 카메라·구간단속 문구는 [HudRenderPolicy.warningBanner] 한 곳에서 만든다(하단 경고 밴드).

    /** 대중교통 안내 아래에 표시할 출발·도착 시각 + 실시간 도착 정보 한 줄. */
    private fun transitStatusLine(includeStopInfo: Boolean = false, extra: String = ""): String {
        val parts = mutableListOf<String>()
        // v5.3: 대중교통 승차 안내(`🚏 시청앞 정류장 · 72번 버스 탑승`)가 있으면 맨 앞에
        if (state.transitBoardText.isNotBlank()) parts.add(state.transitBoardText)
        if (includeStopInfo && state.transitStopInfo.isNotBlank()) parts.add(state.transitStopInfo)
        if (includeStopInfo && state.cameraDistM in 1..CAMERA_ALERT_RANGE_M) parts.add("카메라 ${state.cameraDistM}m")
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

        val stepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudDimGreen; typeface = Typeface.MONOSPACE; textSize = 14f
        }
        val distPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
            if (!state.mirrorMode) drawTopRightBattery(canvas, w)
            return
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        when {
            key == "arrive" -> canvas.drawCircle(cx, cy, size * 0.26f, arrowHeadPaint)
            key == "uturn" -> drawUturnArrow(canvas, cx, cy, size)
            key == "roundabout" -> drawRoundaboutArrow(canvas, cx, cy, size)
            curvedKind == com.rokid.hud.shared.guide.CurvedTurnArrowPolicy.Kind.STRAIGHT ->
                drawStraightArrow(canvas, cx, cy, size, 0f)
            else -> drawCurvedTurnArrow(canvas, cx, cy, size, curvedKind)
        }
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
        // 상단 2/3(y < h*2/3)는 아무것도 그리지 않는다 — 바탕 검정 그대로.
        // v6.7 (7): 고속도로 주행 중에는 예외로 우측 상단에 전방 IC/JC 이정표(최대 3줄)를 그린다.
        drawTripleHighwaySignboard(canvas, w, h)
        // v0.71 (SIGN-01): 교차로 임박 시 상단 간판형 도로 방면 이정표지판 박스
        drawTripleSignBoard(canvas, w, h)
        drawTripleLeftZone(canvas, w, h)
        drawTripleCenterZone(canvas, w, h)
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
        val r = HudRenderPolicy.tripleSignBoardRect(w, h, board.slots.size)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.BLACK; alpha = 236 }
        canvas.drawRoundRect(r[0] - 3f, r[1] - 3f, r[2] + 3f, r[3] + 3f, 6f, 6f, bg)
        val scale = (w / 480f).coerceIn(0.8f, 1.25f)
        for (i in board.slots.indices) {
            val slot = board.slots[i]
            val mine = i == board.activeIndex
            val sr = HudRenderPolicy.tripleSignBoardSlotRect(r, i, board.slots.size)
            val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
                val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (mine) hudBrightGreen else withAlpha(hudGreen, 0.62f)
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = HudRenderPolicy.SIGNBOARD_TITLE_TEXT_SIZE * scale * (if (mine) 1f else 0.82f)
                textAlign = Paint.Align.CENTER
            }
            val titleY = sr[1] + (sr[3] - sr[1]) * 0.62f
            if (slot.title.isNotBlank()) {
                canvas.drawText(truncateText(slot.title, tp, slotW - 8f), cx, titleY, tp)
            }
            val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 11f
            textAlign = Paint.Align.CENTER
        }
        val tw = p.measureText(text)
        val bw = tw + 16f
        val bh = 18f
        val cx = w / 2f
        val top = HudRenderPolicy.tripleBandTop(h) - bh - 6f
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.2f; color = hudBrightGreen
        }
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.BLACK; alpha = 230 }
        canvas.drawRoundRect(cx - bw / 2f, top, cx + bw / 2f, top + bh, 5f, 5f, bg)
        canvas.drawRoundRect(cx - bw / 2f, top, cx + bw / 2f, top + bh, 5f, 5f, edge)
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

    // ── v5.4: 순정 내비 알림 연동(mirror) HUD ─────────────────────────────────
    //  네이버지도·티맵·카카오내비·카카오맵의 진행 중 알림을 폰이 해석해 보낸 상태를
    //  `#00FF66` 단색으로 그린다. 상단 2/3 는 직진 중이면 **완전 비움**(시야 확보 100%).

    /** 연동 HUD 전체 — 상단 배터리·단속/공사 칩 · 가운데 60%(분기 박스 / v5.4 보조 차선) · 하단 3분할. */
    private fun drawMirrorLayout(canvas: Canvas, w: Float, h: Float) {
        drawMirrorTopArea(canvas, w, h)
        drawMirrorJunctionBoxIfNeeded(canvas, w, h)
        drawMirrorLaneHintIfNeeded(canvas, w, h)
        drawMirrorLeftZone(canvas, w, h)
        drawMirrorCenterZone(canvas, w, h)
        drawMirrorRightZone(canvas, w, h)
    }

    /** 상단 우측 `84%` + 배터리 글리프 · 상단 중앙 단속/공사 칩 + 출처 보조 라벨. */
    private fun drawMirrorTopArea(canvas: Canvas, w: Float, h: Float) {
        // 1) 상단 우측 배터리 — `84%` + 배터리 글리프
        val br = HudRenderPolicy.mirrorBatteryRect(w, h)
        val pct = state.batteryLevel
        val batText = if (pct in 0..100) "$pct%" else "--%"
        val baselineY = br[1] + 19f
        val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 16f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText(batText, br[2] - 16f, baselineY, bp)
        drawBatteryGlyph(canvas, br[2] - 11.2f, baselineY, hudBrightGreen, pct)

        // 2) 상단 중앙 칩 — 순정 알림 1순위 → 경찰청 단속 DB·로컬 DB 보완
        val chipText = state.mirrorChipText.trim()
        if (chipText.isEmpty()) return
        val r = HudRenderPolicy.mirrorChipRect(w, h)
        val kind = state.mirrorChipKind.trim()
        val isConstruction = HudRenderPolicy.mirrorChipShowsConstructionIcon(kind)
        val isCamera = HudRenderPolicy.mirrorChipShowsCameraIcon(kind)
        val iconW = when {
            isConstruction -> 24f
            isCamera -> 20f
            else -> 16f
        }
        val gap = 6f
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 15f
            textAlign = Paint.Align.LEFT
        }
        val fitted = truncateText(chipText, tp, (r[2] - r[0]) - 16f - iconW - gap)
        val tw = tp.measureText(fitted)
        val totalW = iconW + gap + tw
        val cy = (r[1] + r[3]) / 2f
        val startX = (r[0] + r[2]) / 2f - totalW / 2f
        canvas.drawRoundRect(r[0], r[1], r[2], r[3], 5f, 5f, roadBadgePaint)
        when {
            isConstruction -> drawConstructionIcon(canvas, startX, cy, iconW, 18f)
            isCamera -> drawMirrorCameraIcon(canvas, startX, cy, iconW, 16f)
            else -> drawMirrorWarnIcon(canvas, startX, cy, iconW, 16f)
        }
        canvas.drawText(fitted, startX + iconW + gap, cy - (tp.descent() + tp.ascent()) / 2f, tp)
        // 칩 아래 출처 보조 라벨 (`순정 내비 알림 1순위` / `경찰청 단속 DB 보완` …)
        val sub = HudRenderPolicy.mirrorChipSourceLabel(kind)
        if (sub.isNotEmpty()) {
            val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = hudGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
                textSize = 10.5f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(truncateText(sub, sp, w - 20f), w / 2f, r[3] + 14f, sp)
        }
    }

    /** 단속 카메라 벡터 아이콘 — 몸통 + 렌즈 + 상단 돌출부. */
    private fun drawMirrorCameraIcon(canvas: Canvas, left: Float, cy: Float, iw: Float, ih: Float) {
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.6f; strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND; color = hudBrightGreen
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = hudBrightGreen }
        val top = cy - ih / 2f
        val bottom = cy + ih / 2f
        canvas.drawRoundRect(left + 1f, top + ih * 0.20f, left + iw - 1f, bottom, 2.5f, 2.5f, stroke)
        canvas.drawRoundRect(
            left + iw * 0.30f, top, left + iw * 0.64f, top + ih * 0.32f, 1.5f, 1.5f, fill
        )
        canvas.drawCircle(left + iw / 2f, top + ih * 0.60f, ih * 0.21f, fill)
    }

    /** 경고 삼각형 아이콘 — 어린이보호구역·구간단속·주의. */
    private fun drawMirrorWarnIcon(canvas: Canvas, left: Float, cy: Float, iw: Float, ih: Float) {
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.6f; strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND; color = hudBrightGreen
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = hudBrightGreen }
        val top = cy - ih / 2f
        val bottom = cy + ih / 2f
        val cx = left + iw / 2f
        val path = Path().apply {
            moveTo(cx, top)
            lineTo(left + iw, bottom)
            lineTo(left, bottom)
            close()
        }
        canvas.drawPath(path, stroke)
        canvas.drawLine(cx, top + ih * 0.38f, cx, top + ih * 0.68f, stroke)
        canvas.drawCircle(cx, top + ih * 0.84f, 1.1f, fill)
    }

    /**
     * 가운데 60% — **직진 중에는 완전히 비운다**. 회전 300m 이내 + 보조 차선 힌트가 있을 때만
     * 카카오 보조 차선 4칸(`↑ ↑ ↱ ↱` + `우회전 3·4차선 (보조 참고)`)을 띄운다.
     */
    private fun drawMirrorLaneHintIfNeeded(canvas: Canvas, w: Float, h: Float) {
        // v5.6: 상세 분기 박스가 떠 있으면 v5.4 보조 차선 힌트는 겹치지 않게 그리지 않는다.
        if (HudRenderPolicy.mirrorJunctionBoxVisible(state.mirrorMode, state.mirrorBoxKind, state.mirrorBoxDistM)) return
        val maneuver = com.rokid.hud.shared.guide.ElasticDisplayPolicy.gatedManeuverForDisplay(
            state.stateManeuver.ifBlank { state.maneuver }, state.distToNextStep, (state.speed * 3.6f).toDouble()
        )
        val distM = if (state.distToNextStep < 0) -1 else state.distToNextStep.toInt()
        if (!HudRenderPolicy.mirrorCenterLaneVisible(state.mirrorMode, maneuver, distM, state.mirrorLaneHint)) return
        val r = HudRenderPolicy.mirrorLaneHintRect(w, h)
        val cx = (r[0] + r[2]) / 2f
        val hint = state.mirrorLaneHint.trim()
        val fromKakao = hint.contains("보조 참고")
        // 1) 제목 — `카카오 보조 차선` / `차선 보조 힌트`
        val title = if (fromKakao) "카카오 보조 차선" else "차선 보조 힌트"
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 14f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(truncateText(title, tp, r[2] - r[0]), cx, r[1] + 16f, tp)

        // 2) 4칸 — 활성 칸(회전 방향)은 밝은 테두리·채움·밑줄, 나머지는 흐린 직진
        val cells = HudRenderPolicy.mirrorLaneCells(maneuver, state.mirrorLaneCodes, hint)
        val activeSet = setOf("L", "R", "U")
        val cellStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.6f; color = hudDimGreen
        }
        val activeStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 2.4f; color = hudBrightGreen
        }
        val activeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL; color = hudGreen; alpha = 34
        }
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = hudBrightGreen }
        for (i in 0 until HudRenderPolicy.MIRROR_LANE_CELLS) {
            val cr = HudRenderPolicy.mirrorLaneCellRect(w, h, i)
            val code = cells.getOrElse(i) { "S" }
            val active = code in activeSet
            if (active) canvas.drawRoundRect(cr[0], cr[1], cr[2], cr[3], 8f, 8f, activeFill)
            canvas.drawRoundRect(cr[0], cr[1], cr[2], cr[3], 8f, 8f, if (active) activeStroke else cellStroke)
            val ccx = (cr[0] + cr[2]) / 2f
            val ccy = (cr[1] + cr[3]) / 2f - 6f
            canvas.save()
            canvas.translate(ccx, ccy)
            canvas.scale(2.9f, 2.9f)
            drawTripleLaneShapeUnit(
                canvas, 0f, 0f, code,
                if (active) hudBrightGreen else hudDimGreen,
                if (active) 1.6f else 1.2f, 1f
            )
            canvas.restore()
            if (active) {
                canvas.drawRoundRect(cr[0] + 14f, cr[3] - 13f, cr[2] - 14f, cr[3] - 8f, 2f, 2f, barPaint)
            }
        }

        // 3) 라벨 — `우회전 3·4차선 (보조 참고)` / `우회전 → 우측 차선`
        val cellBottom = HudRenderPolicy.mirrorLaneCellRect(w, h, 0)[3]
        val labelY = (cellBottom + r[3]) / 2f + 6f
        val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 16f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(truncateText(hint, lp, r[2] - r[0] - 8f), cx, labelY, lp)
    }

    /**
     * v5.6: 가운데 작은 **상세 분기 박스** — 교차로(좌·우회전·유턴 300m 이내) /
     * 고속도로·IC/JC·요금소(1km 이내). `#00FF66` 단색 테두리 카드 안에 모식도·제목·거리·
     * 보조 차선 4칸·차선 안내를 그린다. 조건 밖이면 아무것도 그리지 않는다(가운데 60% 완전 비움).
     */
    private fun drawMirrorJunctionBoxIfNeeded(canvas: Canvas, w: Float, h: Float) {
        val kind = state.mirrorBoxKind.trim().lowercase()
        val distM = state.mirrorBoxDistM
        if (!HudRenderPolicy.mirrorJunctionBoxVisible(state.mirrorMode, kind, distM)) return
        val title = state.mirrorBoxTitle.trim()
        if (title.isEmpty()) return
        val r = HudRenderPolicy.mirrorJunctionBoxRect(w, h)
        // 1) 카드 바탕(검정)·#00FF66 테두리
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.BLACK; alpha = 228 }
        canvas.drawRoundRect(r[0], r[1], r[2], r[3], 10f, 10f, fill)
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.8f; color = hudBrightGreen
        }
        canvas.drawRoundRect(r[0], r[1], r[2], r[3], 10f, 10f, border)
        val divider = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1f; color = hudDimGreen
        }
        canvas.drawLine(r[0] + 14f, r[1] + 55f, r[2] - 14f, r[1] + 55f, divider)

        // 2) 제목 (`만수사거리` / `경인고속도로 진입` / `서인천IC 진출`) + 거리 배지 (`300m` / `600m`)
        val tr = HudRenderPolicy.mirrorBoxTitleRect(w, h)
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 17f
            textAlign = Paint.Align.LEFT
        }
        canvas.drawText(
            truncateText(title, titlePaint, tr[2] - tr[0]), tr[0],
            (tr[1] + tr[3]) / 2f - (titlePaint.descent() + titlePaint.ascent()) / 2f, titlePaint
        )
        val distText = HudRenderPolicy.mirrorDistanceText(distM)
        if (distText.isNotBlank()) {
            val dr = HudRenderPolicy.mirrorBoxDistRect(w, h)
            val dp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = hudBrightGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = 15f
                textAlign = Paint.Align.RIGHT
            }
            canvas.drawText(distText, dr[2], (dr[1] + dr[3]) / 2f - (dp.descent() + dp.ascent()) / 2f, dp)
        }

        // 3) 보조 줄 (`우회전` / `서인천IC · 서울 방면`)
        val subtitle = state.mirrorBoxSubtitle.trim()
        if (subtitle.isNotEmpty()) {
            val sr = HudRenderPolicy.mirrorBoxSubtitleRect(w, h)
            val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = hudGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = 13f
                textAlign = Paint.Align.LEFT
            }
            canvas.drawText(
                truncateText(subtitle, sp, sr[2] - sr[0]), sr[0],
                (sr[1] + sr[3]) / 2f - (sp.descent() + sp.ascent()) / 2f, sp
            )
        }

        // 4) 모식도 — 교차로 꺾임 / 고속도로 본선·진출입로 2.5D
        val diag = HudRenderPolicy.mirrorBoxDiagramRect(w, h)
        val variant = HudRenderPolicy.mirrorJunctionBoxVariant(state.mirrorBoxVariant)
        val dimStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.8f; color = hudDimGreen
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val roadStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 7f; color = hudGreen
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val roadCore = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 3.2f; color = hudBrightGreen
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        if (kind == "highway") {
            drawMirrorBoxHighwayDiagram(canvas, diag, variant, roadStroke, roadCore, dimStroke)
        } else {
            drawMirrorBoxJunctionDiagram(canvas, diag, variant, roadStroke, roadCore, dimStroke)
        }

        // 5) 보조 차선 4칸 (`↑ ↑ ↱ ↱`) — 폰이 보낸 코드가 있을 때만
        val codesRaw = state.mirrorBoxLaneCodes.trim()
        if (codesRaw.isNotEmpty()) {
            val cells = HudRenderPolicy.mirrorBoxLaneCells(codesRaw)
            val activeSet = setOf("L", "R", "U")
            val cellStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 1.3f; color = hudDimGreen
            }
            val activeStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 2f; color = hudBrightGreen
            }
            val activeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL; color = hudGreen; alpha = 34
            }
            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = hudBrightGreen }
            for (i in 0 until HudRenderPolicy.MIRROR_BOX_LANE_CELLS) {
                val cr = HudRenderPolicy.mirrorBoxLaneCellRect(w, h, i)
                val code = cells.getOrElse(i) { "S" }
                val active = code in activeSet
                if (active) canvas.drawRoundRect(cr[0], cr[1], cr[2], cr[3], 5f, 5f, activeFill)
                canvas.drawRoundRect(cr[0], cr[1], cr[2], cr[3], 5f, 5f, if (active) activeStroke else cellStroke)
                val ccx = (cr[0] + cr[2]) / 2f
                val ccy = (cr[1] + cr[3]) / 2f - 4f
                canvas.save()
                canvas.translate(ccx, ccy)
                canvas.scale(1.55f, 1.55f)
                drawTripleLaneShapeUnit(
                    canvas, 0f, 0f, code,
                    if (active) hudBrightGreen else hudDimGreen,
                    if (active) 1.3f else 1.0f, 1f
                )
                canvas.restore()
                if (active) {
                    canvas.drawRoundRect(cr[0] + 7f, cr[3] - 8f, cr[2] - 7f, cr[3] - 4.5f, 1.5f, 1.5f, barPaint)
                }
            }
        }

        // 6) 차선 안내 문구 (`우회전 3·4차선 (보조 참고)` / `우측 차선으로 진출`)
        val laneHint = state.mirrorBoxLaneHint.trim()
        if (laneHint.isNotEmpty()) {
            val lr = HudRenderPolicy.mirrorBoxLaneLabelRect(w, h)
            val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = hudBrightGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = 12.5f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(
                truncateText(laneHint, lp, lr[2] - lr[0]), (lr[0] + lr[2]) / 2f,
                (lr[1] + lr[3]) / 2f - (lp.descent() + lp.ascent()) / 2f, lp
            )
        }
    }

    /** v5.6: 분기 박스 **교차로 꺾임 모식도** — 아래에서 올라와 좌/우/유턴으로 꺾이는 도로. */
    private fun drawMirrorBoxJunctionDiagram(
        canvas: Canvas, rect: FloatArray, variant: String,
        roadStroke: Paint, roadCore: Paint, dimStroke: Paint
    ) {
        val left = rect[0]
        val top = rect[1]
        val right = rect[2]
        val bottom = rect[3]
        val cx = (left + right) / 2f
        val midY = top + (bottom - top) * 0.52f
        // 직진(선택 안 한 길) — 흐린 점선
        val dash = Paint(dimStroke).apply {
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(4f, 4f), 0f)
        }
        canvas.drawLine(cx, midY, cx, top + 8f, dash)
        when (variant) {
            "left", "right" -> {
                val s = if (variant == "left") -1f else 1f
                val bx = cx + s * (right - left) * 0.30f
                val path = Path().apply {
                    moveTo(cx, bottom)
                    lineTo(cx, midY)
                    lineTo(bx, midY)
                    lineTo(bx, top + 10f)
                }
                canvas.drawPath(path, roadStroke)
                canvas.drawPath(path, roadCore)
                drawMirrorBoxArrowHead(canvas, bx, top + 8f, if (variant == "left") -90f else 90f, 9f, roadCore)
                // 꺾이는 자리 표시
                canvas.drawCircle(cx, midY, 3.2f, roadCore)
            }
            "uturn" -> {
                val rx = cx + (right - left) * 0.24f
                val path = Path().apply {
                    moveTo(cx, bottom)
                    lineTo(cx, midY)
                    cubicTo(cx, midY - 26f, rx, midY - 26f, rx, midY)
                    lineTo(rx, midY + 26f)
                }
                canvas.drawPath(path, roadStroke)
                canvas.drawPath(path, roadCore)
                drawMirrorBoxArrowHead(canvas, rx, midY + 30f, 180f, 9f, roadCore)
                canvas.drawCircle(cx, midY, 3.2f, roadCore)
            }
            else -> {
                val path = Path().apply {
                    moveTo(cx, bottom)
                    lineTo(cx, top + 10f)
                }
                canvas.drawPath(path, roadStroke)
                canvas.drawPath(path, roadCore)
                drawMirrorBoxArrowHead(canvas, cx, top + 8f, 0f, 9f, roadCore)
            }
        }
    }

    /** v5.6: 분기 박스 **고속도로 본선/진출입로 2.5D 모식도** — 원근으로 좁아지는 본선 + 옆으로 갈라지는 램프. */
    private fun drawMirrorBoxHighwayDiagram(
        canvas: Canvas, rect: FloatArray, variant: String,
        roadStroke: Paint, roadCore: Paint, dimStroke: Paint
    ) {
        val left = rect[0]
        val top = rect[1]
        val right = rect[2]
        val bottom = rect[3]
        val cx = (left + right) / 2f
        val halfBottom = (right - left) * 0.20f
        val halfTop = (right - left) * 0.09f
        val mainTop = top + 8f
        // 본선 두 가장자리(2.5D 원근) + 가운데 점선
        val edge = Paint(roadCore).apply { strokeWidth = 2.6f }
        canvas.drawLine(cx - halfBottom, bottom, cx - halfTop, mainTop, edge)
        canvas.drawLine(cx + halfBottom, bottom, cx + halfTop, mainTop, edge)
        val center = Paint(roadCore).apply {
            strokeWidth = 1.6f
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(5f, 5f), 0f)
        }
        canvas.drawLine(cx, bottom, cx, mainTop, center)
        val side = if (variant == "left") -1f else 1f
        when (variant) {
            "toll" -> {
                // 요금소 게이트 아치 — 기둥 2개 + 상단 바
                val gy = top + (bottom - top) * 0.42f
                val gw = halfBottom * 0.85f
                canvas.drawLine(cx - gw, gy + 16f, cx - gw, gy, roadCore)
                canvas.drawLine(cx + gw, gy + 16f, cx + gw, gy, roadCore)
                canvas.drawLine(cx - gw, gy, cx + gw, gy, roadCore)
                canvas.drawRoundRect(cx - gw * 0.5f, gy - 12f, cx + gw * 0.5f, gy, 3f, 3f, roadStroke)
            }
            "highway_enter" -> {
                // 오른쪽 아래 진입로가 본선으로 합류
                val path = Path().apply {
                    moveTo(cx + halfBottom + 26f, bottom)
                    cubicTo(cx + halfBottom + 4f, bottom - 18f, cx + halfTop + 7f, mainTop + 34f, cx + halfTop * 0.55f, mainTop + 20f)
                }
                canvas.drawPath(path, roadStroke)
                canvas.drawPath(path, roadCore)
                drawMirrorBoxArrowHead(canvas, cx + halfTop * 0.55f, mainTop + 18f, -100f, 8f, roadCore)
            }
            else -> {
                // IC/JC/분기 — 본선에서 오른쪽(또는 왼쪽) 위로 램프가 갈라져 나간다
                val rampEndX = if (side > 0) right - 6f else left + 6f
                val path = Path().apply {
                    moveTo(cx + side * halfBottom * 0.55f, bottom - 14f)
                    cubicTo(cx + side * halfBottom, bottom - 40f, rampEndX - side * 26f, top + 40f, rampEndX, mainTop + 4f)
                }
                canvas.drawPath(path, roadStroke)
                canvas.drawPath(path, roadCore)
                drawMirrorBoxArrowHead(canvas, rampEndX, mainTop + 2f, if (side > 0) 80f else -80f, 8f, roadCore)
            }
        }
    }

    /** v5.6: 모식도 화살촉 — [dirDeg] 0=위, +90=오른쪽, 180=아래, -90=왼쪽. */
    private fun drawMirrorBoxArrowHead(canvas: Canvas, x: Float, y: Float, dirDeg: Float, size: Float, paint: Paint) {
        canvas.save()
        canvas.rotate(dirDeg, x, y)
        val head = Path().apply {
            moveTo(x, y - size)
            lineTo(x - size * 0.72f, y + size * 0.55f)
            lineTo(x + size * 0.72f, y + size * 0.55f)
            close()
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL; color = paint.color
        }
        canvas.drawPath(head, fill)
        canvas.restore()
    }

    /** 하단 3분할 왼쪽 — 속도·제한속도·`● 순정 연동 ON`(과속 시 점멸 + `! 과속`). */
    private fun drawMirrorLeftZone(canvas: Canvas, w: Float, h: Float) {
        val z = HudRenderPolicy.tripleLeftZone(w, h)
        val over = state.overSpeed && state.speedLimitKmh > 0
        val now = System.currentTimeMillis()
        val bright = HudRenderPolicy.tripleGaugeBright(over, now)
        val accent = if (over && !bright) hudGreen else hudBrightGreen
        val hasFix = state.latitude != 0.0 || state.longitude != 0.0
        val speedKmh = state.speed * 3.6f
        val speedVal = if (state.useImperial) (state.speed * 2.23694f).roundToInt().coerceAtLeast(0)
            else speedKmh.roundToInt().coerceAtLeast(0)

        // 1) 속도 숫자 + 단위
        val sr = HudRenderPolicy.mirrorSpeedRect(w, h)
        val numText = if (hasFix) "$speedVal" else "--"
        val baseline = sr[3] - 4f
        val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            typeface = Typeface.create(
                Typeface.MONOSPACE, if (!over || bright) Typeface.BOLD else Typeface.NORMAL
            )
            textSize = if (numText.length >= 3) 32f else 42f
            textAlign = Paint.Align.LEFT
        }
        canvas.drawText(numText, sr[0], baseline, numPaint)
        val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (over && bright) hudGreen else hudDimGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textSize = 10f
            textAlign = Paint.Align.LEFT
        }
        canvas.drawText(
            if (state.useImperial) "mph" else "km/h",
            sr[0] + numPaint.measureText(numText) + 3f, baseline - 2f, unitPaint
        )

        // 2) 원형 제한속도 표지 — 과속이면 굵은 밝은 테두리·굵은 숫자로 점멸
        val lr = HudRenderPolicy.mirrorLimitRect(w, h)
        val lcx = (lr[0] + lr[2]) / 2f
        val lcy = (lr[1] + lr[3]) / 2f
        val strokeL = if (over && bright) HudRenderPolicy.TRIPLE_LIMIT_STROKE_BOLD else HudRenderPolicy.TRIPLE_LIMIT_STROKE
        val radius = (lr[2] - lr[0]) / 2f - strokeL / 2f
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = strokeL
            color = if (over && bright) hudBrightGreen else hudGreen
        }
        canvas.drawCircle(lcx, lcy, radius, ring)
        val limitVal = if (state.speedLimitKmh > 0) {
            if (state.useImperial) (state.speedLimitKmh / 1.60934f).roundToInt() else state.speedLimitKmh
        } else null
        val limitText = limitVal?.toString() ?: "--"
        val limitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = when {
                limitVal == null -> hudDimGreen
                over && bright -> hudBrightGreen
                else -> hudGreen
            }
            typeface = Typeface.create(
                Typeface.MONOSPACE, if (over && bright) Typeface.BOLD else Typeface.NORMAL
            )
            textSize = if (limitText.length >= 3) 11f else 14f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(
            limitText, lcx, lcy - (limitPaint.descent() + limitPaint.ascent()) / 2f, limitPaint
        )

        // 3) 과속 배지 `! 과속` — 0.5초 주기 점멸
        if (over) {
            val badge = RectF(z[0] + 6f, z[1] + 86f, z[0] + 70f, z[1] + 108f)
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL; color = if (bright) hudBrightGreen else hudGreen
            }
            canvas.drawRoundRect(badge, 5f, 5f, bg)
            val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = 13f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(
                "! 과속", badge.centerX(), badge.centerY() - (bp.descent() + bp.ascent()) / 2f, bp
            )
            postInvalidateDelayed(HudRenderPolicy.SPEED_BLINK_PERIOD_MS)
        }

        // 4) `● 순정 연동 ON`
        val or = HudRenderPolicy.mirrorOnlineRect(w, h)
        val rowCy = (or[1] + or[3]) / 2f
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = hudBrightGreen }
        canvas.drawCircle(or[0] + 5f, rowCy - 3f, 3f, dot)
        val ol = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 10.5f
            textAlign = Paint.Align.LEFT
        }
        canvas.drawText(
            truncateText("순정 연동 ON", ol, or[2] - or[0] - 14f), or[0] + 13f, rowCy, ol
        )
    }

    /** 하단 3분할 가운데 — 회전 화살표·거리·교차로명·출처(대중교통은 노선·정류장·남은 정거장). */
    private fun drawMirrorCenterZone(canvas: Canvas, w: Float, h: Float) {
        val z = HudRenderPolicy.tripleCenterZone(w, h)
        val cx = (z[0] + z[2]) / 2f
        val row = HudRenderPolicy.tripleManeuverRect(w, h)
        val rowCy = (row[1] + row[3]) / 2f
        val roadRect = HudRenderPolicy.tripleRoadRect(w, h)
        val roadText = state.roadName.trim()
        val isTransit = state.travelMode.equals("transit", true)

        if (isTransit) {
            // 대중교통 — 노선·정류장·남은 정거장·하차/환승 한 줄 + 정류장/역 이름
            val transit = state.transitArrivalText.trim().ifEmpty { roadText }
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = hudBrightGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = 15f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(
                truncateText(transit, tp, z[2] - z[0] - 10f),
                cx, rowCy - (tp.descent() + tp.ascent()) / 2f, tp
            )
            if (roadText.isNotBlank() && roadText != transit) {
                val rp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = hudBrightGreen
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    textSize = 18f
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(
                    truncateText(roadText, rp, roadRect[2] - roadRect[0]),
                    cx, roadRect[3] - 5f, rp
                )
            }
        } else {
            // 회전 화살표 + 남은 거리 (예: `↱ 300m`)
            val distM = if (state.distToNextStep < 0) -1 else state.distToNextStep.toInt()
            val distText = HudRenderPolicy.mirrorDistanceText(distM)
            val maneuver = com.rokid.hud.shared.guide.ElasticDisplayPolicy.gatedManeuverForDisplay(
                state.stateManeuver.ifBlank { state.maneuver }, state.distToNextStep, (state.speed * 3.6f).toDouble()
            )
            if (HudRenderPolicy.mirrorTextOnlyFallback(maneuver, distText)) {
                // v6.6: 방향 아이콘을 읽지 못했을 때(네이버 RemoteViews 등) — 직진 화살표로 오인시키지 않고
                //       거리 숫자만 텍스트로 보여 준다(텍스트 폴백).
                val distPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = hudBrightGreen
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    textSize = HudRenderPolicy.TRIPLE_DIST_TEXT_SIZE
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(
                    distText, cx,
                    rowCy - (distPaint.descent() + distPaint.ascent()) / 2f - 9f, distPaint
                )
                val missPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = hudGreen
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
                    textSize = 10.5f
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(HudRenderPolicy.MIRROR_NO_ICON_LABEL, cx, rowCy + 17f, missPaint)
            } else if (maneuver.isNotBlank() || distText.isNotBlank()) {
                val distPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = hudBrightGreen
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    textSize = HudRenderPolicy.TRIPLE_DIST_TEXT_SIZE
                    textAlign = Paint.Align.LEFT
                }
                val iconSize = HudRenderPolicy.TRIPLE_MANEUVER_ICON
                val gap = 8f
                val distW = if (distText.isBlank()) 0f else distPaint.measureText(distText)
                val groupW = iconSize + if (distW > 0f) gap + distW else 0f
                val startX = cx - groupW / 2f
                drawManeuverArrow(canvas, startX + iconSize / 2f, rowCy, iconSize, maneuver)
                if (distW > 0f) {
                    canvas.drawText(
                        distText, startX + iconSize + gap,
                        rowCy - (distPaint.descent() + distPaint.ascent()) / 2f, distPaint
                    )
                }
            }
            if (roadText.isNotBlank()) {
                val rp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = hudBrightGreen
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    textSize = HudRenderPolicy.TRIPLE_ROAD_TEXT_SIZE
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(
                    truncateText(roadText, rp, roadRect[2] - roadRect[0]),
                    cx, roadRect[3] - 5f, rp
                )
            }
        }

        // 출처 라벨 (`네이버내비 알림` / `티맵 알림` / `카카오내비 알림`)
        val src = HudRenderPolicy.mirrorSourceLabel(state.mirrorSource)
        val sr = HudRenderPolicy.mirrorSourceRect(w, h)
        val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textSize = 10.5f
            textAlign = Paint.Align.CENTER
        }
        // v5.6: 미니맵이 오른쪽으로 가면 도착 시각·남은 시간은 가운데 작은 줄로 (`도착 19:12 · 38분`)
        if (HudRenderPolicy.mirrorMiniMapVisible(state.mirrorMode, state.mirrorMiniMap)) {
            val etaLine = HudRenderPolicy.mirrorCenterEtaLine(state.mirrorEtaText, state.mirrorRemainText)
            if (etaLine.isNotEmpty()) {
                val er = HudRenderPolicy.mirrorCenterEtaRect(w, h)
                val ep = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = hudGreen
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    textSize = 12.5f
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(
                    truncateText(etaLine, ep, er[2] - er[0]), cx,
                    (er[1] + er[3]) / 2f - (ep.descent() + ep.ascent()) / 2f, ep
                )
            }
        }
        canvas.drawText(truncateText(src, sp, sr[2] - sr[0]), cx, sr[3] - 2f, sp)
    }

    /**
     * v5.6: 하단 3분할 오른쪽 — 연동 모드 **Heading-Up 미니맵**(기본) 또는 v5.4 도착 시각·남은 시간·나침반.
     */
    private fun drawMirrorRightZone(canvas: Canvas, w: Float, h: Float) {
        if (HudRenderPolicy.mirrorMiniMapVisible(state.mirrorMode, state.mirrorMiniMap)) {
            drawMirrorMiniMap(canvas, w, h)
            return
        }
        val z = HudRenderPolicy.tripleRightZone(w, h)
        val cx = (z[0] + z[2]) / 2f
        val er = HudRenderPolicy.mirrorEtaRect(w, h)
        val eta = state.mirrorEtaText.trim().ifEmpty { "도착 --:--" }
        val ep = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 16f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(
            truncateText(eta, ep, er[2] - er[0]), cx,
            (er[1] + er[3]) / 2f - (ep.descent() + ep.ascent()) / 2f, ep
        )
        val remain = state.mirrorRemainText.trim()
        if (remain.isNotEmpty()) {
            val rr = HudRenderPolicy.mirrorRemainRect(w, h)
            val rp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = hudGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = 10.5f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(
                truncateText(remain, rp, rr[2] - rr[0]), cx,
                (rr[1] + rr[3]) / 2f - (rp.descent() + rp.ascent()) / 2f, rp
            )
        }
        val cc = HudRenderPolicy.mirrorCompassCenter(w, h)
        drawCompass(canvas, cc[0], cc[1], cc[2])
    }

    /**
     * v5.6: 연동 모드 **Heading-Up 미니맵** — v3.0 초미니 지도와 같은 데이터 파이프라인(OSM 도로선 타일·
     * GPS 위치·부드러운 방위)을 그대로 써서 오른쪽 구역에 그린다.
     *   · 진행 방향이 항상 화면 12시(지도·내 위치 화살표를 `-displayBearingDeg` 로 회전)
     *   · 내 위치 마커(헤일로 자차 화살표)는 사각형 한가운데
     *   · 나침반 `N` 은 지도 오른쪽 위 모서리에서 북쪽을 가리킨다
     */
    private fun drawMirrorMiniMap(canvas: Canvas, w: Float, h: Float) {
        val r = HudRenderPolicy.mirrorMiniMapRect(w, h)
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
        val cx = left + mw / 2f
        val cy = top + mh / 2f
        val zoom = HudRenderPolicy.tripleMapZoom(false)
        val scale = HudRenderPolicy.tripleMapScale(false, if (state.v5ExtrasEnabled) state.dynamicZoom else 0f)
        val n = (1 shl zoom).toDouble()
        val fracX = (state.longitude + 180.0) / 360.0 * n
        val latRad = Math.toRadians(state.latitude)
        val fracY = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / Math.PI) / 2.0 * n
        val gpxX = fracX * TILE_SIZE
        val gpxY = fracY * TILE_SIZE

        canvas.save()
        canvas.rotate(-displayBearingDeg, cx, cy)
        drawTiles(canvas, cx, cy, gpxX, gpxY, mw, mh, n, zoom, majorOnly = true, scale = scale)
        canvas.restore()

        // 내 위치 마커 — Heading-Up 이므로 진행 방향(12시) 고정
        drawTripleCarArrow(canvas, cx, cy, HudRenderPolicy.TRIPLE_MAP_CAR_SIZE, 0f)
        // 나침반 N — 지도 오른쪽 위 모서리에서 북쪽을 가리킨다
        val cc = HudRenderPolicy.mirrorMiniMapCompassCenter(w, h)
        drawCompass(canvas, cc[0], cc[1], cc[2])
        canvas.restore()
        // 미니맵 테두리 — 단색 녹색 1.4px
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.4f; color = hudGreen
        }
        canvas.drawRect(left, top, left + mw, top + mh, border)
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
            val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
                val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
            val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accent
                typeface = Typeface.create(
                    Typeface.MONOSPACE, if (!over || bright) Typeface.BOLD else Typeface.NORMAL
                )
                textSize = (if (numText.length >= 3) 21f else 27f) * ls
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(numText, gcx, gcy - 5f * ls - (numPaint.descent() + numPaint.ascent()) / 2f, numPaint)
            val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
            val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = strokeL
                color = if (over && bright) hudBrightGreen else hudGreen
            }
            canvas.drawCircle(lcx, lcy, radius, ring)
            val limitVal = if (state.speedLimitKmh > 0) {
                if (state.useImperial) (state.speedLimitKmh / 1.60934f).roundToInt() else state.speedLimitKmh
            } else null
            val limitText = limitVal?.toString() ?: "--"
            val limitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val etaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        // v0.74 (LEFT-ETA-01): 남은 소요시간(`19분` · `1시간 23분`) — 도착 시각 바로 아래 줄, 자동 축소
        val durText = HudRenderPolicy.tripleDurationText(state.etaMinutes)
        val dr = HudRenderPolicy.tripleEtaDurationRect(w, h)
        val durPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = HudRenderPolicy.TRIPLE_ETA_DURATION_TEXT_SIZE * es
            textAlign = Paint.Align.LEFT
        }
        val durFit = fitTextToWidth(durText, durPaint, (dr[2] - dr[0]).coerceAtLeast(1f), 0.62f)
        val durCy = (dr[1] + dr[3]) / 2f
        canvas.drawText(durFit, dr[0], durCy - (durPaint.descent() + durPaint.ascent()) / 2f, durPaint)
    }

    /** 작은 자동차 아이콘 — 글자(🚗)가 아니라 도형으로 그린다(단색 HUD·글꼴 없음 대비). */
    private fun drawTripleCarIcon(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val roof = Path().apply {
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
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudBrightGreen
            style = Paint.Style.FILL
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        canvas.drawPath(Path().apply {
            moveTo(gx(13.1f), gy(9.2f))
            lineTo(gx(15.2f), gy(10.2f))
            lineTo(gx(16.2f), gy(12.4f))
        }, stroke)
        canvas.drawPath(Path().apply {
            moveTo(gx(12.7f), gy(9.2f))
            lineTo(gx(10.4f), gy(10.4f))
            lineTo(gx(9.2f), gy(12.4f))
        }, stroke)
        // 앞다리·뒷다리 — 무릎을 살짝 굽혀 힘있게 내딛는 자세
        stroke.strokeWidth = 2.3f * u
        canvas.drawPath(Path().apply {
            moveTo(gx(12.4f), gy(13.8f))
            lineTo(gx(14.8f), gy(16.8f))
            lineTo(gx(15.6f), gy(21.0f))
        }, stroke)
        canvas.drawPath(Path().apply {
            moveTo(gx(11.8f), gy(14.2f))
            lineTo(gx(9.4f), gy(16.4f))
            lineTo(gx(7.8f), gy(20.4f))
        }, stroke)
    }

    /** v3.5: 버스 아이콘 — 둥근 차체·앞유리 띠·아래 두 바퀴. */
    private fun drawTripleBusIcon(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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

    /** 가운데 구역 — 차선 화살표 열·회전 아이콘+남은 거리·도로/진입 안내명+배지. */
    private fun drawTripleCenterZone(canvas: Canvas, w: Float, h: Float) {
        val z = HudRenderPolicy.tripleCenterZone(w, h)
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
        val forkKind = HudRenderPolicy.tripleForkKind(
            centerManeuver, state.laneTurns, state.underpass, state.highwayEntry, state.structureKind, state.highwayGuideKind
        )
        if (isDriving() && state.mobileCameraNotice) {
            drawTripleMobileCameraNotice(canvas, w, h)
        } else if (state.v5ExtrasEnabled && HudRenderPolicy.tripleShowsTunnelPortal(state.structureKind, state.underpass)) {
            drawTripleTunnelPortal(canvas, w, h)
        } else if (state.v5ExtrasEnabled && HudRenderPolicy.tripleShowsUnderpassPortal(state.structureKind, state.underpass)) {
            drawTripleUnderpassPortal(canvas, w, h)
        } else if (isDriving() && !state.indoorParking && !eyeMinimal) {
            when (forkKind) {
                com.rokid.hud.shared.guide.LaneForkKind.HIGHWAY_ENTER -> drawTripleHighwayEntryGraphic(canvas, w, h, forkKind)
                com.rokid.hud.shared.guide.LaneForkKind.HIGHWAY_EXIT -> drawTripleHighwayExitGraphic(canvas, w, h, forkKind)
                com.rokid.hud.shared.guide.LaneForkKind.MERGE -> drawTripleMergeGraphic(canvas, w, h, forkKind)
                com.rokid.hud.shared.guide.LaneForkKind.OVERPASS -> drawTripleOverpassGraphic(canvas, w, h, forkKind)
                // v0.69 (4·7): 고가도로 옆길 · 지하차도 옆길(지상 측도) 그림
                com.rokid.hud.shared.guide.LaneForkKind.OVERPASS_SIDE -> drawTripleOverpassSideGraphic(canvas, w, h, forkKind)
                com.rokid.hud.shared.guide.LaneForkKind.UNDERPASS_SIDE -> drawTripleUnderpassSideGraphic(canvas, w, h, forkKind)
                else -> drawTripleLaneArrows(canvas, w, h)
            }
        }

        // v3.5: 대중교통 실시간 도착 한 줄(`72번 · 3분 후 도착`) — 가운데 구역 맨 아래
        // v5.0: 신호등 배지(`[▲ 진행 12s]` / `[■ 정지 25s]` / `[● 황색]`)가 있으면 같은 자리에 그린다
        // v6.7 (5): 톨게이트 500m 안이면 같은 자리에 차종별 예상 통행료 한 줄을 그린다.
        val tollLine = if (isDriving() && !HudRenderPolicy.tripleShowsSignalBadge(state.signalState) &&
            HudRenderPolicy.tripleTransitBannerText(state.transitBoardText, state.transitArrivalText).isBlank()
        ) HudRenderPolicy.tripleTollLine(state.tollName, state.tollFareWon, state.tollFareSource, state.tollDistM) else ""
        if (HudRenderPolicy.tripleShowsSignalBadge(state.signalState)) {
            drawTripleSignalBadge(canvas, w, h)
        } else {
            val transitBanner = HudRenderPolicy.tripleTransitBannerText(state.transitBoardText, state.transitArrivalText)
            if (tollLine.isNotBlank()) drawTripleTollLine(canvas, w, h, tollLine)
            else if (transitBanner.isNotBlank()) drawTripleTransitArrival(canvas, w, h)
            else if (!eyeMinimal) drawTripleViaPoints(canvas, w, h)
        }

        val row = HudRenderPolicy.tripleManeuverRect(w, h)
        val rowCy = (row[1] + row[3]) / 2f
        val idle = state.instruction.isBlank()
        val arrived = !idle && isArrivedScreen()
        // v0.69 (4·7): 고가·지하차도 상황에서는 가운데 화살표를 진하게 그린다(문구·그림과 3종 세트)
        val structureBold = state.underpass.isNotBlank() ||
            state.structureKind == "overpass" || state.structureKind == "overpass_side"

        if (idle) {
            // 안내가 없을 때(안전운전·대기) — 상단 대신 가운데 구역에 짧게 브랜드 표시
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = hudBrightGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = 24f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("Balni 내비", cx, rowCy - 6f, titlePaint)
            val sub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = hudBrightGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = 26f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("\u2713 도착", cx, rowCy - (p.descent() + p.ascent()) / 2f, p)
        } else if (state.indoorParking) {
            // v3.9: 주차장·건물 안 — 방향 전환 대신 조용히 상태만 보여 준다
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = hudBrightGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = 16f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(
                truncateText("주차장/건물 내", p, z[2] - z[0] - 12f),
                cx, rowCy - (p.descent() + p.ascent()) / 2f, p
            )
        } else {
            // 2) 회전 아이콘 + 남은 거리 — 크게·또렷하게
            //    v3.9: 도보는 회전 50m 안에서 거리 대신 `↱ 우회전` 처럼 방향 이름을 크게 보여 준다(시뮬레이션과 동일).
            val dist = formatDistance(effectiveStepDistance()).replace(" ", "")
            val nearTurn = if (isWalkingHud()) {
                HudRenderPolicy.tripleWalkingTurnLabel(activeManeuver(), effectiveStepDistance())
            } else ""
            val rowText = if (nearTurn.isNotBlank()) nearTurn else dist
            val distPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = hudBrightGreen
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = HudRenderPolicy.TRIPLE_DIST_TEXT_SIZE
                textAlign = Paint.Align.LEFT
            }
            // v0.73 (MINIMAP-01): 가운데 칸이 32%(480px 154px)로 좁아져 320px 화면에서도 넘치지 않게 가로 배율을 적용
            val cwScale = HudRenderPolicy.tripleCenterWidthScale(w)
            distPaint.textSize = HudRenderPolicy.TRIPLE_DIST_TEXT_SIZE * cwScale
            val iconSize = HudRenderPolicy.TRIPLE_MANEUVER_ICON * cwScale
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
            // v6.8 (A-07): 연속 회전 주의요망 구간에서는 안내 방향을 더 진하게(굵게) 그린다
            drawManeuverArrow(canvas, startX + iconSize / 2f, rowCy, iconSize, centerManeuver,
                weight = if (state.nextTurnCaution) 1.35f else 1f, bold = structureBold)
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
        // v0.69 (8): 도착 화면에서는 도착지 상세 명칭(건물명·관공서명·주차장명 + 행정동)을 보여 준다
        val arrivedDetail = if (arrived && state.destDetail.isNotBlank()) state.destDetail else ""
        val structureLabel = HudRenderPolicy.tripleStructureLabel(state.structureKind, state.structureName)
        val roadText = if (eyeMinimal) "" else when {
            arrivedDetail.isNotBlank() -> arrivedDetail
            walkingDest.isNotBlank() -> walkingDest
            // v5.3 (#1): 탑승 중 현재 정류장 + 남은 정거장 수(`남동구청 · 3정거장 남음`)
            HudRenderPolicy.tripleTransitStopLabel(state.transitStopInfo, state.travelMode, state.iconMode).isNotBlank() ->
                HudRenderPolicy.tripleTransitStopLabel(state.transitStopInfo, state.travelMode, state.iconMode)
            // v5.3: 고속도로·IC/JC 안내(예: `경인고속도로 진입`)가 있으면 도로명 줄에 먼저 띄운다
            HudRenderPolicy.tripleHighwayGuideLabel(state.highwayGuide).isNotBlank() ->
                HudRenderPolicy.tripleHighwayGuideLabel(state.highwayGuide)
            // v0.69 (4): 고가도로 진입 / 고가도로 옆길 문구
            structureLabel.isNotBlank() -> structureLabel
            else -> HudRenderPolicy.tripleRoadLabel(
                activeInstruction(), state.roadName, state.underpass, state.underpassName, state.highwayEntry,
                state.structureKind, state.structureName, state.locationLabel
            )
        }
        val roadRect = HudRenderPolicy.tripleRoadRect(w, h)
        val transitStopLabelShown = HudRenderPolicy.tripleTransitStopLabel(state.transitStopInfo, state.travelMode, state.iconMode).isNotBlank()
        val roadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val hw = HudRenderPolicy.locationBadgeText(state.locationLabel, state.roadClass, state.roadName, state.highwayGuide)
        if (hw.isNotBlank() && hw != warn?.text) badges.add(hw)
        // v0.70 (휴게소-01): 전방 고속도로 휴게소 이름·남은 거리 배지 (예: ☕ 횡성휴게소 1.2km)
        if (state.restAreaText.isNotBlank()) badges.add(state.restAreaText)
        // v0.69 (8): 출발 단계에서는 출발지 상세 명칭을 배지로 표시한다
        if (state.currentStepIndex == 0 && state.originDetail.isNotBlank()) badges.add("출발 ${state.originDetail}")
        if (warn == null && HudRenderPolicy.isHighwayCaution(state.highwayEntry)) badges.add("진입 주의")
        // v0.71 (EYE-01): 직선 최소 표시 구간에서는 배지 줄도 숨긴다
        if (eyeMinimal) badges.clear()
        if (badges.isNotEmpty()) {
            val badgeRow = HudRenderPolicy.tripleBadgeRect(w, h)
            val measure = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textSize = HudRenderPolicy.TRIPLE_BADGE_TEXT_SIZE
            }
            val rowW = badgeRow[2] - badgeRow[0]
            val fitted = badges.map { truncateText(it, measure, rowW - 2 * HudRenderPolicy.TRIPLE_BADGE_PAD_X) }
            val rects = HudRenderPolicy.tripleBadgeRects(w, h, fitted)
            val blinkOn = (System.currentTimeMillis() / 600L) % 2L == 0L
            for (i in rects.indices) {
                val r = rects[i]
                val isWarnBadge = warn != null && i == 0
                val inverted = isWarnBadge && warn!!.blinking && blinkOn
                val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        if (!arrived && HudRenderPolicy.tripleShowsNextTurn(state.nextTurnManeuver, state.nextTurnDistM)) {
            drawTripleNextTurnPreview(canvas, w, h)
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
        val r = HudRenderPolicy.tripleTransitArrivalRect(w, h)
        val scale = HudRenderPolicy.tripleCenterScale(h)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val r = HudRenderPolicy.tripleTransitArrivalRect(w, h)
        val scale = HudRenderPolicy.tripleCenterScale(h)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val text = HudRenderPolicy.tripleSignalBadge(state.signalState, state.signalRemainSec, state.signalEstimated)
        if (text.isBlank()) return
        val r = HudRenderPolicy.tripleTransitArrivalRect(w, h)
        val scale = HudRenderPolicy.tripleCenterScale(h)
        val cx = (r[0] + r[2]) / 2f
        val cy = (r[1] + r[3]) / 2f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudMapGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = HudRenderPolicy.TRIPLE_SIGNAL_TEXT_SIZE * scale
            textAlign = Paint.Align.CENTER
        }
        // 어두운 바탕 상자 + 밝은 글자 — 지도·다른 줄과 걸치지 않게 이 줄 안에서만 그린다
        val fitted = fitTextToWidth(text, p, r[2] - r[0] - 8f, 0.62f)
        val tw = p.measureText(fitted) + 10f
        val boxH = (r[3] - r[1]) - 2f
        canvas.drawRoundRect(cx - tw / 2f, cy - boxH / 2f, cx + tw / 2f, cy + boxH / 2f, 3f, 3f, roadBadgePaint)
        canvas.drawText(fitted, cx, cy - (p.descent() + p.ascent()) / 2f, p)
    }

    /**
     * v5.0: 아치형 터널 입구 포털 그래픽 — `∩` 아치 외곽 + 내부 원근 선 + 진행 화살표.
     * 글자만이 아니라 한눈에 터널 입구임을 알 수 있게 도형으로 그린다(단색 녹색 #00FF66).
     */
    private fun drawTripleTunnelPortal(canvas: Canvas, w: Float, h: Float) {
        val r = HudRenderPolicy.tripleTunnelPortalRect(w, h)
        val cx = (r[0] + r[2]) / 2f
        val top = r[1] + 2f
        val bottom = r[3] - 1f
        val halfH = (bottom - top) / 2f
        val outerR = minOf(halfH, (r[2] - r[0]) * 0.22f)
        val innerR = outerR * 0.62f
        val archTop = top
        val baseY = bottom
        val bright = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudMapGreen; style = Paint.Style.STROKE; strokeWidth = 2.6f
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val dim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudMapGreen; alpha = 150; style = Paint.Style.STROKE; strokeWidth = 1.5f
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hudMapGreen; style = Paint.Style.FILL }
        // 1) 아치 외곽 `∩` — 왼쪽 기둥 → 반원 아치 → 오른쪽 기둥
        val outer = Path().apply {
            moveTo(cx - outerR, baseY)
            lineTo(cx - outerR, archTop + outerR)
            arcTo(RectF(cx - outerR, archTop, cx + outerR, archTop + 2 * outerR), 180f, 180f, false)
            lineTo(cx + outerR, baseY)
        }
        canvas.drawPath(outer, bright)
        // 2) 내부 아치(원근 안쪽) — 어둡게
        val inner = Path().apply {
            moveTo(cx - innerR, baseY)
            lineTo(cx - innerR, archTop + outerR + (outerR - innerR))
            arcTo(RectF(cx - innerR, archTop + (outerR - innerR), cx + innerR, archTop + outerR + (outerR - innerR) + innerR), 180f, 180f, false)
            lineTo(cx + innerR, baseY)
        }
        canvas.drawPath(inner, dim)
        // 3) 안쪽 원근 선 — 바깥 기둥 밑에서 안쪽 아치 밑으로 모이는 선
        canvas.drawLine(cx - outerR, baseY, cx - innerR, baseY, dim)
        canvas.drawLine(cx + outerR, baseY, cx + innerR, baseY, dim)
        canvas.drawLine(cx - innerR * 0.42f, baseY, cx - innerR * 0.30f, archTop + outerR + (outerR - innerR) + innerR * 0.55f, dim)
        canvas.drawLine(cx + innerR * 0.42f, baseY, cx + innerR * 0.30f, archTop + outerR + (outerR - innerR) + innerR * 0.55f, dim)
        // 4) 안쪽 진행 화살표(▲) — 터널 안으로 미는 느낌
        val ay = baseY - (baseY - (archTop + outerR)) * 0.40f
        val s = innerR * 0.62f
        val arrow = Path().apply {
            moveTo(cx, ay - s * 0.70f)
            lineTo(cx - s * 0.56f, ay + s * 0.42f)
            lineTo(cx, ay + s * 0.10f)
            lineTo(cx + s * 0.56f, ay + s * 0.42f)
            close()
        }
        canvas.drawPath(arrow, fill)
    }

    // ── v6.7: 지하차도 그림 · 이동식 카메라 · 갈림길 전용 도형 · 고속도로 이정표 · 톨게이트 한 줄 ──

    /**
     * v6.7 (4): **지하차도 진입 그림** — 지면선 아래로 내려가는 지하 입구(세로 통로) + 아래 방향 화살표.
     * 터널 아치(∩)와 달리 지면 위·아래를 나눠 지하차도임을 구분한다.
     */
    private fun drawTripleUnderpassPortal(canvas: Canvas, w: Float, h: Float) {
        val r = HudRenderPolicy.tripleTunnelPortalRect(w, h)
        val cx = (r[0] + r[2]) / 2f
        val top = r[1] + 1f
        val bottom = r[3] - 1f
        val midY = top + (bottom - top) * 0.36f
        val boxW = minOf((r[2] - r[0]) * 0.34f, (bottom - top) * 1.5f)
        val bright = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudMapGreen; style = Paint.Style.STROKE; strokeWidth = 2.4f
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val dim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudMapGreen; alpha = 150; style = Paint.Style.STROKE; strokeWidth = 1.5f
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hudMapGreen; style = Paint.Style.FILL }
        // 1) 지면선 (양쪽 지상)
        canvas.drawLine(cx - boxW * 1.55f, midY, cx - boxW, midY, dim)
        canvas.drawLine(cx + boxW, midY, cx + boxW * 1.55f, midY, dim)
        // 2) 지하 입구 — 지면에서 아래로 꺾여 내려가는 U자 통로
        val portal = Path().apply {
            moveTo(cx - boxW, midY)
            lineTo(cx - boxW, bottom)
            moveTo(cx + boxW, midY)
            lineTo(cx + boxW, bottom)
            moveTo(cx - boxW, bottom)
            lineTo(cx + boxW, bottom)
        }
        canvas.drawPath(portal, bright)
        // 3) 안쪽 벽 원근선
        val innerW = boxW * 0.55f
        val innerBottom = bottom - 4f
        canvas.drawLine(cx - boxW, bottom, cx - innerW, innerBottom, dim)
        canvas.drawLine(cx + boxW, bottom, cx + innerW, innerBottom, dim)
        canvas.drawLine(cx - innerW, midY + 4f, cx - innerW, innerBottom, dim)
        canvas.drawLine(cx + innerW, midY + 4f, cx + innerW, innerBottom, dim)
        // 4) v6.8 (A-04 / H-06): 포털 안 화살표를 **위(▲)** 로 통일 — 아래 안내 화살표(▲)와 위아래 반전 해소
        //    (터널 포털 drawTripleTunnelPortal 과 같은 방향)
        for (k in 0..1) {
            val ay = bottom - 3f - k * (bottom - midY) * 0.44f
            val s = boxW * (0.52f - k * 0.12f)
            val arrow = Path().apply {
                moveTo(cx, ay - s * 0.62f)
                lineTo(cx - s * 0.52f, ay + s * 0.16f)
                lineTo(cx, ay - s * 0.10f)
                lineTo(cx + s * 0.52f, ay + s * 0.16f)
                close()
            }
            canvas.drawPath(arrow, fill)
        }
    }

    /** v6.7 (2): 음성 제보한 **이동식 카메라 그림** + `이동식 카메라 제보됨` 한 줄 — 가운데 구역 맨 위. */
    private fun drawTripleMobileCameraNotice(canvas: Canvas, w: Float, h: Float) {
        val r = HudRenderPolicy.tripleTunnelPortalRect(w, h)
        val cx = (r[0] + r[2]) / 2f
        val cy = (r[1] + r[3]) / 2f
        val label = HudRenderPolicy.tripleMobileCameraNoticeText(true)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 2f; strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND; color = hudBrightGreen
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = hudBrightGreen }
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
        val head = Path().apply {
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
        val r = HudRenderPolicy.tripleTunnelPortalRect(w, h)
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
        val ramp = Path().apply {
            moveTo(sx, bottom)
            cubicTo(sx, bottom - (bottom - top) * 0.30f, ex, bottom - (bottom - top) * 0.42f, ex, top + 5f)
        }
        canvas.drawPath(ramp, forkStroke(hudBrightGreen, 4.2f))
        forkArrowHead(canvas, ex, top + 3f, 0f, -1f, 8f, forkFill(hudBrightGreen))
    }

    /** v6.7 (6): **고속도로 출구 그림** — 본선 두 줄에서 램프가 옆으로 갈라져 나가는 도형. */
    private fun drawTripleHighwayExitGraphic(canvas: Canvas, w: Float, h: Float, kind: com.rokid.hud.shared.guide.LaneForkKind) {
        val r = HudRenderPolicy.tripleTunnelPortalRect(w, h)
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
        // v0.70 (화살표-08): 출구 램프를 아래(가까운 곳)에서 위로 갈라져 나가게 그리고 화살촉도 위(▲)로 —
        //   예전에는 위→아래로 그려 화살촉이 진행 반대(▼)를 향했다.
        val edgeX = if (side < 0) mainX1 else mainX2
        val startY = top + (bottom - top) * 0.18f
        val ex = cx + side * (laneGap * 1.8f)
        val ramp = Path().apply {
            moveTo(ex, bottom)
            cubicTo(ex, bottom - (bottom - top) * 0.34f, edgeX + side * laneGap * 0.5f, startY + (bottom - top) * 0.26f, edgeX, startY)
        }
        canvas.drawPath(ramp, forkStroke(hudBrightGreen, 4.2f))
        forkArrowHead(canvas, edgeX, startY, -side * 0.25f, -1f, 8f, forkFill(hudBrightGreen))
    }

    /** v6.7 (6): 합류(merge) 그림 — 두 차로가 위쪽에서 하나로 합쳐지는 Y자. */
    private fun drawTripleMergeGraphic(canvas: Canvas, w: Float, h: Float, kind: com.rokid.hud.shared.guide.LaneForkKind) {
        val r = HudRenderPolicy.tripleTunnelPortalRect(w, h)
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
        val merge = Path().apply {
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
        val r = HudRenderPolicy.tripleTunnelPortalRect(w, h)
        val cx = (r[0] + r[2]) / 2f
        val top = r[1] + 2f
        val bottom = r[3] - 1f
        val deckY = top + (bottom - top) * 0.32f
        val dim = forkStroke(hudMapGreen, 1.8f)
        val bright = forkStroke(hudBrightGreen, 3.2f)
        // 지상 도로
        canvas.drawLine(cx - 16f, bottom, cx - 16f, deckY + 4f, dim)
        canvas.drawLine(cx + 16f, bottom, cx + 16f, deckY + 4f, dim)
        // 고가 상판 + 교각
        canvas.drawRoundRect(cx - 34f, deckY - 4f, cx + 34f, deckY + 3f, 2f, 2f, bright)
        canvas.drawLine(cx - 26f, deckY + 3f, cx - 26f, bottom, dim)
        canvas.drawLine(cx + 26f, deckY + 3f, cx + 26f, bottom, dim)
        // 올라가는 화살표
        canvas.drawLine(cx, bottom, cx, deckY - 8f, bright)
        forkArrowHead(canvas, cx, deckY - 10f, 0f, -1f, 8f, forkFill(hudBrightGreen))
    }

    /**
     * v0.69 (4): **고가도로 옆길 그림** — 고가 상판·교각은 흐리게 반대편에 두고, 지상 옆길(측도)로
     * 진행하는 밝고 굵은 화살표를 강조한다. `고가도로 진입`(drawTripleOverpassGraphic, 위로 올라가는 도형)과
     * 명확히 구분된다.
     */
    private fun drawTripleOverpassSideGraphic(canvas: Canvas, w: Float, h: Float, kind: com.rokid.hud.shared.guide.LaneForkKind) {
        val r = HudRenderPolicy.tripleTunnelPortalRect(w, h)
        val cx = (r[0] + r[2]) / 2f
        val top = r[1] + 2f
        val bottom = r[3] - 1f
        val side = when (state.highwayGuideSide) {
            "left" -> -1
            "right" -> 1
            else -> com.rokid.hud.shared.guide.LaneForkPolicy.sideFor(activeManeuver(), state.highwayEntry, state.underpass).let { if (it == 0) 1 else it }
        }
        val gap = 15f
        val dim = forkStroke(hudMapGreen, 1.8f).apply { alpha = 160 }
        val bright = forkStroke(hudBrightGreen, 4.6f)
        // 1) 반대편 고가 상판 + 교각 (흐리게) — 위로 올라가는 고가도로 진입과 구분
        val ox = cx - side * gap
        val deckY = top + (bottom - top) * 0.30f
        canvas.drawRoundRect(ox - 16f, deckY - 4f, ox + 16f, deckY + 3f, 2f, 2f, dim)
        canvas.drawLine(ox - 10f, deckY + 3f, ox - 10f, bottom, dim)
        canvas.drawLine(ox + 10f, deckY + 3f, ox + 10f, bottom, dim)
        canvas.drawLine(ox, deckY + 3f, ox, bottom, forkStroke(hudMapGreen, 1.1f))
        // 2) 지상 옆길 — 굵은 밝은 화살표
        val gx = cx + side * gap
        canvas.drawLine(gx - side * 8f, bottom, gx - side * 8f, top + 10f, forkStroke(hudMapGreen, 1.2f))
        canvas.drawLine(gx + side * 8f, bottom, gx + side * 8f, top + 10f, forkStroke(hudMapGreen, 1.2f))
        canvas.drawLine(gx, bottom, gx, top + 4f, bright)
        forkArrowHead(canvas, gx, top + 1f, 0f, -1f, 9f, forkFill(hudBrightGreen))
    }

    /**
     * v0.69 (7): **지하차도 옆길(지상 측도) 그림** — 반대편은 지면 아래로 내려가는 지하차도 입구(흐리게),
     * 우리 경로는 지상을 따라가는 밝고 굵은 화살표. `지하차도 진입`(drawTripleUnderpassPortal)과 구분된다.
     */
    private fun drawTripleUnderpassSideGraphic(canvas: Canvas, w: Float, h: Float, kind: com.rokid.hud.shared.guide.LaneForkKind) {
        val r = HudRenderPolicy.tripleTunnelPortalRect(w, h)
        val cx = (r[0] + r[2]) / 2f
        val top = r[1] + 2f
        val bottom = r[3] - 1f
        val side = if (state.underpass == "side_left") -1 else 1
        val gap = 15f
        val midY = top + (bottom - top) * 0.36f
        val dim = forkStroke(hudMapGreen, 1.8f).apply { alpha = 160 }
        val bright = forkStroke(hudBrightGreen, 4.6f)
        // 1) 지면선
        canvas.drawLine(cx - 42f, midY, cx + 42f, midY, forkStroke(hudMapGreen, 1.2f))
        // 2) 반대편 지하차도 입구 (흐리게) — v0.70 (화살표-07): 문구 기준(지하차도가 우측 side=+1 → 입구가 오른쪽)
        val ux = cx + side * gap
        val portal = Path().apply {
            moveTo(ux - 9f, midY); lineTo(ux - 9f, bottom)
            moveTo(ux + 9f, midY); lineTo(ux + 9f, bottom)
            moveTo(ux - 9f, bottom); lineTo(ux + 9f, bottom)
        }
        canvas.drawPath(portal, dim)
        // v0.70 (화살표-12): 진입 포털(▲)과 같은 위 방향으로 통일
        forkArrowHead(canvas, ux, bottom - 6f, 0f, -1f, 5f, forkFill(hudMapGreen))
        // 3) 우리 경로 = 지상 옆길 — 굵은 밝은 화살표
        val gx = cx - side * gap
        canvas.drawLine(gx - side * 8f, bottom, gx - side * 8f, midY, forkStroke(hudMapGreen, 1.2f))
        canvas.drawLine(gx + side * 8f, bottom, gx + side * 8f, midY, forkStroke(hudMapGreen, 1.2f))
        canvas.drawLine(gx, bottom, gx, top + 4f, bright)
        forkArrowHead(canvas, gx, top + 1f, 0f, -1f, 9f, forkFill(hudBrightGreen))
    }

    /**
     * v6.7 (7): **고속도로 이정표** — 우측 상단(배터리·알림 칩 아래, 3분할 띠 위)에
     * 전방 주요 IC/JC 최대 3줄 + 남은 거리를 오른쪽 정렬로 그린다(`JC 공항신도시JC 9.8km`).
     * 폰이 실제 경로 스텝에서만 보내므로 데이터가 없으면 아무것도 그리지 않는다.
     */
    private fun drawTripleHighwaySignboard(canvas: Canvas, w: Float, h: Float) {
        val lines = HudRenderPolicy.highwaySignboardLines(state.highwayAheads)
        if (lines.isEmpty()) return
        val r = HudRenderPolicy.highwaySignboardRect(w, h, lines.size)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL; color = Color.BLACK; alpha = 200
        }
        canvas.drawRoundRect(r[0] - 4f, r[1] - 2f, r[2], r[3] + 1f, 4f, 4f, bg)
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL; color = hudMapGreen; alpha = 170
        }
        canvas.drawRect(r[0] - 4f, r[1] - 2f, r[0] - 2f, r[3] + 1f, edge)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val r = HudRenderPolicy.tripleTransitArrivalRect(w, h)
        val scale = HudRenderPolicy.tripleCenterScale(h)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hudBrightGreen
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = HudRenderPolicy.TRIPLE_TOLL_LINE_TEXT_SIZE * scale
            textAlign = Paint.Align.CENTER
        }
        val fitted = truncateText(text, p, r[2] - r[0])
        val cy = (r[1] + r[3]) / 2f
        canvas.drawText(fitted, (r[0] + r[2]) / 2f, cy - (p.descent() + p.ascent()) / 2f, p)
    }

    /**
     * v3.2: 다다음 회전 예고 한 줄(`이어서 110m ↰`) — 가운데 구역 맨 아래(배지 줄 아래).
     * 현재 회전을 지나 400m 안에 바로 이어지는 회전이 있을 때만 폰이 값을 보내 준다.
     */
    private fun drawTripleNextTurnPreview(canvas: Canvas, w: Float, h: Float) {
        val nr = HudRenderPolicy.tripleNextTurnRect(w, h)
        val caution = state.nextTurnCaution
        // v6.8 (A-07): 연속 회전(헷갈리는 구간) — 가운데 칸 맨 아래에 `주의요망` 경고 + 진한(굵은·밝은) 방향 표시
        val base = if (caution) "주의요망 · ${HudRenderPolicy.tripleNextTurnText(state.nextTurnDistM)}"
                   else HudRenderPolicy.tripleNextTurnText(state.nextTurnDistM)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val label = HudRenderPolicy.tripleLaneSummaryLabel(state.laneTurns, maneuverForLanes)
        if (label.isNotBlank()) {
            val lr = HudRenderPolicy.tripleLaneLabelRect(w, h)
            val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val row = HudRenderPolicy.tripleLaneRowRect(w, h, codes.size)
        for (i in codes.indices) {
            val cell = HudRenderPolicy.tripleLaneCellRect(row, i, codes.size)
            val ccx = (cell[0] + cell[2]) / 2f
            val ccy = (cell[1] + cell[3]) / 2f
            val active = HudRenderPolicy.tripleLaneActiveFor(codes[i], maneuverForLanes)
            val shape = HudRenderPolicy.tripleLaneShapeFor(codes[i], maneuverForLanes)
            val eyeDim = com.rokid.hud.shared.guide.EyeComfortPolicy.isDim(state.eyeMode)
            if (active && eyeDim) {
                // v0.71 (EYE-01): 절전·야간·장시간에는 채움 박스 대신 얇은 테두리 + 밝은 화살표(픽셀 켜짐 면적↓)
                val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE; strokeWidth = 1.4f; color = tripleLaneActiveColor
                }
                canvas.drawRoundRect(cell[0] + 1.5f, cell[1] + 1f, cell[2] - 1.5f, cell[3] - 4f, 4f, 4f, edgePaint)
                drawTripleLaneShape(canvas, ccx, ccy - 1.5f, shape, tripleLaneActiveColor, HudRenderPolicy.TRIPLE_LANE_ACTIVE_STROKE + 0.4f)
            } else if (active) {
                // v6.7 (3): 진행 방향 차선은 **채움**으로 명확히 강조 — 밝은 초록 상자 안에 어두운(배경색) 화살표를 그린다
                //   (단색 #00FF66 에서 밝기·굵기·채움 세 가지로 비활성 차선과 구분된다)
                val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tripleLaneActiveColor
            style = Paint.Style.FILL
        }
        for (bar in HudRenderPolicy.tripleLaneUnderlineRects(w, h, emphasis)) {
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
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = strokeW
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.FILL
        }
        val path = Path()
        val head = Path()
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
        val r = HudRenderPolicy.tripleMapRect(w, h)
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
        val cx = left + mw / 2f
        val cy = top + mh / 2f
        // v3.8: 도보 구간이면 초미니 지도도 보행자 근접 반경으로 자동 확대
        // v0.74 (WALKMAP-01): 자전거도 도보와 같은 고배율 미니맵(줌 19 · 건물 윤곽 포함)을 쓴다 —
        //   차량(줌 16, 반경 약 254m)보다 훨씬 가까워 보행로·자전거도로·골목이 한눈에 보인다.
        val walking = isWalkingHud()
        val pedestrian = walking || HudRenderPolicy.tripleMapBicycle(state.travelMode, state.iconMode)
        val zoom = HudRenderPolicy.tripleMapZoom(pedestrian)
        // v0.73 (MINIMAP-01): 지상·램프·지하차도 접근 중에는 미니맵을 +20% 더 당긴다
        val approach = if (state.v5ExtrasEnabled) HudRenderPolicy.tripleApproachZoomActive(
            state.dynamicZoom, state.underpass, state.structureKind, state.highwayEntry, state.highwayGuideKind
        ) else false
        val scale = HudRenderPolicy.tripleMapScale(pedestrian, if (state.v5ExtrasEnabled) state.dynamicZoom else 0f, approach)
        val n = (1 shl zoom).toDouble()
        val fracX = (state.longitude + 180.0) / 360.0 * n
        val latRad = Math.toRadians(state.latitude)
        val fracY = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / Math.PI) / 2.0 * n
        val gpxX = fracX * TILE_SIZE
        val gpxY = fracY * TILE_SIZE

        canvas.save()
        canvas.rotate(-displayBearingDeg, cx, cy)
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
                val path = Path()
                path.moveTo(xs[0], ys[0])
                for (i in 1 until wps.size) path.lineTo(xs[i], ys[i])
                // v4.6: 이중 리본 — 낮은 알파 케이싱 + 밝은 코어
                canvas.drawPath(path, tripleRouteCasingPaint)
                canvas.drawPath(path, tripleRouteCorePaint)
                // v5.9 (8): 실시간 교통 혼잡 구간 — 단색(#00FF66) HUD 에서는 색 대신 굵기·명암·줄무늬로 구분한다.
                //   서행 = 굵은 반투명 헤일로, 지체 = 성긴 줄무늬, 정체 = 촘촘한 줄무늬.
                if (state.travelMode != "walking" && state.trafficRanges.isNotBlank()) {
                    val levels = com.rokid.hud.shared.guide.TrafficInfoPolicy.decodeRanges(state.trafficRanges, wps.size - 1)
                    val congestedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
                    }
                    var si = 0
                    while (si < levels.size) {
                        val lv = levels[si]
                        if (!com.rokid.hud.shared.guide.TrafficInfoPolicy.isCongested(lv)) { si++; continue }
                        var sj = si
                        while (sj + 1 < levels.size && levels[sj + 1] == lv) sj++
                        val segPath = Path()
                        segPath.moveTo(xs[si], ys[si])
                        for (k in si + 1..sj + 1) segPath.lineTo(xs[k], ys[k])
                        when (lv) {
                            2 -> { // 서행 — 경로 위에 반투명한 굵은 헤일로
                                congestedPaint.color = Color.argb(com.rokid.hud.shared.guide.TrafficInfoPolicy.hudAlpha(lv), 0x00, 0xFF, 0x66)
                                congestedPaint.strokeWidth = HudRenderPolicy.TRIPLE_MAP_ROUTE_CORE_STROKE + 5.5f
                                congestedPaint.pathEffect = null
                            }
                            3 -> { // 지체 — 진한 어두운 초록 가로줄무늬(성김)
                                congestedPaint.color = Color.rgb(0x00, 0x18, 0x09)
                                congestedPaint.strokeWidth = HudRenderPolicy.TRIPLE_MAP_ROUTE_CORE_STROKE + 3.0f
                                congestedPaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(2.8f, 3.4f), 0f)
                            }
                            else -> { // 정체 — 더 굵고 촘촘한 가로줄무늬
                                congestedPaint.color = Color.rgb(0x00, 0x18, 0x09)
                                congestedPaint.strokeWidth = HudRenderPolicy.TRIPLE_MAP_ROUTE_CORE_STROKE + 5.0f
                                congestedPaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(1.5f, 2.2f), 0f)
                            }
                        }
                        canvas.drawPath(segPath, congestedPaint)
                        si = sj + 1
                    }
                }
            } else {
                val solid = Path()
                val dots = Path()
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
                    exitHeading?.let { (it - displayBearingDeg).toFloat() }
                )
            }
        }
        // 전방 단속카메라 — 링 + 제한속도 숫자(모르면 중심 점)
        HudRenderPolicy.tripleCameraPoint(
            state.waypoints, state.latitude, state.longitude, state.cameraDistM
        )?.let { pt ->
            val s = projectToScreen(pt[0], pt[1], gpxX, gpxY, n, scale, cx, cy)
            // 링 안의 숫자가 경로선에 묻히지 않게 바탕을 어둡게 비운 뒤 숫자를 쓴다
            canvas.drawCircle(s[0], s[1], HudRenderPolicy.TRIPLE_CAMERA_MARKER_RADIUS - 1.9f, tripleMarkerNotchPaint)
            canvas.drawCircle(s[0], s[1], HudRenderPolicy.TRIPLE_CAMERA_MARKER_RADIUS, tripleCameraRingPaint)
            val badge = HudRenderPolicy.tripleCameraBadgeText(state.cameraLimitKmh)
            if (badge.isNotEmpty()) {
                val baseline = s[1] - (tripleCameraTextPaint.descent() + tripleCameraTextPaint.ascent()) / 2f
                canvas.drawText(badge, s[0], baseline, tripleCameraTextPaint)
            } else {
                canvas.drawCircle(s[0], s[1], 2.4f, tripleTurnDotPaint)
            }
        }
        drawTripleCarArrow(canvas, cx, cy, HudRenderPolicy.TRIPLE_MAP_CAR_SIZE, playerArrowAngleDeg())
        canvas.restore()
        // v6.3 N-P2-08: 지도 타일 출처 표기(OSM/CARTO ODbL·CC BY-SA) — 미니맵 우하단 6px 한 줄
        try {
            canvas.drawText("© OSM", left + mw - 1.5f, top + mh - 1.5f, mapLabelPaint)
        } catch (_: Exception) {}
    }

    /**
     * v0.69 (8): 미니맵 위 **건물 윤곽(외곽선)** — 회전된 지도 좌표계 안에서 닫힌 폴리곤을 그린다.
     * 데이터는 폰이 OSM `building` 폴리곤에서만 보낸다(없으면 빈 문자열 → 아무것도 그리지 않는다).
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
            outlineFillPaint.color = alphaScale(color, k)
            outlineFillPaint.alpha = (36 * k).toInt().coerceAtLeast(6)
            outlineStrokePaint.color = alphaScale(color, k)
            outlineStrokePaint.strokeWidth = when (lv) { 1 -> 2.0f; 2 -> 1.5f; else -> 1.2f }
            canvas.drawPath(path, outlineFillPaint)
            canvas.drawPath(path, outlineStrokePaint)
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
        val p = Path()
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
        val halo = Path().apply {
            moveTo(cx, cy - size * 0.74f)
            lineTo(cx - size * 0.56f, cy + size * 0.62f)
            lineTo(cx, cy + size * 0.28f)
            lineTo(cx + size * 0.56f, cy + size * 0.62f)
            close()
        }
        canvas.drawPath(halo, tripleCarHaloPaint)
        val path = Path().apply {
            moveTo(cx, cy - size * 0.62f)
            lineTo(cx - size * 0.42f, cy + size * 0.5f)
            lineTo(cx, cy + size * 0.2f)
            lineTo(cx + size * 0.42f, cy + size * 0.5f)
            close()
        }
        canvas.drawPath(path, tripleCarPaint)
        val ns = HudRenderPolicy.TRIPLE_CAR_NOSE_SIZE
        val nose = Path().apply {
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
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            textSize = 9f
            textAlign = Paint.Align.LEFT
        }
        // v6.4 지시 1: 하단 상태줄 왼쪽에 짧은 BT 배지(`BT 연결`/`BT 끊김`) — 칸을 채워 경계를 분명히 한다.
        val badge = HudRenderPolicy.tripleLinkBadgeRect(w, height.toFloat())
        val badgeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = if (state.btConnected) hudGreen else Color.TRANSPARENT
            alpha = if (state.btConnected) 70 else 0
        }
        canvas.drawRoundRect(RectF(badge[0], badge[1], badge[2], badge[3]), 3f, 3f, badgeFill)
        val badgeBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1f
            color = if (state.btConnected) hudBrightGreen else hudDimGreen
        }
        canvas.drawRoundRect(RectF(badge[0], badge[1], badge[2], badge[3]), 3f, 3f, badgeBorder)
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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


    // ── v6.2: 상단 우측 안경·폰 배터리 (16px) ──────────────────────────────

    /** v6.2: 내비 안내 중 상단 우측에 안경 배터리(16px)와 폰 배터리를 그린다. */
    private fun drawTopRightBattery(canvas: Canvas, w: Float) {
        val rect = HudRenderPolicy.tripleBatteryRect(w, height.toFloat())
        val now = System.currentTimeMillis()
        val stale = HudRenderPolicy.topBatteryStale(state.batteryLevel, state.batteryUpdatedAtMs, now)
        val low = state.batteryLevel in 0..20
        val blinkOn = !low || HudRenderPolicy.speedEmphasisBright(now)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            textSize = HudRenderPolicy.TOP_BATTERY_TEXT_SIZE
            textAlign = Paint.Align.RIGHT
            color = when {
                stale -> hudDimGreen
                low && blinkOn -> hudBrightGreen
                else -> hudGreen
            }
        }
        val baseline = rect[1] + HudRenderPolicy.TOP_BATTERY_TEXT_SIZE + 1f
        val label = HudRenderPolicy.topBatteryLabel(state.batteryLevel, state.batteryUpdatedAtMs, now)
        canvas.drawText(label, rect[2], baseline, p)
        val labelW = p.measureText(label)
        val glyphRight = rect[2] - labelW - 4f
        val scale = HudRenderPolicy.TOP_BATTERY_TEXT_SIZE / 16f
        drawBatteryGlyph(canvas, glyphRight - 13f * scale, baseline, p.color, if (stale) 0 else state.batteryLevel, scale)
        // v6.2 G11: 폰 배터리 잔량 — 작은 보조 글자로 배터리 아래에 표시
        if (state.phoneBatteryPct in 0..100) {
            val pp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.MONOSPACE
                textSize = 11f
                textAlign = Paint.Align.RIGHT
                color = if (state.phoneBatteryPct <= 20) hudBrightGreen else hudDimGreen
            }
            canvas.drawText("폰 ${state.phoneBatteryPct}%", rect[2], baseline + 14f, pp)
        }
    }

    // ── v5.2 (#9) 배터리 글리프 · (#13) 공사중 그림 아이콘 알림 칩 ──────────────

    /** v5.2 (#9): 단색 녹색 배터리 아이콘 — [left]는 아이콘 왼쪽, [baselineY]는 글자 기준선. */
    private fun drawBatteryGlyph(canvas: Canvas, left: Float, baselineY: Float, color: Int, pct: Int, scale: Float = 1f) {
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.1f * scale
            this.color = color
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; this.color = color }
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
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; alpha = 190 }
        canvas.drawRoundRect(cx - tw / 2f - 10f, y - 15f, cx + tw / 2f + 10f, y + 8f, 5f, 5f, bg)
        canvas.drawText(text, cx, y, mobileNoticePaint)
    }

    private fun drawRoadAlertChip(canvas: Canvas, w: Float, h: Float) {
        val kind = state.roadAlertKind.trim()
        if (kind.isEmpty()) return
        val text = HudRenderPolicy.roadAlertChipText(kind, state.roadAlertText, state.roadAlertDistM)
        if (text.isBlank()) return
        val r = HudRenderPolicy.roadAlertChipRect(w, h)
        val isConstruction = HudRenderPolicy.roadAlertShowsConstructionIcon(kind)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.8f; strokeCap = Paint.Cap.ROUND; color = hudBrightGreen
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = hudBrightGreen }
        val cut = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
        val cone = Path().apply {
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
