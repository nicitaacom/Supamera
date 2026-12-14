package com.nicitaacom.supamera

import java.io.File
import java.util.concurrent.LinkedBlockingQueue

/** Keep orientation probes private. No take from this activity goes to MediaStore. */
class OrientationFixture : MainActivity() {
    override fun onCreate(state: android.os.Bundle?) {
        super.onCreate(state)
        setTurnScreenOn(true)
        setShowWhenLocked(true)
    }

    override fun refreshThumb() {}

    val events = LinkedBlockingQueue<String>()
    var clip: File? = null

    override fun ready(lens: Lens) {
        super.ready(lens)
        events.offer("ready")
    }

    override fun started(route: Route) {
        events.offer("started")
    }

    override fun movie(file: File, route: Route) {
        clip = file
        events.offer("saved")
    }

    override fun error(reason: String) {
        events.offer(reason)
    }
}
