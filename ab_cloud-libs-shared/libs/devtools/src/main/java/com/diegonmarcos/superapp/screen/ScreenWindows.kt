package com.diegonmarcos.superapp.screen

import android.app.Activity
import android.app.Application
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inspector.WindowInspector
import android.widget.Checkable
import android.widget.EditText
import android.widget.TextView
import java.lang.ref.WeakReference

/**
 * #2300 the app's OWN windows: which of them are on screen, their View / Compose tree as [UiTree] nodes, and the actions on them.
 * React Native screens are native Views, so they are read here too (testID arrives as the view's String tag, the role through the
 * view's accessibility delegate). Every function runs on the UI thread.
 */
internal object ScreenWindows {
    @Volatile private var resumed: WeakReference<Activity>? = null

    fun track(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(a: Activity) { resumed = WeakReference(a) }
            override fun onActivityDestroyed(a: Activity) { if (resumed?.get() === a) resumed = null }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
        })
    }

    fun activity(): Activity? = resumed?.get()

    /** The root views on screen, bottom first (the activity, then its dialogs, sheets and popups). Empty = not on screen. */
    fun visibleRoots(): List<View> {
        val all = if (Build.VERSION.SDK_INT >= 29) WindowInspector.getGlobalWindowViews() else listOfNotNull(activity()?.window?.decorView)
        return all.filter { it.isAttachedToWindow && it.windowVisibility == View.VISIBLE && it.isShown && it.width > 0 && it.height > 0 }
    }

    fun secure(root: View): Boolean =
        ((root.layoutParams as? WindowManager.LayoutParams)?.flags ?: 0) and WindowManager.LayoutParams.FLAG_SECURE != 0

    fun locationOnScreen(v: View): IntArray = IntArray(2).also { v.getLocationOnScreen(it) }

    class Screen(val windows: List<UiTree.Node>, val handles: Map<String, Any>, val kind: String, val secure: Boolean, val truncated: Boolean)

    fun read(roots: List<View>, maxNodes: Int): Screen {
        val handles = HashMap<String, Any>()
        val budget = intArrayOf(maxNodes)
        val kinds = LinkedHashSet<String>()
        val nodes = roots.mapIndexedNotNull { i, r -> walk(r, "w$i", secure(r), handles, budget, kinds) }
        val kind = if ("react-native" in kinds) "react-native" else kinds.firstOrNull() ?: "view"
        return Screen(nodes, handles, kind, roots.any { secure(it) }, budget[0] <= 0)
    }

    private fun walk(v: View, ref: String, secure: Boolean, handles: MutableMap<String, Any>, budget: IntArray, kinds: MutableSet<String>): UiTree.Node? {
        if (budget[0] <= 0 || v.visibility != View.VISIBLE) return null
        budget[0]--
        val name = v.javaClass.name
        if (name.contains("ReactRootView") || name.contains("ReactSurfaceView")) kinds.add("react-native")
        val at = locationOnScreen(v)
        val bounds = listOf(at[0], at[1], at[0] + v.width, at[1] + v.height)
        val kids = ArrayList<UiTree.Node>()
        val compose = ComposeReader.rootOf(v)
        if (compose != null) {
            kinds.add("compose")
            val inWindow = IntArray(2).also { v.rootView.getLocationOnScreen(it) }
            // semantics bounds are window coordinates; the node's ref prefix names this compose view
            ComposeReader.read(compose, "$ref/c", inWindow[0], inWindow[1], secure, handles, budget)?.let { kids.add(it) }
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), "$ref/$i", secure, handles, budget, kinds)?.let { kids.add(it) }
        handles[ref] = v
        @Suppress("DEPRECATION")
        val info = runCatching { v.createAccessibilityNodeInfo() }.getOrNull()
        val password = v is TextView && isPassword(v.inputType)
        val raw = (v as? TextView)?.let { t -> t.text?.toString().orEmpty().ifEmpty { t.hint?.toString().orEmpty() } }.orEmpty()
        fun shown(s: String) = if (s.isNotEmpty() && (password || secure)) UiTree.REDACTED else s
        val state = buildList {
            if (!v.isEnabled) add("disabled")
            if (v.isSelected) add("selected")
            if (v.isFocused) add("focused")
            if (password) add("password")
            if (v is Checkable || info?.isCheckable == true) add(if ((v as? Checkable)?.isChecked == true || info?.isChecked == true) "checked" else "unchecked")
            if (Build.VERSION.SDK_INT >= 30) info?.stateDescription?.let { add(it.toString()) }
        }
        val actions = buildList {
            // the Compose host is focusable and clickable for Compose's own reasons: its semantics children carry the real actions
            if (compose == null) {
                if (v.isClickable) add(UiTree.CLICK)
                if (v.isLongClickable) add(UiTree.LONG_CLICK)
                if (v is EditText || info?.isEditable == true) add(UiTree.SET_TEXT)
                if (v.canScrollVertically(1) || v.canScrollVertically(-1) || v.canScrollHorizontally(1) || v.canScrollHorizontally(-1)) add(UiTree.SCROLL)
            }
        }
        val role = info?.className?.toString()?.substringAfterLast('.') ?: v.javaClass.simpleName
        val tag = (v.tag as? String) ?: runCatching { if (v.id > 0) v.resources.getResourceEntryName(v.id) else "" }.getOrDefault("")
        return UiTree.Node(ref, role, shown(raw), shown(v.contentDescription?.toString().orEmpty()), tag, state, bounds, actions, kids)
    }

    private fun isPassword(type: Int): Boolean {
        val variation = type and (InputType.TYPE_MASK_CLASS or InputType.TYPE_MASK_VARIATION)
        return variation == InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            variation == InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
    }

    /** The node's own action: a View's accessibility action (what its delegate, React Native's included, handles) or a semantics one. */
    fun perform(handle: Any, node: UiTree.Node, c: UiTree.Command): Boolean {
        val w = node.bounds[2] - node.bounds[0]
        val h = node.bounds[3] - node.bounds[1]
        if (handle !is View) return ComposeReader.perform(handle, c, w, h)
        return when (c.action) {
            UiTree.CLICK -> handle.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null) || handle.performClick()
            UiTree.LONG_CLICK -> handle.performLongClick()
            UiTree.SET_TEXT -> if (handle is EditText) { handle.setText(c.value); true } else handle.performAccessibilityAction(
                AccessibilityNodeInfo.ACTION_SET_TEXT,
                Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, c.value) },
            )
            UiTree.SCROLL -> { handle.scrollBy((c.dx * w).toInt(), (c.dy * h).toInt()); true }
            else -> false
        }
    }

    /** Back on the topmost window: a dialog or popup gets the BACK key, the activity its own back handling. */
    fun back(roots: List<View>): Boolean {
        val top = roots.lastOrNull() ?: return false
        val a = activity()
        if (a != null && top === a.window.decorView) {
            @Suppress("DEPRECATION")
            a.onBackPressed()
            return true
        }
        top.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_BACK))
        return top.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_BACK))
    }

    fun bounds(v: View): Rect = locationOnScreen(v).let { Rect(it[0], it[1], it[0] + v.width, it[1] + v.height) }
}
