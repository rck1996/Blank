package com.blank.browser

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs

/** Moves from what is drawn now to the next values. Android skips the motion when animations are turned off. */
private class Transition(private val view: View) {
    private var running: ValueAnimator? = null

    fun start(step: (Float) -> Unit) {
        running?.cancel()
        if (!view.isAttachedToWindow) { step(1f); view.invalidate(); return }
        running = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 300
            interpolator = DecelerateInterpolator()
            addUpdateListener { step(it.animatedValue as Float); view.invalidate() }
            start()
        }
    }

    fun stop() { running?.end(); running = null }
}

/** A percentage that slides to its next value. */
internal abstract class LevelView(context: Context) : View(context) {
    protected var level = 0f
        private set
    private var target = -1f
    private val transition = Transition(this)

    fun set(value: Float) {
        if (value == target) return
        target = value
        val from = level
        transition.start { level = from + (value - from) * it }
    }

    override fun onDetachedFromWindow() { transition.stop(); super.onDetachedFromWindow() }
}

internal class TrackView(context: Context, private val track: Int, private val fill: Int) : LevelView(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(canvas: Canvas) {
        val radius = height / 2f
        paint.color = track
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, paint)
        if (level <= 0f) return
        paint.color = fill
        canvas.drawRoundRect(0f, 0f, maxOf(height.toFloat(), width * level / 100f), height.toFloat(), radius, radius, paint)
    }
}

internal class RingView(context: Context, private val track: Int, private val fill: Int) : LevelView(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 8 * resources.displayMetrics.density
    }
    override fun onDraw(canvas: Canvas) {
        val edge = paint.strokeWidth / 2
        paint.color = track
        canvas.drawOval(edge, edge, width - edge, height - edge, paint)
        if (level <= 0f) return
        paint.color = fill
        canvas.drawArc(edge, edge, width - edge, height - edge, -90f, level * 3.6f, false, paint)
    }
}

/** Bars from 0 to 100, or a line on its own scale. Slide a finger across it to read each point. */
@SuppressLint("ViewConstructor")
internal class ChartView(context: Context, private val palette: Palette, typeface: Typeface, private val read: (String) -> Unit) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        textSize = 11 * density * resources.configuration.fontScale
        color = palette.muted
    }
    private val transition = Transition(this)
    private var line = false
    private var drawn = FloatArray(0)
    private var values = FloatArray(0)
    private var labels = emptyList<String>()
    private var unit = ""
    private var current = 0
    private var selected = -1
    private var downX = 0f

    fun set(line: Boolean, next: FloatArray, labels: List<String>, unit: String, current: Int) {
        val from = if (drawn.size == next.size && line == this.line) drawn.copyOf() else FloatArray(next.size) { if (line) next.average().toFloat() else 0f }
        this.line = line
        this.labels = labels
        this.unit = unit
        this.current = current.coerceIn(0, maxOf(0, next.size - 1))
        values = next
        selected = -1
        read("")
        contentDescription = if (next.isEmpty()) null else "Gráfico de ${number(next.min())}$unit a ${number(next.max())}$unit"
        transition.start { step -> drawn = FloatArray(next.size) { from[it] + (next[it] - from[it]) * step } }
    }

    private fun number(value: Float) = if (value == value.toInt().toFloat()) value.toInt().toString() else "%.1f".format(value)

    override fun onDraw(canvas: Canvas) {
        if (drawn.isEmpty()) return
        val room = if (labels.isEmpty()) 0f else text.textSize + 8 * density
        val bottom = height - room
        val marked = if (selected >= 0) selected else current
        if (line) {
            val low = values.min()
            val span = maxOf(values.max() - low, 1f)
            val margin = 6 * density
            fun y(value: Float) = (bottom - margin - (value - low) / span * (bottom - margin * 2)).coerceIn(margin, bottom - margin)
            val path = Path()
            drawn.forEachIndexed { index, value -> if (index == 0) path.moveTo(x(0), y(value)) else path.lineTo(x(index), y(value)) }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2 * density
            paint.strokeJoin = Paint.Join.ROUND
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = palette.ink
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL
            paint.color = palette.orange
            canvas.drawCircle(x(marked), y(drawn[marked]), 5 * density, paint)
        } else {
            val slot = width.toFloat() / drawn.size
            val gap = minOf(4 * density, slot * .3f)
            paint.style = Paint.Style.FILL
            drawn.forEachIndexed { index, value ->
                paint.color = if (index == marked) palette.orange else palette.ink
                val top = bottom - maxOf(2 * density, bottom * value.coerceIn(0f, 100f) / 100f)
                canvas.drawRoundRect(index * slot + gap / 2, top, (index + 1) * slot - gap / 2, bottom, 3 * density, 3 * density, paint)
            }
        }
        if (labels.isEmpty()) return
        listOf(0, labels.size / 2, labels.lastIndex).distinct().forEach { index ->
            val width = text.measureText(labels[index])
            canvas.drawText(labels[index], (x(index) - width / 2).coerceIn(0f, maxOf(0f, this.width - width)), height - 3 * density, text)
        }
    }

    private fun x(index: Int): Float {
        if (!line) return (index + .5f) * width / drawn.size
        val margin = 6 * density
        return if (drawn.size < 2) width / 2f else margin + index * (width - margin * 2) / (drawn.size - 1)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (values.isEmpty()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = event.x; select(event.x) }
            MotionEvent.ACTION_MOVE -> {
                // Sideways reads the chart; up and down still scrolls the page.
                if (abs(event.x - downX) > ViewConfiguration.get(context).scaledTouchSlop) parent.requestDisallowInterceptTouchEvent(true)
                select(event.x)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { selected = -1; read(""); invalidate() }
        }
        return true
    }

    private fun select(position: Float) {
        val next = values.indices.minBy { abs(x(it) - position) }
        if (next == selected) return
        selected = next
        read(listOfNotNull(labels.getOrNull(next), number(values[next]) + unit).joinToString(" · "))
        invalidate()
    }

    override fun onDetachedFromWindow() { transition.stop(); super.onDetachedFromWindow() }
}

private val thumbnails = object : android.util.LruCache<String, android.graphics.Bitmap>(12 * 1024 * 1024) {
    override fun sizeOf(key: String, value: android.graphics.Bitmap) = value.byteCount
}
private val thumbnailLoader by lazy { java.util.concurrent.Executors.newFixedThreadPool(2) }

/** A 16:9 picture that appears softly once it arrives. Without a connection the neutral shape stays. */
internal fun BlankActivity.thumbnail(url: String): View = object : android.widget.ImageView(this) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(width, width * 9 / 16)
    }
}.apply {
    scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
    background = shape(palette.line, 10)
    clipToOutline = true
    val known = thumbnails.get(url)
    if (known != null) setImageBitmap(known)
    // Only an address with a path is a picture; the catalog shows the empty shape.
    else if (java.net.URI(url).path.length > 1) thumbnailLoader.execute {
        val bitmap = runCatching {
            val connection = java.net.URI(url).toURL().openConnection() as javax.net.ssl.HttpsURLConnection
            connection.connectTimeout = 8000
            connection.readTimeout = 8000
            connection.instanceFollowRedirects = false
            try { WidgetNetwork.limited(connection.inputStream).let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) } } finally { connection.disconnect() }
        }.getOrNull() ?: return@execute
        thumbnails.put(url, bitmap)
        post { setImageBitmap(bitmap); imageAlpha = 0; android.animation.ObjectAnimator.ofInt(this, "imageAlpha", 0, 255).setDuration(200).start() }
    }
}
