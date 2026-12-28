package com.niteowltv.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.graphics.PathParser

/** Guide controls are drawn at their measured output size; no text is part of a bitmap. */
internal class GuideChrome private constructor(
    context: Context,
    private val accessibleLabel: String,
    private val caption: String,
    private val footer: Boolean
) : View(context) {
    companion object {
        private const val SURFACE = 0xff130e1c.toInt()
        private const val PRESSED = 0xff251b32.toInt()
        private const val BORDER = 0xff362b43.toInt()
        private const val GOLD = 0xffd9b775.toInt()
        private const val TEXT = 0xffeee9f3.toInt()
        private const val ICON = 0xffb9a7cd.toInt()

        private val paths: Map<String, Path?> by lazy {
            mapOf(
                "All Channels" to "M3,3 H10 V10 H3 Z M14,3 H21 V10 H14 Z M3,14 H10 V21 H3 Z M14,14 H21 V21 H14 Z",
                "Favorites" to "M12,2 L15,8.5 L22,9.5 L17,14.5 L18.2,21.5 L12,18.1 L5.8,21.5 L7,14.5 L2,9.5 L9,8.5 Z",
                "Recent" to "M12,3 A9,9 0,1 1,3,12 A9,9 0,1 1,12,3 M12,6 V12 L17,15",
                "Sports" to "M21,12 A9,9 0,1 1,3,12 A9,9 0,1 1,21,12 M6,5 Q11,9 6,19 M18,5 Q13,9 18,19 M3,12 H21",
                "Movies" to "M3,8 H21 V21 H3 Z M3,8 L2,3 L20,1 L21,6 Z M7,2.4 L10,7 M14,1.7 L17,6.5 M3,12 H21",
                "News" to "M3,4 H18 V20 H3 Z M18,8 H22 V18 Q22,20 20,20 H18 M6,7 H15 M6,11 H10 V15 H6 Z M13,11 H15 M13,15 H15 M6,18 H15",
                "Kids" to "M12,3 A9,9 0,1 1,3,12 A9,9 0,1 1,12,3 M8,9 V9.3 M16,9 V9.3 M7.5,14 Q12,19 16.5,14",
                "Local" to "M12,22 Q3,13 3,9 A9,9 0,0 1,21,9 Q21,13 12,22 Z M15,9 A3,3 0,1 1,9,9 A3,3 0,1 1,15,9",
                "A - Z" to "M4,4 H20 M4,9 H16 M4,14 H12 M4,19 H8 M18,12 V21 M14,17 L18,21 L22,17",
                "Select" to "M12,3 A9,9 0,1 1,3,12 A9,9 0,1 1,12,3 M8,12 L11,15 L17,9",
                "Back" to "M10,5 L3,12 L10,19 M3,12 H21",
                "Info" to "M12,2 A10,10 0,1 1,12,22 A10,10 0,1 1,12,2 M12,11 V17 M12,7 V7.3",
                "Change date" to "M3,5 H21 V21 H3 Z M3,10 H21 M7,2 V7 M17,2 V7 M7,14 H10 M14,14 H17 M7,18 H10",
                "Previous day" to "M15,4 L7,12 L15,20",
                "Next day" to "M9,4 L17,12 L9,20",
                "Live now" to "M12,2 A10,10 0,1 1,12,22 A10,10 0,1 1,12,2 M10,7 L17,12 L10,17 Z",
                "Recording" to "M12,3 A9,9 0,1 1,3,12 A9,9 0,1 1,12,3 M16,12 A4,4 0,1 1,8,12 A4,4 0,1 1,16,12",
                "Reminder" to "M5,17 H19 L17,14 V9 A5,5 0,0 0,7,9 V14 Z M10,20 Q12,23 14,20 M12,2 V4"
            ).mapValues { PathParser.createPathFromPathData(it.value) }
        }

        fun category(context: Context, name: String, click: () -> Unit) =
            GuideChrome(context, name, name, false).apply { setOnClickListener { click() } }

        fun footer(context: Context, name: String, click: () -> Unit): GuideChrome {
            val short = when (name) {
                "Add to Favorites" -> "Favorites"
                "Change date" -> "Date"
                "Previous day" -> "Prev day"
                else -> name
            }
            return GuideChrome(context, name, short, true).apply { setOnClickListener { click() } }
        }
    }

    private val shape = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val box = RectF()
    private val path = paths[if (accessibleLabel == "Add to Favorites") "Favorites" else accessibleLabel]
    private var iconSize = 0f
    private var iconX = 0f
    private var iconY = 0f
    private var textX = 0f
    private var textBaseline = 0f
    private var corner = 0f
    private var outline = 1f

    init {
        isFocusable = true
        isClickable = true
        contentDescription = accessibleLabel
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = accessibilityClassName
        info.text = caption
        info.contentDescription = accessibleLabel
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val height = h.toFloat()
        val gutter = maxOf(2f, height * .045f)
        box.set(gutter, gutter, w - gutter, h - gutter)
        corner = height * .065f
        outline = maxOf(1f, height * .014f)
        text.textSize = height * if (footer) .275f else .31f
        iconSize = if (path == null) 0f else height * .35f
        var gap = if (path == null) 0f else height * .11f
        val contentWidth = (w - gutter * 2 - height * .20f).coerceAtLeast(0f)
        val measured = text.measureText(caption)
        val fit = minOf(1f, contentWidth / (measured + iconSize + gap).coerceAtLeast(1f))
        text.textSize *= fit
        iconSize *= fit
        gap *= fit
        iconX = (w - text.measureText(caption) - iconSize - gap) / 2
        iconY = (h - iconSize) / 2
        textX = iconX + iconSize + gap
        textBaseline = h / 2f - (text.ascent() + text.descent()) / 2
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        val focused = hasFocus() && hasWindowFocus() && !isInTouchMode
        shape.style = Paint.Style.FILL
        shape.color = if(focused || isPressed) EliteMetal.raised else EliteMetal.surface
        canvas.drawRoundRect(box, corner, corner, shape)
        shape.style = Paint.Style.STROKE
        shape.strokeWidth = if (focused) maxOf(2f, height * .035f) else outline
        shape.color = if(focused)EliteMetal.gold else EliteMetal.edge
        canvas.drawRoundRect(box, corner, corner, shape)
        if (path != null && iconSize > 0f) {
            canvas.save()
            canvas.translate(iconX, iconY)
            canvas.scale(iconSize / 24f, iconSize / 24f)
            shape.strokeWidth = 1.7f
            shape.color = if(focused)EliteMetal.gold else EliteMetal.gray
            canvas.drawPath(path, shape)
            canvas.restore()
        }
        text.color = if (focused) Color.WHITE else TEXT
        text.alpha = if (isEnabled) 255 else 120
        canvas.drawText(caption, textX, textBaseline, text)
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onFocusChanged(gain: Boolean, direction: Int, previous: Rect?) {
        super.onFocusChanged(gain, direction, previous)
        invalidate()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        invalidate()
    }
}
