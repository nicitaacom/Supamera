package com.nicitaacom.supamera.photo

import java.io.File

/** Everything the camera delivers for one press of SHOOT. The first exposure is the photo. */
class Shot(val exposures: List<ByteArray>, val raw: File?, val iso: Int) {
    companion object {
        /** Bright scenes have almost no noise to average away. */
        fun exposuresFor(iso: Int) =
            when {
                iso < 400 -> 1
                iso < 1600 -> 4
                else -> 6
            }
    }
}
