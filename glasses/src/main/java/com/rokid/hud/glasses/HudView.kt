package com.rokid.hud.glasses

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import com.rokid.hud.shared.protocol.Waypoint
import kotlin.math.*

class HudView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        private const val TILE_SIZE = 256
        private const val MAP_ZOOM = 16
    }

    // Monochrome green palette — these glasses only display green
    private val hudBrightGreen = Color.parseColor("#00FF00")
    private val hudGreen = Color.parseColor("#00CC00")
    private val hudDimGreen = Color.parseColor("#008800")
    private val hudDarkGreen = Color.parseColor("#004400")
    private val hudFaintGreen = Color.parseColor("#003300")

    // Green-only color matrix: converts all color channels to green luminance
    private val tilePaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
            0f, 0f, 0f, 0f, 0f,       // R output = 0
            0.30f, 0.59f, 0.11f, 0f, 0f, // G output = luminance
            0f, 0f, 0f, 0f, 0f,       // B output = 0
            0f, 0f, 0f, 1f, 0f        // A output = alpha
        )))
    }
    private val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudBrightGreen; style = Paint.Style.STROKE; strokeWidth = 7f
        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    }
    private val routeGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(0x66, 0, 0xFF, 0); style = Paint.Style.STROKE; strokeWidth = 18f
        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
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
    private val mapBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudGreen; style = Paint.Style.STROKE; strokeWidth = 2f
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudGreen; style = Paint.Style.FILL
    }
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
    private val turnAlertArrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = hudBrightGreen; typeface = Typeface.MONOSPACE; textSize = 64f
        textAlign = Paint.Align.CENTER
    }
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

    var state: HudState = HudState()
        set(value) { field = value; postInvalidate() }

    var tileManager: TileManager? = null
    var onLayoutToggle: (() -> Unit)? = null
    var onDoubleTap: (() -> Unit)? = null
    /** 음성 안내 중 한 번 탭 (수단 변경 / 다시 듣기) */
    var onSingleTap: (() -> Unit)? = null
    /** 길게 누르기 = 안내 시작 */
    var onLongPressAction: (() -> Unit)? = null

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
        override fun onDown(e: MotionEvent): Boolean = true
    })

    override fun onTouchEvent(event: MotionEvent): Boolean {
        return gestureDetector.onTouchEvent(event) || super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        when (state.layoutMode) {
            MapLayoutMode.FULL_SCREEN -> drawFullScreenLayout(canvas, w, h)
            MapLayoutMode.SMALL_CORNER -> drawSmallCornerLayout(canvas, w, h)
            MapLayoutMode.SUMMARY -> drawSummaryLayout(canvas, w, h)
            MapLayoutMode.MINI_BOTTOM -> drawMiniBottomLayout(canvas, w, h)
            MapLayoutMode.MINI_SPLIT -> drawMiniSplitLayout(canvas, w, h)
        }
        drawStatusBar(canvas, w)
        drawModeIndicator(canvas, w)
        drawTurnAlertOverlay(canvas, w, h)
        drawOverspeedBadge(canvas, w, h)
        state.closingMessage?.let { drawClosingMessage(canvas, w, h, it) }
        drawVoiceOverlay(canvas, w, h)
    }

    // ── Voice destination flow panel ─────────────────────────────────────

    private fun voiceActive(): Boolean {
        val v = state.voiceState
        return v.isNotBlank() && v != "idle"
    }

    private fun drawVoiceOverlay(canvas: Canvas, w: Float, h: Float) {
        if (!voiceActive()) return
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
                canvas.drawText("목적지를 말씀하세요", cx, y + 14f, bigPaint)
                y += 48f
                canvas.drawText(truncateText(state.voiceMessage, bodyPaint, panelRight - panelLeft - 24f), cx, y, bodyPaint)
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

    private fun drawTurnAlertOverlay(canvas: Canvas, w: Float, h: Float) {
        if (!state.showTurnAlert) return
        if (state.instruction.isBlank()) return
        if (state.maneuver.contains("arrive", true)) return
        val dist = state.distToNextStep
        if (dist < 1.0 || dist > 200.0) return

        // Draw semi-transparent overlay
        canvas.drawRect(0f, h * 0.15f, w, h * 0.85f, turnAlertBgPaint)

        val cx = w / 2f
        val cy = h / 2f

        // Large maneuver arrow
        val sym = maneuverToArrow(state.maneuver)
        canvas.drawText(sym, cx, cy - 20f, turnAlertArrowPaint)

        // Distance
        val distStr = formatDistance(dist)
        canvas.drawText(distStr, cx, cy + 25f, turnAlertDistPaint)

        // Instruction text (truncated)
        val instrTrunc = truncateText(state.instruction, turnAlertInstrPaint, w * 0.85f)
        canvas.drawText(instrTrunc, cx, cy + 58f, turnAlertInstrPaint)
    }

    // ── Full-screen: map top 72%, text bottom 28% ─────────────────────────

    private fun drawFullScreenLayout(canvas: Canvas, w: Float, h: Float) {
        val mapH = h * 0.72f
        val pad = 8f
        drawLiveMap(canvas, pad, pad, w - 2 * pad, mapH - 2 * pad)
        canvas.drawRect(pad, pad, w - pad, mapH - pad, mapBorderPaint)
        drawCompass(canvas, w - 50f, 50f, 36f)

        val textTop = mapH + 4f
        drawDirections(canvas, pad, textTop, w - 2 * pad)
        val dirH = 44f
        drawInfoArea(canvas, pad, textTop + dirH, w - 2 * pad, h - textTop - dirH - pad)
    }

    // ── Mini bottom (phone toggle): map 25% at bottom, direction+distance at bottom, no notifications ─

    private fun drawMiniBottomLayout(canvas: Canvas, w: Float, h: Float) {
        val dirStripH = 32f
        val mapHeight = h * 0.25f - dirStripH
        val mapTop = h - h * 0.25f
        val pad = 6f
        drawLiveMap(canvas, pad, mapTop + pad, w - 2 * pad, mapHeight - pad)
        canvas.drawRect(pad, mapTop + pad, w - pad, mapTop + mapHeight, mapBorderPaint)
        drawCompass(canvas, w - 32f, mapTop + 20f, 20f)
        val dirTop = h - dirStripH - 4f
        drawDirections(canvas, pad, dirTop, w - 2 * pad)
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
            val p = Paint(textPaint).apply { textSize = 16f }
            canvas.drawText("내비 대기 중...", textLeft, centerY + 6f, p)
        } else {
            val isArrived = state.maneuver.contains("arrive", true) && state.stepDistance <= 0.0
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
                val sym = maneuverToArrow(state.maneuver)
                val dist = formatDistance(effectiveStepDistance())

                // Maneuver arrow + distance
                val arrowPaintL = Paint(textPaint).apply { textSize = 28f }
                val distPaintL = Paint(textPaint).apply { textSize = 20f }
                canvas.drawText(sym, textLeft, centerY - 6f, arrowPaintL)
                canvas.drawText(dist, textLeft + 36f, centerY - 6f, distPaintL)

                // Instruction text (wrapped to fit)
                val instrPaint = Paint(smallTextPaint).apply { textSize = 14f; color = hudGreen }
                val instrTrunc = truncateText(state.instruction, instrPaint, textW)
                canvas.drawText(instrTrunc, textLeft, centerY + 16f, instrPaint)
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
        drawDirections(canvas, pad, pad, textW)
        val dirH = 44f
        drawInfoArea(canvas, pad, pad + dirH, textW, h - dirH - 2 * pad)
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
        var y = 38f
        canvas.drawText("주요 지점 요약", pad, y, headerPaint)
        y += 18f
        val summary = "${summaryModeKo(state.summaryMode)} · ${formatDistance(state.summaryTotalDistance)} · 약 ${formatDurationKo(state.summaryTotalDuration)}"
        canvas.drawText(truncateText(summary, subPaint, w - 2 * pad), pad, y, subPaint)
        y += 8f
        canvas.drawLine(pad, y, w - pad, y, separatorPaint)
        y += 20f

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

    // ── Overspeed badge (blinking, high contrast) ─────────────────────────

    private fun isOverspeed(): Boolean {
        if (state.overSpeed) return true
        if (!state.showSpeedLimit || state.speedLimitKmh <= 0) return false
        val currentKmh = state.speed * 3.6f
        return currentKmh > state.speedLimitKmh + 2
    }

    private fun drawOverspeedBadge(canvas: Canvas, w: Float, h: Float) {
        if (!isOverspeed()) return
        val currentVal: Int
        val limitVal: Int
        val unit: String
        if (state.useImperial) {
            currentVal = (state.speed * 2.23694f).toInt()
            limitVal = (state.speedLimitKmh / 1.60934).toInt()
            unit = "mph"
        } else {
            currentVal = (state.speed * 3.6f).toInt()
            limitVal = state.speedLimitKmh
            unit = "km/h"
        }
        val text = "! 과속 ! ${currentVal}${unit} / 제한 ${limitVal}${unit}"
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 20f
            textAlign = Paint.Align.CENTER
        }
        val tw = p.measureText(text)
        val bw = tw + 26f
        val bh = 30f
        val left = (w - bw) / 2f
        val top = 20f
        val blinkOn = (System.currentTimeMillis() / 450L) % 2L == 0L
        if (blinkOn) {
            canvas.drawRect(left, top, left + bw, top + bh, overspeedBgPaint)
            p.color = Color.BLACK
        } else {
            canvas.drawRect(left, top, left + bw, top + bh, overspeedBorderPaint)
            p.color = hudBrightGreen
        }
        val baseline = top + bh / 2f - (p.descent() + p.ascent()) / 2f
        canvas.drawText(text, w / 2f, baseline, p)
        // Keep animating the blink while overspeeding
        postInvalidateDelayed(450L)
    }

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

        val n = (1 shl MAP_ZOOM).toDouble()
        val fracX = (state.longitude + 180.0) / 360.0 * n
        val latRad = Math.toRadians(state.latitude)
        val fracY = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / Math.PI) / 2.0 * n
        val gpxX = fracX * TILE_SIZE
        val gpxY = fracY * TILE_SIZE

        // Rotate map so heading points up
        canvas.save()
        canvas.rotate(-state.bearing, cx, cy)

        drawTiles(canvas, cx, cy, gpxX, gpxY, w, h, n)

        if (state.waypoints.size >= 2) {
            drawRouteOnTiles(canvas, cx, cy, gpxX, gpxY, n)
        }

        canvas.restore() // undo rotation

        // Player arrow always points up (direction of travel)
        drawPlayerArrow(canvas, cx, cy)

        canvas.restore() // undo clip
    }

    private fun drawTiles(
        canvas: Canvas, cx: Float, cy: Float,
        gpxX: Double, gpxY: Double, viewW: Float, viewH: Float, n: Double
    ) {
        val diag = sqrt(viewW * viewW + viewH * viewH)
        val margin = (diag / 2 + TILE_SIZE).toInt()
        val tilesMargin = margin / TILE_SIZE + 1
        val centerTileX = floor(gpxX / TILE_SIZE).toInt()
        val centerTileY = floor(gpxY / TILE_SIZE).toInt()
        val maxTile = n.toInt()

        for (dy in -tilesMargin..tilesMargin) {
            for (dx in -tilesMargin..tilesMargin) {
                val tx = centerTileX + dx
                val ty = centerTileY + dy
                if (ty < 0 || ty >= maxTile) continue
                val wrappedTx = ((tx % maxTile) + maxTile) % maxTile

                val screenX = (tx * TILE_SIZE - gpxX + cx).toFloat()
                val screenY = (ty * TILE_SIZE - gpxY + cy).toFloat()

                val bmp = tileManager?.getTile(MAP_ZOOM, wrappedTx, ty)
                if (bmp != null && !bmp.isRecycled) {
                    tileDestRect.set(
                        screenX.toInt(), screenY.toInt(),
                        (screenX + TILE_SIZE).toInt(), (screenY + TILE_SIZE).toInt()
                    )
                    canvas.drawBitmap(bmp, null, tileDestRect, tilePaint)
                }
            }
        }
    }

    private fun drawRouteOnTiles(
        canvas: Canvas, cx: Float, cy: Float,
        gpxX: Double, gpxY: Double, n: Double
    ) {
        val path = Path()
        var first = true
        for (wp in state.waypoints) {
            val wpFracX = (wp.longitude + 180.0) / 360.0 * n
            val wpLatRad = Math.toRadians(wp.latitude)
            val wpFracY = (1.0 - ln(tan(wpLatRad) + 1.0 / cos(wpLatRad)) / Math.PI) / 2.0 * n
            val sx = (wpFracX * TILE_SIZE - gpxX + cx).toFloat()
            val sy = (wpFracY * TILE_SIZE - gpxY + cy).toFloat()
            if (first) { path.moveTo(sx, sy); first = false } else { path.lineTo(sx, sy) }
        }
        canvas.drawPath(path, routeGlowPaint)
        canvas.drawPath(path, routePaint)
    }

    private fun drawPlayerArrow(canvas: Canvas, cx: Float, cy: Float) {
        val arrowPath = Path().apply {
            moveTo(cx, cy - 16f)
            lineTo(cx - 10f, cy + 12f)
            lineTo(cx, cy + 5f)
            lineTo(cx + 10f, cy + 12f)
            close()
        }
        canvas.drawPath(arrowPath, arrowPaint)
        canvas.drawPath(arrowPath, arrowOutlinePaint)
    }

    // ── Compass ───────────────────────────────────────────────────────────

    private fun drawCompass(canvas: Canvas, cx: Float, cy: Float, radius: Float) {
        canvas.drawCircle(cx, cy, radius, compassPaint)
        canvas.save()
        canvas.rotate(-state.bearing, cx, cy)
        val nPaint = Paint(textPaint).apply { textSize = 14f; textAlign = Paint.Align.CENTER; color = hudGreen }
        canvas.drawText("N", cx, cy - radius + 14f, nPaint)
        canvas.drawLine(cx, cy, cx, cy - radius + 4f, dotPaint)
        canvas.restore()
        val degPaint = Paint(smallTextPaint).apply { textSize = 11f; textAlign = Paint.Align.CENTER }
        canvas.drawText("${state.bearing.toInt()}°", cx, cy + radius + 14f, degPaint)
    }

    // ── Directions ────────────────────────────────────────────────────────

    private fun effectiveStepDistance(): Double {
        return if (state.distToNextStep >= 0) state.distToNextStep else state.stepDistance
    }

    private fun drawDirections(canvas: Canvas, left: Float, top: Float, maxWidth: Float) {
        if (state.instruction.isBlank()) {
            val p = Paint(textPaint).apply { textSize = 18f }
            canvas.drawText("내비게이션 대기 중...", left, top + 20f, p)
            if (state.btConnected) {
                val hint = Paint(smallTextPaint).apply { textSize = 13f; color = hudGreen }
                canvas.drawText("탭 하여 음성으로 목적지 말하기", left, top + 38f, hint)
            }
            return
        }

        val isArrived = state.maneuver.contains("arrive", true) && state.stepDistance <= 0.0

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
            return
        }

        val sym = maneuverToArrow(state.maneuver)
        val dist = formatDistance(effectiveStepDistance())
        val instrPaint = Paint(textPaint).apply { textSize = 20f }
        val distPaint = Paint(textPaint).apply { textSize = 18f; textAlign = Paint.Align.RIGHT }
        val transitStatus = transitStatusLine()
        val hasStatus = transitStatus.isNotBlank()
        val instrTrunc = truncateText("$sym ${state.instruction}", instrPaint, maxWidth - 80f)
        canvas.drawText(instrTrunc, left, top + if (hasStatus) 18f else 22f, instrPaint)
        canvas.drawText(dist, left + maxWidth, top + if (hasStatus) 18f else 22f, distPaint)
        if (hasStatus) {
            val statusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = hudBrightGreen; typeface = Typeface.MONOSPACE; textSize = 13f
            }
            canvas.drawText(truncateText(transitStatus, statusPaint, maxWidth), left, top + 36f, statusPaint)
        } else {
            canvas.drawLine(left, top + 34f, left + maxWidth, top + 34f, separatorPaint)
        }
    }

    /** 대중교통 안내 아래에 표시할 출발·도착 시각 + 실시간 도착 정보 한 줄. */
    private fun transitStatusLine(): String {
        val parts = mutableListOf<String>()
        if (state.departTime.isNotBlank() || state.arriveTime.isNotBlank()) {
            parts.add("${state.departTime} → ${state.arriveTime}".trim(' ', '→'))
        }
        if (state.realtime.isNotBlank()) parts.add(state.realtime)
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
            val sym = maneuverToArrow(step.maneuver)
            val dist = formatDistance(step.distance)
            val instr = truncateText("$sym ${step.instruction}", stepPaint, maxWidth - 70f)
            canvas.drawText(instr, left + 2f, y + 14f, stepPaint)
            canvas.drawText(dist, left + maxWidth - 2f, y + 14f, distPaint)
            y += lineHeight
            canvas.drawLine(left, y, left + maxWidth, y, separatorPaint)
            y += 3f
        }
    }

    // ── Status bar (BT + WiFi) ────────────────────────────────────────────

    private fun drawStatusBar(canvas: Canvas, w: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE; textSize = 11f; textAlign = Paint.Align.LEFT
        }
        val y = 14f
        var x = 8f

        p.color = if (state.btConnected) hudGreen else hudDimGreen
        val btLabel = if (state.btConnected) "BT:연결" else "BT:--"
        canvas.drawText(btLabel, x, y, p)
        x += p.measureText(btLabel) + 10f

        p.color = if (state.wifiConnected) hudGreen else hudDimGreen
        val wifiLabel = if (state.wifiConnected) "WiFi:연결" else "WiFi:--"
        canvas.drawText(wifiLabel, x, y, p)
        x += p.measureText(wifiLabel) + 10f

        if (state.batteryLevel >= 0) {
            p.color = hudGreen
            val batLabel = "BAT:${state.batteryLevel}%"
            canvas.drawText(batLabel, x, y, p)
            x += p.measureText(batLabel) + 10f
        }

        // Speed display (always show when enabled)
        if (state.showSpeed) {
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
                p.color = hudDimGreen
                val limitLabel = "제한:$limitVal$limitUnit"
                canvas.drawText(limitLabel, x, y, p)
            }
        }
    }

    // ── Mode indicator ────────────────────────────────────────────────────

    private fun drawModeIndicator(canvas: Canvas, w: Float) {
        val label = when (state.layoutMode) {
            MapLayoutMode.FULL_SCREEN -> "[ 전체 ]"
            MapLayoutMode.SMALL_CORNER -> "[ 코너 ]"
            MapLayoutMode.SUMMARY -> "[ 요약 ]"
            MapLayoutMode.MINI_BOTTOM -> "[ 스트립 ]"
            MapLayoutMode.MINI_SPLIT -> "[ 스플릿 ]"
        }
        val p = Paint(smallTextPaint).apply { textSize = 11f; textAlign = Paint.Align.RIGHT }
        canvas.drawText(label, w - 8f, 14f, p)
    }

    // ── Helpers ────────────────────────────────────────────────────────────

    private fun truncateText(text: String, paint: Paint, maxW: Float): String {
        if (paint.measureText(text) <= maxW) return text
        var end = text.length
        while (end > 0 && paint.measureText(text, 0, end) + paint.measureText("...") > maxW) end--
        return text.substring(0, end) + "..."
    }

    private fun formatDistance(meters: Double): String {
        if (meters < 1) return ""
        return if (state.useImperial) {
            val feet = meters * 3.28084
            val miles = meters / 1609.344
            when {
                miles >= 0.1 -> String.format("%.1f mi", miles)
                else -> String.format("%.0f ft", feet)
            }
        } else {
            when {
                meters >= 1000 -> String.format("%.1f km", meters / 1000)
                else -> String.format("%.0f m", meters)
            }
        }
    }

    private fun maneuverToArrow(maneuver: String): String = when {
        maneuver.contains("left", true) -> "←"
        maneuver.contains("right", true) -> "→"
        maneuver.contains("uturn", true) -> "↩"
        maneuver.contains("straight", true) -> "↑"
        maneuver.contains("arrive", true) -> "●"
        maneuver.contains("depart", true) -> "▶"
        maneuver.contains("merge", true) -> "⤵"
        maneuver.contains("ramp", true) -> "↗"
        maneuver.contains("fork", true) -> "⑂"
        else -> "↑"
    }
}
