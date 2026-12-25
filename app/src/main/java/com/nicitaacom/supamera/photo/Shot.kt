package com.nicitaacom.supamera.photo

import java.io.File

/**
 * Everything the camera delivers for one press of SHOOT. The first exposure is the photo. [sensor]
 * has more views of the same moment, before the phone changed them.
 */
class Shot(
    val exposures: List<ByteArray>,
    val raw: File?,
    val iso: Int,
    val sensor: SensorSeries? = null,
) {
    /** True if there is more than one picture to merge. */
    val merges
        get() = exposures.size > 1 || sensor != null

    companion object {
        /** Bright scenes have almost no noise to average away. */
        fun exposuresFor(iso: Int) =
            when {
                iso < 200 -> 1
                iso < 800 -> 4
                iso < 1600 -> 6
                else -> 9
            }
    }
}
