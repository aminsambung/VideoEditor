package com.aminsambung.fotostudio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

sealed interface MarkItem

data class Stroke(val pts: List<PointF>, val color: Int, val width: Float, val alpha: Int) : MarkItem

data class ShapeItem(
    val kind: String,
    val x1: Float, val y1: Float, val x2: Float, val y2: Float,
    val color: Int, val width: Float
) : MarkItem

data class TextItem(
    val text: String, val x: Float, val y: Float, val color: Int, val size: Float
) : MarkItem

object Markup {
    fun draw(c: Canvas, w: Float, h: Float, items: List<MarkItem>) {
        val m = min(w, h)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (item in items) {
            when (item) {
                is Stroke -> {
                    p.reset(); p.isAntiAlias = true
                    p.style = Paint.Style.STROKE
                    p.strokeCap = Paint.Cap.ROUND
                    p.strokeJoin = Paint.Join.ROUND
                    p.strokeWidth = item.width * m
                    p.color = item.color
                    p.alpha = item.alpha
                    if (item.pts.size == 1) {
                        p.style = Paint.Style.FILL
                        c.drawCircle(item.pts[0].x * w, item.pts[0].y * h, item.width * m / 2f, p)
                    } else if (item.pts.size > 1) {
                        val path = Path()
                        path.moveTo(item.pts[0].x * w, item.pts[0].y * h)
                        for (i in 1 until item.pts.size) path.lineTo(item.pts[i].x * w, item.pts[i].y * h)
                        c.drawPath(path, p)
                    }
                }
                is ShapeItem -> {
                    p.reset(); p.isAntiAlias = true
                    p.style = Paint.Style.STROKE
                    p.strokeCap = Paint.Cap.ROUND
                    p.strokeJoin = Paint.Join.ROUND
                    p.strokeWidth = item.width * m
                    p.color = item.color
                    val x1 = item.x1 * w; val y1 = item.y1 * h
                    val x2 = item.x2 * w; val y2 = item.y2 * h
                    when (item.kind) {
                        "line" -> c.drawLine(x1, y1, x2, y2, p)
                        "arrow" -> {
                            c.drawLine(x1, y1, x2, y2, p)
                            val ang = atan2(y2 - y1, x2 - x1)
                            val len = item.width * m * 5f + 12f
                            for (d in listOf(0.5f, -0.5f)) {
                                c.drawLine(
                                    x2, y2,
                                    x2 - len * cos(ang + d), y2 - len * sin(ang + d), p
                                )
                            }
                        }
                        "rect" -> c.drawRect(
                            minOf(x1, x2), minOf(y1, y2), maxOf(x1, x2), maxOf(y1, y2), p
                        )
                        "oval" -> c.drawOval(
                            RectF(minOf(x1, x2), minOf(y1, y2), maxOf(x1, x2), maxOf(y1, y2)), p
                        )
                    }
                }
                is TextItem -> {
                    p.reset(); p.isAntiAlias = true
                    p.style = Paint.Style.FILL
                    p.textAlign = Paint.Align.CENTER
                    p.textSize = item.size * m
                    p.color = item.color
                    p.setShadowLayer(item.size * m * 0.08f, 0f, 0f, 0xAA000000.toInt())
                    c.drawText(item.text, item.x * w, item.y * h + p.textSize / 3f, p)
                }
            }
        }
    }

    fun render(src: Bitmap, items: List<MarkItem>): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        draw(Canvas(out), out.width.toFloat(), out.height.toFloat(), items)
        return out
    }
}
