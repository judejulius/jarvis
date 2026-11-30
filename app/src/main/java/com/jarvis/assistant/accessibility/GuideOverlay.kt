package com.jarvis.assistant.accessibility

import android.accessibilityservice.AccessibilityService
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView

/** A touch-through outline in screen coordinates, with the hint on the other side of the screen. */
internal class GuideOverlay(private val service: AccessibilityService) {
    private val main = Handler(Looper.getMainLooper())
    private val wm = service.getSystemService(WindowManager::class.java)
    private val density = service.resources.displayMetrics.density
    private var layer: FrameLayout? = null
    private var bounds: Rect? = null
    private var instruction = 0
    @Volatile private var closed = false

    fun show(target: Rect?, text: Int) {
        main.post {
            if (closed || JarvisAccessibilityService.instance !== service) return@post
            if (instruction == text && bounds == target) return@post
            bounds = target
            instruction = text
            val root = layer ?: FrameLayout(service).also {
                val params = WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT)
                params.title = "Jarvis Settings guide"
                try {
                    wm.addView(it, params)
                } catch (_: WindowManager.BadTokenException) {
                    return@post
                }
                layer = it
            }
            root.removeAllViews()
            root.addView(object : View(service) {
                private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
                override fun onDraw(canvas: Canvas) {
                    val box = RectF(target ?: return)
                    val origin = IntArray(2)
                    getLocationOnScreen(origin)
                    box.offset(-origin[0].toFloat(), -origin[1].toFloat())
                    box.inset(2 * density, 2 * density)
                    pen.color = Color.BLACK
                    pen.strokeWidth = 6 * density
                    canvas.drawRoundRect(box, 8 * density, 8 * density, pen)
                    pen.color = Color.CYAN
                    pen.strokeWidth = 3 * density
                    canvas.drawRoundRect(box, 8 * density, 8 * density, pen)
                }
            })
            val gap = (16 * density).toInt()
            val nearBottom = target != null && target.centerY() > service.resources.displayMetrics.heightPixels / 2
            val placement = FrameLayout.LayoutParams(-1, -2, if (nearBottom) Gravity.TOP else Gravity.BOTTOM)
            placement.setMargins(gap, gap * 5, gap, gap * 3)
            root.addView(TextView(service).apply {
                setText(text)
                textSize = 17f
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.rgb(24, 34, 42))
                setPadding(gap, gap, gap, gap)
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            }, placement)
        }
    }

    fun hide() {
        main.post {
            layer?.let { if (it.isAttachedToWindow) wm.removeViewImmediate(it) }
            layer = null
            instruction = 0
        }
    }

    fun close() {
        closed = true
        hide()
    }
}
