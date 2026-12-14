package com.nicitaacom.supamera

import java.io.File
import java.util.concurrent.LinkedBlockingQueue

class PerformanceFixture : MainActivity() {
    override fun onCreate(state: android.os.Bundle?) {
        super.onCreate(state)
        setTurnScreenOn(true)
        setShowWhenLocked(true)
    }

    override fun refreshThumb() {}

    val events = LinkedBlockingQueue<String>()
    var clip: File? = null
    var savedRoute: Route? = null

    override fun recordingLensChanged(lens: Lens, controls: Controls) {
        super.recordingLensChanged(lens, controls)
        events.offer(if (lens.front) "front" else "rear")
    }

    override fun warning(reason: String) {
        super.warning(reason)
        lastWarning = reason
    }

    @Volatile var lastWarning = ""

    override fun ready(lens: Lens) {
        super.ready(lens)
        events.offer("ready")
    }

    override fun started(route: Route) {
        super.started(route)
        events.offer("started")
    }

    override fun movie(file: File, route: Route) {
        clip = file
        savedRoute = route
        events.offer("saved")
    }

    override fun error(reason: String) {
        events.offer(reason)
    }
}
