package com.nicitaacom.supamera

import android.graphics.Bitmap
import android.graphics.Color
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

internal data class SceneLabel(val name: String, val sure: Float)

private val SCENES =
    listOf(
        // Lettering needs true colors, so documents and screens stay Natural.
        "Natural" to setOf("Paper", "Receipt", "Poster", "Menu", "Handwriting", "Whiteboard"),
        "Food" to
            setOf(
                "Food", "Cuisine", "Fast food", "Pizza", "Cake", "Bread", "Fruit", "Vegetable",
                "Coffee", "Juice", "Sushi", "Cookie", "Pho", "Lunch", "Supper", "Hot dog",
                "Cheeseburger", "Couscous", "Gelato", "Pie", "Alcohol", "Wine",
            ),
        "Sunset" to setOf("Sunset", "Bonfire"),
        "Skin" to
            setOf(
                "Selfie", "Smile", "Skin", "Hair", "Beard", "Moustache", "Eyelash", "Baby",
                "Bangs", "Lipstick", "Bride", "Person",
            ),
        "City" to
            setOf(
                "Building", "Skyscraper", "Road", "Cathedral", "Bridge", "Tower", "Skyline",
                "Vehicle", "Car", "Bus", "Train", "Factory", "Church",
            ),
        "Life" to
            setOf(
                "Sky", "Mountain", "Flower", "Plant", "Beach", "Lake", "River", "Forest", "Garden",
                "Cat", "Dog", "Bird", "Snow", "Jungle", "Petal", "Waterfall", "Horse", "Pet",
            ),
    )

/** The built-in look that suits the scene, or null when nothing is certain enough. */
internal fun sceneLook(labels: List<SceneLabel>, brightness: Float): String? {
    val scores =
        SCENES.map { (look, names) ->
            look to (labels.filter { it.name in names }.maxOfOrNull { it.sure } ?: 0f)
        }
    val look = scores.maxBy { it.second }.takeIf { it.second >= .6f }?.first
    // A dark street or room needs the Night noise filter more than a color style.
    if (brightness < .16f && look !in setOf("Sunset", "Food", "Natural")) return "Night"
    return look
}

/** A gentle version of the look. The color model has already handled light and contrast. */
internal fun softened(look: Look): Look =
    if (look.night || look.name == STOCK.first().name) look
    else look.copy(intensity = 45, grain = 0, vignette = look.vignette / 2)

/** Recognizes what the camera sees. The model ships inside the APK and works offline. */
internal class SceneEye {
    private val labeler =
        ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(.5f).build())

    fun see(view: Bitmap): CompletableFuture<String?> {
        val result = CompletableFuture<String?>()
        val brightness = brightness(view)
        labeler
            .process(InputImage.fromBitmap(view, 0))
            .addOnSuccessListener { found ->
                result.complete(
                    sceneLook(found.map { SceneLabel(it.text, it.confidence) }, brightness)
                )
            }
            .addOnFailureListener { result.complete(null) }
        return result
    }

    private fun brightness(view: Bitmap): Float {
        var sum = 0L
        for (y in 0 until 24) for (x in 0 until 24) {
            val p = view.getPixel((x * 2 + 1) * view.width / 48, (y * 2 + 1) * view.height / 48)
            sum += 54 * Color.red(p) + 183 * Color.green(p) + 19 * Color.blue(p)
        }
        return sum / (576f * 256 * 255)
    }

    fun close() = labeler.close()
}

/** Never hold a photo back for a slow answer. */
internal fun CompletableFuture<String?>.orNull(): String? =
    runCatching { get(2, TimeUnit.SECONDS) }.getOrNull()
