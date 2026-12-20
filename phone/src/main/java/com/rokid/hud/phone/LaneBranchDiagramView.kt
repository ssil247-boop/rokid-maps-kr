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
 * v5.0: **경량 2.5D 원근 차선 분기 다이어그램** — 폰 화면 `navOverlay` 카드.
 *
 * 무거운 3D 엔진 없이 Canvas 로만 그린다:
 *  - 아래(가까움)에서 위(소실점)로 좁아지는 도로 사다리꼴 + 차선 구분선
 *  - 진행할 차로([LaneBranchModel.highlight])를 밝은 초록 반투명 띠 + 흐르는 화살표(▲)로 강조
 *  - IC/JC·진출입로·좌우회전이면 옆으로 갈라지는 분기 도로(곡선 + 초록 화살표)를 그리고
 *    분기 방향(좌/우)을 시각적으로 보여 준다
 *  - 카드 상단에 방면 라벨 + 남은 거리(`만수사거리 우회전 · 180m`)
 *
 * 모델은 [LaneBranchPolicy.build] 가 순수 함수로 만들고, 이 뷰는 그리기만 한다.
 */
class LaneBranchDiagramView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    private var model: LaneBranchModel? = null
    private val density = resources.displayMetrics.density

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E60B1A14"); style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E676"); style = Paint.Style.STROKE; strokeWidth = 1.6f * density
    }
    private val roadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#263238"); style = Paint.Style.FILL
    }
    private val laneLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#546E7A"); style = Paint.Style.STROKE
        strokeWidth = 1.2f * density; pathEffect = android.graphics.DashPathEffect(floatArrayOf(5f * density, 5f * density), 0f)
    }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#5500E676"); style = Paint.Style.FILL
    }
    private val greenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E676"); style = Paint.Style.FILL
    }
    private val greenStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E676"); style = Paint.Style.STROKE
        strokeWidth = 3.2f * density; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E676"); style = Paint.Style.FILL
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 13f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A5D6A7"); textSize = 11f * density
    }

    init {
        visibility = GONE
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    /** 모델을 반영한다 — 보이지 않으면 카드도 숨긴다. */
    fun bind(m: LaneBranchModel?) {
        if (m == null || !m.visible) {
            model = null
            if (visibility != GONE) visibility = GONE
            return
        }
        val changed = m != model
        model = m
        if (visibility != VISIBLE) visibility = VISIBLE
        if (changed) invalidate()
    }

    fun currentModel(): LaneBranchModel? = model

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val m = model ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        val r = 12f * density
        canvas.drawRoundRect(RectF(0f, 0f, w, h), r, r, bgPaint)
        canvas.drawRoundRect(RectF(0.8f * density, 0.8f * density, w - 0.8f * density, h - 0.8f * density), r, r, borderPaint)

        val pad = 12f * density
        // 상단 라벨
        val title = m.label.ifBlank { "차선 안내" }
        val titleMaxW = w - pad * 2 - 64f * density
        canvas.drawText(ellipsize(title, titlePaint, titleMaxW), pad, pad + titlePaint.textSize, titlePaint)
        if (m.distM >= 0) {
            val distText = "${m.distM}m"
            val tw = subPaint.measureText(distText)
            canvas.drawText(distText, w - pad - tw, pad + titlePaint.textSize, subPaint)
        }

        val top = pad + titlePaint.textSize + 8f * density
        val bottom = h - pad
        if (bottom - top < 20f * density) return
        val cx = w / 2f
        val drawH = bottom - top

        // 도로 사다리꼴(아래 넓음 → 위 소실점)
        val halfBottom = w * 0.30f
        val halfTop = w * 0.075f
        val vanishingY = top + drawH * 0.10f
        val road = Path().apply {
            moveTo(cx - halfBottom, bottom)
            lineTo(cx - halfTop, vanishingY)
            lineTo(cx + halfTop, vanishingY)
            lineTo(cx + halfBottom, bottom)
            close()
        }
        canvas.drawPath(road, roadPaint)

        val n = m.lanes.size.coerceIn(1, 6)
        fun xAt(i: Int, t: Float): Float {
            // t=0 위(소실점), t=1 아래(가까움)
            val half = halfTop + (halfBottom - halfTop) * t
            val frac = (i.toFloat() / n) * 2f - 1f
            return cx + half * frac
        }

        // 강조 차로 띠
        val highlighted = m.highlight.filter { it in 0 until n }.ifEmpty { listOf(n / 2) }
        for (i in 0 until n) {
            if (i in highlighted) {
                val lane = Path().apply {
                    moveTo(xAt(i, 1f), bottom)
                    lineTo(xAt(i, 0.12f), vanishingY + drawH * 0.12f)
                    lineTo(xAt(i + 1, 0.12f), vanishingY + drawH * 0.12f)
                    lineTo(xAt(i + 1, 1f), bottom)
                    close()
                }
                canvas.drawPath(lane, highlightPaint)
            }
        }
        // 차선 구분선(점선)
        for (i in 1 until n) {
            canvas.drawLine(xAt(i, 1f), bottom, xAt(i, 0.10f), vanishingY + drawH * 0.10f, laneLinePaint)
        }

        // 강조 차로 위 진행 화살표(▲) — 흐르는 chevron 2개
        for (i in highlighted) {
            val laneCxBottom = (xAt(i, 1f) + xAt(i + 1, 1f)) / 2f
            val laneCxTop = (xAt(i, 0.35f) + xAt(i + 1, 0.35f)) / 2f
            val s = (halfBottom / n) * 0.42f
            for (k in 0..1) {
                val t = 0.72f - k * 0.26f
                val ax = laneCxTop + (laneCxBottom - laneCxTop) * ((t - 0.35f) / 0.65f)
                val ay = vanishingY + drawH * t
                val scale = 0.7f + (1f - t) * 0.0f + tAdjust(t)
                drawChevron(canvas, ax, ay, s * scale, arrowPaint)
            }
        }

        // 분기 도로 — IC/JC 진출·좌우회전·유턴
        if (m.branchSide != "straight" || m.junction) {
            val side = if (m.branchSide == "left") -1f else 1f
            val splitY = top + drawH * 0.52f
            val startX = cx + side * halfBottom * 0.55f
            val endX = cx + side * w * 0.40f
            val endY = top + drawH * 0.08f
            val branch = Path().apply {
                moveTo(startX, splitY + drawH * 0.22f)
                quadTo(startX + side * w * 0.05f, splitY, endX, endY)
            }
            canvas.drawPath(branch, greenStrokePaint)
            if (m.maneuver == "uturn" || m.branchSide == "left") {
                // 유턴/좌회전은 왼쪽으로 도는 화살표 방향을 덧붙인다
                val turn = Path().apply {
                    moveTo(endX, endY)
                    lineTo(endX - side * 6f * density, endY + 10f * density)
                    lineTo(endX + side * 6f * density, endY + 10f * density)
                    close()
                }
                canvas.drawPath(turn, greenPaint)
            } else {
                val head = Path().apply {
                    moveTo(endX, endY - 4f * density)
                    lineTo(endX - 8f * density, endY + 12f * density)
                    lineTo(endX + 8f * density, endY + 12f * density)
                    close()
                }
                canvas.drawPath(head, greenPaint)
            }
        }
    }

    private fun tAdjust(t: Float): Float = 1f - (t - 0.4f).coerceIn(0f, 0.4f) * 0.6f

    private fun drawChevron(canvas: Canvas, x: Float, y: Float, s: Float, paint: Paint) {
        val p = Path().apply {
            moveTo(x, y - s)
            lineTo(x - s * 0.72f, y + s * 0.45f)
            lineTo(x, y + s * 0.05f)
            lineTo(x + s * 0.72f, y + s * 0.45f)
            close()
        }
        canvas.drawPath(p, paint)
    }

    private fun ellipsize(text: String, paint: Paint, maxW: Float): String {
        if (paint.measureText(text) <= maxW) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxW) end--
        // v6.0 L5-07: 서로게이트 쌍 중간 절단 방지
        if (end > 0 && Character.isHighSurrogate(text[end - 1])) end--
        return text.substring(0, end) + "…"
    }
}
