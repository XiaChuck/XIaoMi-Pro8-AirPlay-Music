package com.plx.lx04cast.lyrics

fun main() {
    fun score(seconds: Double, singer: String = "小阿七") =
        TrackMatch.score("从前说(Edit)", "小阿七", "从前说(Edit)", 212.5,
            "从前说", singer, "", seconds)
    check(score(202.527) == -1)
    check(score(213.0) > 0)
    check(score(213.0, "other") == -1)
    val times = longArrayOf(10000, 15000, 20000, 25100)
    val labels = listOf("A test", "B test", "A test", "C test")
    check(TrackMatch.liveIndex("A, test!", 18300, times, labels) == 2)
    check(TrackMatch.liveIndex("A test", 10200, times, labels) == 0)
    check(TrackMatch.liveIndex("B test", 24000, times, labels) == -1)
    check(TrackMatch.liveIndex("other", 20000, times, labels) == -1)
    println("Lyric matching: 7 cases passed")
}
