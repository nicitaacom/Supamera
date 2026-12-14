package com.nicitaacom.supamera

import android.hardware.camera2.CameraManager
import android.media.MediaCodecList
import android.os.Bundle
import android.test.InstrumentationTestCase

@Suppress("DEPRECATION")
class Probe : InstrumentationTestCase() {
    fun testProbe() {
        val ctx = instrumentation.targetContext
        val ids = ctx.getSystemService(CameraManager::class.java).cameraIdList.toList()
        val info =
            MediaCodecList(MediaCodecList.REGULAR_CODECS)
                .codecInfos
                .filter { it.isEncoder && it.isHardwareAccelerated }
                .flatMap { item ->
                    item.supportedTypes
                        .filter { it.startsWith("video") }
                        .map { mime ->
                            val caps = item.getCapabilitiesForType(mime).videoCapabilities!!
                            "$mime ${item.name} ${caps.bitrateRange} " +
                                HEIGHTS.joinToString { h ->
                                    "$h " +
                                        runCatching {
                                                caps
                                                    .getSupportedFrameRatesFor(h * 16 / 9, h)
                                                    .toString()
                                            }
                                            .getOrDefault("none")
                                }
                        }
                }
        instrumentation.sendStatus(0, Bundle().apply { putString("report", "$ids $info") })
    }
}
