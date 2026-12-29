package com.diegonmarcos.superapp.bottomnav

import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebView
import java.util.Collections
import java.util.WeakHashMap

/**
 * Feeds a WebView page's scroll into the chrome's ONE collapse connection ([BottomNavCollapse.onScrollDelta]): the WebView's own
 * scroll offset, plus any inner scroller of the page (a container with overflow:auto never moves the WebView's scrollY) through
 * [SCRIPT]. Reading down hides the first row and compacts the second row and the bottom nav; reading up restores them.
 * Call [attach] with the scaffold's [LocalNavChromeCollapse] value on every composition, and [inject] when a page finishes loading.
 *
 * #2042 a View keeps ONE OnTouchListener and ONE OnScrollChangeListener: a host that sets its own on the WebView after [attach]
 * silently replaced the bridge (Cloud Me's pull-to-refresh probe did, 09f753934), the bridge never saw a finger, every scroll was
 * dropped as "untouched" and no bar hid on any embedded page. So the bridge owns both slots: [attach] re-installs them on every
 * call, and a host's own touch handling goes through [hostTouch], which runs after the bridge on the same event.
 * cloud-android-webview-guard.py fails a file that wires the bridge and still calls setOnTouchListener/setOnScrollChangeListener.
 */
public object ChromeWebScroll {
    public const val BRIDGE: String = "NavChrome"

    /** Reports every scroll (window or inner container, capture phase) to the native bridge as a signed delta. */
    public const val SCRIPT: String =
        "(function(){if(window.__navChromeFeed)return;window.__navChromeFeed=1;" +
            "window.addEventListener('scroll',function(ev){var t=ev.target,y=(t===document||t===document.documentElement)?window.scrollY:t.scrollTop;" +
            "var d=y-(t.__navLast||0);t.__navLast=y;if(d!==0&&window.NavChrome)window.NavChrome.onScroll(d);},true);" +
            // which scroller is under the finger: tells the bridge a drag up on it reads down the page even before (or without) a scroll event
            "document.addEventListener('touchstart',function(ev){var n=ev.target,s=0;while(n&&n!==document){if(n.scrollHeight>n.clientHeight+1){var o=getComputedStyle(n).overflowY;if(o==='auto'||o==='scroll'){s=1;break;}}n=n.parentNode;}" +
            "var de=document.scrollingElement||document.documentElement;if(!s&&de.scrollHeight>de.clientHeight+1)s=1;if(window.NavChrome)window.NavChrome.setScrollable(s);},{capture:true,passive:true});})();"

    private class Feed : View.OnScrollChangeListener, View.OnTouchListener {
        @Volatile var target: BottomNavCollapse? = null
        /** #2042 the host's own touch handling ([hostTouch]), run after the bridge's on every event. */
        @Volatile var host: View.OnTouchListener? = null
        private val main = Handler(Looper.getMainLooper())
        /** The finger is on the page: a downward read is a DRAG (everything hidden), else a settle (shrunk). */
        private var fingerDown = false
        private var lastY = 0f
        private var downY = 0f

        private fun scrolled(delta: Float) {
            val t = target ?: return
            // A finger that has travelled UP the screen reads down the page: a negative scroll offset meanwhile is the page re-laying
            // itself out (images loading, an inner scroller clamping), never the reader scrolling back, so it must not restore the bars.
            if (fingerDown && delta < 0f && lastY < downY - SLOP) return
            // With no finger on the page a negative offset is never the reader scrolling back (that restores from the finger's own downward
            // travel in onTouch): it is the page re-laying itself out (images failing or loading, scroll anchoring), and it must not undo a collapse.
            if (!fingerDown && delta < 0f) return
            // #1198 a page that scrolls ITSELF while it loads (Lnktree: scroll anchoring, an intro scrollIntoView) is not a reader: with no
            // touch on this page since it loaded, no scroll may collapse the chrome (run 40810784156 left it shrunk on an untouched page)
            if (!touched) return
            // #1198 a fling carries on the finger's last direction: after a drag that read UP the page, a downward scroll with no finger
            // is the page settling itself (Lnktree's scroll snap, run 40816094632), and it must not collapse the chrome the reader brought back
            if (!fingerDown && delta > 0f && readingUp) return
            if (fingerDown) t.onDragDelta(delta) else t.onScrollDelta(delta)
        }

