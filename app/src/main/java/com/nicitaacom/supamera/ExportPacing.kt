package com.nicitaacom.supamera

// The UI reports frames actually presented by the TextureView. Only the
// offline worker waits, and the file's presentation timestamps never change.
internal class ExportPacing {
    private var startMs = 0L
    private var count = 0
    @Volatile private var lastFrameMs = 0L
    @Volatile private var intervalMs = 0L

    fun reset() {
        startMs = 0L
        lastFrameMs = 0L
        count = 0
        intervalMs = 0L
    }

    fun presented(nowMs: Long, displayHz: Float) {
        if (startMs == 0L || nowMs - lastFrameMs > 250) {
            startMs = nowMs
            count = 0
            intervalMs = 0L
        } else {
            count++
            val elapsed = nowMs - startMs
            if (elapsed >= 300) {
                val expected = displayHz * elapsed / 1000f
                intervalMs =
                    when {
                        count < expected * .95f -> (intervalMs + 6).coerceIn(16L, 26L)
                        count > expected * .97f -> (intervalMs - 2).coerceAtLeast(0L)
                        else -> intervalMs
                    }
                count = 0
                startMs = nowMs
            }
        }
        lastFrameMs = nowMs
    }

    fun delayMs(nowMs: Long, previousMs: Long): Long {
        if (nowMs - lastFrameMs !in 0..250L || previousMs <= 0L) return 0L
        return (intervalMs - (nowMs - previousMs)).coerceAtLeast(0L)
    }
}
