// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.home

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.ContactRoutePolicy
import com.dpsmpx.dpcall.archive.ContactRoutePolicy.Mode
import com.dpsmpx.dpcall.archive.ContactRoutePolicy.Transport
import com.dpsmpx.dpcall.archive.PhoneContactCandidate
import com.dpsmpx.dpcall.archive.PhonePeerLink
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.call.RelaySignaling
import com.dpsmpx.dpcall.carrier.CarrierTransport
import com.dpsmpx.dpcall.domain.Contact
import com.dpsmpx.dpcall.telephony.ContactRoutePreferences
import com.dpsmpx.dpcall.telephony.ManagedCallUiBridge
import com.dpsmpx.dpcall.telephony.PhoneContactsRepository
import com.dpsmpx.dpcall.telephony.SystemDialer
import com.dpsmpx.dpcall.util.CodeValidator
import com.dpsmpx.dpcall.webrtc.CallState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private fun modeLabel(mode: Mode?): Int = when (mode) {
    null -> R.string.route_inherit
    Mode.P2P_ONLY -> R.string.route_p2p_only
    Mode.SIM_ONLY -> R.string.route_sim_only
    Mode.PREFER_P2P -> R.string.route_prefer_p2p
    Mode.PREFER_SIM -> R.string.route_prefer_sim
    Mode.AUTOMATIC -> R.string.route_automatic
}

@Composable
private fun RouteModeMenu(mode: Mode?, inherit: Boolean, enabled: Boolean, onSelect: (Mode?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(modeLabel(mode)))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (inherit) DropdownMenuItem(text = { Text(stringResource(R.string.route_inherit)) },
                onClick = { open = false; onSelect(null) })
            for (option in Mode.values()) DropdownMenuItem(text = { Text(stringResource(modeLabel(option))) },
                onClick = { open = false; onSelect(option) })
        }
    }
}

@Composable
internal fun ContactRouteGlobalSettings() {
    val context = LocalContext.current
    val prefs = remember(context) { ContactRoutePreferences(context) }
    var mode by remember(prefs) { mutableStateOf(prefs.global()) }
    var suggestFallback by remember(prefs) { mutableStateOf(prefs.suggestFallback()) }
    var reverse by remember(prefs) { mutableStateOf(prefs.suggestReverseFallback()) }
    FallbackReasonSettings(prefs)
    Text(stringResource(R.string.route_global_title), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.route_scope), style = MaterialTheme.typography.bodySmall)
    RouteModeMenu(mode, inherit = false, enabled = true) { next ->
        if (next != null) { prefs.setGlobal(next); mode = next }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.route_fallback_setting), modifier = Modifier.weight(1f))
        Switch(checked = suggestFallback, onCheckedChange = { prefs.setSuggestFallback(it); suggestFallback = it })
    }
    if(com.dpsmpx.dpcall.telephony.ExperimentalDialer.enabled)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Text(stringResource(R.string.reverse_fallback_setting),modifier=Modifier.weight(1f))
        Switch(checked=reverse,onCheckedChange={prefs.setSuggestReverseFallback(it);reverse=it})
    }
}

private fun eligible(peer: Contact): Boolean = CodeValidator.isValid(peer.code) &&
    (!CarrierTransport.active || (CarrierTransport.ready &&
        peer.code.equals(CarrierTransport.status.value.peerCode, ignoreCase = true)))

private fun freeSession(): Boolean = CallManager.uiState.value.state == CallState.IDLE &&
    !ManagedCallUiBridge.occupiesCallSession()

/** Explicit chooser; re-read the directory before dispatch and permit exactly one action.
 * A SIM choice opens ACTION_DIAL, not placeCall; account/tariff/emergency handling stays in Telecom. */
