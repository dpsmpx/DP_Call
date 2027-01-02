// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.call

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.ContactRoutePolicy
import com.dpsmpx.dpcall.archive.PhonePeerLink
import com.dpsmpx.dpcall.archive.RouteFallbackPolicy
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.call.CallUiState
import com.dpsmpx.dpcall.carrier.CarrierTransport
import com.dpsmpx.dpcall.data.ContactsRepository
import com.dpsmpx.dpcall.telephony.ContactRoutePreferences
import com.dpsmpx.dpcall.telephony.ManagedCallUiBridge
import com.dpsmpx.dpcall.telephony.PhoneContactsRepository
import com.dpsmpx.dpcall.telephony.RouteForeground
import com.dpsmpx.dpcall.telephony.SystemDialer
import com.dpsmpx.dpcall.webrtc.CallState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Explicit suggestion after resources have been released. No background or automatic call. */
@Composable
internal fun RouteFallbackPanel(state: CallUiState) {
    val createdAt = state.fallbackPeerCreatedAt ?: return
    if (state.state != CallState.FAILED) return
    val identity = remember(state.contactCode, createdAt) { PhonePeerLink(state.contactCode, createdAt) }
    if (!identity.valid()) return
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val epoch = com.dpsmpx.dpcall.telephony.rememberRouteEpoch(lifecycle)
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    val prefs = remember(context) { ContactRoutePreferences(context) }
    val peers = remember(context) { ContactsRepository(context.applicationContext) }
    val phones = remember(context) { PhoneContactsRepository(context) }
    val contacts by peers.contactsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val directory by phones.directory.collectAsStateWithLifecycle(initialValue = null)
    val managed by ManagedCallUiBridge.state.collectAsStateWithLifecycle()
    val carrier by CarrierTransport.status.collectAsStateWithLifecycle()
    val live by CallManager.uiState.collectAsStateWithLifecycle()
    var open by remember(state) { mutableStateOf(false) }
    var busy by remember(state) { mutableStateOf(false) }
    var failed by remember(state) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val expectedGeneration = remember(state) { CallManager.generation }
    val known = contacts.count { it.code == identity.code && it.createdAt == identity.createdAt } == 1
    val same = live === state && CallManager.generation == expectedGeneration
    val foreground = lifecycleState.isAtLeast(Lifecycle.State.RESUMED) && RouteForeground.isAllowed(context, lifecycle)
    val options = if (known) RouteFallbackPolicy.simChoices(identity, prefs.effective(identity),
        directory?.getOrNull().orEmpty(), prefs.forwardReasons().permits(state.fallbackCause), same, managed.owner == null, foreground,
        carrier.phase != "off") else emptyList()

    AutomaticForwardCountdown(state,manualOpen=open)
    LaunchedEffect(foreground, same) { if (!foreground || !same) open = false }
    if (options.isNotEmpty()) {
        OutlinedButton(onClick = { com.dpsmpx.dpcall.telephony.AutomaticForwardBridge.clear();open = true; failed = false }, enabled = !busy) {
            Text(stringResource(R.string.route_fallback_offer))
        }
    }
    if (open && options.isNotEmpty()) {
        DpDialog(onDismissRequest = { if (!busy) open = false },
            title = { Text(stringResource(R.string.route_fallback_offer)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(when(state.fallbackCause){
                        com.dpsmpx.dpcall.archive.FallbackCause.BUSY -> R.string.fallback_peer_busy_notice
                        com.dpsmpx.dpcall.archive.FallbackCause.REJECTED -> R.string.fallback_peer_rejected_notice
                        else -> R.string.route_fallback_notice
                    }))
                    Text(stringResource(R.string.fallback_tariff_unknown),style=MaterialTheme.typography.bodySmall)
                    for (choice in options) {
                        OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                            if (!busy && RouteForeground.isAllowed(context,lifecycle)) {
                                val expectedEpoch = epoch.capture()
                                busy = true; failed = false
                                scope.launch {
                                    try {
                                        val freshRows = phones.list()
                                        val freshKnown = peers.getAllStrict().filter { it.code.equals(identity.code,ignoreCase=true) }
                                            .singleOrNull()?.let { it.code == identity.code && it.createdAt == identity.createdAt } == true
                                        val current = CallManager.uiState.value
                                        val allowed = freshKnown && choice in RouteFallbackPolicy.simChoices(identity, prefs.effective(identity), freshRows,
                                            prefs.forwardReasons().permits(state.fallbackCause), current === state && CallManager.generation == expectedGeneration && current.state == CallState.FAILED,
                                            !ManagedCallUiBridge.occupiesCallSession(), RouteForeground.isAllowed(context, lifecycle), CarrierTransport.active)
                                        val number = choice.number
                                        val row=freshRows.singleOrNull{it.number==number&&it.peerLink==identity}
                                        if (allowed && epoch.valid(expectedEpoch) && row!=null && SystemDialer.openContact(context,row)) {
                                            open = false
                                            CallManager.dismiss()
                                        } else failed = true
                                    } catch (e: CancellationException) { throw e }
                                    catch (_: Exception) { failed = true }
                                    finally { busy = false }
                                }
                            }
                        }) { Text(stringResource(R.string.route_call_sim, choice.number.orEmpty())) }
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (failed) Text(stringResource(R.string.route_changed), color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = { TextButton(onClick = { open = false }, enabled = !busy) { Text(stringResource(R.string.cancel)) } })
    }
}
