package com.x8bit.bitwarden.ui.platform.feature.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bitwarden.ui.platform.base.util.EventsEffect
import com.bitwarden.ui.platform.base.util.standardHorizontalMargin
import com.bitwarden.ui.platform.components.appbar.NavigationIcon
import com.bitwarden.ui.platform.components.card.BitwardenActionCard
import com.bitwarden.ui.platform.components.util.rememberVectorPainter
import com.bitwarden.ui.platform.composition.LocalIntentManager
import com.bitwarden.ui.platform.manager.IntentManager
import com.bitwarden.ui.platform.resource.BitwardenDrawable
import com.bitwarden.ui.platform.resource.BitwardenString
import com.bitwarden.ui.platform.theme.BitwardenTheme

/**
 * Displays the settings screen.
 */
@Suppress("LongMethod")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit,
    onNavigateToAbout: () -> Unit,
    onNavigateToAccountSecurity: () -> Unit,
    onNavigateToAppearance: () -> Unit,
    onNavigateToAutoFill: () -> Unit,
    onNavigateToOther: () -> Unit,
    onNavigateToVault: () -> Unit,
    onNavigateToPlan: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
    intentManager: IntentManager = LocalIntentManager.current,
) {
    val state by viewModel.stateFlow.collectAsStateWithLifecycle()
    EventsEffect(viewModel = viewModel) { event ->
        when (event) {
            SettingsEvent.NavigateBack -> onNavigateBack()
            SettingsEvent.NavigateAbout -> onNavigateToAbout()
            SettingsEvent.NavigateAccountSecurity -> onNavigateToAccountSecurity()
            SettingsEvent.NavigateAppearance -> onNavigateToAppearance()
            SettingsEvent.NavigateAutoFill -> onNavigateToAutoFill()
            SettingsEvent.NavigateOther -> onNavigateToOther()
            SettingsEvent.NavigateVault -> onNavigateToVault()
            SettingsEvent.NavigateAccountSecurityShortcut -> onNavigateToAccountSecurity()
            SettingsEvent.NavigatePlan -> onNavigateToPlan()
            is SettingsEvent.NavigateToUrl -> intentManager.launchUri(event.url.toUri())
        }
    }

    SettingsContent(
        title = stringResource(id = BitwardenString.settings),
        navigationIcon = if (state.shouldShowCloseButton) {
            NavigationIcon(
                navigationIcon = rememberVectorPainter(id = BitwardenDrawable.ic_close),
                navigationIconContentDescription = stringResource(
                    id = BitwardenString.close,
                ),
                onNavigationIconClick = {
                    viewModel.trySendAction(SettingsAction.CloseClick)
                },
            )
        } else {
            null
        },
        rows = state.settingRows,
        notificationCounts = state.notificationBadgeCountMap,
        onRowClick = { viewModel.trySendAction(SettingsAction.SettingsClick(it)) },
        header = {
            if (state.shouldShowUpgradedToPremiumCard) {
                BitwardenActionCard(
                    cardTitle = stringResource(id = BitwardenString.upgraded_to_premium),
                    cardSubtitle = stringResource(
                        id = BitwardenString.you_now_have_access_to_all_advanced_security_features,
                    ),
                    actionText = stringResource(id = BitwardenString.learn_more),
                    isExternalLink = true,
                    leadingContent = {
                        Icon(
                            painter = rememberVectorPainter(id = BitwardenDrawable.ic_star),
                            contentDescription = null,
                            tint = BitwardenTheme.colorScheme.icon.secondary,
                        )
                    },
                    onActionClick = {
                        viewModel.trySendAction(SettingsAction.UpgradedToPremiumCardClick)
                    },
                    onDismissClick = {
                        viewModel.trySendAction(SettingsAction.UpgradedToPremiumCardDismiss)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .standardHorizontalMargin(),
                )
                Spacer(modifier = Modifier.height(height = 12.dp))
            }
        },
        footer = {
            // #1352 Cloud Vault: Configs ▸ General and ▸ About, the fleet's shared pages (libs:ui-nav-bars)
            com.diegonmarcos.superapp.fleetconfigs.FleetConfigsButtons(modifier = Modifier.standardHorizontalMargin())
            Spacer(modifier = Modifier.height(height = 16.dp))
        },
    )
}
