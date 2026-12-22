package com.plx.lx04cast

/** Match the X08A home tile action and the corresponding foreground transition.
 * Never treat a player resume by itself (e.g. Back) as another tap. */
internal class StockCoverGate(private val started: Long) {
    private var tap = -1L
    private var process = ""
    private var leftHome = false
    private var lastSeen = -1L

    fun take(uid: Int, now: Long, line: String): Boolean {
        val m = entry.matchEntire(line) ?: return false
        val (seconds, ms, owner, pid, tid, tag, message) = m.destructured
        if (owner.toIntOrNull() != uid || pid != tid) return false
        val at = (seconds.toLongOrNull() ?: return false) * 1000 + ms.toLong()
        if (at !in maxOf(started, now - 1800, lastSeen)..now) return false
        lastSeen = at
        if (tag == "MICO.player" && message == TAP) {
            tap = at
            process = pid
            leftHome = false
            return false
        }
        if (tag != "MICO.lifecycle" || pid != process || at - tap !in 0L..1500L) return false
        if (message.startsWith(PAUSE)) {
            leftHome = true
        } else if (message.startsWith(RESUME)) {
            process = ""
            return leftHome
        }
        return false
    }

    companion object {
        private const val TAP = "MusicPlayerApi playRecommendOrShowPlayerView"
        private const val PAUSE = "Activity onPause Launcher, com.xiaomi.micolauncher.Launcher@"
        private const val RESUME = "Activity onResume PlayerActivityV2, com.xiaomi.micolauncher.skills.music.view_v2.PlayerActivityV2@"
        const val FILTER = "$TAP|Activity onPause Launcher,|Activity onResume PlayerActivityV2,"
        private val entry = Regex(
            """^\s*(\d+)\.(\d{3})\s+(\d+)\s+(\d+)\s+(\d+)\s+D\s+(MICO\.player|MICO\.lifecycle)\s*:\s*\[main]\s+(.+)$"""
        )
    }
}
