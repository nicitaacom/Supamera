package com.nicitaacom.supamera

import android.graphics.*
import android.os.Bundle
import android.view.*

// An opaque, synthetic subject to measure UI placement. Never starts the camera.
class LayoutActivity : MainActivity() {
    override var decoration = Season.NEW_YEAR

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setTurnScreenOn(true)
        setShowWhenLocked(true)
        finder.visibility = View.INVISIBLE
        val root = finder.parent as ViewGroup
        val background =
            object : View(this) {
                override fun onDraw(canvas: Canvas) {
                    val w = width.toFloat()
                    val h = height.toFloat()
                    val p = Paint(Paint.ANTI_ALIAS_FLAG)
                    p.shader =
                        LinearGradient(
                            0f,
                            0f,
                            0f,
                            h * .65f,
                            intArrayOf(0xff316a78.toInt(), 0xffa4c7c7.toInt(), 0xffeca780.toInt()),
                            null,
                            Shader.TileMode.CLAMP,
                        )
                    canvas.drawRect(0f, 0f, w, h, p)
                    p.shader = null
                    p.color = 0xffffdc9c.toInt()
                    canvas.drawCircle(w * .35f, h * .422f, w * .094f, p)
                    for (i in 0..3) {
                        p.color =
                            listOf(
                                0xff789191.toInt(),
                                0xff466774.toInt(),
                                0xff25444c.toInt(),
                                0xff182b31.toInt(),
                            )[i]
                        val path = Path()
                        path.moveTo(0f, h)
                        for (x in 0..width) {
                            val y =
                                h *
                                    (.51 +
                                        i * .082 +
                                        .084 * kotlin.math.sin(x * 5.0 / w + i * 2) +
                                        .014 * kotlin.math.cos(x * 28.0 / w + i * 27) +
                                        .003 * kotlin.math.sin(x * 228.0 / w + i))
                            path.lineTo(x.toFloat(), y.toFloat())
                        }
                        path.lineTo(w, h)
                        path.close()
                        canvas.drawPath(path, p)
                    }
                }
            }
        root.addView(background, 0, finder.layoutParams)
        finder.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            background.layoutParams = finder.layoutParams
        }
    }

    override fun openLens() {}

    override fun refreshThumb() {}
}
