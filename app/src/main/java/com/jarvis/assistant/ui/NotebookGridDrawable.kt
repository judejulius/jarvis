package com.jarvis.assistant.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.drawable.Drawable

/** Subtle notebook graph-paper texture used behind the scrapbook-style Marcos screens. */
class NotebookGridDrawable(private val density: Float) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(11, 16, 13) }
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(31, 46, 34)
        strokeWidth = dp(1f)
    }
    private val majorGrid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(39, 56, 40)
        strokeWidth = dp(1f)
    }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(17, 29, 16)
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        canvas.drawRect(b, fill)
        // A soft olive haze near the top gives the paper a little depth without obscuring text.
        glow.shader = android.graphics.RadialGradient(
            b.centerX().toFloat(), b.top.toFloat(), b.width() * 0.88f,
            intArrayOf(Color.rgb(27, 39, 19), Color.rgb(11, 16, 13), Color.rgb(11, 16, 13)),
            floatArrayOf(0f, 0.58f, 1f), android.graphics.Shader.TileMode.CLAMP,
        )
        canvas.drawRect(b, glow)
        glow.shader = null

        val step = dp(44f)
        val firstX = b.left + (step - b.left % step) % step
        val firstY = b.top + (step - b.top % step) % step
        var index = 0
        var x = firstX
        while (x <= b.right) {
            canvas.drawLine(x.toFloat(), b.top.toFloat(), x.toFloat(), b.bottom.toFloat(), if (index % 4 == 0) majorGrid else grid)
            x += step
            index++
        }
        index = 0
        var y = firstY
        while (y <= b.bottom) {
            canvas.drawLine(b.left.toFloat(), y.toFloat(), b.right.toFloat(), y.toFloat(), if (index % 4 == 0) majorGrid else grid)
            y += step
            index++
        }
    }

    override fun setAlpha(alpha: Int) {
        fill.alpha = alpha
        grid.alpha = alpha
        majorGrid.alpha = alpha
        glow.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fill.colorFilter = colorFilter
        grid.colorFilter = colorFilter
        majorGrid.colorFilter = colorFilter
        invalidateSelf()
    }

    @Suppress("DEPRECATION")
    override fun getOpacity(): Int = android.graphics.PixelFormat.OPAQUE

    private fun dp(value: Float): Int = (value * density).toInt().coerceAtLeast(1)
}
