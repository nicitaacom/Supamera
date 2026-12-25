package com.nicitaacom.supamera.photo

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES30.*
import com.nicitaacom.supamera.Egl
import com.nicitaacom.supamera.Frame
import java.util.concurrent.CancellationException
import kotlin.math.*

/** Removes grain and blotches: first by merging exposures, then by filtering what is left. */
internal class PhotoCleaner(private val ctx: Context) {
    /** [more] has further exposures of [photo]. The result is a new picture. */
    fun clean(
        photo: Bitmap,
        more: Sequence<Bitmap> = emptySequence(),
        iso: Int = USUAL_ISO,
        cancelled: () -> Boolean = { false },
    ): Bitmap {
        val checkCancelled = { if (cancelled()) throw CancellationException() }
        val output = Bitmap.createBitmap(photo.width, photo.height, Bitmap.Config.ARGB_8888)
        try {
            Egl(background = true).use {
                val first = Frame(photo.width, photo.height).also { it.write(photo) }
                val merger by
                    lazy(LazyThreadSafetyMode.NONE) {
                        ExposureMerger(ctx, first, .012f + noiseLimit(iso))
                    }
                var merged = first
                for (picture in more) {
                    checkCancelled()
                    merger.add(picture)
                    picture.recycle()
                    merged = merger.merged
                }
                SpeckFilter(ctx, noiseLimit(iso)).draw(merged, output, checkCancelled)
                check(glGetError() == GL_NO_ERROR) { "Could not clean photo" }
            }
            return output
        } catch (e: Throwable) {
            output.recycle()
            throw e
        }
    }

    companion object {
        private const val USUAL_ISO = 400

        /**
         * The most noise to expect at this sensitivity, from 0 to 1. It keeps leaves and fabric in
         * a bright photo from being mistaken for specks.
         */
        fun noiseLimit(iso: Int) = .9f / 255 * sqrt(max(iso, 50) / 100f)
    }
}