        /** The page under the finger has something to scroll (an inner container, or the document). */
        @Volatile private var innerScrollable = false
        private var dragged = false
        /** The reader has touched the page since it loaded: only then can a scroll without a finger (a fling) be theirs. */
        @Volatile var touched = false
        /** The finger's last travel read UP the page (it moved down the screen). */
        private var readingUp = false

        @JavascriptInterface
        fun setScrollable(on: Int) { innerScrollable = on != 0 }

        @JavascriptInterface
        fun onScroll(delta: Double) { main.post { scrolled(delta.toFloat()) } }

        override fun onScrollChange(v: View, x: Int, y: Int, oldX: Int, oldY: Int) {
            if (y != oldY) scrolled((y - oldY).toFloat())
        }

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { target?.onFinger(true); touched = true; readingUp = false; fingerDown = true; lastY = e.y; downY = e.y; dragged = false; innerScrollable = false }
                // A finger dragging DOWN reads UP the page: the chrome comes back even when the page cannot scroll further
                // (it sits at its top, or the scroller is an inner container the bridge cannot see).
                MotionEvent.ACTION_MOVE -> {
                    if (e.y - lastY > SLOP) { target?.onGestureUp(); dragged = false }
                    // A finger travelling UP over a page that can scroll reads down it: hide the chrome now, from the gesture itself, so a
                    // scroll event that arrives late (a loaded emulator, a WebView page that scrolls an inner container) cannot leave it standing.
                    if (!dragged && downY - e.y > 2 * SLOP && (v.canScrollVertically(1) || innerScrollable)) { dragged = true; target?.onDragDelta(1f) }
                    lastY = e.y
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { readingUp = e.y - downY > SLOP; fingerDown = false; target?.onFinger(false); target?.onRelease() }
            }
            return host?.onTouch(v, e) ?: false
        }
    }

    private const val SLOP = 12f

    private val feeds: MutableMap<WebView, Feed> = Collections.synchronizedMap(WeakHashMap())

    private fun feedOf(webView: WebView): Feed = feeds.getOrPut(webView) { Feed().also { webView.addJavascriptInterface(it, BRIDGE) } }

    /**
     * Wire [webView]'s scroll to [collapse] (null detaches). Idempotent; safe to call from every composition. #2042 every call puts the
     * bridge back in the WebView's touch and scroll-change slots, so a listener set over it is undone at the next composition.
     */
    public fun attach(webView: WebView, collapse: BottomNavCollapse?) {
        val feed = feedOf(webView)
        webView.setOnScrollChangeListener(feed)
        webView.setOnTouchListener(feed)
        feed.target = collapse
    }

    /**
     * #2042 the host's own touch handling on a bridged WebView (a pull-to-refresh probe, a gesture claim): it runs after the bridge on
     * every event and its result is the touch listener's result. ONE per WebView (a second call replaces the first, like
     * setOnTouchListener), so a kept WebView re-attached by a new composition does not stack them. Never call
     * webView.setOnTouchListener on a bridged WebView: it removes the bridge (the bars never hide).
     */
    public fun hostTouch(webView: WebView, listener: View.OnTouchListener?) {
        val feed = feedOf(webView)
        feed.host = listener
        webView.setOnTouchListener(feed)
    }

    /** #2042 the listener the bridge installs in [webView]'s touch and scroll-change slots (null = never bridged): tests compare it with the View's own slots. */
    public fun bridgeOf(webView: WebView): View.OnTouchListener? = feeds[webView]

    /** Install the inner-scroller reporter in the loaded page (call from onPageFinished). */
    public fun inject(webView: WebView) {
        feeds[webView]?.touched = false   // a newly loaded page starts untouched
        webView.evaluateJavascript(SCRIPT, null)
    }
}
