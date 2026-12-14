package com.nicitaacom.supamera

import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import kotlin.math.roundToInt

// Give both ends half a viewport of space so every look can be centered.
// Keep the native drag and fling. Only snap after the finger and the fling have stopped.
internal fun MainActivity.filmStrip(
    vertical: Boolean,
    extent: Int,
    theme: Season,
    select: (Look) -> Boolean,
): FrameLayout {
    val looks = prefs.looks
    val widthDp = if (vertical) 60 else 66
    val size = dp(if (vertical) 56 else widthDp)
    val stride = size + dp(3)
    val margin = (extent - size).coerceAtLeast(0)
    val tiles = row(vertical)
    if (vertical) tiles.setPadding(dp(5), margin / 2, dp(5), margin - margin / 2)
    else tiles.setPadding(margin / 2, dp(5), margin - margin / 2, dp(5))
    var selected = looks.indexOfFirst { it.name == prefs.look.name }.coerceAtLeast(0)
    var touching = false
    lateinit var scroll: FrameLayout
    val snap = Runnable {
        if (!scroll.isAttachedToWindow || touching) return@Runnable
        val target = selected * stride
        if (scroll.scrollY + scroll.scrollX == target) return@Runnable
        if (vertical) (scroll as ScrollView).smoothScrollTo(0, target)
        else (scroll as HorizontalScrollView).smoothScrollTo(target, 0)
    }
    fun settle() {
        scroll.removeCallbacks(snap)
        if (!touching) scroll.postDelayed(snap, 90)
    }
    fun track(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touching = true
                scroll.removeCallbacks(snap)
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                touching = false
                settle()
            }
        }
    }
    scroll =
        if (vertical)
            object : ScrollView(this) {
                override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                    track(event)
                    return super.dispatchTouchEvent(event)
                }
            }
        else
            object : HorizontalScrollView(this) {
                override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                    track(event)
                    return super.dispatchTouchEvent(event)
                }
            }
    scroll.isHorizontalScrollBarEnabled = false
    scroll.isVerticalScrollBarEnabled = false
    scroll.layoutDirection = View.LAYOUT_DIRECTION_LTR
    scroll.addView(tiles)
    fun center(index: Int) {
        val offset = index * stride
        if (vertical) scroll.scrollTo(0, offset) else scroll.scrollTo(offset, 0)
    }
    val color = accent
    for ((i, look) in looks.withIndex()) {
        val tile =
            StockTile(this, look, color).apply {
                isSelected = i == selected
                action(look.name) { if (isSelected) lookMenu() else center(i) }
                decorate(theme, Trim.FILM, look.name.hashCode())
            }
        tiles.add(tile, widthDp, 56, gap = if (i == 0) 0 else 3)
    }
    scroll.addOnLayoutChangeListener { _, _, _, _, _, oldLeft, oldTop, oldRight, oldBottom ->
        if (oldRight == oldLeft || oldTop == oldBottom) center(selected)
    }
    scroll.setOnScrollChangeListener { _, x, y, _, _ ->
        val offset = if (vertical) y else x
        val index = (offset.toFloat() / stride).roundToInt().coerceIn(looks.indices)
        // Capture can start while a fling is still running. A locked capture
        // must keep its highlight and label in sync with the saved look.
        if (index != selected && scroll.isAttachedToWindow && select(looks[index])) {
            tiles.getChildAt(selected).isSelected = false
            selected = index
            tiles.getChildAt(index).isSelected = true
        }
        settle()
    }
    return scroll
}
