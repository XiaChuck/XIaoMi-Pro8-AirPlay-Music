package com.plx.lx04cast.lyrics

import java.nio.file.Files
fun main() {
    val song="track-a"
    LiveLines.record(song,"A",400)
    LiveLines.record(song,null,650)
    LiveLines.record(song,"A",750)
    LiveLines.record(song,"B",3600)
    check(LiveLines.current(song)!!.lines.map{it.text} == listOf("A","B"))
    LiveLines.record(song,"C",9500)
    LiveLines.record(song,"A",0)
    check(LiveLines.current(song)!!.lines.size==1)
    LiveLines.record("track-b","D",500)
    check(LiveLines.current(song)==null)
    val dir=Files.createTempDirectory("pro8-cache-test").toFile()
    LyricStore.init(dir)
    val complete=Lyrics(listOf(LyricLine(0,"A"),LyricLine(500,"B")),true)
    LyricStore.put(song,complete)
    check(LyricStore.read(song)==complete)
    check(LyricStore.read("track-b")==null)
    repeat(90){LyricStore.put("track-$it",complete)}
    check(dir.resolve("synced-v1").listFiles()!!.size==80)
    dir.resolve("synced-v1").listFiles()!!.forEach { it.delete() }
    dir.resolve("synced-v1").delete()
    dir.delete()
    println("Live line, duplicate, replay, track change, disk cache and eviction tests passed")
}
