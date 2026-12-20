package com.plx.lx04cast.player

/** Bounds for the 44.1 kHz receiver. The sender normally buffers ~2 s and our queue holds ~5 s.
 * Never size an allocation from a remote timestamp or the device's wall clock. */
internal object AudioTiming {
    const val WINDOW_US = 5_000_000L
    const val BLOCK_BYTES = 4096
    fun due(now: Long, remote: Long, next: Long, fallback: Long): Long {
        val window = (now - WINDOW_US)..(now + WINDOW_US)
        if (remote > 0 && remote in window) return remote
        return if (next in window) maxOf(next, now + fallback) else now + fallback
    }

    inline fun silence(us: Long, rate: Int, stride: Int, emit: (Int) -> Boolean): Boolean {
        if (us !in 0L..WINDOW_US) return false
        var remaining = (us * rate / 1_000_000 * stride).toInt()
        while (remaining > 0) {
            val amount = minOf(remaining, BLOCK_BYTES)
            if (!emit(amount)) return false
            remaining -= amount
        }
        return true
    }
}
