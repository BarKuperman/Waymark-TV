package com.waymark.tv.render

import android.content.Context
import android.opengl.GLSurfaceView
import android.os.Build
import android.util.AttributeSet
import android.view.Display
import android.view.WindowManager
import com.waymark.tv.playback.DecodedSlide

/**
 * GLSurfaceView configured to allocate a physical-resolution SurfaceFlinger buffer
 * (3840x2160 on 4K TVs) so photos render at true 4K sharpness even on Android TV versions
 * whose Window UI layer is capped at 1080p.
 */
class WaymarkPhotoSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs) {

    val glRenderer = WaymarkGlRenderer()
    val physicalWidth: Int
    val physicalHeight: Int

    init {
        val (w, h) = resolvePhysicalDisplayResolution(context)
        physicalWidth = w
        physicalHeight = h

        setEGLContextClientVersion(2)
        preserveEGLContextOnPause = false
        setRenderer(glRenderer)
        renderMode = RENDERMODE_CONTINUOUSLY

        // Request native physical resolution buffer (e.g. 3840x2160)
        holder.setFixedSize(physicalWidth, physicalHeight)
    }

    fun showSlide(decodedSlide: DecodedSlide) {
        glRenderer.enqueueSlide(decodedSlide)
    }

    fun setSlideDurationSeconds(seconds: Int) {
        glRenderer.setSlideDurationSeconds(seconds)
    }

    fun setPaused(paused: Boolean) {
        glRenderer.setPaused(paused)
    }

    fun releaseGlResources() {
        queueEvent { glRenderer.clearResourcesOnGlThread() }
    }

    companion object {
        fun resolvePhysicalDisplayResolution(context: Context): Pair<Int, Int> {
            val display: Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                @Suppress("DEPRECATION")
                runCatching { context.display }.getOrNull()
                    ?: (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
                        ?.defaultDisplay
            } else {
                @Suppress("DEPRECATION")
                (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay
            }

            val mode = display?.mode
            val w = mode?.physicalWidth?.coerceIn(1280, 3840) ?: 1920
            val h = mode?.physicalHeight?.coerceIn(720, 2160) ?: 1080
            return w to h
        }
    }
}
