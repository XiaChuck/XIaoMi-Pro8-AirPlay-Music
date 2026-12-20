package com.plx.lx04cast

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.util.Log

/** Short, read-only probe after XiaoAi releases focus. No resident log reader. */
internal class XiaoAiTransport(private val context: Context, private val main: Handler) {
    private var startMs = 0L
    private var generation = 0L

    fun cancel() {
        startMs = 0L
        generation++
    }

    fun begin() {
        cancel()
        if (Build.MODEL != "X08A" ||
            context.checkSelfPermission("android.permission.READ_LOGS") != PackageManager.PERMISSION_GRANTED) return
        startMs = System.currentTimeMillis()
    }

    fun finish(execute: (String) -> Boolean) {
        val start = startMs
        startMs = 0L
        val to = System.currentTimeMillis()
        if (start == 0L || to <= start) return
        // Long wake sessions are common. Only look for recent commands near focus gain.
        val from = maxOf(start, to - 10_000L)
        val id = generation
        val deadline = SystemClock.elapsedRealtime() + 2500
        Thread({
            try {
                val uid = context.packageManager.getApplicationInfo("com.xiaomi.micolauncher", 0).uid
                val time = (from / 1000).toString() + "." + (from % 1000).toString().padStart(3, '0')
                val child = ProcessBuilder(
                    "/system/bin/logcat", "-b", "main", "-d", "-t", time,
                    "-v", "threadtime,epoch,uid", "-e", VoiceRoute.FILTER,
                    "-s", "MICO.ope:I", "MICO.video:I"
                ).start()
                val command = try {
                    child.inputStream.bufferedReader().useLines { VoiceRoute.match(it, uid, from, to) }
                } finally {
                    child.destroy()
                }
                if (command == null) {
                    Log.d(TAG, "No matching stock control in focus window")
                    return@Thread
                }
                main.post {
                    if (id != generation || SystemClock.elapsedRealtime() > deadline) return@post
                    val submitted = execute(command)
                    Log.i(TAG, "Local fallback $command submitted=$submitted")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Voice fallback unavailable: " + e.javaClass.simpleName)
            }
        }, "PRO8-Voice").start()
    }

    private companion object { const val TAG = "Pro8Voice" }
}
