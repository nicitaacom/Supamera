package com.nicitaacom.supamera

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/**
 * Chooses colors for one picture or clip on the phone. A small neural network looks at the whole
 * scene and mixes three color tables learned from professionally edited photos. Every pixel then
 * goes through the same table, so the network never redraws a face, text or an edge.
 *
 * Weights: Zeng et al., Image-Adaptive-3DLUT, Apache-2.0. See tools/pack_color_model.py.
 */
internal class ColorModel(data: ByteBuffer) {
    private class Layer(val inputs: Int, val outputs: Int, val size: Int, val stride: Int) {
        lateinit var weight: FloatArray
        lateinit var bias: FloatArray
        var gain: FloatArray? = null
        var offset: FloatArray? = null
    }

    private val layers =
        listOf(
            Layer(3, 16, 3, 2),
            Layer(16, 32, 3, 2),
            Layer(32, 64, 3, 2),
            Layer(64, 128, 3, 2),
            Layer(128, 128, 3, 2),
            Layer(128, 3, 8, 1),
        )
    private val tables: List<FloatArray>

    init {
        data.order(ByteOrder.LITTLE_ENDIAN)
        fun next(count: Int): FloatArray {
            check(data.int == count) { "Unexpected color model" }
            val scale = data.float
            return FloatArray(count) { data.short * scale }
        }
        layers.forEachIndexed { i, layer ->
            with(layer) {
                weight = next(outputs * inputs * size * size)
                bias = next(outputs)
                if (i < 4) {
                    gain = next(outputs)
                    offset = next(outputs)
                }
            }
        }
        tables = List(3) { next(3 * SIDE * SIDE * SIDE) }
        check(!data.hasRemaining())
    }

    /** Input: red, green and blue planes of a 256 x 256 picture from 0 to 1. */
    fun mix(planes: FloatArray): FloatArray {
        require(planes.size == 3 * INPUT * INPUT)
        var side = INPUT
        var values = planes
        for (layer in layers) {
            val next = if (layer.stride == 2) side / 2 else 1
            values = convolve(layer, values, side, next)
            side = next
        }
        return values
    }

    private fun convolve(layer: Layer, input: FloatArray, side: Int, next: Int): FloatArray {
        val area = next * next
        val out = FloatArray(layer.outputs * area)
        val border = if (layer.stride == 2) 1 else 0
        val size = layer.size
        for (o in 0 until layer.outputs) {
            val start = o * area
            out.fill(layer.bias[o], start, start + area)
            for (i in 0 until layer.inputs) for (ky in 0 until size) for (kx in 0 until size) {
                val k = layer.weight[((o * layer.inputs + i) * size + ky) * size + kx]
                val from = if (kx < border) 1 else 0
                for (y in 0 until next) {
                    val sy = y * layer.stride + ky - border
                    if (sy < 0 || sy >= side) continue
                    val row = (i * side + sy) * side + kx - border
                    for (x in from until next) out[start + y * next + x] +=
                        k * input[row + x * layer.stride]
                }
            }
            if (layer.stride == 1) continue
            for (n in start until start + area) if (out[n] < 0) out[n] *= .2f
            val gain = layer.gain ?: continue
            var sum = 0.0
            var square = 0.0
            for (n in start until start + area) {
                sum += out[n]
                square += out[n].toDouble() * out[n]
            }
            val mean = sum / area
            val scale = gain[o] / sqrt(max(0.0, square / area - mean * mean) + 1e-5)
            val shift = layer.offset!![o] - mean * scale
            for (n in start until start + area) out[n] = (out[n] * scale + shift).toFloat()
        }
        return out
    }

    /** RGB bytes in the order OpenGL expects: red changes first, then green, then blue. */
    fun table(mix: FloatArray, strength: Float = .85f): ByteArray {
        val count = SIDE * SIDE * SIDE
        return ByteArray(count * 3) { index ->
            val cell = index / 3
            val channel = index % 3
            val step =
                when (channel) {
                    0 -> cell % SIDE
                    1 -> cell / SIDE % SIDE
                    else -> cell / (SIDE * SIDE)
                }
            val original = step / (SIDE - 1f)
            var v = 0f
            for (i in 0..2) v += mix[i] * tables[i][channel * count + cell]
            val blended = original + (v - original) * strength
            (blended.coerceIn(0f, 1f) * 255).roundToInt().toByte()
        }
    }

    companion object {
        const val SIDE = 33
        const val INPUT = 256
    }
}
