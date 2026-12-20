package com.plx.lx04cast.lyrics

import java.io.File
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.MessageDigest

/** Access only from the lyric worker. Store complete, timestamped lyrics in private cache storage. */
internal object LyricStore {
    private var root: File? = null
    fun init(cacheDir: File) { root = File(cacheDir, "synced-v1") }
    private fun entry(key: String): File? {
        val dir = root ?: return null
        val name = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(dir,"$name.bin")
    }
    fun read(key: String): Lyrics? {
        val file = entry(key) ?: return null
        if (!file.isFile || file.length() !in 1..MAX_ENTRY) return null
        return runCatching {
            val result = DataInputStream(file.inputStream().buffered()).use { stream ->
                require(stream.readUTF() == key)
                val n = stream.readInt()
                require(n in 2..1500)
                Lyrics(List(n) { LyricLine(stream.readLong(),stream.readUTF()) },true)
            }
            file.setLastModified(System.currentTimeMillis())
            result
        }.getOrElse { file.delete(); null }
    }
    fun put(key: String, data: Lyrics) {
        if (!data.synced || data.lines.size !in 2..1500) return
        val file = entry(key) ?: return
        val dir = file.parentFile ?: return
        runCatching {
            dir.mkdirs()
            val tmp = File(dir,"pending.tmp")
            try {
                DataOutputStream(tmp.outputStream().buffered()).use { stream ->
                    stream.writeUTF(key)
                    stream.writeInt(data.lines.size)
                    for (line in data.lines) {
                        stream.writeLong(line.timeMs)
                        stream.writeUTF(line.text.take(600))
                    }
                }
                if (tmp.length() <= MAX_ENTRY) tmp.renameTo(file)
            } finally { tmp.delete() }
            var bytes = 0L
            dir.listFiles()?.filter { it.extension=="bin" }?.sortedByDescending { it.lastModified() }
                ?.forEachIndexed { index, old ->
                    bytes += old.length()
                    if (index >= 80 || bytes > 4 * 1024 * 1024) old.delete()
                }
        }
    }
    private const val MAX_ENTRY = 256L * 1024
}

/** QQ Music interleaves normal DMAP and moving title messages. Keep these only in memory. */
internal object LiveLines {
    private var song = ""
    private val lines = ArrayList<LyricLine>()
    var revision = 0L
        private set
    fun reset() { lines.clear(); song = ""; revision++ }
    fun record(key:String, line:String?, now:Long) {
        if (song != key) {
            reset()
            song = key
        }
        val value = line?.trim()?.take(600).orEmpty()
        if (value.isBlank()) return
        val last = lines.lastOrNull()
        if (last != null && last.timeMs - now > 3500) lines.clear()
        if (lines.lastOrNull()?.text == value) return
        if (lines.size >= 300) lines.removeAt(0)
        lines.add(LyricLine(maxOf(now,(lines.lastOrNull()?.timeMs ?: -1)+1),value))
        revision++
    }
    fun current(key: String): Lyrics? = if (key != song || lines.isEmpty()) null else Lyrics(lines.toList(),true)
    fun latest(key: String): LyricLine? = if (key == song) lines.lastOrNull() else null
}
