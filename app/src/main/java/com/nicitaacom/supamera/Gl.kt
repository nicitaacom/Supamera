package com.nicitaacom.supamera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.*
import android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES
import android.opengl.GLES30.*
import android.view.Surface
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal const val EGL_CONTEXT_PRIORITY_LEVEL_IMG = 0x3100
internal const val EGL_CONTEXT_PRIORITY_LOW_IMG = 0x3103

class Egl(window: Surface? = null, background: Boolean = false) : Closeable {
    private val d = EGL14.eglGetDisplay(0)
    private val ctx: EGLContext
    private val target: EGLSurface

    init {
        check(EGL14.eglInitialize(d, null, 0, null, 0))
        val config = arrayOfNulls<EGLConfig>(1)
        val attrs =
            intArrayOf(
                EGL14.EGL_RED_SIZE,
                8,
                EGL14.EGL_GREEN_SIZE,
                8,
                EGL14.EGL_BLUE_SIZE,
                8,
                EGL14.EGL_ALPHA_SIZE,
                8,
                EGL14.EGL_RENDERABLE_TYPE,
                64,
                EGL14.EGL_SURFACE_TYPE,
                if (window == null) 1 else 4,
                if (window == null) EGL14.EGL_NONE else 0x3142,
                1,
                EGL14.EGL_NONE,
            )
        check(EGL14.eglChooseConfig(d, attrs, 0, config, 0, 1, IntArray(1), 0) && config[0] != null)
        fun create(attributes: IntArray) =
            EGL14.eglCreateContext(d, config[0], EGL14.EGL_NO_CONTEXT, attributes, 0)
        // Ask the driver to schedule the viewfinder ahead of offline video work.
        // Some drivers advertise context priority but reject the optional attribute.
        val low =
            if (
                background &&
                    EGL14.eglQueryString(d, EGL14.EGL_EXTENSIONS)
                        ?.contains("EGL_IMG_context_priority") == true
            ) {
                create(
                    intArrayOf(
                        EGL14.EGL_CONTEXT_CLIENT_VERSION,
                        3,
                        EGL_CONTEXT_PRIORITY_LEVEL_IMG,
                        EGL_CONTEXT_PRIORITY_LOW_IMG,
                        EGL14.EGL_NONE,
                    )
                )
            } else null
        ctx =
            low?.takeUnless { it == EGL14.EGL_NO_CONTEXT }
                ?: create(intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE))
        target =
            if (window == null)
                EGL14.eglCreatePbufferSurface(
                    d,
                    config[0],
                    intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE),
                    0,
                )
            else EGL14.eglCreateWindowSurface(d, config[0], window, intArrayOf(EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(d, target, target, ctx))
    }

    fun swap(ns: Long? = null) {
        if (ns != null) EGLExt.eglPresentationTimeANDROID(d, target, ns)
        check(EGL14.eglSwapBuffers(d, target))
    }

    override fun close() {
        EGL14.eglMakeCurrent(d, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(d, target)
        EGL14.eglDestroyContext(d, ctx)
        EGL14.eglReleaseThread()
        EGL14.eglTerminate(d)
    }
}

private const val VERTEX =
    """#version 300 es
out vec2 uv;
void main(){
    uv=vec2((gl_VertexID<<1)&2,gl_VertexID&2);
    gl_Position=vec4(uv*2.-1.,0.,1.);
}"""

class Program(fragment: String) {
    private val id = glCreateProgram()
    private val locations = HashMap<String, Int>()

