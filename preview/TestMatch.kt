import com.plx.lx04cast.lyrics.TrackMatch

fun main() {
    val cast = "Justin Bieber/The Kid LAROI"
    fun rank(track:String, credit:String, length:Double) =
        TrackMatch.score("STAY",cast,"SWAG LIVE FROM COACHELLA (Weekend I) [Explicit]",150.0,
            track,credit,"",length)
    check(rank("Unstable","Justin Bieber",158.0) < 0)
    check(rank("Stay","Other",150.0) < 0)
    check(rank("STAY","Justin Bieber",200.0) < 0)
    check(rank("STAY","Justin Bieber, The Kid Laroi",142.0) > rank("STAY","The Kid LAROI",142.0))
    check(TrackMatch.score("晚风","歌手甲/歌手乙","",211.0,"晚风","歌手乙、歌手甲","",211.0) > 0)
    val candidates = generateSequence(::readLine).map { it.split('\t') }.filter { it.size == 4 }
        .map { rank(it[1],it[2],it[3].toDouble()) to it }
        .filter { it.first >= 0 }.sortedByDescending { it.first }.toList()
    if (candidates.isNotEmpty()) println(candidates.first().second)
    println("TrackMatch checks passed")
}
