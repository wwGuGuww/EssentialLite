package com.uygar.essentiallite

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/** Thin line icons for the pop-up, drawn on a 24 x 24 grid. */
class LineIcon(ctx: Context, private val kind: Kind, color: Int = Ui.WHITE, private val sizeDp: Int = 22) : View(ctx) {

    enum class Kind { SHOT, NOTE, VOICE, AI, CLOSE, BACK, PIN, ARROW }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = 1.7f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val side = (sizeDp * resources.displayMetrics.density).toInt()
        setMeasuredDimension(side, side)
    }

    override fun onDraw(canvas: Canvas) {
        val s = minOf(width, height) / 24f
        canvas.save()
        canvas.translate((width - 24 * s) / 2f, (height - 24 * s) / 2f)
        canvas.scale(s, s)
        val p = Path()
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
            p.moveTo(x1, y1)
            p.lineTo(x2, y2)
        }
        fun poly(vararg v: Float) {
            p.moveTo(v[0], v[1])
            for (i in 2 until v.size step 2) p.lineTo(v[i], v[i + 1])
        }
        when (kind) {
            Kind.SHOT -> {
                poly(4f, 9f, 4f, 4f, 9f, 4f)
                poly(15f, 4f, 20f, 4f, 20f, 9f)
                poly(20f, 15f, 20f, 20f, 15f, 20f)
                poly(9f, 20f, 4f, 20f, 4f, 15f)
                p.addCircle(12f, 12f, 3f, Path.Direction.CW)
            }
            Kind.NOTE -> {
                poly(4f, 20f, 5f, 15.5f, 16f, 4.5f, 19.5f, 8f, 8.5f, 19f, 4f, 20f)
                line(13.5f, 7f, 17f, 10.5f)
            }
            Kind.VOICE -> {
                p.addRoundRect(9f, 3f, 15f, 14f, 3f, 3f, Path.Direction.CW)
                p.moveTo(5.5f, 11f)
                p.arcTo(5.5f, 4.5f, 18.5f, 17.5f, 180f, -180f, false)
                line(12f, 17.5f, 12f, 21f)
            }
            Kind.AI -> {
                p.moveTo(12f, 3f)
                p.quadTo(13.2f, 10.8f, 21f, 12f)
                p.quadTo(13.2f, 13.2f, 12f, 21f)
                p.quadTo(10.8f, 13.2f, 3f, 12f)
                p.quadTo(10.8f, 10.8f, 12f, 3f)
            }
            Kind.CLOSE -> {
                line(6f, 6f, 18f, 18f)
                line(18f, 6f, 6f, 18f)
            }
            Kind.BACK -> poly(15f, 5f, 8f, 12f, 15f, 19f)
            Kind.PIN -> {
                poly(8f, 4f, 16f, 4f, 15f, 10f, 18f, 14f, 6f, 14f, 9f, 10f, 8f, 4f)
                line(12f, 14f, 12f, 21f)
            }
            Kind.ARROW -> poly(9f, 6f, 15f, 12f, 9f, 18f)
        }
        canvas.drawPath(p, paint)
        canvas.restore()
    }
}
