package com.diegonmarcos.superapp.wallet

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment

class WalletFragment : Fragment(), BackHandler {

    private val modeState: MutableState<WalletMode> = mutableStateOf(WalletMode.Idle)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View =
        ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            val env = WalletAndroidEnv(requireContext())
            setContent { WalletScreen(modeState, env, requireContext() as? WalletHost) }
        }

    override fun onViewCreated(view: View, s: Bundle?) {
        super.onViewCreated(view, s)
        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (!tryHandleBack()) {
                        isEnabled = false
                        requireActivity().onBackPressedDispatcher.onBackPressed()
                        isEnabled = true
                    }
                }
            },
        )
    }

    override fun tryHandleBack(): Boolean {
        if (modeState.value != WalletMode.Idle) {
            modeState.value = WalletMode.Idle
            return true
        }
        return false
    }

    companion object { fun newInstance(): WalletFragment = WalletFragment() }
}
