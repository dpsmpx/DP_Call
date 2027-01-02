package com.dpsmpx.dpcall.ui.home

import com.dpsmpx.dpcall.ui.components.Disclosure
import androidx.compose.ui.res.stringResource
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.call.NetworkRestriction
import com.dpsmpx.dpcall.call.Restriction
import com.dpsmpx.dpcall.webrtc.CallState
import com.dpsmpx.dpcall.webrtc.PathCheck
import com.dpsmpx.dpcall.webrtc.PathProbe
import com.dpsmpx.dpcall.tor.TorState
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import com.dpsmpx.dpcall.archive.RecentPeerHistory
import com.dpsmpx.dpcall.archive.RecentHistoryFilter
import com.dpsmpx.dpcall.archive.MissedHistoryAttention
import com.dpsmpx.dpcall.archive.HistorySource
import com.dpsmpx.dpcall.archive.RecentHistorySelection
import com.dpsmpx.dpcall.archive.PeerHistoryOutcome
import com.dpsmpx.dpcall.data.CallLogEntry
import com.dpsmpx.dpcall.data.CallLogState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.PhoneCallback
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dpsmpx.dpcall.call.CallNotifications
import com.dpsmpx.dpcall.call.ListenService
import com.dpsmpx.dpcall.call.RelaySignaling
import com.dpsmpx.dpcall.call.RelayStatus
import com.dpsmpx.dpcall.call.SignalResult
import com.dpsmpx.dpcall.data.AppSettings
import com.dpsmpx.dpcall.util.CodeValidator
import com.dpsmpx.dpcall.util.Vendor
import com.dpsmpx.dpcall.domain.Contact
import com.dpsmpx.dpcall.archive.ContactDirectorySearch
import com.dpsmpx.dpcall.archive.PhoneContactImport
import com.dpsmpx.dpcall.archive.PhoneContactCandidate
import com.dpsmpx.dpcall.archive.PhonePeerLink
import com.dpsmpx.dpcall.archive.DirectoryPeer
import com.dpsmpx.dpcall.archive.PhonePeerAssociation
import com.dpsmpx.dpcall.archive.ui.HistoryNavigation
import kotlinx.coroutines.CancellationException
import com.dpsmpx.dpcall.telephony.PhoneContactsRepository
import com.dpsmpx.dpcall.telephony.SystemDialer
import com.dpsmpx.dpcall.ui.components.Avatar
import com.dpsmpx.dpcall.ui.components.shareText
import com.dpsmpx.dpcall.update.UpdateChecker
import android.widget.Toast
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch

import androidx.compose.foundation.lazy.LazyListScope

internal fun LazyListScope.homeHistoryItems(
    context: Context, contacts: List<Contact>, callLogState: CallLogState, callLog: List<CallLogEntry>,
    callLogKeys: List<String>, onCall: (Contact) -> Unit, onKnownCall: (Contact) -> Unit, onAdd: (String) -> Unit,
    filter:RecentHistoryFilter,visibleIndices:List<Int>,onQuery:(String)->Unit,
    onDirection:(RecentHistoryFilter.Direction)->Unit,onOutcome:(PeerHistoryOutcome?)->Unit,
    onReset:()->Unit,unseenMissed:Int,onAcknowledgeMissed:()->Unit,
    onClear: (RecentHistorySelection<CallLogEntry>) -> Unit
) {
    item(key="protected-history"){
        Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
            var expanded by remember { mutableStateOf(false) }
            Disclosure(stringResource(R.string.ui_protected), expanded) { expanded = it }
            if (expanded) {
                OutlinedButton(onClick={
                    if(!HistoryNavigation.openAll(context))Toast.makeText(context,R.string.contact_history_unavailable,Toast.LENGTH_SHORT).show()
                },modifier=Modifier.fillMaxWidth()){Text(stringResource(R.string.unified_history_archive_open))}
                OutlinedButton(onClick={
                    if(!HistoryNavigation.openAll(context,HistorySource.SYSTEM))Toast.makeText(context,R.string.contact_history_unavailable,Toast.LENGTH_SHORT).show()
                },modifier=Modifier.fillMaxWidth()){Text(stringResource(R.string.home_history_sim_protected))}
                Text(stringResource(R.string.home_history_protected_hint),style=MaterialTheme.typography.bodySmall)
            }
        }
    }
    if(callLogState !is CallLogState.Ready){
        item(key="log-state"){
            Text(stringResource(if(callLogState==CallLogState.Loading)R.string.peer_history_recent_loading else R.string.peer_history_recent_unavailable),
                style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant,
                modifier=Modifier.fillMaxWidth().padding(vertical=24.dp))
        }
    }else {
        item(key=MissedHistoryAttention.FILTERS_KEY){
            Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
                HomeRecentFilters(filter,visibleIndices.size,callLog.size,onQuery,onDirection,onOutcome,onReset)
                if(unseenMissed>0){
                    TextButton(onClick=onAcknowledgeMissed,modifier=Modifier.fillMaxWidth()){
                        Text(stringResource(R.string.home_missed_mark_all,unseenMissed))
                    }
                }
            }
        }
    }
    if(callLogState !is CallLogState.Ready)return
    if (callLog.isEmpty()) {
        item(key = "log-empty") {
            Text(
                stringResource(R.string.call_log_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp)
            )
        }
    } else if(visibleIndices.isEmpty()){
        item(key="log-no-matches"){
            Text(stringResource(R.string.home_history_no_matches),modifier=Modifier.padding(vertical=24.dp))
        }
    } else {
        items(visibleIndices, key = { index -> "log-${callLogKeys[index]}" }) { index ->
            val entry=callLog[index]
            // Имя берём из контактов, если он ещё есть; иначе — сохранённое в журнале.
            val contact = contacts.firstOrNull { it.code.equals(entry.code, ignoreCase = true) }
            val name = contact?.name ?: entry.name
            CallLogRow(
                entry = entry,
                displayName = name,
                onCall = if (CodeValidator.isValid(entry.code)) {
                    { if (contact != null) onKnownCall(contact) else onCall(Contact(code = entry.code, name = name.ifBlank { entry.code.take(5) })) }
                } else {
                    null
                },
                // Незнакомого абонента можно сохранить прямо из журнала.
                onAdd = if (contact == null && CodeValidator.isValid(entry.code)) {
                    { onAdd(entry.code) }
                } else {
                    null
                }
            )
        }
        item(key = "log-clear") {
            TextButton(onClick = { onClear(RecentHistorySelection.create(callLog,visibleIndices)) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.home_history_remove_shown,visibleIndices.size))
            }
        }
    }
}
