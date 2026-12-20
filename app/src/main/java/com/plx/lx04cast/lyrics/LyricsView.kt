package com.plx.lx04cast.lyrics

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.OverScroller
import kotlin.math.*

/** One text layout per lyric, no child views. Draw only the lines in the viewport.
 * Keeping the weight and wrapping constant prevents jumps when the active line changes. */
class LyricsView(context: Context) : View(context) {
    private val ink = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        color = Color.WHITE
    }
    private var words = emptyList<LyricLine>()
    private var times = LongArray(0)
    private var labels = emptyList<String>()
    private var liveLine: LyricLine? = null
    private var liveIndex = -1
    private var layouts = emptyList<StaticLayout>()
    private var mid = intArrayOf()
    private var current = -1
    private var yNow = 0
    private var maxY = 0
    private var sessionMs = 0L
    private var timed = false
    private var manual = false
    private var topY = 0
    private val motion = OverScroller(context)
    private val follow = Runnable {
        manual = false
        if (timed && current in mid.indices) focusLine(false)
    }
    private val touch = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            removeCallbacks(follow)
            motion.forceFinished(true)
            manual = true
            return true
        }
        override fun onScroll(a: MotionEvent?, b: MotionEvent, dx: Float, dy: Float): Boolean {
            yNow = (yNow + dy.roundToInt()).coerceIn(0, maxY)
            invalidate()
            return true
        }
        override fun onFling(a: MotionEvent?, b: MotionEvent, vx: Float, vy: Float): Boolean {
            motion.fling(0, yNow, 0, -vy.toInt(), 0, 0, 0, maxY)
            postInvalidateOnAnimation()
            return true
        }
    })

    fun setSong(song: Lyrics?) {
        val adding = song != null && syncedAppend(song)
        val keepScroll = adding && manual
        val before = yNow
        words = song?.lines.orEmpty().take(1500)
        times = LongArray(words.size) { words[it].timeMs }
        labels = words.map { it.text }
        liveLine = null
        liveIndex = -1
        timed = song?.synced == true && words.isNotEmpty()
        if(!adding) sessionMs = 0
        measureLines()
        if (keepScroll) {
            motion.forceFinished(true)
            manual = true
            yNow = before.coerceIn(0, maxY)
            postDelayed(follow,5000)
        }
    }

    private fun syncedAppend(song: Lyrics) =
        timed && song.synced && song.lines.size == words.size + 1 && words.isNotEmpty() &&
            song.lines.first() == words.first() && song.lines[words.lastIndex] == words.last()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { measureLines() }

    private fun measureLines() {
        motion.forceFinished(true)
        removeCallbacks(follow)
        manual = false
        current = -1
        yNow = 0
        if (width < 1 || height < 1) return
        ink.textSize = width * 0.073f
        val space = (ink.textSize * 0.76f).toInt()
        mid = IntArray(words.size)
        var offset = 0
        layouts = words.mapIndexed { i, line ->
            val text = line.text.trim().take(600).ifEmpty { "•••" }
            val row = StaticLayout.Builder.obtain(text, 0, text.length, ink, width - 5)
                .setIncludePad(false).setLineSpacing(2f, 1.06f)
                .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE).build()
            mid[i] = offset + row.height / 2
            offset += row.height + space
            row
        }
        val total = (offset - space).coerceAtLeast(0)
        topY = if (timed) height / 2 - mid.first() else max((height - total) / 2, space)
        maxY = if (timed) mid.last() - mid.first() else max(0, total + space * 2 - height)
        setPosition(sessionMs)
        invalidate()
    }

    fun setPosition(ms: Long, live: LyricLine? = null) {
        sessionMs = ms
        if (!timed || mid.isEmpty()) return
        var lo = 0
        var hi = words.size
        while (lo < hi) {
            val m = (lo + hi) ushr 1
            if (words[m].timeMs <= ms) lo = m + 1 else hi = m
        }
        if (live !== liveLine) {
            liveLine = live
            liveIndex = if (live == null) -1 else TrackMatch.liveIndex(live.text, live.timeMs, times, labels)
        }
        val index = if (live != null && liveIndex >= 0 && ms - live.timeMs in -800L..7000L)
            liveIndex else max(0, lo - 1)
        if (index == current) return
        val jump = current == -1 || abs(index - current) > 3
        current = index
        contentDescription = words[current].text
        if (!manual) focusLine(jump)
        invalidate()
    }

    private fun focusLine(jump: Boolean) {
        val target = mid[current] - mid.first()
        motion.forceFinished(true)
        if (jump) yNow = target else {
            motion.startScroll(0, yNow, 0, target - yNow, 430)
            postInvalidateOnAnimation()
        }
    }

    override fun computeScroll() {
        if (motion.computeScrollOffset()) {
            yNow = motion.currY
            postInvalidateOnAnimation()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        touch.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (timed) postDelayed(follow, 5000)
        }
        return true
    }
    override fun onDetachedFromWindow() {
        removeCallbacks(follow)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val origin = topY - yNow
        var first = mid.binarySearch(-origin).let { if (it < 0) -it - 1 else it }
        first = max(0, first - 1)
        for (i in first until layouts.size) {
            val row = layouts[i]
            val pos = mid[i] + origin
            if (pos - row.height / 2 >= height) break
            if (pos + row.height / 2 <= 0) continue
            val edge = min(pos, height - pos).toFloat() + (row.height - ink.textSize) / 2
            val fade = (edge / (height * .23f)).coerceIn(0f, 1f)
            ink.alpha = ((if (!timed) 223 else if (i == current) 255 else if (manual) 181 else 122) * fade).toInt()
            canvas.save()
            canvas.translate(1f, pos - row.height * .5f)
            row.draw(canvas)
            canvas.restore()
        }
    }
}
