package io.github.enerccio.joi.app.core

/** The sizes of a photo made ready to send: the longest side at most [MAX_SIDE] pixels (`ChatImages.MAX_SIDE` of the server). */
object ImageSizes {
    const val MAX_SIDE = 1568

    /** The largest power of two to decode by that still leaves the longest side at least `maxSide` (the rest is scaled exactly). */
    fun sampleSize(width: Int, height: Int, maxSide: Int = MAX_SIDE): Int {
        var sample = 1
        while (maxOf(width, height) / (sample * 2) >= maxSide) sample *= 2
        return sample
    }

    /** The size it is scaled to: as it is when it fits, else the longest side at `maxSide` and the other in proportion. */
    fun fit(width: Int, height: Int, maxSide: Int = MAX_SIDE): Pair<Int, Int> {
        val longest = maxOf(width, height)
        if (longest <= maxSide) return width to height
        val scale = maxSide.toDouble() / longest
        return maxOf(1, Math.round(width * scale).toInt()) to maxOf(1, Math.round(height * scale).toInt())
    }
}
