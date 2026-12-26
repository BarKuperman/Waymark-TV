package com.waymark.tv.render

import kotlin.math.abs
import kotlin.random.Random

/**
 * Pure-Kotlin geometry & animation math for aspect-safe rendering and Ken Burns drift.
 */
data class QuadRect(
    val left: Float,
    val right: Float,
    val top: Float,
    val bottom: Float
)

data class UvTransform(
    val scaleX: Float,
    val scaleY: Float,
    val offsetX: Float,
    val offsetY: Float
)

data class KenBurnsPlan(
    val startZoom: Float,
    val endZoom: Float,
    val startPanX: Float,
    val endPanX: Float,
    val startPanY: Float,
    val endPanY: Float
) {
    companion object {
        val STILL = KenBurnsPlan(1f, 1f, 0f, 0f, 0f, 0f)

        /**
         * Creates a subtle, cinema-grade Ken Burns drift (~7% zoom + gentle directional pan).
         * Normalized pan coordinates (-1..1) are later clamped cleanly inside the zoomed margin
         * so no black edges ever appear.
         */
        fun randomSubtle(seed: Long): KenBurnsPlan {
            val rng = Random(seed)
            val zoomIn = rng.nextBoolean()
            val startZoom = if (zoomIn) 1.01f else 1.08f
            val endZoom = if (zoomIn) 1.08f else 1.01f

            val dirX = if (rng.nextBoolean()) 1f else -1f
            val dirY = if (rng.nextBoolean()) 1f else -1f
            val startPanX = -dirX * (0.35f + rng.nextFloat() * 0.45f)
            val endPanX = dirX * (0.35f + rng.nextFloat() * 0.45f)
            val startPanY = -dirY * (0.25f + rng.nextFloat() * 0.40f)
            val endPanY = dirY * (0.25f + rng.nextFloat() * 0.40f)

            return KenBurnsPlan(
                startZoom = startZoom,
                endZoom = endZoom,
                startPanX = startPanX.coerceIn(-1f, 1f),
                endPanX = endPanX.coerceIn(-1f, 1f),
                startPanY = startPanY.coerceIn(-1f, 1f),
                endPanY = endPanY.coerceIn(-1f, 1f)
            )
        }
    }
}

object PhotoTransformMath {

    /**
     * Computes NDC quad coordinates inside [slot] preserving [photoAspect] (FIT_CENTER).
     */
    fun computeFitQuad(slot: QuadRect, photoAspect: Float, viewportAspect: Float): QuadRect {
        val slotW = abs(slot.right - slot.left)
        val slotH = abs(slot.top - slot.bottom)
        if (slotW <= 0f || slotH <= 0f || photoAspect <= 0f || viewportAspect <= 0f) return slot

        // Slot visual aspect ratio in screen pixels
        val slotVisualAspect = (slotW / slotH) * viewportAspect

        return if (photoAspect > slotVisualAspect) {
            // Photo is wider than slot -> match slot width, letterbox vertically
            val targetH = slotH * (slotVisualAspect / photoAspect)
            val centerY = (slot.top + slot.bottom) * 0.5f
            QuadRect(
                left = slot.left,
                right = slot.right,
                top = centerY + targetH * 0.5f,
                bottom = centerY - targetH * 0.5f
            )
        } else {
            // Photo is taller than slot -> match slot height, pillarbox horizontally
            val targetW = slotW * (photoAspect / slotVisualAspect)
            val centerX = (slot.left + slot.right) * 0.5f
            QuadRect(
                left = centerX - targetW * 0.5f,
                right = centerX + targetW * 0.5f,
                top = slot.top,
                bottom = slot.bottom
            )
        }
    }

    /**
     * Computes UV scale & offset for a photo filling [slot] (either COVER or FIT + Ken Burns).
     * Guarantees UV stays strictly within [0, 1] on both axes (never samples out-of-bounds).
     */
    fun computeUvTransform(
        photoAspect: Float,
        slotVisualAspect: Float,
        coverSlot: Boolean,
        plan: KenBurnsPlan,
        progress: Float
    ): UvTransform {
        val t = progress.coerceIn(0f, 1f)
        val zoom = lerp(plan.startZoom, plan.endZoom, t).coerceAtLeast(1f)
        val panX = lerp(plan.startPanX, plan.endPanX, t).coerceIn(-1f, 1f)
        val panY = lerp(plan.startPanY, plan.endPanY, t).coerceIn(-1f, 1f)

        var baseScaleX = 1f
        var baseScaleY = 1f

        if (coverSlot && photoAspect > 0f && slotVisualAspect > 0f) {
            if (photoAspect > slotVisualAspect) {
                // Crop left/right cleanly
                baseScaleX = slotVisualAspect / photoAspect
            } else {
                // Crop top/bottom cleanly
                baseScaleY = photoAspect / slotVisualAspect
            }
        }

        val scaleX = (baseScaleX / zoom).coerceIn(0.05f, 1f)
        val scaleY = (baseScaleY / zoom).coerceIn(0.05f, 1f)

        val maxMarginX = (1f - scaleX) * 0.5f
        val maxMarginY = (1f - scaleY) * 0.5f

        val offsetX = (maxMarginX + panX * maxMarginX).coerceIn(0f, 1f - scaleX)
        val offsetY = (maxMarginY + panY * maxMarginY).coerceIn(0f, 1f - scaleY)

        return UvTransform(
            scaleX = scaleX,
            scaleY = scaleY,
            offsetX = offsetX,
            offsetY = offsetY
        )
    }

    fun smoothStep(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}
