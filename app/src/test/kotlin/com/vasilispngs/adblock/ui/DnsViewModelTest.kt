package com.vasilispngs.adblock.ui

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.vasilispngs.adblock.data.AppPreferences
import com.vasilispngs.adblock.data.DnsPreferences
import com.vasilispngs.adblock.data.SelfUpdater
import com.vasilispngs.adblock.vpn.DnsTunnel
import com.vasilispngs.adblock.vpn.DohResult
import com.vasilispngs.adblock.vpn.TunnelState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class DnsViewModelTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `exposes checkingUrl while probing a replacement server with the tunnel active`() = runTest(dispatcher) {
        val context = RuntimeEnvironment.getApplication()
        val storeScope = CoroutineScope(backgroundScope.coroutineContext + dispatcher)
        val dnsStore = PreferenceDataStoreFactory.create(scope = storeScope) {
            temp.newFile("dns.preferences_pb")
        }
        val appStore = PreferenceDataStoreFactory.create(scope = storeScope) {
            temp.newFile("app.preferences_pb")
        }
        val tunnel = DnsTunnel(context).apply { update(TunnelState.On) }
        val gate = CompletableDeferred<DohResult>()
        val viewModel = DnsViewModel(
            preferences = DnsPreferences(dnsStore),
            appPreferences = AppPreferences(context, appStore),
            tunnel = tunnel,
            privateDnsServer = emptyFlow(),
            selfUpdater = SelfUpdater(context, backgroundScope, { throw IOException() }),
            resolve = { _, _ -> gate.await() }
        )

        val initial = viewModel.uiState.first { it.loaded }
        assertFalse(initial.checkingUrl)

        viewModel.setUrl("https://dns.example/dns-query")
        val checking = viewModel.uiState.first { it.checkingUrl }
        assertTrue(checking.checkingUrl)

        gate.complete(DohResult.Answer(ByteArray(12)))
        advanceUntilIdle()
        val updated = viewModel.uiState.first { !it.checkingUrl && it.url == "https://dns.example/dns-query" }
        assertFalse(updated.checkingUrl)
        assertEquals("https://dns.example/dns-query", updated.url)
    }
}
