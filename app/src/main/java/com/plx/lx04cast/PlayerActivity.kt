package com.plx.lx04cast

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.os.*
import android.text.TextUtils
import android.util.TypedValue
import android.view.*
import android.widget.*
import com.plx.lx04cast.lyrics.*
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

/** Single surface for 1280 × 800. Only the timeline and lyric viewport update during playback. */
class PlayerActivity : Activity() {
    private lateinit var canvas: FrameLayout
    private lateinit var background: Atmosphere
    private lateinit var art: ArtworkView
    private lateinit var title: TextView
    private lateinit var artist: TextView
    private lateinit var lyrics: LyricsView
    private lateinit var empty: TextView
    private lateinit var hint: TextView
    private lateinit var heading: TextView
    private lateinit var device: TextView
    private lateinit var air: Symbol
    private lateinit var play: Symbol
    private lateinit var prev: Symbol
    private lateinit var next: Symbol
    private lateinit var timeline: TimeBar
    private lateinit var activeViews: List<View>
    private lateinit var idleViews: List<View>
    private var scale = 1f
    private var pad = 0
    private var songKey: String? = null
    private var matched = false
    private var lookupDuration = -1L
    private var liveRevision = -1L
    private var currentSource: String? = null
    private var retryLookup: Runnable? = null
    private var retried: String? = null
    private var requested: ByteArray? = null
    private var artLoaded = false
    private var serial = 0
    private var generation = 0
    private val decodePool = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val listener: (PlayerUiState) -> Unit = { if(isVisible && instance === this) render(it) }
    private val ticker = object : Runnable {
        override fun run() {
            if (!isVisible || instance !== this@PlayerActivity) return
            val s = StateHub.state
            updateTime(s)
            if (s.playing && s.source.isNotEmpty()) main.postDelayed(this, 320)
        }
    }
    private val timeout = Runnable { if (isVisible && lyrics.visibility != View.VISIBLE) showMessage("暂无歌词") }
    private var menu: ReceiverMenu? = null
    private fun closePanel() {
        if(menu?.visibility == View.VISIBLE) menu?.visibility = View.GONE else dismissPlayer()
    }
    private fun dismissPlayer() { dismissed = true; closePlayer() }
    private fun closePlayer() {
        // The stock detail activity sits directly below us when opened from the tile.
        if (intent.action == FROM_CARD && hasWindowFocus()) {
            runCatching {
                startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
            }
        }
        finish()
    }
    override fun onNewIntent(next: Intent) {
        super.onNewIntent(next)
        setIntent(next)
    }
    @Deprecated("Android 9 system back key")
    override fun onBackPressed() { closePanel() }
    private val back = EdgeReturn { closePanel() }
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean = back.consume(ev) || super.dispatchTouchEvent(ev)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        instance = this
        AppSettings.init(this)
        if (StateHub.state.source.isEmpty()) CastService.start(this)
        val metrics = resources.displayMetrics
        scale = minOf(metrics.widthPixels/1280f, metrics.heightPixels/800f)
        pad = (metrics.widthPixels - dp(1280))/2
        canvas = FrameLayout(this).apply { setBackgroundColor(0xff171324.toInt()) }
        setContentView(canvas)
        background = Atmosphere(this)
        canvas.addView(background, -1, -1)
        art = ArtworkView(this).apply { contentDescription = "专辑封面" }
        put(art, 96, 50, 430, 430)
        title = label(45, true, 255).apply {
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setAutoSizeTextTypeUniformWithConfiguration(dp(34),dp(45),1,TypedValue.COMPLEX_UNIT_PX)
        }
        artist = label(30,false,183).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END }
        put(title,96,497,436,61)
        put(artist,96,556,436,44)
        timeline = TimeBar(this)
        put(timeline,96,625,430,48)
        prev = symbol("previous","上一首",120,674,97) { CastService.previous(this) }
        play = symbol("play","播放",255,666,112) { CastService.toggle(this) }
        next = symbol("next","下一首",405,674,97) { CastService.next(this) }
        activeViews = listOf(title, artist, timeline, play, prev, next)
        lyrics = LyricsView(this)
        put(lyrics,612,48,594,704)
        empty = label(44,true,185)
        put(empty,612,258,594,284)
        air = Symbol(this,"air","投送").apply { isFocusable = false }
        put(air,606,244,37,37)
        heading = label(29,true,206)
        put(heading,661,235,530,55)
        device = label(57,true,255).apply {
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            setAutoSizeTextTypeUniformWithConfiguration(dp(37),dp(57),1,TypedValue.COMPLEX_UNIT_PX)
        }
        put(device,602,298,640,133)
        hint = label(31,false,188).apply { setLineSpacing(11*scale,1f) }
        put(hint,606,437,625,124)
        idleViews = listOf(air,heading,device,hint)
        symbol("back","返回",2,6,86) { dismissPlayer() }
        symbol("more","设置",1184,5,84) {
            val panel = menu ?: ReceiverMenu(this) { render(StateHub.state) }.also {
                canvas.addView(it,-1,-1)
                menu = it
            }
            panel.visibility = View.VISIBLE
        }
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
    }
    private fun dp(v: Int)=(scale*v).roundToInt()
    private fun put(view: View,x: Int,y: Int,w: Int,h: Int) {
        canvas.addView(view, box(x,y,w,h))
    }
    private fun box(x:Int,y:Int,w:Int,h:Int) = FrameLayout.LayoutParams(dp(w),dp(h)).apply {
        topMargin = dp(y)
        leftMargin = dp(x) + pad
    }
    private fun label(size: Int, bold: Boolean, opacity: Int) = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX,size*scale)
        setTextColor(Color.argb(opacity,255,255,255))
        typeface = if(bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        includeFontPadding = false
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
    }
    private fun symbol(kind:String,description:String,x:Int,y:Int,size:Int, action:()->Unit): Symbol =
        Symbol(this,kind,description).also { v ->
            put(v,x,y,size,size)
            v.setOnClickListener { action() }
        }

    override fun onStart() {
        super.onStart()
        instance = this
        dismissed = false
        isVisible = true
        StateHub.addListener(listener)
        render(StateHub.state)
    }
    override fun onWindowFocusChanged(hasFocus:Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if(hasFocus) window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }
    override fun onStop() {
        menu?.visibility = View.GONE
        if(instance === this) isVisible = false
        StateHub.removeListener(listener)
        main.removeCallbacksAndMessages(null)
        canvas.keepScreenOn = false
        serial++
        generation++
        requested = null
        artLoaded = false
        art.setArtwork(null)
        background.sample(null)
        lyrics.setSong(null)
        songKey = null
        currentSource = null
        LyricsRepository.trimMemory()
        super.onStop()
    }
    override fun onDestroy() {
        decodePool.shutdownNow()
        if(instance === this) instance = null
        super.onDestroy()
    }

    private fun render(s: PlayerUiState) {
        val idle = s.source.isEmpty()
        canvas.keepScreenOn = !idle && s.playing
        if(currentSource != s.source) {
            if (!idle) menu?.visibility = View.GONE
            currentSource = s.source
            activeViews.forEach { it.visibility = if (idle) View.GONE else View.VISIBLE }
            idleViews.forEach { it.visibility = if (idle) View.VISIBLE else View.GONE }
            art.layoutParams = if(idle) box(85,177,446,446) else box(96,50,430,430)
        }
        prev.isEnabled = s.canPrevious
        next.isEnabled = s.canNext
        prev.alpha = if (s.canPrevious) 1f else .40f
        next.alpha = if (s.canNext) 1f else .40f
        showArtwork(s.cover)
        main.removeCallbacks(ticker)
        if (idle) {
            songKey = null
            generation++
            lyrics.visibility = View.GONE
            empty.visibility = View.GONE
            device.text = AppSettings.deviceName
            val ap = AppSettings.airPlayEnabled
            val dlna = AppSettings.dlnaEnabled
            heading.text = when {
                ap && dlna -> "AirPlay  ·  DLNA"
                ap -> "AirPlay"
                dlna -> "DLNA"
                else -> "接收已关闭"
            }
            hint.text = when {
                ap -> "打开 iPhone 控制中心，轻点「隔空播放」\n选择这台音箱即可播放"
                dlna -> "在音乐应用的投放列表中\n选择这台音箱即可播放"
                else -> "轻点右上角的菜单，开启音频接收"
            }
            return
        }
        val query = LyricsRepository.queryFor(s.title, s.artist, s.album, s.neteaseId)
        val song = (query?.title ?: s.title)?.takeIf { it.isNotBlank() } ?: s.source
        val singer = (query?.artist ?: s.artist)?.takeIf { it.isNotBlank() }
            ?: s.album?.takeIf { it.isNotBlank() } ?: if (song == s.source) AppSettings.deviceName else s.source
        if(title.text.toString() != song) title.text = song
        if(artist.text.toString() != singer) artist.text = singer
        val icon = if(s.playing) "pause" else "play"
        if(play.kind != icon) {
            play.kind = icon
            play.contentDescription = if(s.playing) "暂停" else "播放"
            play.invalidate()
        }
        val key = query?.key.orEmpty()
        if(key != songKey || (lookupDuration >= 0 && s.durationMs > 0 && abs(lookupDuration - s.durationMs) > 1500)) {
            lookupDuration = -1L
            retryLookup?.let { main.removeCallbacks(it) }
            if (songKey != null && key != songKey) retried = null
            songKey = key
            matched = false
            liveRevision = -1L
            val token = ++generation
            main.removeCallbacks(timeout)
            lyrics.setSong(null)
            if(query == null) showMessage("暂无歌词") else {
                showMessage("正在查找歌词…")
                main.postDelayed(timeout, 12000)
                val since = SystemClock.elapsedRealtime()
                val lookup = object : Runnable {
                    override fun run() {
                        if (token != generation || !isVisible || instance !== this@PlayerActivity) return
                        val duration = StateHub.state.durationMs
                        if (duration <= 0 && SystemClock.elapsedRealtime() - since < 2750L) {
                            main.postDelayed(this, 220)
                            return
                        }
                        lookupDuration = duration
                        LyricsRepository.fetch(query) { result ->
                            if(token == generation && isVisible && instance === this@PlayerActivity) {
                                main.removeCallbacks(timeout)
                                if(result == null || result.lines.isEmpty()) {
                                    if (lyrics.visibility != View.VISIBLE) showMessage("暂无歌词")
                                    if (retried != key) {
                                        retried = key
                                        retryLookup = Runnable {
                                            if (token == generation && isVisible && instance === this@PlayerActivity) {
                                                songKey = null
                                                render(StateHub.state)
                                            }
                                        }.also { main.postDelayed(it, 15_000) }
                                    }
                                }
                                else {
                                    matched = result.synced && result.lines.size > 1
                                    if (!matched && LiveLines.current(key) != null) return@fetch
                                    empty.visibility = View.GONE
                                    lyrics.visibility = View.VISIBLE
                                    lyrics.setSong(result)
                                    updateTime(StateHub.state)
                                }
                            }
                        }
                    }
                }
                main.postDelayed(lookup, 600)
            }
        }
        if (s.source == "AirPlay" && !matched && liveRevision != LiveLines.revision) {
            liveRevision = LiveLines.revision
            LiveLines.current(key)?.let { live ->
                empty.visibility = View.GONE
                lyrics.visibility = View.VISIBLE
                lyrics.setSong(live)
            }
        }
        updateTime(s)
        if(s.playing) main.postDelayed(ticker,320)
    }

    private fun showMessage(message:String) {
        lyrics.visibility = View.GONE
        empty.visibility = View.VISIBLE
        empty.text = message
    }
    private fun updateTime(s: PlayerUiState) {
        val t = s.positionNowMs()
        timeline.update(t,s.durationMs)
        if (lyrics.visibility == View.VISIBLE) {
            val live = if (matched && s.source == "AirPlay") LiveLines.latest(songKey.orEmpty()) else null
            lyrics.setPosition(t, live)
        }
    }

    private fun showArtwork(bytes: ByteArray?) {
        if(artLoaded && requested === bytes) return
        requested = bytes
        artLoaded = true
        val token = ++serial
        decodePool.execute {
            val bitmap = runCatching {
                if(bytes == null || bytes.isEmpty()) null else {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
                    val options = BitmapFactory.Options()
                    while(maxOf(bounds.outWidth,bounds.outHeight) / options.inSampleSize.coerceAtLeast(1) > 960)
                        options.inSampleSize = options.inSampleSize.coerceAtLeast(1)*2
                    BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
                }
            }.getOrNull() ?: BitmapFactory.decodeResource(resources,R.drawable.dusk,BitmapFactory.Options().apply { inSampleSize = 2 })
            main.post {
                if(token == serial && !isDestroyed) {
                    art.setArtwork(bitmap)
                    background.sample(bitmap)
                }
            }
        }
    }
    companion object {
        private const val FROM_CARD = "com.plx.lx04cast.OPEN_FROM_HOME_CARD"
        internal fun openFromCard(context: Context): Boolean {
            if (isVisible || !context.getSystemService(PowerManager::class.java).isInteractive) return false
            return runCatching {
                context.startActivity(Intent(context, PlayerActivity::class.java).setAction(FROM_CARD)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION))
                true
            }.getOrDefault(false)
        }
        @Volatile var dismissed = false
        @Volatile var isVisible = false
            private set
        @Volatile private var instance: PlayerActivity? = null
        fun closeIfOpen() {
            instance?.takeIf { !it.isFinishing && !it.isDestroyed }?.closePlayer()
        }
    }
}

/** Android 9 on the X08A doesn't deliver the system edge gesture to every application. */
class EdgeReturn(private val back: () -> Unit) {
    private var tracking = false
    private var startX = 0f
    private var startY = 0f
    fun consume(event: MotionEvent): Boolean {
        when(event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.x
                startY = event.y
                tracking = startX <= 64f && startY > 90f
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> tracking = false
            MotionEvent.ACTION_UP -> if(tracking) {
                tracking = false
                val dx = event.x - startX
                if(dx > 90 && dx > abs(event.y-startY)*1.6f) back()
                return true
            }
        }
        return tracking
    }
}
