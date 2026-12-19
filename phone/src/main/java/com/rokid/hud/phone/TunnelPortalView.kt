package com.rokid.hud.phone

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View

/**
 * v5.0: **아치형 터널 입구 포털 그래픽**(폰 구조물 배너).
 *
 * 글자(`터널 진입`)만 띄우지 않고, `∩` 아치 외곽 + 내부 원근 선 + 진행 화살표(▲)를
 * [LaneBranchDiagramView] 와 같은 가벼운 Canvas 로 그려 한눈에 터널 입구임을 보여 준다.
 * 안경 HUD(`HudView.drawTripleTunnelPortal`)와 같은 모양(단색 녹색 계열)이다.
 */
class TunnelPortalView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    private var label: String = ""
    private val density = resources.displayMetrics.density
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E60B1A14"); style = Paint.Style.FILL
    }
    private val bright = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E676"); style = Paint.Style.STROKE
        strokeWidth = 2.4f * density; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val dim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E676"); alpha = 150; style = Paint.Style.STROKE
        strokeWidth = 1.4f * density; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E676"); style = Paint.Style.FILL
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E676"); textSize = 14f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A5D6A7"); textSize = 11f * density
    }

    init {
        visibility = GONE
    }

    /** 터널 이름(없으면 "터널 진입")을 보여 주고 카드를 띄운다. null 이면 숨긴다. */
    fun bind(tunnelName: String?) {
        if (tunnelName == null) {
            if (visibility != GONE) visibility = GONE
            return
        }
        label = tunnelName.trim()
        if (visibility != VISIBLE) visibility = VISIBLE
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val r = 10f * density
        canvas.drawRoundRect(RectF(0f, 0f, w, h), r, r, bgPaint)

        // 왼쪽: 아치형 터널 입구
        val pad = 8f * density
        val portalH = h - pad * 2
        val portalW = minOf(portalH * 1.5f, w * 0.30f)
        val cx = pad + portalW / 2f
        val top = pad
        val bottom = h - pad
        val outerR = minOf(portalH / 2f, portalW * 0.36f)
        val innerR = outerR * 0.62f
        val archTop = top
        val baseY = bottom

        val outer = Path().apply {
            moveTo(cx - outerR, baseY)
            lineTo(cx - outerR, archTop + outerR)
            arcTo(RectF(cx - outerR, archTop, cx + outerR, archTop + 2 * outerR), 180f, 180f, false)
            lineTo(cx + outerR, baseY)
        }
        canvas.drawPath(outer, bright)
        val innerTop = archTop + (outerR - innerR)
        val inner = Path().apply {
            moveTo(cx - innerR, baseY)
            lineTo(cx - innerR, innerTop + innerR)
            arcTo(RectF(cx - innerR, innerTop, cx + innerR, innerTop + 2 * innerR), 180f, 180f, false)
            lineTo(cx + innerR, baseY)
        }
        canvas.drawPath(inner, dim)
        // 내부 원근 선 — 바닥에서 안쪽 아치로 모이는 선
        canvas.drawLine(cx - innerR * 0.42f, baseY, cx - innerR * 0.28f, innerTop + innerR * 0.55f, dim)
        canvas.drawLine(cx + innerR * 0.42f, baseY, cx + innerR * 0.28f, innerTop + innerR * 0.55f, dim)
        // 진행 화살표(▲)
        val ay = baseY - (baseY - (archTop + outerR)) * 0.40f
        val s = innerR * 0.55f
        val arrow = Path().apply {
            moveTo(cx, ay - s * 0.75f)
            lineTo(cx - s * 0.58f, ay + s * 0.42f)
            lineTo(cx, ay + s * 0.10f)
            lineTo(cx + s * 0.58f, ay + s * 0.42f)
            close()
        }
        canvas.drawPath(arrow, fill)

        // 오른쪽: 글자
        val textX = pad + portalW + 12f * density
        val title = if (label.isBlank()) "터널 진입" else "$label 진입"
        canvas.drawText(title, textX, h * 0.42f + titlePaint.textSize / 3f, titlePaint)
        canvas.drawText("아치형 터널 입구 · 전방 터널 진입", textX, h * 0.72f, subPaint)
    }
}
