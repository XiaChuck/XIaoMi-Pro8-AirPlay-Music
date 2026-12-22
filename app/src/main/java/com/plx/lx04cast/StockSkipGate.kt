package com.plx.lx04cast

/** A queue position also moves on decoder failure. Only a new launcher transport
 * command proves a skip. Times here are the device's log clock, in milliseconds. */
internal class StockSkipGate {
    private var publishedAt = 0L
    private var consumed = -1L
    private var settled = false

    fun reset(now: Long) {
        publishedAt = now
        settled = false
    }

    fun confirmPosition() { settled = true }

    fun since(now: Long) = maxOf(publishedAt, consumed + 1, now - 3000)

    fun accept(forward: Boolean, uid: Int, now: Long, lines: Sequence<String>?): Boolean {
        // Without the optional log permission require a known baseline first.
        if (lines == null) return settled
        return take(uid, now, lines) == (if (forward) "next" else "previous")
    }

    fun take(uid: Int, now: Long, lines: Sequence<String>): String? {
        val from = since(now)
        var latest = -1L
        var next = false
        for (raw in lines) {
            val m = entry.matchEntire(raw) ?: continue
            val (seconds, ms, owner, pid, tid, direction) = m.destructured
            if (owner.toIntOrNull() != uid || pid != tid) continue
            val at = (seconds.toLongOrNull() ?: continue) * 1000 + ms.toLong()
            if (at !in from..now || at <= latest) continue
            latest = at
            next = direction == "Next"
        }
        if (latest < 0) return null
        consumed = latest
        return if (next) "next" else "previous"
    }

    companion object {
        const val FILTER = "AudioPlayerService onSkipTo(Next|Previous)"
        private val entry = Regex(
            """^\s*(\d+)\.(\d{3})\s+(\d+)\s+(\d+)\s+(\d+)\s+I\s+MICO\.player\s*:\s*\[main]\s+$FILTER\s*$"""
        )
    }
}
