package androidx.compose.ui.semantics

/** Web twin of the Android-only semantics property (uiautomator resource ids): nothing to set in a browser. */
var SemanticsPropertyReceiver.testTagsAsResourceId: Boolean
    get() = false
    set(@Suppress("UNUSED_PARAMETER") value) {}
