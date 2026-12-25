package com.diegonmarcos.cloudc3.pages

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.Fragment
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette

/** Loads GET /mail/stack once and shows the Tables page or one topology of data/mail_stack.json. */
class MailStackFragment : KitComposeFragment() {

    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val view = remember { arguments?.getString(ARG_VIEW).orEmpty() }
        val ctx = LocalContext.current
        MailStackPage(view, ApiFleetLive(ctx.applicationContext))
    }

    companion object {
        private const val ARG_VIEW = "mail_view"
        fun newInstance(view: String): Fragment = MailStackFragment().apply { arguments = Bundle().apply { putString(ARG_VIEW, view) } }
    }
}
