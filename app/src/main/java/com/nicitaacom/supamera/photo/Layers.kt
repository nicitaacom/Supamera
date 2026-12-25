package com.nicitaacom.supamera.photo

import android.opengl.GLES30.*
import com.nicitaacom.supamera.texture
import java.io.Closeable

/** One or more textures of the same [format] that a shader fills in one go. */
internal class Layers(val w: Int, val h: Int, format: Int, count: Int = 1) : Closeable {
    val ids =
        IntArray(count) {
            texture().also {
                glTexStorage2D(GL_TEXTURE_2D, 1, format, w, h)
                // Whole numbers and half floats are read pixel by pixel.
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
            }
        }
    private val fbo = IntArray(1)

    init {
        glGenFramebuffers(1, fbo, 0)
        glBindFramebuffer(GL_FRAMEBUFFER, fbo[0])
        ids.forEachIndexed { i, id ->
            val slot = GL_COLOR_ATTACHMENT0 + i
            glFramebufferTexture2D(GL_FRAMEBUFFER, slot, GL_TEXTURE_2D, id, 0)
        }
        glDrawBuffers(count, IntArray(count) { GL_COLOR_ATTACHMENT0 + it }, 0)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE)
    }

    /** Draw here next. [top] rows of a picture with [height] rows lie above this part. */
    fun open(top: Int = 0, height: Int = h) {
        glBindFramebuffer(GL_FRAMEBUFFER, fbo[0])
        glViewport(0, -top, w, height)
    }

    override fun close() {
        glDeleteTextures(ids.size, ids, 0)
        glDeleteFramebuffers(1, fbo, 0)
    }
}
