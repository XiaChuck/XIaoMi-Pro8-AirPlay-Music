import com.plx.lx04cast.player.AudioTiming

fun main() {
    val now = 1_780_123_456_789_000L
    val anomaly = 296881416L * 1_000_000 / 176400
    for (bad in listOf(anomaly,Long.MAX_VALUE,Long.MIN_VALUE,-1L,5_000_001L)) {
        check(!AudioTiming.silence(bad,44100,4) { error("Unexpected allocation") })
        if (bad > 5_000_000L) check(AudioTiming.due(now,now + bad,0,500000)==now+500000)
    }
    check(AudioTiming.due(now,now+2000000,0,500000)==now+2000000)
    check(AudioTiming.due(now,0,now+750000,500000)==now+750000)
    for (us in listOf(0L,55L,10000L,41229L,250000L,5000000L)) {
        var bytes = 0
        check(AudioTiming.silence(us,44100,4) { check(it in 1..4096 && it%4==0); bytes += it; true })
        check(bytes.toLong() == us * 44100 / 1000000 * 4)
    }
    var emitted = 0
    check(!AudioTiming.silence(3000000L,44100,4) { ++emitted < 2 })
    check(emitted == 2)
    println("Timing and flush cases passed")
}
