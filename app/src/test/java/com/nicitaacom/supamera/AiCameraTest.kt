package com.nicitaacom.supamera

import java.io.File
import java.nio.ByteBuffer
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class AiCameraTest {
    private val model by lazy {
        ColorModel(ByteBuffer.wrap(File("src/main/assets/color_model.bin").readBytes()))
    }

    // A dull wavy gradient, computed the same way in the reference run.
    private fun planes(): FloatArray {
        val n = ColorModel.INPUT
        return FloatArray(3 * n * n) {
            val c = it / (n * n)
            val y = it % (n * n) / n
            val x = it % n
            .3f + .2f * sin(x / (17f + 6 * c)) * cos(y / 23f) + .1f * c * y / n
        }
    }

    @Test
    fun matchesThePublishedNetwork() {
        val mix = model.mix(planes())
        // Reference values from the original weights running in PyTorch.
        val expected = floatArrayOf(1.68335f, .29851f, -1.14331f)
        for (i in 0..2) assertEquals(expected[i], mix[i], .01f)
    }

    @Test
    fun zeroStrengthKeepsEveryColor() {
        val table = model.table(floatArrayOf(1f, 0f, 0f), 0f)
        val n = ColorModel.SIDE
        for ((r, g, b) in listOf(Triple(0, 0, 0), Triple(32, 0, 7), Triple(5, 20, 32))) {
            val i = ((b * n + g) * n + r) * 3
            val found = (0..2).map { table[i + it].toInt() and 255 }
            assertEquals(listOf(r, g, b).map { (it * 255 / 32f).roundToInt() }, found)
        }
    }

    private fun see(brightness: Float, vararg labels: Pair<String, Float>) =
        sceneLook(labels.map { SceneLabel(it.first, it.second) }, brightness)

    @Test
    fun picksTheLookForTheScene() {
        assertEquals("Food", see(.4f, "Food" to .9f, "Plant" to .7f))
        assertEquals("Skin", see(.5f, "Selfie" to .8f))
        assertEquals("Sunset", see(.1f, "Sunset" to .9f, "Sky" to .8f))
        assertEquals("City", see(.5f, "Building" to .8f))
        assertEquals("Life", see(.5f, "Flower" to .95f))
        assertEquals("Night", see(.08f, "Building" to .8f))
        assertEquals("Natural", see(.7f, "Receipt" to .9f))
        assertNull(see(.5f, "Food" to .55f))
        assertNull(see(.5f))
    }

    // With no labels every score ties at zero. Darkness alone must still decide.
    @Test
    fun darkSceneWithoutLabelsIsNight() {
        assertEquals("Night", see(.08f))
        assertEquals("Night", see(.08f, "Food" to .55f))
    }

    @Test
    fun everySceneHasALook() {
        for (name in listOf("Natural", "Food", "Sunset", "Skin", "City", "Life", "Night"))
            assertEquals(1, STOCK.count { it.name == name })
        assertEquals(0, softened(STOCK.single { it.name == "Food" }).grain)
        val night = STOCK.single { it.name == "Night" }
        assertEquals(night, softened(night))
    }
}
