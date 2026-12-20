package com.plx.lx04cast

/** Match a single voice operation on one launcher thread. Never forward other apps' commands. */
internal object VoiceRoute {
    const val FILTER = "PlaybackControllerOperation onProcess|ThirdPartyAppProxy (dispatch (next|previous|pause|play)|package )"
    private val line = Regex(
        """^\s*(\d+)\.(\d{3})\s+(\d+)\s+(\d+\s+\d+)\s+I\s+(MICO\.ope|MICO\.video)\s*:\s*(?:\[[^]]+]\s*)?(.+)$"""
    )

    fun match(lines: Sequence<String>, uid: Int, from: Long, to: Long): String? {
        var thread: String? = null
        var operation = 0L
        var command: String? = null
        for (raw in lines) {
            val m = line.matchEntire(raw) ?: continue
            val (seconds, millis, owner, worker, tag, message) = m.destructured
            if (owner.toIntOrNull() != uid) continue
            val at = (seconds.toLongOrNull() ?: continue) * 1000 + millis.toLong()
            if (at !in from..to) continue
            if (tag == "MICO.ope" && message == "PlaybackControllerOperation onProcess") {
                thread = worker
                operation = at
                command = null
                continue
            }
            if (tag != "MICO.video" || worker != thread || at - operation !in 0L..1000L) continue
            when {
                message.startsWith("ThirdPartyAppProxy dispatch ") ->
                    command = message.removePrefix("ThirdPartyAppProxy dispatch ").takeIf {
                        it == "next" || it == "previous" || it == "pause" || it == "play"
                    }
                message.startsWith("ThirdPartyAppProxy package ") && command != null ->
                    return command.takeIf { message.startsWith("ThirdPartyAppProxy package com.xiaomi.micolauncher,") }
            }
        }
        return null
    }
}
