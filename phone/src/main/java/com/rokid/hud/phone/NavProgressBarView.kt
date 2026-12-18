package com.rokid.hud.phone

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * v3.8 **폰 하단 콤팩트 진행 바** — `🚶 ——— 🚌 ——— ▶` 아이콘 노드와 현재 진행 위치 마커.
 *
 * [NavProgressBarPolicy.State] 를 그대로 그린다(순수 계산은 정책 쪽, 여기서는 Canvas 도형만).
 * 아이콘은 이모지 글꼴에 기대지 않고 벡터 도형(사람·버스·지하철·자동차·▶)으로 그린다.
 */
class NavProgressBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var state: NavProgressBarPolicy.State = NavProgressBarPolicy.State.HIDDEN
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * density

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = dp(5f)
        color = Color.parseColor("#4A5058")
    }
    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = dp(5f)
        color = Color.parseColor("#2979FF")
    }
    private val nodeFuturePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#262A30")
    }
    private val nodeActivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#2979FF")
    }
    private val nodeDonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#1C4FA8")
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = dp(1.8f)
    }
    private val iconFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val markerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }
    private val markerDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#2979FF")
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val st = state
        if (!st.visible || st.segments.isEmpty()) return

        val w = width.toFloat()
        val h = height.toFloat()
        val padX = dp(26f)
        val x0 = padX
        val x1 = w - padX
        val y = h / 2f
        val n = st.segments.size
        val stepX = if (n > 1) (x1 - x0) / (n - 1) else 0f

        // 트랙(남은 구간)
        canvas.drawLine(x0, y, x1, y, trackPaint)
        // 진행 채움(현재 위치까지)
        val fx = x0 + (x1 - x0) * st.fraction.coerceIn(0f, 1f)
        if (fx > x0) canvas.drawLine(x0, y, fx, y, progressPaint)

        // 노드 아이콘
        val nodeR = dp(15f)
        for (i in 0 until n) {
            val nx = if (n > 1) x0 + stepX * i else (x0 + x1) / 2f
            val paint = when {
                i == st.activeIndex -> nodeActivePaint
                i < st.activeIndex -> nodeDonePaint
                else -> nodeFuturePaint
            }
            canvas.drawCircle(nx, y, nodeR, paint)
            val light = i <= st.activeIndex
            val iconColor = if (light) Color.WHITE else Color.parseColor("#8A9099")
            drawIcon(canvas, st.segments[i].icon, nx, y, iconColor)
        }

        // 현재 진행 위치 마커 — 흰 테두리 + 파란 점
        canvas.drawCircle(fx, y, dp(8.5f), markerRingPaint)
        canvas.drawCircle(fx, y, dp(5.5f), markerDotPaint)
    }

    /** 노드 안 아이콘(벡터 도형) — 중심 (cx, cy), 크기 약 14dp. */
    private fun drawIcon(canvas: Canvas, icon: NavProgressBarPolicy.Icon, cx: Float, cy: Float, color: Int) {
        iconPaint.color = color
        iconFillPaint.color = color
        val s = dp(1f) * 1.55f // 단위 스케일
        when (icon) {
            NavProgressBarPolicy.Icon.WALK -> {
                // 머리
                canvas.drawCircle(cx, cy - 6.2f * s, 1.9f * s, iconFillPaint)
                // 몸통
                canvas.drawLine(cx, cy - 3.6f * s, cx - 0.4f * s, cy + 1.2f * s, iconPaint)
                // 팔
                canvas.drawLine(cx - 0.2f * s, cy - 2.2f * s, cx + 3.6f * s, cy - 0.2f * s, iconPaint)
                // 다리
                canvas.drawLine(cx - 0.4f * s, cy + 1.2f * s, cx - 3.2f * s, cy + 5.6f * s, iconPaint)
                canvas.drawLine(cx - 0.4f * s, cy + 1.2f * s, cx + 2.6f * s, cy + 5.2f * s, iconPaint)
            }
            NavProgressBarPolicy.Icon.BUS -> {
                val r = RectF(cx - 5.6f * s, cy - 5.2f * s, cx + 5.6f * s, cy + 3.6f * s)
                canvas.drawRoundRect(r, 1.6f * s, 1.6f * s, iconPaint)
                canvas.drawLine(cx - 5.2f * s, cy - 0.8f * s, cx + 5.2f * s, cy - 0.8f * s, iconPaint)
                canvas.drawCircle(cx - 3.0f * s, cy + 4.4f * s, 1.4f * s, iconFillPaint)
                canvas.drawCircle(cx + 3.0f * s, cy + 4.4f * s, 1.4f * s, iconFillPaint)
            }
            NavProgressBarPolicy.Icon.SUBWAY -> {
                val r = RectF(cx - 5.6f * s, cy - 5.4f * s, cx + 5.6f * s, cy + 4.0f * s)
                canvas.drawRoundRect(r, 2.6f * s, 2.6f * s, iconPaint)
                canvas.drawLine(cx - 3.4f * s, cy - 1.4f * s, cx + 3.4f * s, cy - 1.4f * s, iconPaint)
                canvas.drawCircle(cx - 2.6f * s, cy + 1.4f * s, 1.1f * s, iconFillPaint)
                canvas.drawCircle(cx + 2.6f * s, cy + 1.4f * s, 1.1f * s, iconFillPaint)
                canvas.drawLine(cx - 3.0f * s, cy + 5.4f * s, cx - 4.2f * s, cy + 6.6f * s, iconPaint)
                canvas.drawLine(cx + 3.0f * s, cy + 5.4f * s, cx + 4.2f * s, cy + 6.6f * s, iconPaint)
            }
            NavProgressBarPolicy.Icon.CAR -> {
                val body = Path().apply {
                    moveTo(cx - 5.8f * s, cy + 3.4f * s)
                    lineTo(cx - 5.2f * s, cy - 0.6f * s)
                    lineTo(cx - 3.0f * s, cy - 1.2f * s)
                    lineTo(cx - 1.8f * s, cy - 4.4f * s)
                    lineTo(cx + 1.8f * s, cy - 4.4f * s)
                    lineTo(cx + 3.0f * s, cy - 1.2f * s)
                    lineTo(cx + 5.2f * s, cy - 0.6f * s)
                    lineTo(cx + 5.8f * s, cy + 3.4f * s)
                    close()
                }
                canvas.drawPath(body, iconPaint)
                canvas.drawCircle(cx - 3.2f * s, cy + 4.0f * s, 1.4f * s, iconFillPaint)
                canvas.drawCircle(cx + 3.2f * s, cy + 4.0f * s, 1.4f * s, iconFillPaint)
            }
            NavProgressBarPolicy.Icon.ARRIVE -> {
                val tri = Path().apply {
                    moveTo(cx - 2.8f * s, cy - 4.6f * s)
                    lineTo(cx + 4.6f * s, cy)
                    lineTo(cx - 2.8f * s, cy + 4.6f * s)
                    close()
                }
                canvas.drawPath(tri, iconFillPaint)
            }
        }
    }
}
