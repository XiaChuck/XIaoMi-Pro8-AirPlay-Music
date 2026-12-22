package com.plx.lx04cast

import android.content.*
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.*
import android.util.Log
import com.plx.lx04cast.lyrics.LyricsRepository
import java.io.File

/** X08A home card client. Only attached while AirPlay is the selected source. */
internal class StockCard(private val context: Context, private val player: PlaybackCoordinator) {
    private companion object {
        const val PKG = "com.xiaomi.micolauncher"
        const val REMOTE = "$PKG.IMicoRemoteService"
        const val TAG = "Pro8Card"
    }

    private val main = Handler(Looper.getMainLooper())
    private var current: Link? = null
    private var yielded = false
    private val compatible by lazy {
        Build.MODEL == "X08A" && Build.VERSION.SDK_INT == 28 && runCatching {
            val pkg = context.packageManager.getPackageInfo(PKG, 0)
            pkg.versionName == "9.999.999-20231108" && pkg.applicationInfo?.flags?.and(
                android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 1
        }.getOrDefault(false)
    }

    fun update(state: PlayerUiState) {
        if (!AppSettings.stockCard || !AppSettings.airPlayEnabled ||
            state.source != "AirPlay" || state.status == "已停止") {
            detach()
            return
        }
        if (!compatible || yielded) return
        if (current == null && state.playing) {
            val link = Link()
            current = link
            link.start()
        }
        current?.update(state)
    }

    fun detach() {
        val old = current
        current = null
        yielded = false
        old?.end()
    }

    /** Only claim an expected loss if the active queue still belongs to this session. */
    fun checkFocus(reply: (Boolean) -> Unit): Boolean {
        val link = current ?: return false
        if (!link.published) return false
        link.worker.postDelayed({
            val ours = runCatching { link.expectFocusChange() }.getOrDefault(false)
            main.post { reply(ours && link === current) }
        }, 280)
        return true
    }

    private data class Track(val title: String, val artist: String, val art: ByteArray?, val playing: Boolean)

    private inner class Link {
        private val thread = HandlerThread("PRO8-Card").apply { start() }
        val worker = Handler(thread.looper)
        private var browser: MediaBrowser? = null
        private var bound = false
        private var controller: MediaController? = null
        private var remote: IBinder? = null
        private var queue: StockQueue? = null
        private var target: Track? = null
        private var sent: Track? = null
        private var index = 0
        private val skips = StockSkipGate()
        private var reader: java.lang.Process? = null
        private var triedReader = false
        private val launcherUid by lazy { context.packageManager.getApplicationInfo(PKG, 0).uid }
        private var updated = 0L
        @Volatile var published = false
        @Volatile private var closed = false
        private val push = Runnable { safe { publish() } }
        private val poll = Runnable { safe { inspect() } }
        private val timeout = Runnable { if (!published) fail("connect timeout") }

        private val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                worker.post { safe {
                    check(binder.interfaceDescriptor == REMOTE)
                    remote = binder
                    schedulePublish()
                } }
            }
            override fun onServiceDisconnected(name: ComponentName) = fail("remote disconnected")
        }

        fun start() {
            worker.post { safe {
                val intent = Intent(REMOTE).setClassName(PKG, "$PKG.common.services.MicoRemoteService")
                bound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
                check(bound)
                val component = ComponentName(PKG, "$PKG.common.player.base.mico.AudioPlayerService")
                browser = MediaBrowser(context, component, object : MediaBrowser.ConnectionCallback() {
                    override fun onConnected() = safe {
                        controller = MediaController(context, browser!!.sessionToken)
                        check(controller?.packageName == PKG)
                        schedulePublish()
                    }
                    override fun onConnectionSuspended() = fail("browser suspended")
                    override fun onConnectionFailed() = fail("browser unavailable")
                }, null)
                browser!!.connect()
                worker.postDelayed(timeout, 5000)
            } }
        }

        fun update(state: PlayerUiState) {
            val q = LyricsRepository.queryFor(state.title, state.artist, state.album, state.neteaseId)
            val track = Track((q?.title ?: state.title).orEmpty().trim().take(120).ifBlank { "AirPlay" },
                (q?.artist ?: state.artist).orEmpty().trim().take(100).ifBlank { "AirPlay" },
                state.cover, state.playing)
            worker.post {
                if (closed || target == track) return@post
                // QQ Music can resend identical artwork alongside each lyric. ByteArray
                // equality is by reference, so reuse the existing bytes on the worker.
                val oldArt = target?.art
                val next = if (oldArt !== track.art && oldArt.contentEquals(track.art))
                    track.copy(art = oldArt) else track
                if (target == next) return@post
                target = next
                schedulePublish()
            }
        }

        private fun schedulePublish() {
            worker.removeCallbacks(push)
            // A second REPLACE_ALL during prepare can trigger a stock -1004 and auto-next.
            val delay = maxOf(450L, updated + 1500L - SystemClock.elapsedRealtime())
            worker.postDelayed(push, delay)
        }

