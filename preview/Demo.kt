package com.plx.lx04cast
import com.plx.lx04cast.lyrics.*
import android.os.SystemClock

/** Compiled into the separate visual test package only. No network or audio. */
object Demo {
    fun populate() {
        StateHub.publish(PlayerUiState(title="潮汐来信", artist="林屿", source="AirPlay",
            playing=true, positionMs=83000, durationMs=235000, updatedAtMs=SystemClock.elapsedRealtime()))
    }
    fun fetch(query: LyricsQuery, ready: (Lyrics?) -> Unit) {
        val parts = listOf("夜色翻过远方的山", "留下一片橘色的海", "风轻轻停在我耳畔", "船帆划过晚霞", "我在等一封潮汐的来信", "听见夏天沿着海岸", "一路唱到天亮", "把月光放进口袋", "等下一次潮水退去", "在有风的地方再见")
        ready(Lyrics(parts.mapIndexed { i,s -> LyricLine(80000L + (i-4)*9000,s) },true))
    }
}
