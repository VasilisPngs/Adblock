package com.vasilispngs.adblock.ui

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.vasilispngs.adblock.AdblockApplication
import com.vasilispngs.adblock.data.AppPreferences
import com.vasilispngs.adblock.data.DnsPreferences
import com.vasilispngs.adblock.data.SelfUpdate
import com.vasilispngs.adblock.data.SelfUpdater
import com.vasilispngs.adblock.data.ThemeMode
import com.vasilispngs.adblock.vpn.DnsTunnel
import com.vasilispngs.adblock.vpn.DohResult
import com.vasilispngs.adblock.vpn.TunnelState
import com.vasilispngs.adblock.vpn.dohProbeQuery
import com.vasilispngs.adblock.vpn.dohUrl
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val STOP_TIMEOUT_MILLIS = 5_000L
private val Running = setOf(TunnelState.On, TunnelState.AlwaysOn, TunnelState.Lockdown)

data class DnsUiState(
    val url: String = "",
    val tunnel: TunnelState = TunnelState.Off,
    val privateDnsServer: String? = null,
    val serverFailure: DohResult? = null,
    val vpnSettings: Boolean = false,
    val batteryOptimized: Boolean = false,
    val backgroundRestricted: Boolean = false,
    val loaded: Boolean = false,
    val readyToConnect: Boolean = false,
    val checkingUrl: Boolean = false,
    val checkingServer: Boolean = false,
    val failure: DohResult? = null,
    val pendingUrl: String? = null
)

private data class Request(
    val starting: Boolean = false,
    val readyToConnect: Boolean = false,
    val checkingUrl: Boolean = false,
    val checkingServer: Boolean = false,
    val failure: DohResult? = null,
    val pendingUrl: String? = null
)

class DnsViewModel(
    private val preferences: DnsPreferences,
    private val appPreferences: AppPreferences,
    private val tunnel: DnsTunnel,
    privateDnsServer: Flow<String?>,
    private val selfUpdater: SelfUpdater,
    private val resolve: suspend (String, ByteArray) -> DohResult
) : ViewModel() {
    private val request = MutableStateFlow(Request())
    private var probe: Job? = null
    private var urlCheck: Job? = null
    private var urlCheckId = 0L
    private var serverCheck: Job? = null
    private var serverCheckId = 0L

    val uiState: StateFlow<DnsUiState> =
        combine(
            combine(preferences.url, tunnel.state, privateDnsServer, ::Triple),
            combine(request, tunnel.serverFailure, tunnel.background, ::Triple)
        ) { (url, state, privateDns), (request, serverFailure, background) ->
            DnsUiState(
                url = url,
                tunnel = if (request.starting && state == TunnelState.Off) TunnelState.Connecting else state,
                privateDnsServer = privateDns,
                serverFailure = serverFailure.takeIf { state in Running },
                vpnSettings = tunnel.vpnSettings,
                batteryOptimized = background.batteryOptimized,
                backgroundRestricted = background.backgroundRestricted,
                loaded = true,
                readyToConnect = request.readyToConnect,
                checkingUrl = request.checkingUrl,
                checkingServer = request.checkingServer,
                failure = request.failure,
                pendingUrl = request.pendingUrl
            )
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            DnsUiState(tunnel = tunnel.state.value, vpnSettings = tunnel.vpnSettings)
        )

    val selfUpdate: StateFlow<SelfUpdate> = selfUpdater.status

    val updateConfirmation: StateFlow<Intent?> = selfUpdater.confirmation

    val themeMode: StateFlow<ThemeMode?> = appPreferences.themeMode
        .onStart { appPreferences.restoreThemeMode() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    fun proposeUrl(value: String) {
        val normalized = dohUrl(value) ?: return
        request.update { it.copy(pendingUrl = normalized) }
    }

    fun pendingUrlCleared() {
        request.update { it.copy(pendingUrl = null) }
    }

    fun setUrl(value: String, connect: Boolean = false) {
        val normalized = dohUrl(value) ?: return
        val id = ++urlCheckId
        urlCheck?.cancel()
        urlCheck = viewModelScope.launch {
            request.update { it.copy(checkingUrl = true) }
            try {
                val result = ask(normalized)
                if (result is DohResult.Answer) {
                    serverCheck?.cancel()
                    request.update { it.copy(checkingServer = false) }
                    val unchanged = dohUrl(preferences.currentUrl()) == normalized
                    preferences.setUrl(normalized)
                    if (unchanged && tunnel.state.value in Running) {
                        tunnel.report(result, immediate = true)
                    }
                    if (connect && tunnel.state.value == TunnelState.Off) {
                        request.update { it.copy(starting = true, readyToConnect = true) }
                    }
                } else {
                    request.update { it.copy(failure = result) }
                }
            } finally {
                if (urlCheckId == id) request.update { it.copy(checkingUrl = false) }
            }
        }
    }

    fun recheckServer() {
        if (tunnel.state.value !in Running || tunnel.serverFailure.value == null) return
        val id = ++serverCheckId
        serverCheck?.cancel()
        serverCheck = viewModelScope.launch {
            val server = dohUrl(uiState.value.url) ?: dohUrl(preferences.currentUrl()) ?: return@launch
            request.update { it.copy(checkingServer = true) }
            try {
                val result = ask(server)
                if (tunnel.state.value in Running && dohUrl(preferences.currentUrl()) == server) {
                    tunnel.report(result, immediate = true)
                }
            } finally {
                if (serverCheckId == id) request.update { it.copy(checkingServer = false) }
            }
        }
    }

    fun turnOn() {
        if (request.value.checkingUrl) return
        val server = dohUrl(uiState.value.url) ?: return
        probe?.cancel()
        request.update { it.copy(starting = true) }
        probe = viewModelScope.launch {
            val result = ask(server)
            request.update {
                if (result is DohResult.Answer) it.copy(readyToConnect = true) else it.copy(starting = false, failure = result)
            }
        }
    }

    fun connectRequestHandled() {
        request.update { it.copy(readyToConnect = false) }
    }

    fun connect() {
        tunnel.start()
        request.update { it.copy(starting = false) }
    }

    fun cancel() {
        request.update { it.copy(starting = false) }
    }

    fun turnOff() {
        probe?.cancel()
        urlCheck?.cancel()
        serverCheck?.cancel()
        request.update { it.copy(starting = false, readyToConnect = false, checkingUrl = false, checkingServer = false) }
        tunnel.stop()
    }

    fun refresh() {
        tunnel.refreshBackground()
        if (tunnel.state.value in Running) {
            tunnel.start()
            if (tunnel.serverFailure.value != null) recheckServer()
        }
    }

    fun failureShown() {
        request.update { it.copy(failure = null) }
    }

    fun setThemeMode(mode: ThemeMode) {
        if (themeMode.value == mode) return
        viewModelScope.launch { appPreferences.setThemeMode(mode) }
    }

    fun checkSelfUpdate() = selfUpdater.check()

    fun updateApp() = selfUpdater.update()

    fun updateConfirmationShown(intent: Intent) = selfUpdater.confirmationShown(intent)

    fun updateConfirmationFailed(intent: Intent) = selfUpdater.confirmationFailed(intent)

    private suspend fun ask(server: String): DohResult = resolve(server, dohProbeQuery(server))

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as AdblockApplication).container
                DnsViewModel(
                    container.preferences,
                    container.appPreferences,
                    container.tunnel,
                    container.network.privateDnsServer,
                    container.selfUpdater,
                    container.doh::resolve
                )
            }
        }
    }
}