@Composable
internal fun ContactRouteDialog(
    contact: Contact, rows: List<PhoneContactCandidate>, repository: PhoneContactsRepository,
    latestContacts: () -> List<Contact>, onP2p: (Contact) -> Unit, onDismiss: () -> Unit,
    canStartPeer:()->Boolean={true}
) {
    val context = LocalContext.current
    val identity = remember(contact.code, contact.createdAt) { PhonePeerLink(contact.code, contact.createdAt) }
    val prefs = remember(context) { ContactRoutePreferences(context) }
    var override by remember(identity) { mutableStateOf(prefs.overrideFor(identity)) }
    val mode = override ?: prefs.global()
    val scope = rememberCoroutineScope()
    var busy by remember(identity) { mutableStateOf(false) }
    val gate=remember(identity){com.dpsmpx.dpcall.archive.RouteChoiceGate()}
    DisposableEffect(gate){onDispose{gate.invalidate()}}
    fun begin():Long?=gate.begin()?.also{busy=true}
    fun end(ticket:Long){if(gate.owns(ticket)){gate.end(ticket);busy=false}}
    var failed by remember(identity) { mutableStateOf(false) }
    val managed by ManagedCallUiBridge.state.collectAsStateWithLifecycle()
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val epoch = com.dpsmpx.dpcall.telephony.rememberRouteEpoch(lifecycle)
    val contactsRepository = remember(context) { com.dpsmpx.dpcall.data.ContactsRepository(context.applicationContext) }
    val call by CallManager.uiState.collectAsStateWithLifecycle()
    val relay by RelaySignaling.status.collectAsStateWithLifecycle()
    val carrier by CarrierTransport.status.collectAsStateWithLifecycle()
    val p2pEligible = CodeValidator.isValid(contact.code) &&
        (carrier.phase == "off" || (CarrierTransport.ready && contact.code.equals(carrier.peerCode, ignoreCase = true)))
    val choices = ContactRoutePolicy.choices(identity, mode, rows,
        call.state == CallState.IDLE && managed.owner == null, p2pEligible,
        relay.online || (CarrierTransport.active && CarrierTransport.ready))
    fun dispatch(choice: ContactRoutePolicy.Choice) {
        if (busy || !com.dpsmpx.dpcall.telephony.RouteForeground.isAllowed(context,lifecycle)) return
        val expectedEpoch = epoch.capture()
        val expectedGeneration = CallManager.generation
        val ticket=begin()?:return
        failed = false
        scope.launch {
            try {
                val freshRows = repository.list()
                val freshPeers = contactsRepository.getAllStrict()
                val peer = freshPeers.filter { it.code.equals(identity.code,ignoreCase=true) }.singleOrNull()
                    ?.takeIf { it.code == identity.code && it.createdAt == identity.createdAt && latestContacts().any { row -> row.code == it.code && row.createdAt == it.createdAt } }
                val allowed = peer != null && choice in ContactRoutePolicy.choices(identity, prefs.effective(identity),
                    freshRows, freeSession(), eligible(peer), RelaySignaling.status.value.online ||
                        (CarrierTransport.active && CarrierTransport.ready))
                if (!gate.owns(ticket) || !allowed || peer == null || !epoch.valid(expectedEpoch) || CallManager.generation != expectedGeneration || !com.dpsmpx.dpcall.telephony.RouteForeground.isAllowed(context, lifecycle)) { failed = true; return@launch }
                when (choice.transport) {
                    Transport.P2P -> { onDismiss(); onP2p(peer) }
                    Transport.SIM -> {
                        val number = choice.number
                        val row=freshRows.singleOrNull{it.number==number&&it.peerLink==identity}
                        if (row!=null && SystemDialer.openContact(context,row)) onDismiss()
                        else failed = true
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            finally { end(ticket) }
        }
    }
    DpDialog(
        bodyScrolls = true,
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.route_contact_title, contact.name)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.route_contact_mode))
                RouteModeMenu(override, inherit = true, enabled = !busy && identity.valid()) { next ->
                    prefs.setOverride(identity, next); override = next; failed = false
                }
                Text(stringResource(R.string.route_effective, stringResource(modeLabel(mode))), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.route_hint), style = MaterialTheme.typography.bodySmall)
                if (choices.isEmpty()) Text(stringResource(R.string.route_unavailable), color = MaterialTheme.colorScheme.error)
                for ((i, choice) in choices.withIndex()) {
                    val label = when (choice.transport) {
                        Transport.P2P -> stringResource(R.string.route_call_p2p)
                        Transport.SIM -> stringResource(R.string.route_call_sim, choice.number.orEmpty())
                    }
                    val recommended = i == 0 && choices.size > 1 && choices.count { it.transport == choice.transport } == 1
                    OutlinedButton(onClick = { dispatch(choice) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text(if (recommended) stringResource(R.string.route_recommended, label) else label)
                    }
                }
                AutomaticForwardConsent(contact,rows,mode,enabled=!busy,onStarted=onDismiss,
                    begin=::begin,owns=gate::owns,end=::end,canStartPeer=canStartPeer)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (failed) Text(stringResource(R.string.route_changed), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) } }
    )
}
