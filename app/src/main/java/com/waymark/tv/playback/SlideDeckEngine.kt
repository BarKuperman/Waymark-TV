package com.waymark.tv.playback

import com.waymark.tv.data.db.PhotoEntity
import com.waymark.tv.data.geo.OfflineCityIndex
import com.waymark.tv.data.prefs.PortraitMode
import com.waymark.tv.data.prefs.ShuffleMode
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.random.Random

/**
 * No-repeat shuffle deck with configurable [ShuffleMode] and smart portrait pairing.
 *
 * - Cycles through every unshown photo before repeating in all shuffle modes.
 * - Supports [ShuffleMode.UNIFORM], [ShuffleMode.BALANCED_BY_YEAR], and [ShuffleMode.FAVOR_RECENT].
 * - In [PortraitMode.SIDE_BY_SIDE], pairs two vertical photos side-by-side,
 *   optionally preferring photos from the same trip (within ±7 days or ~50 km).
 * - Keeps a bounded back-history so D-pad Left works seamlessly.
 */
class SlideDeckEngine(
    photos: List<PhotoEntity>,
    private val portraitMode: PortraitMode,
    private val preferSameTripPairing: Boolean = true,
    private val shuffleMode: ShuffleMode = ShuffleMode.UNIFORM,
    private val random: Random = Random.Default
) {
    private val allPhotos: List<PhotoEntity> = photos.toList()
    private val queue: MutableList<PhotoEntity> = mutableListOf()
    private val upcoming: ArrayDeque<Slide> = ArrayDeque()
    private val history: MutableList<Slide> = mutableListOf()
    private var historyCursor: Int = -1

    init {
        refillQueue(initial = true)
    }

    val isEmpty: Boolean get() = allPhotos.isEmpty()

    fun nextSlide(): Slide? {
        if (allPhotos.isEmpty()) return null

        // If user stepped backward, replay forward through history first
        if (historyCursor in 0 until history.lastIndex) {
            historyCursor++
            return history[historyCursor]
        }

        val slide = if (upcoming.isNotEmpty()) {
            upcoming.removeFirst()
        } else {
            buildNextSlide() ?: return null
        }

        history.add(slide)
        if (history.size > MAX_HISTORY) {
            history.removeAt(0)
        }
        historyCursor = history.lastIndex
        return slide
    }

    fun previousSlide(): Slide? {
        if (historyCursor <= 0) return null
        historyCursor--
        return history[historyCursor]
    }

    /**
     * Peeks up to [count] upcoming slides without consuming them (used to prefetch
     * the next bitmap and pre-resolve the next 3 slides' GPS locations).
     */
    fun peekUpcoming(count: Int): List<Slide> {
        if (allPhotos.isEmpty() || count <= 0) return emptyList()
        val result = mutableListOf<Slide>()

        var cursor = historyCursor + 1
        while (cursor <= history.lastIndex && result.size < count) {
            result.add(history[cursor])
            cursor++
        }

        var idx = 0
        while (result.size < count) {
            if (idx >= upcoming.size) {
                val generated = buildNextSlide() ?: break
                upcoming.addLast(generated)
            }
            result.add(upcoming[idx])
            idx++
        }

        return result
    }

    private fun buildNextSlide(): Slide? {
        if (queue.isEmpty()) {
            refillQueue(initial = false)
        }
        if (queue.isEmpty()) return null

        val first = queue.removeAt(0)

        if (portraitMode != PortraitMode.SIDE_BY_SIDE || !first.isPortrait) {
            return Slide.Single(first)
        }

        val partnerIndex = findPartnerPortraitIndex(first)
        if (partnerIndex >= 0) {
            val second = queue.removeAt(partnerIndex)
            return Slide.Paired(first, second)
        }

        // Odd leftover portrait at end of cycle falls back cleanly to single slide
        return Slide.Single(first)
    }

    private fun findPartnerPortraitIndex(first: PhotoEntity): Int {
        if (queue.isEmpty()) return -1

        if (preferSameTripPairing) {
            for (i in queue.indices) {
                val candidate = queue[i]
                if (!candidate.isPortrait) continue
                if (isSameTrip(first, candidate)) return i
            }
        }

        for (i in queue.indices) {
            if (queue[i].isPortrait) return i
        }

        return -1
    }

    private fun isSameTrip(a: PhotoEntity, b: PhotoEntity): Boolean {
        val t1 = a.takenAtEpochMs
        val t2 = b.takenAtEpochMs
        if (t1 != null && t2 != null && abs(t1 - t2) <= SAME_TRIP_WINDOW_MS) {
            return true
        }
        val lat1 = a.latitude
        val lon1 = a.longitude
        val lat2 = b.latitude
        val lon2 = b.longitude
        if (lat1 != null && lon1 != null && lat2 != null && lon2 != null) {
            val km = OfflineCityIndex.haversineKm(lat1, lon1, lat2, lon2)
            if (km <= SAME_TRIP_DISTANCE_KM) return true
        }
        return false
    }

    private fun refillQueue(initial: Boolean) {
        queue.clear()
        if (allPhotos.isEmpty()) return

        if (initial) {
            val unshown = allPhotos.filter { it.lastShownAt == 0L }
            val shown = allPhotos.filter { it.lastShownAt > 0L }.sortedBy { it.lastShownAt }
            if (unshown.isNotEmpty()) {
                queue.addAll(orderPhotos(unshown))
                queue.addAll(shown)
            } else {
                queue.addAll(orderPhotos(allPhotos))
            }
        } else {
            queue.addAll(orderPhotos(allPhotos))
        }
    }

    private fun orderPhotos(photos: List<PhotoEntity>): List<PhotoEntity> {
        if (photos.size <= 1) return photos
        return when (shuffleMode) {
            ShuffleMode.UNIFORM -> photos.shuffled(random)
            ShuffleMode.BALANCED_BY_YEAR -> orderBalancedByYear(photos)
            ShuffleMode.FAVOR_RECENT -> orderFavorRecent(photos)
        }
    }

    /**
     * Groups photos by capture year and emits randomized round-robin turns across all
     * non-empty year buckets so every year gets equal representation early in the cycle
     * while still showing every photo exactly once.
     */
    private fun orderBalancedByYear(photos: List<PhotoEntity>): List<PhotoEntity> {
        val buckets = photos
            .groupBy { extractYear(it.takenAtEpochMs) }
            .mapValues { (_, list) -> ArrayDeque(list.shuffled(random)) }
            .toMutableMap()

        val result = ArrayList<PhotoEntity>(photos.size)
        val activeYears = buckets.keys.toMutableList()

        while (activeYears.isNotEmpty()) {
            activeYears.shuffle(random)
            val iterator = activeYears.iterator()
            while (iterator.hasNext()) {
                val year = iterator.next()
                val deque = buckets[year]
                if (deque == null || deque.isEmpty()) {
                    iterator.remove()
                } else {
                    result.add(deque.removeFirst())
                    if (deque.isEmpty()) {
                        iterator.remove()
                    }
                }
            }
        }
        return result
    }

    /**
     * Weighted permutation without replacement (Efraimidis-Spirakis):
     * assigns each photo a recency weight based on age relative to the newest photo year,
     * then sorts by `ln(u) / weight` descending so newer years appear much more frequently
     * up front while every photo still appears exactly once per cycle.
     */
    private fun orderFavorRecent(photos: List<PhotoEntity>): List<PhotoEntity> {
        val years = photos.map { extractYear(it.takenAtEpochMs) }
        val maxYear = years.filter { it > 0 }.maxOrNull() ?: return photos.shuffled(random)

        return photos.indices
            .map { idx ->
                val year = years[idx]
                val weight = if (year > 0) {
                    val age = (maxYear - year).coerceAtLeast(0)
                    RECENCY_DECAY_PER_YEAR.pow(age.toDouble()).coerceAtLeast(MIN_RECENCY_WEIGHT)
                } else {
                    UNKNOWN_DATE_WEIGHT
                }
                val u = random.nextDouble().coerceIn(1e-12, 1.0 - 1e-12)
                val key = ln(u) / weight
                idx to key
            }
            .sortedByDescending { it.second }
            .map { photos[it.first] }
    }

    private fun extractYear(epochMs: Long?): Int {
        if (epochMs == null || epochMs <= 0L) return 0
        val cal = Calendar.getInstance()
        cal.timeInMillis = epochMs
        return cal.get(Calendar.YEAR)
    }

    companion object {
        private const val MAX_HISTORY = 50
        private const val SAME_TRIP_WINDOW_MS = 7L * 24L * 60L * 60L * 1000L
        private const val SAME_TRIP_DISTANCE_KM = 50.0
        private const val RECENCY_DECAY_PER_YEAR = 0.72
        private const val MIN_RECENCY_WEIGHT = 0.08
        private const val UNKNOWN_DATE_WEIGHT = 0.25
    }
}
