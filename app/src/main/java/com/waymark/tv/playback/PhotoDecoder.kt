package com.waymark.tv.playback

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import com.waymark.tv.data.prefs.PortraitMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Memory-safe 4K image decoder designed for 2GB RAM Android TV boxes.
 *
 * Uses Android's [ImageDecoder] (API 28+, native JPEG/HEIC/PNG/WEBP + auto EXIF rotation)
 * with [ImageDecoder.ALLOCATOR_SOFTWARE] (required for OpenGL texture upload) and strictly
 * caps decoded dimensions to the physical display slot size.
 */
object PhotoDecoder {

    private const val BLUR_WIDTH = 128
    private const val BLUR_HEIGHT = 72
    private const val BLUR_RADIUS = 10

    suspend fun decodeSlide(
        slide: Slide,
        slideKey: Long,
        targetWidth: Int,
        targetHeight: Int,
        portraitMode: PortraitMode,
        kenBurnsEnabled: Boolean
    ): DecodedSlide? = withContext(Dispatchers.IO) {
        val safeW = targetWidth.coerceIn(1280, 3840)
        val safeH = targetHeight.coerceIn(720, 2160)

        when (slide) {
            is Slide.Single -> {
                val bmp = decodeBounded(File(slide.photo.path), safeW, safeH) ?: return@withContext null
                val isPortrait = bmp.height > bmp.width
                val needsBlur = isPortrait && (
                    portraitMode == PortraitMode.BLURRED_BACKGROUND ||
                        portraitMode == PortraitMode.SIDE_BY_SIDE
                    )
                val blurred = if (needsBlur) createBlurredBackdrop(bmp) else null
                DecodedSlide.Single(
                    slideKey = slideKey,
                    kenBurnsEnabled = kenBurnsEnabled,
                    bitmap = bmp,
                    blurredBackdrop = blurred,
                    portraitMode = portraitMode,
                    isPortrait = isPortrait
                )
            }

            is Slide.Paired -> {
                val halfW = (safeW / 2).coerceAtLeast(640)
                val left = decodeBounded(File(slide.left.path), halfW, safeH)
                val right = decodeBounded(File(slide.right.path), halfW, safeH)

                when {
                    left != null && right != null -> DecodedSlide.Paired(
                        slideKey = slideKey,
                        kenBurnsEnabled = kenBurnsEnabled,
                        leftBitmap = left,
                        rightBitmap = right
                    )
                    left != null -> DecodedSlide.Single(
                        slideKey = slideKey,
                        kenBurnsEnabled = kenBurnsEnabled,
                        bitmap = left,
                        blurredBackdrop = createBlurredBackdrop(left),
                        portraitMode = PortraitMode.BLURRED_BACKGROUND,
                        isPortrait = left.height > left.width
                    )
                    right != null -> DecodedSlide.Single(
                        slideKey = slideKey,
                        kenBurnsEnabled = kenBurnsEnabled,
                        bitmap = right,
                        blurredBackdrop = createBlurredBackdrop(right),
                        portraitMode = PortraitMode.BLURRED_BACKGROUND,
                        isPortrait = right.height > right.width
                    )
                    else -> null
                }
            }
        }
    }

    fun decodeBounded(file: File, maxWidth: Int, maxHeight: Int): Bitmap? {
        if (!file.exists() || !file.isFile || !file.canRead()) return null

        val decodedViaImageDecoder = runCatching {
            val source = ImageDecoder.createSource(file)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = false

                val srcW = info.size.width
                val srcH = info.size.height
                if (srcW > 0 && srcH > 0) {
                    val scale = min(
                        1.0f,
                        min(maxWidth.toFloat() / srcW, maxHeight.toFloat() / srcH)
                    )
                    if (scale < 1.0f) {
                        decoder.setTargetSize(
                            (srcW * scale).roundToInt().coerceAtLeast(1),
                            (srcH * scale).roundToInt().coerceAtLeast(1)
                        )
                    }
                }
            }
        }.getOrNull()

        if (decodedViaImageDecoder != null) return decodedViaImageDecoder

