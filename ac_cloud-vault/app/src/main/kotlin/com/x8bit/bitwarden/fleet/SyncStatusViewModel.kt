package com.x8bit.bitwarden.fleet

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.x8bit.bitwarden.data.auth.repository.AuthRepository
import com.x8bit.bitwarden.data.platform.manager.CertificateManager
import com.x8bit.bitwarden.data.platform.manager.network.NetworkConnectionManager
import com.x8bit.bitwarden.data.platform.repository.EnvironmentRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import com.x8bit.bitwarden.data.platform.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Drives the sync banner: the offline / last-synced line and the non-destructive "Sign in" action. */
@HiltViewModel
class SyncStatusViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    settingsRepository: SettingsRepository,
    environmentRepository: EnvironmentRepository,
    certificateManager: CertificateManager,
    networkConnectionManager: NetworkConnectionManager,
) : ViewModel() {
    val offlineLabel: StateFlow<String?> = combine(
        networkConnectionManager.isNetworkConnectedFlow,
        SyncHealth.lastSyncFailed,
        settingsRepository.vaultLastSyncStateFlow,
    ) { connected, failed, lastSync -> OfflineStatus.label(connected, failed, lastSync) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * #2095 Server URL, path (mesh or public) and client-certificate state. Re-resolved (off the main
     * thread, the KeyChain is read) on every environment change and every sync success or failure.
     */
    val diagnosis: StateFlow<SyncDiagnosis.Snapshot?> = combine(
        environmentRepository.environmentStateFlow,
        SyncHealth.lastSyncFailed,
    ) { environment, _ ->
        SyncDiagnosis.snapshot(
            serverUrl = environment.environmentUrlData.base,
            path = NetworkPathProbe.current(),
            certificate = certificateManager.clientCertificateState(),
        )
    }
        .flowOn(Dispatchers.IO)
        .onEach { SyncDiagnosis.set(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val mutableError = MutableStateFlow(false)
    val signInFailed: StateFlow<Boolean> = mutableError

    /** Refreshes only the tokens; on success the banner clears, on failure the vault is untouched. */
    fun signIn(password: String, onDone: () -> Unit) {
        viewModelScope.launch {
            val ok = authRepository.reauthenticate(password).isSuccess
            mutableError.value = !ok
            if (ok) onDone()
        }
    }

    fun clearError() {
        mutableError.value = false
    }
}
