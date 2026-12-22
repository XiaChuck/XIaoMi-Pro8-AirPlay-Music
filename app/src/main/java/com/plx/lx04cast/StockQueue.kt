package com.plx.lx04cast

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** This firmware parses both IDs as numbers. Never put sender metadata in either ID. */
internal class StockQueue(private val dir: File) {
    // The stock controller has no metadata-only mode while playing. Give it a sparse,
    // silent PCM file. AirPlay PCM still goes directly to the original AudioTrack.
    private val silent = File(dir, "silence.wav")
    private val duration = 3_600_000
    private var cover: ByteArray? = null
    private var picture: File? = null
    private var serial = (System.currentTimeMillis() % 10000000).toInt()
    private var labels = emptyList<String>()
    fun indexOf(title: String?) = labels.indexOf(title)

    init {
        check(dir.isDirectory || dir.mkdirs())
        val bytes = duration * 16
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(bytes + 36).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000)
            .putShort(2).putShort(16).put("data".toByteArray()).putInt(bytes)
        val tmp = File(dir, "new.wav")
        RandomAccessFile(tmp, "rw").use {
            it.setLength(0)
            it.write(header.array())
            it.setLength(bytes + 44L)
        }
        check(tmp.renameTo(silent))
    }

    private fun saveArt(bytes: ByteArray): File? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outHeight <= 0 || options.outWidth <= 0) return null
        options.inJustDecodeBounds = false
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize.coerceAtLeast(1) > 320)
            options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        return try {
            val file = File(dir, "art-$serial.jpg")
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            file
        } finally { bitmap.recycle() }
    }

    fun build(title: String, artist: String, image: ByteArray?, single: Boolean): Bundle {
        serial++
        if (image !== cover) {
            picture = image?.let { runCatching { saveArt(it) }.getOrNull() }
            cover = image
        }
        dir.listFiles()?.filter { it.name.startsWith("art-") && it != picture }?.forEach { it.delete() }
        val url = Uri.fromFile(silent).toString()
        val stream = JSONObject().put("url", url).put("authentication", false)
            .put("duration_in_ms", duration).put("offset_in_ms", 0)
        val art = picture?.let {
            val src = JSONObject().put("url", Uri.fromFile(it).toString())
            JSONObject().put("description", "cover").put("sources", JSONArray().put(src))
        }
        // Only the fallback without launcher events needs directional slots.
        // MicoRemoteService returns the invisible suffix for ownership checks.
        val names = if (single) listOf(title) else listOf(title, "下一首", "上一首")
        labels = names.mapIndexed { i, name -> name + "\u2063\u200B" + (0x200B + i).toChar() }
        val items = JSONArray()
        val info = JSONArray()
        val first = 820000000 + serial * 3
        labels.forEachIndexed { i, label ->
            val id = (first + i).toString()
            items.put(JSONObject().put("item_id", JSONObject().put("audio_id", id)).put("stream", stream))
            val text = JSONObject().put("main_title", label).put("sub_title", if (i == 0) artist else "AirPlay")
            info.put(JSONObject().put("audio_id", id).put("controls", JSONArray())
                .put("title", text).put("duration_in_ms", duration).put("cover", art))
        }
        return Bundle().apply {
            putString("data", JSONObject().put("play_behavior", "REPLACE_ALL")
                .put("audio_type", "NEWS").put("needs_loadmore", false).put("audio_items", items).toString())
            putString("play_info", JSONObject().put("items", info).toString())
            putString("id", first.toString())
            putString("loop_type", "LIST_LOOP")
            putBoolean("dependence", false)
        }
    }

    // Mirror the launcher's initial *load*, never send its play command.
    fun homeDefaults() = Bundle().apply {
        putString("type", "radio")
        putString("id", "199")
        putString("cp_name", "xiaowei")
        putInt("loop_type", 1)
        putInt("offset", 0)
    }
}
