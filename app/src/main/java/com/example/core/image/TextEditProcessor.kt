package com.example.core.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.example.data.TextEditRegion
import com.example.data.TextAlignment
import com.example.data.TextInk
import kotlin.math.roundToInt

/** Replaces OCR/manual text rectangles without modifying the caller's bitmap. */
object TextEditProcessor {
    fun render(source: Bitmap, edits: List<TextEditRegion>): Bitmap {
        val active = edits.filter { it.modified }
        if (active.isEmpty()) return source.copy(Bitmap.Config.ARGB_8888, false)
        val w = source.width
        val h = source.height
        val maskPixels = IntArray(w * h)
        val boxes = active.map { edit ->
            require(edit.box.left.isFinite() && edit.box.top.isFinite() &&
                edit.box.right.isFinite() && edit.box.bottom.isFinite()) { "文字选区无效" }
            val left = (edit.box.left * w).roundToInt().coerceIn(0, w - 1)
            val top = (edit.box.top * h).roundToInt().coerceIn(0, h - 1)
            val right = (edit.box.right * w).roundToInt().coerceIn(left + 1, w)
            val bottom = (edit.box.bottom * h).roundToInt().coerceIn(top + 1, h)
            require(right - left >= 2 && bottom - top >= 2) { "文字选区太小" }
            for (y in top until bottom) {
                maskPixels.fill(Color.WHITE, y * w + left, y * w + right)
            }
            intArrayOf(left, top, right, bottom)
        }
        require(maskPixels.count { it != 0 } < maskPixels.size * 3 / 10) {
            "选区过大，请缩小文字范围并保留背景参考"
        }
        val mask = Bitmap.createBitmap(maskPixels, w, h, Bitmap.Config.ARGB_8888)
        val filled = try {
            ImageProcessors.applyInpainting(source, mask, 24)
        } finally {
            mask.recycle()
        }
        val result = filled.copy(Bitmap.Config.ARGB_8888, true)
        filled.recycle()
        val canvas = Canvas(result)
        active.zip(boxes).forEach { (edit, box) ->
            if (edit.replacementText.isEmpty()) return@forEach
            val (left, top, right, bottom) = box
            val background = source.getPixel((left - 2).coerceAtLeast(0),
                ((top + bottom) / 2).coerceIn(0, h - 1))
            val luminance = (Color.red(background) * 299 + Color.green(background) * 587 +
                Color.blue(background) * 114) / 1000
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = when (edit.ink) {
                    TextInk.AUTO -> if (luminance > 140) Color.BLACK else Color.WHITE
                    TextInk.BLACK -> Color.BLACK
                    TextInk.WHITE -> Color.WHITE
                }
                typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                textSize = ((bottom - top) * 0.72f * edit.fontScale.coerceIn(0.5f, 1.5f)).coerceAtLeast(2f)
            }
            val maxWidth = (right - left - 2).coerceAtLeast(1).toFloat()
            val measured = paint.measureText(edit.replacementText)
            if (measured > maxWidth) paint.textSize *= maxWidth / measured
            val metrics = paint.fontMetrics
            val baseline = (top + bottom) / 2f - (metrics.ascent + metrics.descent) / 2f
            canvas.save()
            canvas.clipRect(left, top, right, bottom)
            val x = when (edit.alignment) {
                TextAlignment.LEFT -> left + 1f
                TextAlignment.CENTER -> left + (right - left - paint.measureText(edit.replacementText)) / 2f
                TextAlignment.RIGHT -> right - 1f - paint.measureText(edit.replacementText)
            }
            canvas.drawText(edit.replacementText, x, baseline, paint)
            canvas.restore()
        }
        return result
    }
}