    init {
        for ((type, src) in listOf(GL_VERTEX_SHADER to VERTEX, GL_FRAGMENT_SHADER to fragment)) {
            val shader = glCreateShader(type)
            glShaderSource(shader, src)
            glCompileShader(shader)
            val ok = IntArray(1)
            glGetShaderiv(shader, GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { glGetShaderInfoLog(shader) }
            glAttachShader(id, shader)
            glDeleteShader(shader)
        }
        glLinkProgram(id)
        val ok = IntArray(1)
        glGetProgramiv(id, GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { glGetProgramInfoLog(id) }
    }

    private fun loc(key: String) = locations.getOrPut(key) { glGetUniformLocation(id, key) }

    fun use() {
        glUseProgram(id)
    }

    fun f(k: String, v: Float) = glUniform1f(loc(k), v)

    fun xy(k: String, x: Float, y: Float) = glUniform2f(loc(k), x, y)

    fun vec(k: String, a: Float, b: Float, c: Float, d: Float) = glUniform4f(loc(k), a, b, c, d)

    fun vec(k: String, a: Float, b: Float, c: Float) = glUniform3f(loc(k), a, b, c)

    fun mat(k: String, m: FloatArray) = glUniformMatrix4fv(loc(k), 1, false, m, 0)

    fun bind(k: String, id: Int, index: Int = 0, type: Int = GL_TEXTURE_2D) {
        glActiveTexture(GL_TEXTURE0 + index)
        glBindTexture(type, id)
        glUniform1i(loc(k), index)
    }

    fun draw() {
        glDrawArrays(GL_TRIANGLES, 0, 3)
    }

    fun release() = glDeleteProgram(id)
}

private fun Context.shaderSource(name: String): String {
    val source = assets.open("$name.glsl").bufferedReader().use { it.readText() }
    val include = if (name == "enhance") "enhance_model.glsl" else "gate.glsl"
    val marker = "#include \"$include\""
    if (marker !in source) return source
    return source.replace(marker, assets.open(include).bufferedReader().use { it.readText() })
}

fun Context.shader(name: String) = Program(shaderSource(name))

fun texture(type: Int = GL_TEXTURE_2D): Int {
    val result = IntArray(1)
    glGenTextures(1, result, 0)
    glBindTexture(type, result[0])
    glTexParameteri(type, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
    glTexParameteri(type, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
    glTexParameteri(type, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
    glTexParameteri(type, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
    if (type == GL_TEXTURE_3D) glTexParameteri(type, GL_TEXTURE_WRAP_R, GL_CLAMP_TO_EDGE)
    return result[0]
}

fun screen(w: Int, h: Int) {
    glBindFramebuffer(GL_FRAMEBUFFER, 0)
    glViewport(0, 0, w, h)
}

/** A [deep] frame has 10 bits per color, so faint shadow tones survive several passes. */
class Frame(val w: Int, val h: Int, val deep: Boolean = false) : Closeable {
    val id = texture()
    private val fbo = IntArray(1)
    /** Changes whenever the picture may have been redrawn. */
    var edits = 0
        private set

    init {
        val size = if (deep) GL_RGB10_A2 else GL_RGBA8
        val type = if (deep) GL_UNSIGNED_INT_2_10_10_10_REV else GL_UNSIGNED_BYTE
        glTexImage2D(GL_TEXTURE_2D, 0, size, w, h, 0, GL_RGBA, type, null)
        glGenFramebuffers(1, fbo, 0)
        target()
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, id, 0)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE)
    }

    // Restore the regular filter afterwards. A smaller export would otherwise
    // read reduced copies left over from an older picture.
    fun withMipmaps(use: () -> Unit) {
        glBindTexture(GL_TEXTURE_2D, id)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_NEAREST)
        glGenerateMipmap(GL_TEXTURE_2D)
        use()
        glBindTexture(GL_TEXTURE_2D, id)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
    }

    fun target() {
        edits++
        glBindFramebuffer(GL_FRAMEBUFFER, fbo[0])
        glViewport(0, 0, w, h)
    }

    /** Copies a picture of the same size into this frame. */
    fun write(picture: Bitmap) {
        edits++
        glBindTexture(GL_TEXTURE_2D, id)
        GLUtils.texSubImage2D(GL_TEXTURE_2D, 0, 0, 0, picture)
    }

    fun read(buffer: ByteBuffer) {
        buffer.clear()
        target()
        glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, buffer)
        buffer.rewind()
    }

    override fun close() {
        glDeleteTextures(1, intArrayOf(id), 0)
        glDeleteFramebuffers(1, fbo, 0)
    }
}

// Keep the same coordinate transform for the live film shader and exposure samples.
private const val CAMERA_UV =
    """
uniform mat4 matrix;
uniform vec2 config;
vec2 sensorUV(vec2 p){
    
    if(config.y>0.)p.x=1.-p.x;
    if(config.x==90.)p=vec2(1.-p.y,p.x);
    else if(config.x==180.)p=1.-p;
    else if(config.x==270.)p=vec2(p.y,1.-p.x);
    return (matrix*vec4(p,0.,1.)).xy;
}
"""

class External(private val cameraInput: Boolean = false) : Closeable {
    private val program =
        Program(
            """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
uniform highp samplerExternalOES stream;
uniform vec2 crop;
$CAMERA_UV
in vec2 uv;
out vec4 color;
void main(){
    color=texture(stream,sensorUV((uv-.5)*crop+.5));
}"""
        )
    val id = texture(GL_TEXTURE_EXTERNAL_OES)
    val st = SurfaceTexture(id)
    private val matrix = FloatArray(16)

    fun acquire() {
        st.updateTexImage()
        st.getTransformMatrix(matrix)
        if (cameraInput) normalizeCameraCrop(matrix)
    }

    fun bindTransform(program: Program, rotation: Int, mirror: Boolean) {
        program.mat("matrix", matrix)
        program.xy("config", rotation.toFloat(), if (mirror) 1f else 0f)
    }

    fun drawTo(frame: Frame, rotation: Int, mirror: Boolean) {
        frame.target()
        draw(rotation, mirror)
    }

    fun draw(rotation: Int, mirror: Boolean, sx: Float = 1f, sy: Float = 1f) {
        program.use()
        program.bind("stream", id, 0, GL_TEXTURE_EXTERNAL_OES)
        program.xy("crop", sx, sy)
        bindTransform(program, rotation, mirror)
        program.draw()
    }

    fun copy(frame: Frame, rotation: Int = 0, mirror: Boolean = false) {
        acquire()
        drawTo(frame, rotation, mirror)
    }

    override fun close() {
        st.release()
        program.release()
        glDeleteTextures(1, intArrayOf(id), 0)
    }
}

fun direct(n: Int): ByteBuffer = ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder())

data class Grade(
    val look: Look,
    val smart: Boolean,
    val low: Boolean,
    val peaks: Boolean = false,
    val zebra: Boolean = false,
    val sharpen: Float = 0f,
    val denoise: Int = 0,
) {
    val neutral = look == Look(name = look.name, ev = look.ev, iso = look.iso)
}

class Film(
    private val ctx: Context,
    private val live: Boolean = false,
    private val denoiseOnly: Boolean = false,
    learned: ByteArray? = null,
) {
    private val hasColors = learned != null
    private val colors = if (live) 0 else texture(GL_TEXTURE_3D).also { AiColor.upload(learned) }
    private val program =
        if (!live) ctx.shader("film")
        else {
            val shader = ctx.shaderSource("film")
            val pass = if (denoiseOnly) "\n#define NIGHT_INPUT" else ""
            Program(
                shader
                    .replace(
                        "#version 300 es",
                        "#version 300 es\n#extension GL_OES_EGL_image_external_essl3 : require\n#define LIVE_CAMERA$pass",
                    )
                    .replace("// CAMERA_UV", CAMERA_UV)
            )
        }

    fun drawPreview(
        src: External,
        w: Int,
        h: Int,
        g: Grade,
        time: Float,
        rotation: Int,
        mirror: Boolean,
        motionInput: Boolean = false,
        previous: Int = 0,
    ) {
        program.use()
        src.bindTransform(program, rotation, mirror)
        program.f("motionInput", if (motionInput) 1f else 0f)
        program.bind("previous", previous, 2)
        program.f("hasPrevious", if (previous != 0) 1f else 0f)
        draw(src.id, w, h, g, time)
    }

    private val lut = texture(GL_TEXTURE_3D)
    private var current = "?"
    private var side = 0

    private fun loadLut(filename: String) {
        current = filename
        val bytes =
            if (filename.matches(Regex("lut-[a-f0-9-]+.bin")))
                runCatching { ctx.openFileInput(filename).use { it.readBytes() } }.getOrNull()
            else null
        side = bytes?.getOrNull(0)?.toInt() ?: 0
        val n = side.coerceAtLeast(1)
        val data = bytes?.let { direct(it.size - 1).put(it, 1, it.size - 1).apply { flip() } }
        glBindTexture(GL_TEXTURE_3D, lut)
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1)
        glTexImage3D(GL_TEXTURE_3D, 0, GL_RGB8, n, n, n, 0, GL_RGB, GL_UNSIGNED_BYTE, data)
    }

