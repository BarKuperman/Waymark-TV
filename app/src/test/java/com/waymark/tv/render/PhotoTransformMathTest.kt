package com.waymark.tv.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoTransformMathTest {

    @Test
    fun `fitQuad centers portrait photo inside 16 by 9 viewport without distortion`() {
        val fullSlot = QuadRect(-1f, 1f, 1f, -1f)
        val portraitAspect = 3f / 4f
        val viewportAspect = 16f / 9f

        val quad = PhotoTransformMath.computeFitQuad(fullSlot, portraitAspect, viewportAspect)
        assertEquals(1f, quad.top, 1e-4f)
        assertEquals(-1f, quad.bottom, 1e-4f)
        assertEquals(-quad.left, quad.right, 1e-4f)
        // Visual width/height ratio should equal portraitAspect
        val visualRatio = ((quad.right - quad.left) / (quad.top - quad.bottom)) * viewportAspect
        assertEquals(portraitAspect, visualRatio, 1e-4f)
    }

    @Test
    fun `kenBurns UV transforms always stay strictly inside 0 to 1 bounds`() {
        val aspects = listOf(0.56f, 0.75f, 1.0f, 1.33f, 1.5f, 1.77f, 2.39f)
        val slotAspects = listOf(16f / 9f, 8f / 9f)
        for (seed in 1L..25L) {
            val plan = KenBurnsPlan.randomSubtle(seed)
            for (photoAspect in aspects) {
                for (slotAspect in slotAspects) {
                    for (cover in listOf(false, true)) {
                        for (step in 0..10) {
                            val uv = PhotoTransformMath.computeUvTransform(
                                photoAspect = photoAspect,
                                slotVisualAspect = slotAspect,
                                coverSlot = cover,
                                plan = plan,
                                progress = step / 10f
                            )
                            assertTrue("offsetX < 0: $uv", uv.offsetX >= -1e-5f)
                            assertTrue("offsetY < 0: $uv", uv.offsetY >= -1e-5f)
                            assertTrue("offsetX + scaleX > 1: $uv", uv.offsetX + uv.scaleX <= 1f + 1e-5f)
                            assertTrue("offsetY + scaleY > 1: $uv", uv.offsetY + uv.scaleY <= 1f + 1e-5f)
                        }
                    }
                }
            }
        }
    }
}
