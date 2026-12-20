package com.plx.lx04cast

import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.min

/** A small cached colour field, derived once per cover. No blur passes while playing. */
class Atmosphere(ctx: Context) : View(ctx) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val frame = Rect()
    private var field: Bitmap? = null
    fun sample(art: Bitmap?) {
        field = art?.let { src ->
            val tile = Bitmap.createScaledBitmap(src, 6, 6, true)
            val out = Bitmap.createBitmap(80, 50, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            val p = Paint(Paint.FILTER_BITMAP_FLAG)
            c.drawColor(0xff261f34.toInt())
            c.drawBitmap(tile, null, Rect(-14, -14, 93, 73), p)
            val matrix = ColorMatrix().apply { setSaturation(1.28f) }
            p.colorFilter = ColorMatrixColorFilter(matrix)
            fun light(x: Float, y: Float, radius: Float, rgb: Int, a: Int) {
                p.shader = RadialGradient(x, y, radius, Color.argb(a, Color.red(rgb), Color.green(rgb), Color.blue(rgb)),
                    rgb and 0x00ffffff, Shader.TileMode.CLAMP)
                c.drawRect(0f,0f,80f,50f,p)
            }
            c.drawColor(0x760c0816)
            light(12f, 4f, 52f, tile.getPixel(1, 2), 169)
            light(79f, 44f, 55f, tile.getPixel(4, 4), 138)
            p.colorFilter = null
            p.shader = LinearGradient(10f, 0f, 48f, 50f, 0x30090a14, 0xa9080a18.toInt(), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, 80f, 50f, p)
            out
        }
        invalidate()
    }
    override fun onDraw(canvas: Canvas) {
        frame.set(0,0,width,height)
        field?.let { canvas.drawBitmap(it, null, frame, paint) }
    }
}

/** Small separate views keep the clock and pressed states from invalidating the cover. */
class TimeBar(ctx: Context) : View(ctx) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", 0) }
    private var pos = 0L
    private var total = 0L
    fun update(now: Long, duration: Long) {
        if (pos / 1000 == now / 1000 && duration == total) return
        pos = now; total = duration
        invalidate()
    }
    private fun time(ms: Long): String {
        val s = ms.coerceAtLeast(0) / 1000
        return (s/60).toString() + ":" + (s%60).toString().padStart(2,'0')
    }
    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        ink.color = 0x49ffffff
        canvas.drawRoundRect(0f, 0f, w, h*.13f, 8f, 8f, ink)
        if (total > 0) {
            ink.color = 0xecffffff.toInt()
            canvas.drawRoundRect(0f, 0f, (w * pos / total).coerceIn(0f,w), h*.13f, 8f, 8f, ink)
        }
        ink.textSize = h*.44f
        ink.color = 0xbaffffff.toInt()
        ink.textAlign = Paint.Align.LEFT
        canvas.drawText(time(pos), 0f, h*.86f, ink)
        ink.textAlign = Paint.Align.RIGHT
        canvas.drawText(if (total > 0) "−"+time(total-pos) else "–:––", w, h*.86f, ink)
    }
}

class Symbol(ctx: Context, var kind: String, description: String) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    init {
        contentDescription = description
        isFocusable = true
    }
    override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
    private fun triangle(c: Canvas, offset: Float, size: Float) {
        path.reset()
        path.moveTo(offset-size*.40f, -size*.48f)
        path.quadTo(offset-size*.52f, -size*.54f, offset-size*.52f, -size*.39f)
        path.lineTo(offset-size*.52f, size*.39f)
        path.quadTo(offset-size*.52f, size*.54f, offset-size*.40f, size*.48f)
        path.lineTo(offset+size*.36f, size*.105f)
        path.quadTo(offset+size*.55f, 0f, offset+size*.36f, -size*.105f)
        path.close()
        c.drawPath(path, p)
    }
    override fun onDraw(c: Canvas) {
        c.translate(width/2f,height/2f)
        val k = min(width,height) / 100f * if (isPressed) .87f else 1f
        c.scale(k,k)
        p.color = Color.WHITE
        p.alpha = if (isPressed) 155 else 247
        p.style = Paint.Style.FILL
        p.strokeCap = Paint.Cap.ROUND
        when (kind) {
            "pause" -> {
                c.drawRoundRect(-20f,-24f,-5f,24f,4f,4f,p)
                c.drawRoundRect(5f,-24f,20f,24f,4f,4f,p)
            }
            "play" -> triangle(c, 6f, 52f)
            "previous","next" -> {
                if(kind=="previous") c.scale(-1f,1f)
                triangle(c,-11f,32f); triangle(c,15f,32f)
            }
            "back" -> {
                p.strokeWidth = 5f
                c.drawLine(-15f,-6f,0f,8f,p)
                c.drawLine(0f,8f,15f,-6f,p)
            }
            "more" -> for (i in -1..1) c.drawCircle(15f*i,0f,4.4f,p)
            "air" -> {
                p.style = Paint.Style.STROKE
                p.strokeWidth = 6f
                for (r in listOf(20f,34f,48f)) c.drawArc(-r,-r-1,r,r-1,131f,278f,false,p)
                p.style = Paint.Style.FILL
                path.reset(); path.moveTo(0f,7f);path.lineTo(26f,48f);path.lineTo(-26f,48f)
                path.close(); c.drawPath(path,p)
            }
        }
    }
}
