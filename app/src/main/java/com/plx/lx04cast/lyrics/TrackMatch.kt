package com.plx.lx04cast.lyrics

import java.util.Locale
import kotlin.math.abs

/** Rank catalog matches without trusting the order or a fuzzy album search.
 * Artist fields commonly contain a slash between collaborators. Never use it as a track name. */
object TrackMatch {
    private val punctuation = Regex("[^\\p{L}\\p{N}]")
    private val suffix = Regex("\\s*(?:\\([^)]*\\)|（[^）]*）|\\[[^]]*]|【[^】]*】)")
    private val credits = Regex("(?i)\\s*(?:[/／、，,;；&]|\\s+feat\\.?\\s+|\\s+ft\\.?\\s+)\\s*")
    private fun key(s:String) = s.lowercase(Locale.ROOT).replace(punctuation, "")
    private fun base(s:String) = key(s.replace(suffix, "").substringBefore(" - "))
    fun artists(s:String) = s.split(credits).map { it.trim() }.filter { it.isNotEmpty() }

    fun score(title:String, artist:String, album:String, seconds:Double,
              resultTitle:String, resultArtist:String, resultAlbum:String, resultSeconds:Double):Int {
        val exact = key(title) == key(resultTitle)
        if (!exact && (base(title).isEmpty() || base(title) != base(resultTitle))) return -1
        val wanted = artists(artist).map(::key).filter(String::isNotBlank).toSet()
        val got = artists(resultArtist).map(::key).toSet()
        val matches = wanted.count { it in got }
        if (wanted.isNotEmpty() && matches == 0 && key(artist) != key(resultArtist)) return -1
        val sameAlbum = album.isNotBlank() && key(album) == key(resultAlbum)
        val delta = if(seconds > 0 && resultSeconds > 0) abs(seconds - resultSeconds) else null
        // An edit and an album track can share both title and singer but not a timeline.
        if (delta != null && delta > 4.0) return -1
        if (wanted.isEmpty() && !sameAlbum && (delta == null || delta > 3)) return -1
        return (if (exact) 26 else 8) + matches * 9 + (if (sameAlbum) 25 else 0) +
            (if (delta == null) 0 else (22 - delta.toInt().coerceAtMost(22)))
    }

    /** Match a moving QQ Music line to the closest occurrence, including repeated choruses. */
    fun liveIndex(text: String, at: Long, times: LongArray, labels: List<String>): Int {
        val words = key(text)
        if (words.length < 2) return -1
        var best = -1
        var distance = 8001L
        for (i in times.indices) {
            val d = abs(times[i] - at)
            if (d < distance && words == key(labels[i])) {
                distance = d
                best = i
            }
        }
        return best
    }
}
