package com.nicitaacom.supamera

import android.graphics.*
import kotlin.math.hypot

/** Eight iris blades, drawn only over the live viewfinder. */
internal class ShutterIris {
    companion object {
        const val DURATION_MS = 240L
    }

    private val leaf = Path()
    private val metal =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL_AND_STROKE
            strokeWidth = 1.5f
        }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private var radius = 0f

    private fun size(r: Float) {
        radius = r
        leaf.rewind()
        leaf.moveTo(0f, 0f)
        leaf.lineTo(0f, 3 * r)
        leaf.lineTo(2 * r, 2 * r)
        leaf.close()
        metal.shader =
            LinearGradient(
                0f, 0f, .52f * r, .08f * r,
                intArrayOf(0xff3d434d.toInt(), 0xff20242c.toInt(), INK),
                floatArrayOf(0f, .28f, 1f),
                Shader.TileMode.CLAMP,
            )
    }

    fun draw(c: Canvas, w: Float, h: Float, density: Float, accent: Int, progress: Float) {
        if (progress <= 0f || progress >= 1f || w <= 0f || h <= 0f) return
        val r = hypot(w, h) / 2f
        if (r != radius) size(r)

        // Hold the iris shut long enough for a full frame at 60 Hz.
        val ms = progress * DURATION_MS
        val travel =
            when {
                ms < 80f -> ms / 80f
                ms < 100f -> 1f
                else -> (DURATION_MS - ms) / (DURATION_MS - 100f)
            }
        // Accelerate into the snap, then coast back to the open position.
        val closed = travel * (.7f + .3f * travel)
        val gap = radius * (1f - closed)
        // The inner edges of the blades form a regular octagon.
        val halfSide = gap * .41421356f // tan(22.5°)
        c.save()
        c.translate(w / 2, h / 2)
        c.rotate(14f - 30f * closed)
        repeat(8) {
            c.save()
            c.translate(gap, -halfSide)
            c.drawPath(leaf, metal)
            c.restore()
            c.rotate(45f)
        }
        // Draw the edges last so the next blade can't cover its neighbor's highlight.
        repeat(8) {
            edge.color = 0x24ffffff
            edge.strokeWidth = .65f * density
            c.drawLine(gap, halfSide, gap, 2 * radius, edge)
            edge.color = accent
            edge.strokeWidth = 1.1f * density
            if (halfSide > 0) c.drawLine(gap, -halfSide, gap, halfSide, edge)
            c.rotate(45f)
        }
        c.restore()
    }
}
