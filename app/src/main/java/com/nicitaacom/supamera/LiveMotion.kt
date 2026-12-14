package com.nicitaacom.supamera

import android.content.Context
import java.io.Closeable
import kotlin.math.*

// Three reusable surfaces: the current pair plus one incoming camera frame.
// Sampling and pan estimation stay on the GPU. New camera frames can replace a pending
// one, so slow screens never accumulate a queue of old pictures.
internal class LiveMotion(context: Context) : Closeable {
    private val flow = context.shader("live_flow")
    private val minimum = context.shader("live_min")
    private val warp = context.shader("live_pan")
    private var frames = emptyArray<Frame>()
    private val candidates = Frame(64, 64)
    private val groups = Frame(8, 8)
    private var pan = Frame(1, 1)
    private var pendingPan = Frame(1, 1)
    private var panReady = false
    private var older = 0
    private var latest = 1
    private var pending = 2
    private var ready = false
    private var inputNs = 0L
    private var lastNs = 0L
    private var step = 0
    private var steps = 0
    private var lastVsync = 0L
    private var remainder = 0.0
    private var period = 0L
    private var slowTicks = 0
    private var lastAngle = -1
    private var lastMirror = false
    private var lastGrade: Grade? = null
    val hasWork
        get() = ready || step < steps

    // The last committed camera frame can guide Night when the view is
    // unchanged. Never read the pending render target or an interpolated frame.
    fun stage(w: Int, h: Int, angle: Int, mirror: Boolean, grade: Grade, ns: Long): Int {
        val scale = min(1.0, 1280.0 / max(w, h))
        val x = max(1, (w * scale).roundToInt())
        val y = max(1, (h * scale).roundToInt())
        if (frames.isEmpty() || frames[0].w != x || frames[0].h != y) {
            reset()
            frames.forEach { it.close() }
            frames = Array(3) { Frame(x, y) }
        }
        if (angle != lastAngle || mirror != lastMirror || grade != lastGrade) {
            reset()
            lastAngle = angle
            lastMirror = mirror
            lastGrade = grade
        }
        inputNs = ns
        panReady = false
        ready = true
        frames[pending].target()
        return if (grade.look.night && lastNs > 0L && ns - lastNs in 1..80_000_000L)
            frames[latest].id
        else 0
    }

    fun reset() {
        step = 0
        steps = 0
        ready = false
        lastNs = 0L
        lastVsync = 0L
        remainder = 0.0
        period = 0L
        slowTicks = 0
        panReady = false
    }

    // Submit the expensive match when the exposure arrives. Keep the result
    // separate until the display has finished showing the previous pair.
    fun prepare() {
        val gap = inputNs - lastNs
        if (!ready || lastNs == 0L || gap !in 6_000_000..48_000_000 || gap <= period) return
        match(frames[latest], frames[pending], pendingPan)
        panReady = true
    }

    private fun match(a: Frame, b: Frame, output: Frame) {
        candidates.target()
        flow.use()
        flow.bind("prevFrame", a.id)
        flow.bind("nextFrame", b.id, 1)
        flow.xy("pixel", 1f / a.w, 1f / a.h)
        flow.draw()
        minimum.use()
        groups.target()
        minimum.bind("candidates", candidates.id)
        minimum.draw()
        output.target()
        minimum.bind("candidates", groups.id)
        minimum.draw()
    }

    // Consume every pair at the display cadence. If the screen slows down,
    // skip overdue intermediates instead of delaying new sensor images.
    fun present(w: Int, h: Int, vsync: Long, hz: Int, target: Frame? = null) {
        val elapsed = if (lastVsync != 0L) vsync - lastVsync else 0L
        lastVsync = vsync
        // Follow the intervals Android actually delivers even when battery
        // or thermal limits override the window's preferred refresh rate.
        if (period == 0L) period = 1_000_000_000L / hz
        if (elapsed in 3_000_000L..23_000_000L) {
            if (elapsed > period * 1.6) {
                if (++slowTicks >= 4) {
                    period = elapsed
                    slowTicks = 0
                }
            } else {
                slowTicks = 0
                period = (period * 7 + elapsed) / 8
            }
        }
        val screenPeriod = period
        if (step >= steps && ready) {
            val gap = inputNs - lastNs
            val change = lastNs != 0L && gap in 6_000_000..48_000_000
            lastNs = inputNs
            val spare = older
            older = latest
            latest = pending
            pending = spare
            ready = false
            step = 0
            val ratio = if (change) gap.toDouble() / screenPeriod else 1.0
            val wanted = ratio + remainder
            steps = wanted.roundToInt().coerceIn(1, 8)
            remainder = if (change && ratio > 1 && ratio < 8) wanted - steps else 0.0
            if (steps > 1) {
                if (panReady) {
                    val oldPan = pan
                    pan = pendingPan
                    pendingPan = oldPan
                } else match(frames[older], frames[latest], pan)
            }
        }
        step += if (ready && elapsed > screenPeriod * 1.7) 2 else 1
        val b = frames[latest]
        if (target == null) screen(w, h) else target.target()
        warp.use()
        warp.bind("prevFrame", frames[older].id)
        warp.bind("nextFrame", b.id, 1)
        warp.bind("pan", pan.id, 2)
        warp.xy("pixel", 1f / b.w, 1f / b.h)
        warp.f("gate", lastGrade!!.look.gate.toFloat())
        warp.f("t", min(step, steps).toFloat() / steps)
        warp.draw()
    }

    override fun close() {
        reset()
        frames.forEach { it.close() }
        frames = emptyArray()
        pan.close()
        pendingPan.close()
        groups.close()
        candidates.close()
    }
}
