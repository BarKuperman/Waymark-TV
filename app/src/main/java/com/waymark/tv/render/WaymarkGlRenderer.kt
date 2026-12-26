package com.waymark.tv.render

import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.os.SystemClock
import com.waymark.tv.playback.DecodedSlide
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.ConcurrentLinkedQueue
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Hardware-accelerated OpenGL ES 2.0 renderer operating on a physical 4K SurfaceView buffer.
 *
 * Handles:
 *  - True 3840x2160 crisp photo rendering (bypasses Android TV's 1080p UI layer cap)
 *  - 60fps Ken Burns drift with aspect-safe UV clamping
 *  - Smooth 1.4s GPU alpha crossfade between outgoing and incoming slides
 *  - Side-by-side paired portrait framing with a subtle dark center gutter
 *  - Soft blurred backdrop layer behind single portrait photos
 */
class WaymarkGlRenderer : GLSurfaceView.Renderer {

    private data class GlTexture(
        val id: Int,
        val width: Int,
        val height: Int
    ) {
        val aspect: Float get() = if (height > 0) width.toFloat() / height.toFloat() else 16f / 9f
    }

    private sealed class GlSlide {
        abstract val startTimeMs: Long
        abstract val kenBurnsEnabled: Boolean
        abstract fun deleteTextures()

        data class Single(
            override val startTimeMs: Long,
            override val kenBurnsEnabled: Boolean,
            val mainTex: GlTexture,
            val blurTex: GlTexture?,
            val isPortrait: Boolean,
            val plan: KenBurnsPlan
        ) : GlSlide() {
            override fun deleteTextures() {
                deleteTex(mainTex.id)
                blurTex?.let { deleteTex(it.id) }
            }
        }

        data class Paired(
            override val startTimeMs: Long,
            override val kenBurnsEnabled: Boolean,
            val leftTex: GlTexture,
            val rightTex: GlTexture,
            val leftPlan: KenBurnsPlan,
            val rightPlan: KenBurnsPlan
        ) : GlSlide() {
            override fun deleteTextures() {
                deleteTex(leftTex.id)
                deleteTex(rightTex.id)
            }
        }
    }

    private val pendingUploads = ConcurrentLinkedQueue<DecodedSlide>()
    private var currentSlide: GlSlide? = null
    private var outgoingSlide: GlSlide? = null
    private var transitionStartMs: Long = 0L

    @Volatile
    private var slideDurationMs: Long = 20_000L

    @Volatile
    private var isPaused: Boolean = false
    private var pausedAtMs: Long = 0L
    private var pausedOffsetMs: Long = 0L

    private var viewportWidth: Int = 1920
    private var viewportHeight: Int = 1080

    private var programId: Int = 0
    private var aPositionLoc: Int = 0
    private var aTexCoordLoc: Int = 0
    private var uUvScaleLoc: Int = 0
    private var uUvOffsetLoc: Int = 0
    private var uAlphaLoc: Int = 0
    private var uBrightnessLoc: Int = 0
    private var uTextureLoc: Int = 0

    private val vertexBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(4 * 4 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    fun setSlideDurationSeconds(seconds: Int) {
        slideDurationMs = (seconds.coerceAtLeast(5) * 1000L)
    }

    fun setPaused(paused: Boolean) {
        if (isPaused == paused) return
        val now = SystemClock.elapsedRealtime()
        if (paused) {
            pausedAtMs = now
        } else if (pausedAtMs > 0L) {
            pausedOffsetMs += (now - pausedAtMs)
            pausedAtMs = 0L
        }
        isPaused = paused
    }

    fun enqueueSlide(decodedSlide: DecodedSlide) {
        // Keep only the latest pending slide to avoid memory buildup on rapid D-pad skipping
        while (true) {
            val stale = pendingUploads.poll() ?: break
            stale.recycleAll()
        }
        pendingUploads.add(decodedSlide)
    }

    fun clearResourcesOnGlThread() {
        while (true) {
            val stale = pendingUploads.poll() ?: break
            stale.recycleAll()
        }
        currentSlide?.deleteTextures()
        currentSlide = null
        outgoingSlide?.deleteTextures()
        outgoingSlide = null
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        programId = buildShaderProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        aPositionLoc = GLES20.glGetAttribLocation(programId, "aPosition")
        aTexCoordLoc = GLES20.glGetAttribLocation(programId, "aTexCoord")
        uUvScaleLoc = GLES20.glGetUniformLocation(programId, "uUvScale")
        uUvOffsetLoc = GLES20.glGetUniformLocation(programId, "uUvOffset")
        uAlphaLoc = GLES20.glGetUniformLocation(programId, "uAlpha")
        uBrightnessLoc = GLES20.glGetUniformLocation(programId, "uBrightness")
        uTextureLoc = GLES20.glGetUniformLocation(programId, "uTexture")
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportWidth = width.coerceAtLeast(1)
        viewportHeight = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, viewportWidth, viewportHeight)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (programId == 0) return

        val nowMs = effectiveTimeMs()

        // Upload any newly decoded slide onto GPU and immediately recycle CPU Bitmaps
        val pending = pendingUploads.poll()
        if (pending != null) {
            val uploaded = uploadSlide(pending, nowMs)
            pending.recycleAll()
            if (uploaded != null) {
                outgoingSlide?.deleteTextures()
                outgoingSlide = currentSlide
                currentSlide = uploaded
                transitionStartMs = nowMs
            }
        }

        val current = currentSlide ?: return
        val outgoing = outgoingSlide

        val rawTransition = if (outgoing != null) {
            ((nowMs - transitionStartMs).toFloat() / CROSSFADE_DURATION_MS).coerceIn(0f, 1f)
        } else {
            1f
        }
        val fadeInAlpha = PhotoTransformMath.smoothStep(rawTransition)

        GLES20.glUseProgram(programId)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glUniform1i(uTextureLoc, 0)

        if (outgoing != null && rawTransition < 1f) {
            drawSlide(outgoing, alpha = 1f, nowMs = nowMs)
            drawSlide(current, alpha = fadeInAlpha, nowMs = nowMs)
        } else {
            if (outgoing != null) {
                outgoing.deleteTextures()
                outgoingSlide = null
            }
            drawSlide(current, alpha = 1f, nowMs = nowMs)
        }
    }

    private fun drawSlide(slide: GlSlide, alpha: Float, nowMs: Long) {
        val viewportAspect = viewportWidth.toFloat() / viewportHeight.toFloat()
        val elapsed = (nowMs - slide.startTimeMs).coerceAtLeast(0L)
        val kenBurnsProgress = if (slide.kenBurnsEnabled) {
            (elapsed.toFloat() / (slideDurationMs + CROSSFADE_DURATION_MS)).coerceIn(0f, 1f)
        } else {
            0f
        }

        when (slide) {
            is GlSlide.Single -> {
                val fullSlot = QuadRect(-1f, 1f, 1f, -1f)

                // 1. Optional blurred full-screen backdrop for portrait photos
                if (slide.blurTex != null) {
                    val blurUv = PhotoTransformMath.computeUvTransform(
                        photoAspect = slide.blurTex.aspect,
                        slotVisualAspect = viewportAspect,
                        coverSlot = true,
                        plan = KenBurnsPlan.STILL,
                        progress = 0f
                    )
                    drawTexturedQuad(
                        textureId = slide.blurTex.id,
                        quad = fullSlot,
                        uv = blurUv,
                        alpha = alpha,
                        brightness = 0.42f
                    )
                }

                // 2. Main photo
                val useCover = !slide.isPortrait &&
                    isCloseToWidescreen(slide.mainTex.aspect, viewportAspect)
                val quad = if (useCover) {
                    fullSlot
                } else {
                    PhotoTransformMath.computeFitQuad(fullSlot, slide.mainTex.aspect, viewportAspect)
                }
                val slotVisualAspect = if (useCover) viewportAspect else slide.mainTex.aspect
                val uv = PhotoTransformMath.computeUvTransform(
                    photoAspect = slide.mainTex.aspect,
                    slotVisualAspect = slotVisualAspect,
                    coverSlot = useCover,
                    plan = if (slide.kenBurnsEnabled) slide.plan else KenBurnsPlan.STILL,
                    progress = kenBurnsProgress
                )
                drawTexturedQuad(
                    textureId = slide.mainTex.id,
                    quad = quad,
                    uv = uv,
                    alpha = alpha,
                    brightness = 1f
                )
            }

            is GlSlide.Paired -> {
                val gutterNdc = 0.004f // subtle ~4px dark center divider at 4K
                val leftSlot = QuadRect(-1f, -gutterNdc, 1f, -1f)
                val rightSlot = QuadRect(gutterNdc, 1f, 1f, -1f)
                val halfVisualAspect = ((1f - gutterNdc) / 2f) * viewportAspect

                val leftUv = PhotoTransformMath.computeUvTransform(
                    photoAspect = slide.leftTex.aspect,
                    slotVisualAspect = halfVisualAspect,
                    coverSlot = true,
                    plan = if (slide.kenBurnsEnabled) slide.leftPlan else KenBurnsPlan.STILL,
                    progress = kenBurnsProgress
                )
                drawTexturedQuad(
                    textureId = slide.leftTex.id,
                    quad = leftSlot,
                    uv = leftUv,
                    alpha = alpha,
                    brightness = 1f
                )

                val rightUv = PhotoTransformMath.computeUvTransform(
                    photoAspect = slide.rightTex.aspect,
                    slotVisualAspect = halfVisualAspect,
                    coverSlot = true,
                    plan = if (slide.kenBurnsEnabled) slide.rightPlan else KenBurnsPlan.STILL,
                    progress = kenBurnsProgress
                )
                drawTexturedQuad(
                    textureId = slide.rightTex.id,
                    quad = rightSlot,
                    uv = rightUv,
                    alpha = alpha,
                    brightness = 1f
                )
            }
        }
    }

    private fun drawTexturedQuad(
        textureId: Int,
        quad: QuadRect,
        uv: UvTransform,
        alpha: Float,
        brightness: Float
    ) {
        // Triangle strip: bottom-left, bottom-right, top-left, top-right
        val vertices = floatArrayOf(
            quad.left, quad.bottom, 0f, 1f,
            quad.right, quad.bottom, 1f, 1f,
            quad.left, quad.top, 0f, 0f,
            quad.right, quad.top, 1f, 0f
        )
        vertexBuffer.clear()
        vertexBuffer.put(vertices)
        vertexBuffer.position(0)

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLES20.glUniform2f(uUvScaleLoc, uv.scaleX, uv.scaleY)
        GLES20.glUniform2f(uUvOffsetLoc, uv.offsetX, uv.offsetY)
        GLES20.glUniform1f(uAlphaLoc, alpha)
        GLES20.glUniform1f(uBrightnessLoc, brightness)

        GLES20.glEnableVertexAttribArray(aPositionLoc)
        GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer)

        vertexBuffer.position(2)
        GLES20.glEnableVertexAttribArray(aTexCoordLoc)
        GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glDisableVertexAttribArray(aPositionLoc)
        GLES20.glDisableVertexAttribArray(aTexCoordLoc)
    }

    private fun uploadSlide(decoded: DecodedSlide, nowMs: Long): GlSlide? {
        return when (decoded) {
            is DecodedSlide.Single -> {
                val mainTex = uploadBitmap(decoded.bitmap) ?: return null
                val blurTex = decoded.blurredBackdrop?.let { uploadBitmap(it) }
                GlSlide.Single(
                    startTimeMs = nowMs,
                    kenBurnsEnabled = decoded.kenBurnsEnabled,
                    mainTex = mainTex,
                    blurTex = blurTex,
                    isPortrait = decoded.isPortrait,
                    plan = if (decoded.kenBurnsEnabled) {
                        KenBurnsPlan.randomSubtle(decoded.slideKey)
                    } else KenBurnsPlan.STILL
                )
            }

            is DecodedSlide.Paired -> {
                val leftTex = uploadBitmap(decoded.leftBitmap) ?: return null
                val rightTex = uploadBitmap(decoded.rightBitmap) ?: run {
                    deleteTex(leftTex.id)
                    return null
                }
                GlSlide.Paired(
                    startTimeMs = nowMs,
                    kenBurnsEnabled = decoded.kenBurnsEnabled,
                    leftTex = leftTex,
                    rightTex = rightTex,
                    leftPlan = if (decoded.kenBurnsEnabled) {
                        KenBurnsPlan.randomSubtle(decoded.slideKey)
                    } else KenBurnsPlan.STILL,
                    rightPlan = if (decoded.kenBurnsEnabled) {
                        KenBurnsPlan.randomSubtle(decoded.slideKey xor 0x517CC1B727220A95L)
                    } else KenBurnsPlan.STILL
                )
            }
        }
    }

    private fun uploadBitmap(bitmap: Bitmap): GlTexture? {
        if (bitmap.isRecycled) return null
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        val texId = ids[0]
        if (texId == 0) return null

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)

        return GlTexture(texId, bitmap.width, bitmap.height)
    }

    private fun isCloseToWidescreen(photoAspect: Float, viewportAspect: Float): Boolean {
        // Standard 4:3 and 3:2 landscape photos look gorgeous filling a 16:9 TV with minimal crop;
        // extreme panoramas (> 2.3:1) or near-square photos stay FIT_CENTER so nothing important is lost.
        val ratio = photoAspect / viewportAspect
        return ratio in 0.72f..1.28f
    }

    private fun effectiveTimeMs(): Long {
        val raw = if (isPaused && pausedAtMs > 0L) pausedAtMs else SystemClock.elapsedRealtime()
        return raw - pausedOffsetMs
    }

    companion object {
        private const val CROSSFADE_DURATION_MS = 1_400f

        private const val VERTEX_SHADER = """
            attribute vec2 aPosition;
            attribute vec2 aTexCoord;
            uniform vec2 uUvScale;
            uniform vec2 uUvOffset;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = vec4(aPosition, 0.0, 1.0);
                vTexCoord = aTexCoord * uUvScale + uUvOffset;
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uTexture;
            uniform float uAlpha;
            uniform float uBrightness;
            varying vec2 vTexCoord;
            void main() {
                vec4 color = texture2D(uTexture, vTexCoord);
                gl_FragColor = vec4(color.rgb * uBrightness, color.a * uAlpha);
            }
        """

        private fun deleteTex(id: Int) {
            if (id != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(id), 0)
            }
        }

        private fun buildShaderProgram(vertexSrc: String, fragmentSrc: String): Int {
            val vShader = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
            val fShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
            if (vShader == 0 || fShader == 0) return 0
            val program = GLES20.glCreateProgram()
            GLES20.glAttachShader(program, vShader)
            GLES20.glAttachShader(program, fShader)
            GLES20.glLinkProgram(program)
            GLES20.glDeleteShader(vShader)
            GLES20.glDeleteShader(fShader)
            return program
        }

        private fun compileShader(type: Int, src: String): Int {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, src)
            GLES20.glCompileShader(shader)
            val status = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                GLES20.glDeleteShader(shader)
                return 0
            }
            return shader
        }
    }
}
