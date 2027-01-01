package com.diegonmarcos.cloudsuperintel

import android.content.ContentProvider
import org.junit.rules.ExternalResource
import org.robolectric.Robolectric

/** #2490 Compose resources read their Context from a manifest ContentProvider, which Robolectric does not start by itself: every Robolectric
 *  suite starts it before its test, as a device does at process start. */
class ComposeResourcesContext : ExternalResource() {
    @Suppress("UNCHECKED_CAST")
    override fun before() {
        Robolectric.setupContentProvider(Class.forName("org.jetbrains.compose.resources.AndroidContextProvider") as Class<ContentProvider>)
    }
}