        // A single-item queue never changes position on Next. Observe the actual
        // transport events instead. This reader lives only for the owned cast.
        private fun watchButtons() {
            if (triedReader) return
            triedReader = true
            if (context.checkSelfPermission("android.permission.READ_LOGS") !=
                android.content.pm.PackageManager.PERMISSION_GRANTED) return
            val covers = StockCoverGate(System.currentTimeMillis())
            val child = runCatching {
                ProcessBuilder("/system/bin/logcat", "-b", "main", "-T", "1",
                    "-v", "threadtime,epoch,uid", "-e", StockSkipGate.FILTER + "|" + StockCoverGate.FILTER,
                    "-s", "MICO.player:D", "MICO.lifecycle:D").start()
            }.getOrNull() ?: return
            reader = child
            Thread({
                try {
                    child.inputStream.bufferedReader().useLines { lines ->
                        for (line in lines) {
                            if (closed) break
                            worker.post { safe {
                                if (reader !== child || !published) return@safe
                                val now = System.currentTimeMillis()
                                val action = if (covers.take(launcherUid, now, line)) "cover"
                                    else skips.take(launcherUid, now, sequenceOf(line))
                                if (action != null && owns()) event(action)
                            } }
                        }
                    }
                } catch (_: java.io.IOException) {
                    // Closing the reader during disconnect interrupts the blocking read.
                } finally {
                    child.destroy()
                    if (!closed) worker.post { safe {
                        if (reader === child) {
                            reader = null
                            if (published && owns()) publish(true)
                        }
                    } }
                }
            }, "PRO8-CardButtons").apply { isDaemon = true; start() }
        }

        // Read the two getters only. Registering a callback would displace SystemUI.
        private fun <T> read(code: Int, decode: (Parcel) -> T): T {
            val request = Parcel.obtain()
            val response = Parcel.obtain()
            try {
                request.writeInterfaceToken(REMOTE)
                check(remote!!.transact(code, request, response, 0))
                response.readException()
                return decode(response)
            } finally {
                request.recycle()
                response.recycle()
            }
        }
        private fun status() = read(5) { it.readInt() }
        private fun slot() = read(4) {
            if (it.readInt() != 1) -1 else {
                val md = MediaMetadata.CREATOR.createFromParcel(it)
                queue!!.indexOf(md.getString(MediaMetadata.METADATA_KEY_TITLE))
            }
        }
        private fun owns() = published && slot() >= 0

        fun expectFocusChange(): Boolean {
            if (!published || closed) return false
            val pos = slot()
            if (pos < 0 || status() != PlaybackState.STATE_PLAYING) return false
            return SystemClock.elapsedRealtime() - updated < 1600 || pos != index ||
                sent?.playing == false || SystemClock.elapsedRealtime() - buttonAt < 900
        }
        private var buttonAt = -2000L

        private fun publish(force: Boolean = false) {
            val track = target ?: return
            val c = controller ?: return
            if (remote == null || (!force && track == sent)) return
            if (published && !owns()) {
                if (SystemClock.elapsedRealtime() - updated < 1000) {
                    worker.postDelayed(push, 350)
                    return
                }
                return fail("stock source changed")
            }
            if (!published && status() == PlaybackState.STATE_PLAYING) return fail("stock player busy")
            val files = context.getExternalFilesDir(null) ?: error("no storage")
            val playlist = queue ?: StockQueue(File(files, "home-card")).also { queue = it }
            watchButtons()
            val data = playlist.build(track.title, track.artist, track.art, single = reader != null)
            val command = if (track.playing) "play" else "load"
            updated = SystemClock.elapsedRealtime()
            skips.reset(System.currentTimeMillis())
            published = true
            c.sendCommand("AudioItemListController_" + command + "_audio_list", data, null)
            sent = track
            index = 0
            Log.i(TAG, "published $command")
            worker.removeCallbacks(poll)
            worker.postDelayed(poll, 450)
        }

        private fun inspect() {
            val previous = sent ?: return
            val elapsed = SystemClock.elapsedRealtime() - updated
            val state = status()
            val playing = state == PlaybackState.STATE_PLAYING
            val pos = slot()
            if (pos < 0) {
                if (elapsed > 1800) return fail("another source selected")
            } else if (previous == target) {
                if (pos != index) {
                    val forward = (pos - index + 3) % 3 == 1
                    index = pos
                    if (reader == null && skips.accept(forward, -1, System.currentTimeMillis(), null))
                        event(if (forward) "next" else "previous")
                    else Log.i(TAG, "ignored automatic queue movement")
                } else if (playing != previous.playing &&
                    (playing || state == PlaybackState.STATE_PAUSED) && elapsed > 1000) {
                    sent = previous.copy(playing = playing)
                    event(if (playing) "play" else "pause")
                } else if (playing && elapsed > 3_300_000L) {
                    publish(true)
                    return
                }
            }
            if (pos >= 0 && elapsed >= 400) skips.confirmPosition()
            worker.postDelayed(poll, if (playing) 530L else 850L)
        }

        private fun event(action: String) {
            if (action != "cover") buttonAt = SystemClock.elapsedRealtime()
            main.post {
                if (current !== this) return@post
                val handled = player.homeCommand(action)
                Log.i(TAG, "home $action handled=$handled")
                if (!handled && (action == "play" || action == "pause")) {
                    worker.post { safe { sent = target } }
                }
            }
        }

        private inline fun safe(action: () -> Unit) {
            if (closed) return
            try { action() } catch (e: Exception) { fail(e.javaClass.simpleName) }
        }
        private fun fail(reason: String) {
            main.post {
                if (current !== this) return@post
                Log.w(TAG, reason)
                current = null
                yielded = true
                end()
            }
        }

        fun end() {
            closed = true
            worker.post {
                reader?.destroy()
                reader = null
                runCatching {
                    if (owns()) {
                        controller?.sendCommand("PatchwallMusicController_load_patchwall_music",
                            queue!!.homeDefaults(), null)
                        Log.i(TAG, "requested paused home recommendations")
                    }
                }.onFailure { Log.w(TAG, "cleanup " + it.javaClass.simpleName) }
                runCatching { browser?.disconnect() }
                if (bound) runCatching { context.unbindService(connection) }
                thread.quitSafely()
            }
        }
    }
}
