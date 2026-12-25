package com.diegonmarcos.cloudc3.pages

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudc3.cloud.C3StackFragment
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import kotlinx.serialization.json.JsonObject
import com.diegonmarcos.cloudc3.pages.HealthHeadroom as H

/** Obsv > Self Healing System and AGI > Apps: the same page, over the Health store's live answers. */
class SelfHealingFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val ctx = LocalContext.current.applicationContext
        val doc = remember { ProjectsNav.attrs("self_healing")?.get("doc") as? JsonObject ?: JsonObject(emptyMap()) }
        val paths = remember { listOf(H.hosts(24), H.EVENTS, HealthBoard.SVC_UPTIME) }
        LaunchedEffect(Unit) {
            HealthStore.prime(ctx, paths)
            HealthStore.refresh(ctx, paths, force = false)
        }
        SelfHealingScreen(doc, HealthStore.reads) { (activity as? C3StackFragment.TargetListener)?.onTargetClicked(it) }
    }

    companion object { fun newInstance() = SelfHealingFragment() }
}