    fun draw(
        id: Int,
        w: Int,
        h: Int,
        g: Grade,
        time: Float = 0f,
        sx: Float = 1f,
        sy: Float = 1f,
        dx: Float = 0f,
        dy: Float = 0f,
        roll: Float = 0f,
    ) {
        val l = g.look
        if (!denoiseOnly && current != l.lut) loadLut(l.lut)
        with(program) {
            use()
            bind("frame", id, 0, if (live) GL_TEXTURE_EXTERNAL_OES else GL_TEXTURE_2D)
            xy("pixel", 1f / w, 1f / h)
            f(
                "denoise",
                when (g.denoise) {
                    1 -> .56f
                    2 -> .82f
                    else -> 0f
                },
            )
            if (denoiseOnly) {
                vec("options", l.intensity / 100f, 0f, 0f, 0f)
                draw()
                return
            }
            if (!live) {
                bind("colors", colors, 3, GL_TEXTURE_3D)
                f("learned", if (hasColors) 1f else 0f)
                f("roll", roll)
            }
            f("neutral", if (g.neutral) 1f else 0f)
            f("night", if (l.night) 1f else 0f)
            bind("cube", lut, 1, GL_TEXTURE_3D)
            vec("transform", sx, sy, dx, dy)
            f("time", time)
            f("defocus", l.blur / 100f)
            vec("balance", l.warmth / 100f, l.tint / 100f, l.contrast / 100f, l.saturation / 100f)
            vec("tone", l.shadows / 100f, l.highlights / 100f, l.fade / 100f, l.teal / 100f)
            vec("glow", l.bloom / 100f, l.halo / 100f, l.vignette / 100f, l.leak / 100f)
            vec("damage", l.grain / 100f, l.scratches / 100f, l.gate.toFloat(), l.vhs / 100f)
            vec(
                "options",
                l.intensity / 100f,
                l.size / 100f,
                side.toFloat(),
                if (g.smart) .30f else 0f,
            )
            vec(
                "guide",
                if (g.peaks) 1f else 0f,
                if (g.zebra) 1f else 0f,
                g.sharpen,
                if (g.low) .22f else 0f,
            )
            draw()
        }
    }
}
