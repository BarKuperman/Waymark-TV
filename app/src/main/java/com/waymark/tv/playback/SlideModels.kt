package com.waymark.tv.playback

import android.graphics.Bitmap
import com.waymark.tv.data.db.PhotoEntity
import com.waymark.tv.data.prefs.PortraitMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PhotoDisplayInfo(
    val path: String,
    val fileName: String,
    val folderName: String,
    val isPortrait: Boolean,
    val takenAtEpochMs: Long?,
    val dateLabel: String?,
    val locationLabel: String?,
    val deviceName: String?,
    /** Preserved for v2 corner mini-map pin overlay. */
    val latitude: Double?,
    /** Preserved for v2 corner mini-map pin overlay. */
    val longitude: Double?
) {
    companion object {
        fun formatDate(epochMs: Long?): String? {
            if (epochMs == null || epochMs <= 0L) return null
            val fmt = SimpleDateFormat("MMM d, yyyy", Locale.ENGLISH)
            return fmt.format(Date(epochMs))
        }
    }
}

sealed class Slide {
    abstract val photoPaths: List<String>

    data class Single(val photo: PhotoEntity) : Slide() {
        override val photoPaths: List<String> = listOf(photo.path)
    }

    data class Paired(val left: PhotoEntity, val right: PhotoEntity) : Slide() {
        override val photoPaths: List<String> = listOf(left.path, right.path)
    }
}

sealed class ResolvedSlide {
    data class Single(val photo: PhotoDisplayInfo) : ResolvedSlide()
    data class Paired(val left: PhotoDisplayInfo, val right: PhotoDisplayInfo) : ResolvedSlide()
}

sealed class DecodedSlide {
    abstract val slideKey: Long
    abstract val kenBurnsEnabled: Boolean

    data class Single(
        override val slideKey: Long,
        override val kenBurnsEnabled: Boolean,
        val bitmap: Bitmap,
        val blurredBackdrop: Bitmap?,
        val portraitMode: PortraitMode,
        val isPortrait: Boolean
    ) : DecodedSlide()

    data class Paired(
        override val slideKey: Long,
        override val kenBurnsEnabled: Boolean,
        val leftBitmap: Bitmap,
        val rightBitmap: Bitmap
    ) : DecodedSlide()

    fun recycleAll() {
        when (this) {
            is Single -> {
                if (!bitmap.isRecycled) bitmap.recycle()
                if (blurredBackdrop != null && !blurredBackdrop.isRecycled) blurredBackdrop.recycle()
            }
            is Paired -> {
                if (!leftBitmap.isRecycled) leftBitmap.recycle()
                if (!rightBitmap.isRecycled) rightBitmap.recycle()
            }
        }
    }
}
