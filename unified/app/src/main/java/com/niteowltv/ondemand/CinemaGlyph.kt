package com.niteowltv.ondemand

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader

/** On Demand only. Paths and finishes share the same 88-unit focus circle at every density. */
internal object CinemaIcons {
    private fun vector(block: Path.() -> Unit) = Path().apply(block)
    private fun pen(width: Float = 0f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        if (width > 0f) {
            style = Paint.Style.STROKE
            strokeWidth = width
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
    }

    private val halo = pen().apply {
        shader = RadialGradient(0f, 0f, 65f,
            intArrayOf(0xa308090b.toInt(), 0x95101316.toInt(), 0x8c30271b.toInt(),
                0x725c421e, 0x9bfac55d.toInt(), 0x54d59630, 0x1ba9792c, 0x00a9792c),
            floatArrayOf(0f, .32f, .49f, .595f, .653f, .69f, .815f, 1f), Shader.TileMode.CLAMP)
    }
    private val ring = pen(3f).apply {
        shader = LinearGradient(-23f, -42f, 10f, 43f,
            intArrayOf(0xffffedba.toInt(), 0xffffd982.toInt(), 0xfff5c061.toInt(), 0xffffdc8c.toInt()),
            floatArrayOf(0f, .38f, .75f, 1f), Shader.TileMode.CLAMP)
    }
    private val silver = LinearGradient(0f, -21f, 0f, 21f,
        intArrayOf(0xffbabdc0.toInt(), 0xfffafbfc.toInt(), 0xffccd0d4.toInt(), 0xfff1f1f1.toInt(), 0xffafb4b9.toInt()),
        floatArrayOf(0f, .23f, .58f, .82f, 1f), Shader.TileMode.CLAMP)
    private val stroke = pen(2.3f).apply { shader = silver }
    private val fine = pen(1.8f).apply { shader = silver }
    private val fill = pen().apply { shader = silver }
    private val face = pen().apply {
        shader = LinearGradient(0f, -16f, 0f, 16f,
            intArrayOf(0xffa8aaac.toInt(), 0xffe5e7e8.toInt(), 0xffffffff.toInt(),
                0xffd3d4d5.toInt(), 0xff888b8e.toInt(), 0xffbebfc0.toInt()),
            floatArrayOf(0f, .08f, .31f, .55f, .91f, 1f), Shader.TileMode.CLAMP)
    }
    private val bead = pen().apply {
        shader = LinearGradient(0f, -4f, 0f, 4f,
            intArrayOf(0xffb6b8ba.toInt(), 0xffffffff.toInt(), 0xffd4d6d8.toInt(), 0xff7f8489.toInt()),
            floatArrayOf(0f, .26f, .58f, 1f), Shader.TileMode.CLAMP)
    }
    private val edge = pen(4.1f).apply { color = 0x77000000 }
    private val recess = pen(1.8f).apply { color = 0xa9000000.toInt() }

    private val pause = vector {
        addRoundRect(-13f, -15.7f, -3.4f, 15.7f, 1.3f, 1.3f, Path.Direction.CW)
        addRoundRect(3.4f, -15.7f, 13f, 15.7f, 1.3f, 1.3f, Path.Direction.CW)
    }
    private val play = vector {
        moveTo(-10.8f, -13.9f)
        quadTo(-10.8f, -17.5f, -7.8f, -15.7f)
        lineTo(15.5f, -1.9f)
        quadTo(18.6f, 0f, 15.5f, 1.9f)
        lineTo(-7.8f, 15.7f)
        quadTo(-10.8f, 17.5f, -10.8f, 13.9f)
        close()
    }
    private val seek = vector { addArc(-19f, -15.8f, 19f, 22.2f, 180f, -263f) }
    private val tip = vector {
        moveTo(-9f, -15.8f)
        lineTo(1.6f, -23.3f)
        lineTo(1.6f, -8.3f)
        close()
    }
    // Keep the digits upright when mirroring the arrow. No dependency on a particular system font.
    private val ten = vector {
        moveTo(-7.8f, -.9f)
        lineTo(-4.7f, -3.2f)
        lineTo(-4.7f, 9.4f)
        addRoundRect(.3f, -3.2f, 8.3f, 9.4f, 4f, 4f, Path.Direction.CW)
    }
    private val audio = vector {
        moveTo(-19.8f, -5.6f)
        lineTo(-12.6f, -5.6f)
        lineTo(-3.7f, -13.1f)
        lineTo(-3.7f, 13.1f)
        lineTo(-12.6f, 5.6f)
        lineTo(-19.8f, 5.6f)
        close()
        moveTo(4f, -7.3f)
        cubicTo(10.1f, -3.6f, 10.1f, 3.6f, 4f, 7.3f)
        moveTo(10.9f, -14.1f)
        cubicTo(21f, -7.6f, 21f, 7.6f, 10.9f, 14.1f)
    }
    private val subtitles = vector {
        moveTo(-16.5f, -14f)
        lineTo(16.5f, -14f)
        quadTo(21f, -14f, 21f, -9.5f)
        lineTo(21f, 7.2f)
        quadTo(21f, 11.7f, 16.5f, 11.7f)
        lineTo(5.3f, 11.7f)
        lineTo(0f, 17.3f)
        lineTo(-5.3f, 11.7f)
        lineTo(-16.5f, 11.7f)
        quadTo(-21f, 11.7f, -21f, 7.2f)
        lineTo(-21f, -9.5f)
        quadTo(-21f, -14f, -16.5f, -14f)
        close()
        moveTo(-12f, -5f)
        lineTo(12f, -5f)
        moveTo(-12f, 3f)
        lineTo(9f, 3f)
    }
    private val episodes = vector {
        moveTo(-20.5f, -8.3f)
        lineTo(0f, -17.5f)
        lineTo(20.5f, -8.3f)
        lineTo(0f, .9f)
        close()
        moveTo(-20.5f, .2f)
        lineTo(0f, 9.4f)
        lineTo(20.5f, .2f)
        moveTo(-20.5f, 8.6f)
        lineTo(0f, 17.8f)
        lineTo(20.5f, 8.6f)
    }
    private val next = vector {
        moveTo(-14.8f, -13.5f)
        lineTo(6.9f, 0f)
        lineTo(-14.8f, 13.5f)
        close()
        moveTo(13.7f, -13.5f)
        lineTo(13.7f, 13.5f)
    }
    private val sources = vector {
        moveTo(-13f, 10.7f)
        lineTo(-17.2f, 10.7f)
        quadTo(-21.4f, 10.7f, -21.4f, 6.5f)
        lineTo(-21.4f, -10.5f)
        quadTo(-21.4f, -15f, -17.2f, -15f)
        lineTo(17.2f, -15f)
        quadTo(21.4f, -15f, 21.4f, -10.5f)
        lineTo(21.4f, 6.5f)
        quadTo(21.4f, 10.7f, 17.2f, 10.7f)
        lineTo(13f, 10.7f)
        moveTo(-9f, 4.4f)
        lineTo(0f, -4.5f)
        lineTo(9f, 4.4f)
        moveTo(0f, -4.5f)
        lineTo(0f, 16.3f)
        moveTo(-5f, 16.3f)
        lineTo(5f, 16.3f)
    }
    private val skip = vector {
        moveTo(-17.4f, -12.3f)
        lineTo(-5.2f, 0f)
        lineTo(-17.4f, 12.3f)
        moveTo(-1.5f, -12.3f)
        lineTo(10.7f, 0f)
        lineTo(-1.5f, 12.3f)
        moveTo(17.5f, -12.3f)
        lineTo(17.5f, 12.3f)
    }
    private val cast = vector {
        moveTo(-20.5f, -7.8f)
        lineTo(-20.5f, -11.4f)
        quadTo(-20.5f, -15.2f, -16.7f, -15.2f)
        lineTo(16.7f, -15.2f)
        quadTo(20.5f, -15.2f, 20.5f, -11.4f)
        lineTo(20.5f, 11.4f)
        quadTo(20.5f, 15.2f, 16.7f, 15.2f)
        lineTo(2.5f, 15.2f)
        addArc(-37.3f, -1.6f, -3.7f, 32f, -90f, 90f)
        addArc(-30.2f, 5.5f, -10.8f, 24.9f, -90f, 90f)
        addCircle(-19.3f, 14f, 1.4f, Path.Direction.CW)
    }
    private val more = vector {
        addCircle(-14f, 0f, 4.1f, Path.Direction.CW)
        addCircle(0f, 0f, 4.1f, Path.Direction.CW)
        addCircle(14f, 0f, 4.1f, Path.Direction.CW)
    }

    private fun etched(canvas: Canvas, path: Path) {
        canvas.drawPath(path, edge)
        canvas.drawPath(path, stroke)
    }

    fun draw(canvas: Canvas, code: String, cx: Float, cy: Float, diameter: Float, focused: Boolean) {
        if (diameter <= 0f) return
        val restore = canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(diameter / 88f, diameter / 88f)
        if (focused) {
            canvas.drawCircle(0f, 0f, 65f, halo)
            canvas.drawCircle(0f, 0f, 42.5f, ring)
        }
        // Captioned controls have a smaller focus circle to leave room for text.
        // Preserve the visual weight of the thin strokes beside the filled play button.
        if (code != "play" && code != "pause") canvas.scale(1.24f, 1.24f)
        when (code) {
            "pause", "play" -> {
                val shape = if (code == "play") play else pause
                canvas.drawPath(shape, recess)
                canvas.drawPath(shape, face)
            }
            "rewind", "forward" -> {
                val flip = canvas.save()
                if (code == "forward") canvas.scale(-1f, 1f)
                etched(canvas, seek)
                canvas.drawPath(tip, recess)
                canvas.drawPath(tip, fill)
                canvas.restoreToCount(flip)
                canvas.drawPath(ten, edge)
                canvas.drawPath(ten, fine)
            }
            "audio" -> etched(canvas, audio)
            "subtitles" -> etched(canvas, subtitles)
            "episodes" -> etched(canvas, episodes)
            "next" -> etched(canvas, next)
            "sources" -> etched(canvas, sources)
            "cast" -> etched(canvas, cast)
            "skip" -> etched(canvas, skip)
            else -> {
                canvas.drawPath(more, recess)
                canvas.drawPath(more, bead)
            }
        }
        canvas.restoreToCount(restore)
    }
}
