package com.plx.lx04cast

fun main() {
    val gate = StockSkipGate()
    val click = "  1797900244.343 10044 22271 22271 I MICO.player: [main] AudioPlayerService onSkipToNext"
    val error = "  1797900246.076 10044 22271 22271 W MICO.player: [main] BasePlaylistController#AudioPlayerListener onError mPlayingErrorCount = 0"
    val followUp = click.replace("244.343","246.480")
    gate.reset(1797900242111)
    gate.confirmPosition()
    check(gate.accept(true, 10044, 1797900244485, sequenceOf(click)))
    check(!gate.accept(true, 10044, 1797900244630, sequenceOf(click)))
    gate.reset(1797900245208)
    gate.reset(1797900245737)
    check(!gate.accept(true, 10044, 1797900246492, sequenceOf(click,error)))
    check(!gate.accept(true, 10044, 1797900246492, null))
    check(!gate.accept(true, 10044, 1797900246492, sequenceOf(followUp.replace("10044","10043"))))
    check(!gate.accept(true, 10044, 1797900246492, sequenceOf(followUp.replaceFirst("22271","22272"))))
    check(gate.accept(true, 10044, 1797900246492, sequenceOf(followUp)))
    val previous = followUp.replace("246.480","247.054").replace("Next","Previous")
    check(gate.accept(false, 10044, 1797900247123, sequenceOf(previous)))
    check(!gate.accept(true, 10044, 1797900247126, sequenceOf(previous)))
    gate.confirmPosition()
    check(gate.accept(false, 10044, 1797900247492, null))
    check(!gate.accept(true, 10044, 1797900247492, emptySequence()))
    val single = StockSkipGate()
    single.reset(1797900244100)
    check(single.take(10044, 1797900244485, sequenceOf(click)) == "next")
    check(single.take(10044, 1797900244500, sequenceOf(click)) == null)
    check(single.take(10044, 1797900246100, sequenceOf(error)) == null)
    check(single.take(10044, 1797900247123, sequenceOf(previous)) == "previous")
    single.reset(1797900247200)
    check(single.take(10044, 1797900247400, sequenceOf(followUp)) == null)
    println("Stock card: 16 checks passed")

    val tap = "  1797915169.468 10044 22271 22271 D MICO.player: [main] MusicPlayerApi playRecommendOrShowPlayerView"
    val leave = "  1797915169.565 10044 22271 22271 D MICO.lifecycle: [main] Activity onPause Launcher, com.xiaomi.micolauncher.Launcher@37d5625"
    val resume = "  1797915169.656 10044 22271 22271 D MICO.lifecycle: [main] Activity onResume PlayerActivityV2, com.xiaomi.micolauncher.skills.music.view_v2.PlayerActivityV2@5c939ea"
    fun opens(vararg lines: String): Int {
        val gate = StockCoverGate(1797915169000)
        return lines.count { gate.take(10044, 1797915169700, it) }
    }
    check(opens(tap, leave, resume) == 1)
    check(opens(tap, leave, resume, resume) == 1)
    check(opens(leave, resume) == 0)
    check(opens(tap, resume) == 0)
    check(opens(tap, leave, resume.replace("22271", "22272")) == 0)
    check(opens(tap.replace("10044", "10045"), leave, resume) == 0)
    check(opens(tap, leave.replaceFirst("22271", "22272"), resume) == 0)
    check(opens(tap, leave, resume.replace("5169.", "5170.")) == 0)
    check(opens(tap, leave, click) == 0)
    check(opens(tap, leave, resume.replace("PlayerActivityV2", "OtherActivity")) == 0)
    check(opens(tap.replace("5169.", "5168."), leave, resume) == 0)
    println("Home cover: 11 checks passed")
}
