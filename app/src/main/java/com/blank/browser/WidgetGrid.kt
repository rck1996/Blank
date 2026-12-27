package com.blank.browser

import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.graphics.Rect
import android.view.DragEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView

/**
 * Two columns on a phone, up to four on wide screens. Small cards take one and the rest two; whoever ends a row
 * stretches to fill it, so there are no holes. Holding a card and dragging it changes the order.
 */
internal class WidgetGrid(context: Context, private val gap: Int, private val minColumn: Int, private val scroll: ScrollView, private val changed: (List<View>) -> Unit) : ViewGroup(context) {
    /** The options menu opens when a held card is released without moving it. */
    var held: (View) -> Unit = {}
    var shown: () -> Unit = {}
    private val cards = mutableListOf<View>()
    private val small = HashSet<View>()
    private val places = HashMap<View, Rect>()
    private var animate = false
    private var dragged: View? = null
    private var moved = false
    private var last: View? = null
    private val touch = android.graphics.Point()

    init { setOnDragListener { _, event -> onDrag(event) } }

    fun add(card: View, isSmall: Boolean) {
        cards += card
        if (isSmall) small += card
        addView(card)
        card.setOnLongClickListener { start(card) }
    }

    override fun onInterceptTouchEvent(event: android.view.MotionEvent): Boolean {
        touch.set(event.x.toInt(), event.y.toInt())
        return false
    }

    /** Keeps the card under the finger where it was held, instead of jumping to its middle. */
    private class Shadow(card: View, private val x: Int, private val y: Int) : View.DragShadowBuilder(card) {
        override fun onProvideShadowMetrics(size: android.graphics.Point, touch: android.graphics.Point) {
            super.onProvideShadowMetrics(size, touch)
            touch.set(x.coerceIn(0, size.x), y.coerceIn(0, size.y))
        }
    }

    private fun start(card: View): Boolean {
        dragged = card
        moved = false
        last = null
        // A private type, so that text fields do not take the card for text.
        val data = ClipData("widget", arrayOf(MIME), ClipData.Item(""))
        if (!card.startDragAndDrop(data, Shadow(card, touch.x - card.left, touch.y - card.top), card, View.DRAG_FLAG_OPAQUE)) { dragged = null; held(card) }
        return true
    }

    private fun onDrag(event: DragEvent): Boolean {
        val card = dragged ?: return false
        when (event.action) {
            DragEvent.ACTION_DRAG_STARTED -> {
                if (event.clipDescription?.hasMimeType(MIME) != true) return false
                card.animate().alpha(.3f).setDuration(150).start()
            }
            DragEvent.ACTION_DRAG_LOCATION -> {
                scrollNear(event.y)
                val over = cards.firstOrNull { places[it]?.contains(event.x.toInt(), event.y.toInt()) == true }
                // Cards of different sizes would keep swapping under a still finger without this.
                if (over !== last) {
                    last = over
                    if (over != null && over !== card) {
                        val to = cards.indexOf(over)
                        cards.remove(card)
                        cards.add(to, card)
                        moved = true
                        animate = true
                        requestLayout()
                    }
                }
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                card.animate().alpha(1f).setDuration(150).start()
                dragged = null
                if (moved) changed(cards.toList()) else held(card)
            }
        }
        return true
    }

    private fun scrollNear(y: Float) {
        val inside = Rect().also { it.set(0, y.toInt(), 0, y.toInt()); scroll.offsetDescendantRectToMyCoords(this, it) }.top - scroll.scrollY
        val edge = scroll.height / 6
        if (inside < edge) scroll.smoothScrollBy(0, -edge) else if (inside > scroll.height - edge) scroll.smoothScrollBy(0, edge)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val columns = ((width + gap) / (minColumn + gap)).coerceIn(1, 4)
        val column = (width - gap * (columns - 1)) / columns
        places.clear()
        var top = 0
        val row = mutableListOf<View>()
        var used = 0
        fun close() {
            if (row.isEmpty()) return
            var left = 0
            val widths = row.mapIndexed { index, card ->
                val span = span(card, columns)
                val own = if (index == row.lastIndex) width - left else column * span + gap * (span - 1)
                left += own + gap
                own
            }
            val height = row.withIndex().maxOf { (index, card) ->
                card.measure(MeasureSpec.makeMeasureSpec(widths[index], MeasureSpec.EXACTLY), MeasureSpec.UNSPECIFIED)
                card.measuredHeight
            }
            left = 0
            row.forEachIndexed { index, card ->
                if (card.measuredHeight != height) card.measure(MeasureSpec.makeMeasureSpec(widths[index], MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
                places[card] = Rect(left, top, left + widths[index], top + height)
                left += widths[index] + gap
            }
            top += height + gap
            row.clear()
            used = 0
        }
        cards.forEach { card ->
            val span = span(card, columns)
            if (used + span > columns) close()
            row += card
            used += span
        }
        close()
        setMeasuredDimension(width, maxOf(0, top - gap))
    }

    private fun span(card: View, columns: Int) = if (card in small) 1 else minOf(2, columns)

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        cards.forEach { card ->
            val place = places[card] ?: return@forEach
            val x = card.left + card.translationX
            val y = card.top + card.translationY
            card.layout(place.left, place.top, place.right, place.bottom)
            if (animate) {
                card.translationX = x - place.left
                card.translationY = y - place.top
                card.animate().translationX(0f).translationY(0f).setDuration(220).start()
            }
        }
        animate = false
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) shown()
    }

    private companion object { const val MIME = "application/x-blank-widget" }
}