        // Fallback via BitmapFactory + EXIF orientation
        return decodeWithBitmapFactory(file, maxWidth, maxHeight)
    }

    private fun decodeWithBitmapFactory(file: File, maxWidth: Int, maxHeight: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var inSample = 1
            while ((bounds.outWidth / inSample) > maxWidth * 2 ||
                (bounds.outHeight / inSample) > maxHeight * 2
            ) {
                inSample *= 2
            }

            val opts = BitmapFactory.Options().apply {
                inSampleSize = inSample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val raw = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
            applyExifOrientation(file, raw)
        }.getOrNull()
    }

    private fun applyExifOrientation(file: File, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            ExifInterface(file).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.preScale(-1f, 1f)
            }
            else -> return bitmap
        }

        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    /**
     * Generates a tiny soft-blurred backdrop bitmap (~36 KB) for single portrait photos.
     * Uses two fast box-blur passes on a 128x72 downscale — negligible CPU and memory.
     */
    internal fun createBlurredBackdrop(source: Bitmap): Bitmap {
        val small = Bitmap.createScaledBitmap(source, BLUR_WIDTH, BLUR_HEIGHT, true)
        val mutable = if (small.isMutable && small.config == Bitmap.Config.ARGB_8888) {
            small
        } else {
            small.copy(Bitmap.Config.ARGB_8888, true).also {
                if (small !== source) small.recycle()
            }
        }

        val w = mutable.width
        val h = mutable.height
        val pixels = IntArray(w * h)
        val temp = IntArray(w * h)
        mutable.getPixels(pixels, 0, w, 0, 0, w, h)

        repeat(2) {
            boxBlurHorizontal(pixels, temp, w, h, BLUR_RADIUS)
            boxBlurVertical(temp, pixels, w, h, BLUR_RADIUS)
        }

        mutable.setPixels(pixels, 0, w, 0, 0, w, h)
        return mutable
    }

    private fun boxBlurHorizontal(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
        val div = radius * 2 + 1
        for (y in 0 until h) {
            val rowOffset = y * w
            var rSum = 0
            var gSum = 0
            var bSum = 0

            for (i in -radius..radius) {
                val p = src[rowOffset + i.coerceIn(0, w - 1)]
                rSum += (p shr 16) and 0xFF
                gSum += (p shr 8) and 0xFF
                bSum += p and 0xFF
            }

            for (x in 0 until w) {
                dst[rowOffset + x] = (0xFF shl 24) or
                    ((rSum / div) shl 16) or
                    ((gSum / div) shl 8) or
                    (bSum / div)

                val outIdx = max(0, x - radius)
                val inIdx = min(w - 1, x + radius + 1)
                val pOut = src[rowOffset + outIdx]
                val pIn = src[rowOffset + inIdx]

                rSum += ((pIn shr 16) and 0xFF) - ((pOut shr 16) and 0xFF)
                gSum += ((pIn shr 8) and 0xFF) - ((pOut shr 8) and 0xFF)
                bSum += (pIn and 0xFF) - (pOut and 0xFF)
            }
        }
    }

    private fun boxBlurVertical(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
        val div = radius * 2 + 1
        for (x in 0 until w) {
            var rSum = 0
            var gSum = 0
            var bSum = 0

            for (i in -radius..radius) {
                val p = src[i.coerceIn(0, h - 1) * w + x]
                rSum += (p shr 16) and 0xFF
                gSum += (p shr 8) and 0xFF
                bSum += p and 0xFF
            }

            for (y in 0 until h) {
                dst[y * w + x] = (0xFF shl 24) or
                    ((rSum / div) shl 16) or
                    ((gSum / div) shl 8) or
                    (bSum / div)

                val outIdx = max(0, y - radius)
                val inIdx = min(h - 1, y + radius + 1)
                val pOut = src[outIdx * w + x]
                val pIn = src[inIdx * w + x]

                rSum += ((pIn shr 16) and 0xFF) - ((pOut shr 16) and 0xFF)
                gSum += ((pIn shr 8) and 0xFF) - ((pOut shr 8) and 0xFF)
                bSum += (pIn and 0xFF) - (pOut and 0xFF)
            }
        }
    }
}
