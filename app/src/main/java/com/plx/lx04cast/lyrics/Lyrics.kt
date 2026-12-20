package com.plx.lx04cast.lyrics

import com.plx.lx04cast.StateHub
import android.os.Handler
import android.os.Looper
import com.plx.lx04cast.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

data class LyricLine(val timeMs: Long, val text: String)

data class Lyrics(val lines: List<LyricLine>, val synced: Boolean)

/**
 * A stable identity for one lyric lookup. AirPlay metadata from some apps puts a lyric
 * line in [title] and the real "artist/song (extra)" information in [artist]; using the
 * raw title would issue a new lookup for every lyric line. queryFor() extracts a stable
 * song identity when possible.
 */
data class LyricsQuery(
    val key: String,
    val title: String,
    val artist: String,
    val album: String,
    val fallbackTitle: String? = null,
    val fallbackArtist: String? = null,
    /** NetEase Cloud Music's song id, when the DLNA sender supplied one. */
    val neteaseId: String? = null,
    val durationMs: Long = 0L
)

private data class ParsedSong(val title: String, val artist: String)

/**
 * Fetches lyrics for the current track: lrclib.net first (synced when available),
 * api.lyrics.ovh as a plain-text fallback. Failures are logged and never block playback.
 */
object LyricsRepository {
    private const val TAG = "LX04Lyrics"
    private const val LRCLIB_SEARCH = "https://lrclib.net/api/search"
    private const val LYRICS_OVH = "https://api.lyrics.ovh/v1"
    private const val NETEASE_LYRIC = "https://music.163.com/api/song/lyric"
    private const val USER_AGENT = "LX04Cast/0.1 (Android; AirPlay/DLNA receiver)"
    private const val NETEASE_USER_AGENT = "Mozilla/5.0 (Linux; Android 8.1; LX04Cast)"
    private const val CACHE_MAX = 8
    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "lyrics").apply { isDaemon = true } }
    /** Cache positive results only. A temporary DNS failure must not survive a replay. */
    private val cache = object : LinkedHashMap<String, Lyrics>(CACHE_MAX, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Lyrics>?): Boolean =
            size > CACHE_MAX
    }
    private val cacheLock = Any()
    /** All callbacks waiting for one in-flight lookup. Every waiter must eventually be called. */
    private val pending = HashMap<String, MutableList<(Lyrics?) -> Unit>>()
    private val pendingLock = Any()
    private val latestKey = AtomicReference("")

    fun queryFor(
        title: String?,
        artist: String?,
        album: String?,
        neteaseId: String? = null
    ): LyricsQuery? {
        val rawTitle = title?.trim().orEmpty()
        val rawArtist = artist?.trim().orEmpty()
        val rawAlbum = album?.trim().orEmpty()
        val id = neteaseId?.trim()?.takeIf { it.isNotEmpty() }
        if (id != null) {
            // NetEase's DIDL id is an exact song identity, unlike title/artist metadata
            // that may include a lyric line or an English translation.
            return LyricsQuery(
                key = "netease|$id",
                title = rawTitle,
                artist = rawArtist,
                album = rawAlbum,
                fallbackTitle = rawTitle,
                fallbackArtist = rawArtist,
                neteaseId = id
            )
        }
        if (rawTitle.isEmpty()) return null
        val parsed = parseSongFromArtist(rawArtist)
        val track = parsed?.title ?: rawTitle
        val singer = parsed?.artist ?: rawArtist
        // A moving lyric in the title is display data, never a search term.
        val key = listOf(track, singer, rawAlbum).joinToString("|") { it.lowercase(Locale.ROOT) }
        return LyricsQuery("song|$key", track, singer, rawAlbum)
    }

    fun movingLine(query: LyricsQuery, title: String?, artist: String?): String? {
        if (artist == query.artist || title == query.title || title == query.album) return null
        return title?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun fetch(initial: LyricsQuery, callback: (Lyrics?) -> Unit) {
        val duration = StateHub.state.durationMs
        val query = initial.copy(key = "v2|" + initial.key + "|ms:" + (duration / 1000), durationMs = duration)
        latestKey.set(query.key)
        val cached = synchronized(cacheLock) { cache[query.key] }
        if (cached != null) {
            callback(cached)
            return
        }
        synchronized(pendingLock) {
            val waiting = pending[query.key]
            if (waiting != null) {
                waiting.add(callback)
                return
            }
            pending[query.key] = mutableListOf(callback)
        }
        executor.execute {
            if (latestKey.get() != query.key) {
                deliver(query.key, null)
                return@execute
            }
            val result = try {
                LyricStore.read(query.key)?.also { Log.i(TAG, "Synced lyrics from cache: ${it.lines.size}") }
                    ?: request(query)?.also { LyricStore.put(query.key, it) }
            } catch (error: Exception) {
                Log.w(TAG, "Lyrics lookup failed: ${error.javaClass.simpleName}", error)
                null
            }
            if (result != null) synchronized(cacheLock) { cache[query.key] = result }
            deliver(query.key, result)
        }
    }

    private fun deliver(key: String, result: Lyrics?) {
        val listeners = synchronized(pendingLock) { pending.remove(key) } ?: emptyList()
        main.post { listeners.forEach { callback -> callback(result) } }
    }

    /** Some senders supply a moving lyric in the title and a stable Song — Artist. */
    private fun parseSongFromArtist(rawArtist: String): ParsedSong? {
        if (rawArtist.isEmpty()) return null
        val dashParts = rawArtist.split(Regex("\\s+[—–]\\s+"), limit = 2)
        if (dashParts.size == 2) {
            val title = dashParts[0].trim()
            val artist = dashParts[1].trim()
            if (title.isNotEmpty() && artist.isNotEmpty()) return ParsedSong(title, artist)
        }
        return null
    }

    /** Released when the player UI goes away; the next open re-fetches (or uses network). */
    fun trimMemory() {
        synchronized(cacheLock) { cache.clear() }
    }

    private fun request(query: LyricsQuery): Lyrics? {
        // A NetEase song id gives an exact lyric lookup; only fall back to the title/
        // artist services when the song has no synced lyrics (or the request fails).
        query.neteaseId?.let { id ->
            neteaseLyrics(id)?.let {
                Log.i(TAG, "NetEase lyrics: ${it.lines.size} lines")
                return it
            }
            if (latestKey.get() != query.key) return null
        }

        val chinese = (query.title + query.artist).any { it.code in 0x3400..0x9fff }
        if (chinese) {
            domestic(query)?.let { return it }
            if (query.key != latestKey.get()) return null
        }
        fun tryLookup(title: String, artist: String): Lyrics? {
            searchLrclib(title, artist, query.album, query.durationMs)?.let {
                Log.i(TAG, "lrclib lyrics: ${it.lines.size} lines, synced=${it.synced}")
                return it
            }
            if (latestKey.get() != query.key) return null
            // AirPlay often reports a different album edition. Try the title/artist pair too.
            if (query.album.isNotBlank() && artist.isNotBlank()) {
                searchLrclib(title, artist, "", query.durationMs)?.let { return it }
                if (latestKey.get() != query.key) return null
            }
            val normalized = normalizeTitle(title)
            if (normalized.isNotEmpty() && normalized != title) {
                searchLrclib(normalized, artist, "", query.durationMs)?.let {
                    Log.i(TAG, "lrclib lyrics (normalized '$normalized'): ${it.lines.size} lines")
                    return it
                }
            }
            if (latestKey.get() != query.key) return null
            val lead = TrackMatch.artists(artist).firstOrNull()
            if (lead != null && lead != artist) {
                searchLrclib(title, lead, "", query.durationMs)?.let { return it }
                if (latestKey.get() != query.key) return null
            }
            return plainFromLyricsOvh(title, artist)?.also {
                Log.i(TAG, "lyrics.ovh plain lyrics: ${it.lines.size} lines")
            }
        }

        tryLookup(query.title, query.artist)?.let { return it }
        if (latestKey.get() != query.key) return null
        val fallbackTitle = query.fallbackTitle
        val fallbackArtist = query.fallbackArtist.orEmpty()
        if (!fallbackTitle.isNullOrBlank() &&
            (fallbackTitle != query.title || fallbackArtist != query.artist)
        ) {
            tryLookup(fallbackTitle, fallbackArtist)?.let { return it }
        }
        if (!chinese && query.key == latestKey.get()) domestic(query)?.let { return it }
        Log.w(TAG, "No matching lyrics")
        return null
    }

    private fun domestic(query: LyricsQuery): Lyrics? {
        if (query.artist.isBlank() || query.title.isBlank()) return null
        val plain = normalizeTitle(query.title)
        val keywords = listOf(query.title + " " + query.artist, query.artist + " - " + plain)
        for (keyword in keywords.distinct()) {
            if (latestKey.get() != query.key) return null
            domesticLookup(query, keyword)?.let { return it }
        }
        return null
    }

    private fun domesticLookup(query: LyricsQuery, keyword: String): Lyrics? {
        val key = encode(keyword)
        val duration = query.durationMs.coerceAtLeast(0)
        return runCatching {
            val endpoint = "https://lyrics.kugou.com"
            val url = "$endpoint/search?ver=1&man=yes&client=pc&keyword=$key&duration=$duration&hash="
            val body = httpGet(url, "application/json") ?: return null
            val choices = JSONObject(body).optJSONArray("candidates") ?: return null
            val best = (0 until choices.length()).mapNotNull { index ->
                val candidate = choices.optJSONObject(index) ?: return@mapNotNull null
                val length = candidate.optLong("duration")
                if (duration == 0L && length < 60000L) return@mapNotNull null
                if (duration > 0 && kotlin.math.abs(length - duration) > maxOf(4500L,duration / 30))
                    return@mapNotNull null
                val score = TrackMatch.score(query.title, query.artist, query.album, duration / 1000.0,
                    candidate.optString("song"), candidate.optString("singer"), "", length / 1000.0)
                if (score < 0) null else score to candidate
            }.maxByOrNull { it.first }?.second ?: return null
            if (latestKey.get() != query.key) return null
            val id = encode(best.getString("id"))
            val ticket = encode(best.getString("accesskey"))
            val link = "$endpoint/download?ver=1&client=pc&id=$id&accesskey=$ticket&fmt=lrc&charset=utf8"
            val response = JSONObject(httpGet(link, "application/json") ?: return null)
            val text = String(android.util.Base64.decode(response.getString("content"), android.util.Base64.DEFAULT), Charsets.UTF_8)
            val lines = parseLrc(text)
            if (lines.size < 2) return null
            Log.i(TAG, "Kugou synced: ${lines.size} lines, duration ${best.optLong("duration")}")
            Lyrics(lines, true)
        }.getOrNull()
    }

    private fun searchLrclib(title: String, artist: String, album: String, durationMs: Long): Lyrics? {
        val query = buildString {
            append(LRCLIB_SEARCH)
            append("?track_name=").append(encode(title))
            if (artist.isNotEmpty()) append("&artist_name=").append(encode(artist))
            if (album.isNotEmpty()) append("&album_name=").append(encode(album))
        }
        val body = httpGet(query, "application/json") ?: return null
        val array = try {
            JSONArray(body)
        } catch (error: Exception) {
            Log.w(TAG, "lrclib response was not a JSON array", error)
            return null
        }
        var plain: String? = null
        val seconds = durationMs / 1000.0
        val candidates = (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            if (item.optBoolean("instrumental", false)) return@mapNotNull null
            val score = TrackMatch.score(title, artist, album, seconds,
                item.optString("trackName"), item.optString("artistName"),
                item.optString("albumName"), item.optDouble("duration",0.0))
            if (score < 0) null else score to item
        }.sortedByDescending { it.first }
        for ((_,item) in candidates) {
            val synced = item.optString("syncedLyrics", "").trim()
            if (synced.isNotEmpty() && synced != "null") {
                val lines = parseLrc(synced)
                if (lines.isNotEmpty()) {
                    Log.i(TAG,"Synced lyrics: catalog id ${item.optLong("id")}, ${lines.size} lines")
                    return Lyrics(lines, synced = true)
                }
            }
            if (plain == null) {
                plain = item.optString("plainLyrics", "").trim().takeIf { it.isNotEmpty() && it != "null" }
            }
        }
        return plain?.let { text ->
            Lyrics(text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }
                .map { LyricLine(0L, it) }.toList(), synced = false)
        }
    }

    private fun plainFromLyricsOvh(title: String, artist: String): Lyrics? {
        if (artist.isBlank()) return null
        val query = "$LYRICS_OVH/${encodePath(artist)}/${encodePath(title)}"
        val body = httpGet(query, "application/json") ?: return null
        return try {
            val text = JSONObject(body).optString("lyrics", "").trim()
            if (text.isEmpty()) return null
            val lines = text.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("[") }
                .map { LyricLine(0L, it) }
                .toList()
            if (lines.isEmpty()) null else Lyrics(lines, synced = false)
        } catch (error: Exception) {
            Log.w(TAG, "lyrics.ovh response was not JSON", error)
            null
        }
    }

    private fun neteaseLyrics(id: String): Lyrics? {
        val url = "$NETEASE_LYRIC?os=pc&id=$id&lv=-1&kv=-1&tv=-1"
        val body = httpGet(
            url,
            "application/json",
            referer = "https://music.163.com/",
            userAgent = NETEASE_USER_AGENT
        ) ?: return null
        return try {
            val root = JSONObject(body)
            if (root.optBoolean("nolyric", false) || root.optBoolean("uncollected", false)) {
                Log.i(TAG, "NetEase has no lyrics for id=$id")
                return null
            }
            val lrc = root.optJSONObject("lrc")?.optString("lyric").orEmpty().trim()
            if (lrc.isEmpty()) return null
            val lines = parseLrc(lrc)
            if (lines.isEmpty()) null else Lyrics(lines, synced = true)
        } catch (error: Exception) {
            Log.w(TAG, "NetEase lyric response was not JSON", error)
            null
        }
    }

    private fun httpGet(
        url: String,
        accept: String,
        referer: String? = null,
        userAgent: String = USER_AGENT
    ): String? {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 2800
        connection.readTimeout = 3500
        connection.setRequestProperty("User-Agent", userAgent)
        connection.setRequestProperty("Accept", accept)
        if (referer != null) connection.setRequestProperty("Referer", referer)
        return try {
            val status = connection.responseCode
            if (status !in 200..299) {
                Log.i(TAG, "HTTP $status from ${connection.url.host}; no lyrics")
                return null
            }
            connection.inputStream.bufferedReader().use { reader ->
                val out = StringBuilder()
                val buf = CharArray(4096)
                while (true) {
                    val count = reader.read(buf)
                    if (count < 0) break
                    if (out.length + count > 1024 * 1024) return null
                    out.append(buf, 0, count)
                }
                out.toString()
            }
        } catch (failure: java.io.IOException) {
            Log.w(TAG, "Lyrics service unavailable: ${failure.javaClass.simpleName}")
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun parseLrc(lrc: String): List<LyricLine> {
        val out = ArrayList<LyricLine>()
        var offsetMs = 0L
        val timeTag = Regex("\\[(\\d{1,2}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
        val offsetTag = Regex("\\[offset:(-?\\d+)]")
        for (raw in lrc.lineSequence()) {
            val offsetMatch = offsetTag.find(raw)
            if (offsetMatch != null) {
                offsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                continue
            }
            val matches = timeTag.findAll(raw).toList()
            if (matches.isEmpty()) continue
            val text = raw.substring(matches.last().range.last + 1).trim()
            if (text.isEmpty()) continue
            for (match in matches) {
                val minutes = match.groupValues[1].toLongOrNull() ?: continue
                val seconds = match.groupValues[2].toLongOrNull() ?: continue
                val fraction = match.groupValues[3]
                val ms = when (fraction.length) {
                    0 -> 0L
                    1 -> fraction.toLong() * 100
                    2 -> fraction.toLong() * 10
                    else -> fraction.take(3).toLong()
                }
                out.add(LyricLine(minutes * 60_000 + seconds * 1_000 + ms + offsetMs, text))
            }
        }
        return out.sortedBy { it.timeMs }
    }

    /** Removes "(Live)", "[...]", "（...）" and " - Remaster" suffixes for a second lookup. */
    private fun normalizeTitle(title: String): String =
        title.replace(Regex("[\\(（\\[【].*?[\\)）\\]】]"), "")
            .replace(Regex("\\s+-\\s+.*$"), "")
            .trim()

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun encodePath(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
