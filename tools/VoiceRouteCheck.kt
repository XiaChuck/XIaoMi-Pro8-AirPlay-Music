package com.plx.lx04cast

// Run as a JVM program together with VoiceRoute.kt. Fixtures contain no voice transcripts.
fun main() {
    val prefix = "  1797760856."
    val op = prefix + "519 10044   995  1164 I MICO.ope: [mico-thread-pool-2] PlaybackControllerOperation onProcess"
    val next = prefix + "552 10044   995  1164 I MICO.video: [mico-thread-pool-2] ThirdPartyAppProxy dispatch next"
    val stock = prefix + "553 10044   995  1164 I MICO.video: [mico-thread-pool-2] ThirdPartyAppProxy package com.xiaomi.micolauncher, processor = stock"
    fun route(vararg lines: String) = VoiceRoute.match(lines.asSequence(), 10044, 1797760854025, 1797760857336)
    check(route(op, next, stock) == "next")
    check(route(op, next.replace("next", "previous"), stock) == "previous")
    check(route(op, next, stock.replace("micolauncher", "other")) == null)
    check(route(op, next, stock.replace("10044", "10045")) == null)
    check(route(op, next.replace("1164", "1165"), stock) == null)
    check(route(op, next.replace("next", "play"), stock) == "play")
    check(route(op, next.replace("next", "pause"), stock) == "pause")
    check(route(op, next.replace("next", "stop"), stock) == null)
    check(route(op, next.replace("next", "pause"), stock.replace("micolauncher","other")) == null)
    check(route(next, stock) == null)
    check(route(op, next) == null)
    check(route(op, stock, next) == null)
    check(route(op.replace("0856", "0853"), next, stock) == null)
    check(route(op.replace("0856", "0855"), next, stock) == null)
    check(route(op, next, stock.replace("0856", "0858")) == null)
    check(route(op, next, op, stock) == null)
    println("Voice route: 16 cases passed")
}
