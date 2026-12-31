package com.novelreader.app

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.json.JSONTokener
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Watches touches on the pages underneath. A drag that starts at the top or bottom of a chapter
 * and carries on past it is a pull to change chapter. Sideways drags are swallowed, so chapters
 * never change that way. A long press is reported instead of starting a text selection.
 */
class PageSwipe(context: Context, private val listener: Listener) : FrameLayout(context) {
    interface Listener {
        fun enabled(): Boolean
        /** [direction] is 1 for the next chapter, -1 for the previous one. */
        fun canPull(direction: Int): Boolean
        fun pull(direction: Int, distance: Float)
        fun release(direction: Int, cancelled: Boolean)
        fun longPress(page: WebView, x: Float, y: Float)
        /** Any touch, which shows that someone is still reading. */
        fun touched()
        fun lifted()
    }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var startX = 0f
    private var startY = 0f
    private var page: WebView? = null
    private var atTop = false
    private var atBottom = false
    private var scrolling = false
    private var sideways = false
    private var pulling = 0
    /** The rest of this touch is ignored, because a long press has used it. */
    private var used = false

    private val longPress = Runnable {
        val web = page ?: return@Runnable
        if (!listener.enabled()) return@Runnable
        // Cancelled before the page's own long press, so that no text gets selected.
        val cancel = MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, startX, startY, 0)
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
        used = true
        val mine = IntArray(2).also(::getLocationOnScreen)
        val theirs = IntArray(2).also(web::getLocationOnScreen)
        listener.longPress(web, (startX + mine[0] - theirs[0]) / web.width, (startY + mine[1] - theirs[1]) / web.height)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                listener.touched()
                startX = event.x
                startY = event.y
                used = false
                scrolling = false
                sideways = false
                pulling = 0
                page = pageAt(this, event.rawX.toInt(), event.rawY.toInt())
                atTop = page?.canScrollVertically(-1) == false
                atBottom = page?.canScrollVertically(1) == false
                postDelayed(longPress, (ViewConfiguration.getLongPressTimeout() - 30).toLong())
            }
            MotionEvent.ACTION_MOVE ->
                if (abs(event.x - startX) > slop || abs(event.y - startY) > slop) removeCallbacks(longPress)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                removeCallbacks(longPress)
                if (event.actionMasked == MotionEvent.ACTION_UP) listener.lifted()
            }
        }
        return if (used) true else super.dispatchTouchEvent(event)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_MOVE || scrolling || event.pointerCount > 1) return false
        val dx = event.x - startX
        val dy = event.y - startY
        if (abs(dx) > slop && abs(dx) > abs(dy)) {
            sideways = true
            return true
        }
        if (abs(dy) > slop) {
            val direction = if (dy < 0) 1 else -1
            val atEdge = if (direction > 0) atBottom else atTop
            if (atEdge && listener.enabled() && listener.canPull(direction)) {
                pulling = direction
                return true
            }
            scrolling = true
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (sideways || pulling == 0) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> listener.pull(pulling, ((startY - event.y) * pulling - slop).coerceAtLeast(0f))
            MotionEvent.ACTION_UP -> listener.release(pulling, cancelled = false)
            MotionEvent.ACTION_CANCEL -> listener.release(pulling, cancelled = true)
        }
        return true
    }

    /** How far down the page on screen is scrolled, 0 to 1, or null if there isn't one yet. */
    fun scrolled(): Float? {
        val web = current() ?: return null
        @Suppress("DEPRECATION")
        val room = web.contentHeight * web.scale - web.height
        if (web.contentHeight == 0) return null
        return if (room <= 1 || !web.canScrollVertically(1)) 1f else (web.scrollY / room).coerceIn(0f, 1f)
    }

    /** Moves the page on screen to [fraction] of the way down. */
    fun scrollTo(fraction: Float) {
        val web = current() ?: return
        @Suppress("DEPRECATION")
        val room = web.contentHeight * web.scale - web.height
        if (room > 0) web.scrollTo(web.scrollX, (fraction.coerceIn(0f, 1f) * room).roundToInt())
    }

    private fun current(): WebView? {
        val mine = IntArray(2).also(::getLocationOnScreen)
        return pageAt(this, mine[0] + width / 2, mine[1] + height / 2)
    }

    /** Hands [done] the picture under the last touch, or null if it wasn't on one. */
    fun pictureAt(done: (ImageBitmap?) -> Unit) {
        val web = page ?: return done(null)
        val mine = IntArray(2).also(::getLocationOnScreen)
        val theirs = IntArray(2).also(web::getLocationOnScreen)
        val x = (startX + mine[0] - theirs[0]) / web.width
        val y = (startY + mine[1] - theirs[1]) / web.height
        val script = "(function(){var e=document.elementFromPoint($x*window.innerWidth,$y*window.innerHeight);" +
            "if(!e||e.tagName.toLowerCase()!='img'||!e.naturalWidth)return null;" +
            "var s=Math.min(1,2048/Math.max(e.naturalWidth,e.naturalHeight)),c=document.createElement('canvas');" +
            "c.width=e.naturalWidth*s;c.height=e.naturalHeight*s;var g=c.getContext('2d');" +
            // White behind, so that black line art with no background stays visible.
            "g.fillStyle='#fff';g.fillRect(0,0,c.width,c.height);g.drawImage(e,0,0,c.width,c.height);" +
            "return c.toDataURL('image/jpeg',0.92)})()"
        web.evaluateJavascript(script) { result ->
            val data = (JSONTokener(result).nextValue() as? String)?.substringAfter(',')
            val bytes = data?.let { Base64.decode(it, Base64.DEFAULT) }
            done(bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap())
        }
    }

    private fun pageAt(view: View, x: Int, y: Int): WebView? {
        if (view.visibility != VISIBLE) return null
        if (view is WebView) {
            val area = Rect()
            return view.takeIf { it.getGlobalVisibleRect(area) && area.contains(x, y) }
        }
        if (view !is ViewGroup) return null
        return (0 until view.childCount).firstNotNullOfOrNull { pageAt(view.getChildAt(it), x, y) }
    }

    // The page views ask for this when they start their own swipe, which must not happen.
    override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) = Unit
}
