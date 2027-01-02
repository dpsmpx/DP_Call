package com.dpsmpx.dpcall.ui.home

import androidx.compose.material3.IconToggleButton
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Star
import com.dpsmpx.dpcall.ui.components.ActionFlow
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

@Composable
internal fun DirectorySearch(
    query: String, selected: ContactDirectorySearch.Filter, favoritesOnly: Boolean, onQuery: (String) -> Unit,
    onFilter: (ContactDirectorySearch.Filter) -> Unit, onFavoritesOnly: (Boolean) -> Unit
) {
    OutlinedTextField(query, { onQuery(it.take(256)) }, singleLine = true,
        modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.phone_contacts_search)) },
        trailingIcon = {
            IconToggleButton(checked = favoritesOnly, onCheckedChange = onFavoritesOnly) {
                Icon(if (favoritesOnly) Icons.Default.Star else Icons.Default.StarBorder,
                    stringResource(R.string.phone_favorites))
            }
        })
    ActionFlow {
        for (filter in ContactDirectorySearch.Filter.values()) {
            val label = when (filter) {
                ContactDirectorySearch.Filter.ALL -> R.string.ui_all
                ContactDirectorySearch.Filter.P2P -> R.string.directory_p2p
                ContactDirectorySearch.Filter.PHONE -> R.string.directory_phone
            }
            androidx.compose.material3.FilterChip(selected = selected == filter, onClick = { onFilter(filter) },
                label = { Text(stringResource(label)) })
        }
    }
}

internal fun LazyListScope.homeDirectoryItems(
    context: Context, directoryQuery: String, directoryFilter: ContactDirectorySearch.Filter,
    phoneDirectory: Result<List<PhoneContactCandidate>>?, combined: List<PhonePeerAssociation.Combined>,
    peerByIdentity: Map<PhonePeerLink, Contact>, shownPeers: List<Contact>, shownPhones: List<PhoneContactImport.Group>,
    phoneEnabled: Boolean, onQuery: (String) -> Unit, onFilter: (ContactDirectorySearch.Filter) -> Unit,
    onCall: (Contact) -> Unit, onCombinedCall: (Contact) -> Unit, onRename: (Contact) -> Unit, onDelete: (Contact) -> Unit,
    onDialPhone: (PhoneContactCandidate) -> Unit, onEditLink: (PhoneContactCandidate) -> Unit,
    onHistory: (String?, List<String>) -> Unit, onPeerDetails:(Contact)->Unit,
    onPhoneDetails:(PhoneContactImport.Group)->Unit,favoritesOnly:Boolean,onFavoritesOnly:(Boolean)->Unit,
    onAdd: () -> Unit, onInvite: () -> Unit
) {
    item(key = "directory-search") {
        Column {
            DirectorySearch(directoryQuery, directoryFilter, favoritesOnly, onQuery, onFilter, onFavoritesOnly)
            if(directoryFilter!=ContactDirectorySearch.Filter.P2P && phoneDirectory?.isFailure==true)
                Text(stringResource(R.string.phone_contacts_error),color=MaterialTheme.colorScheme.error)
        }
    }
    if(combined.isNotEmpty()) item(key="directory-combined-heading"){
        Text(stringResource(R.string.directory_combined),style=MaterialTheme.typography.titleSmall)
    }
    items(combined,key={"combined-${it.peer.identity.code}-${it.peer.identity.createdAt}"}){entry->
        val contact=peerByIdentity[entry.peer.identity]
        if(contact!=null)ContactItem(contact=contact,onCall={onCombinedCall(contact)},
            onRename={onRename(contact)},onDelete={onDelete(contact)},
            linkedRows=entry.rows,phoneEnabled=phoneEnabled,
            onDialPhone=onDialPhone,onLink=onEditLink,
            onHistory={onHistory(contact.code,entry.rows.map{it.number})},onDetails={onPeerDetails(contact)},
            onPhoneHistory={onHistory(null,listOf(it.number))})
    }
    if(shownPeers.isNotEmpty()) item(key="directory-p2p-heading"){
        Text(stringResource(R.string.directory_p2p),style=MaterialTheme.typography.titleSmall)
    }
    items(shownPeers, key = { "p2p-${it.code}" }) { contact ->
        ContactItem(
            contact = contact,
            onCall = { onCombinedCall(contact) },
            onRename = { onRename(contact) },
            onDelete = { onDelete(contact) },
            onHistory = { onHistory(contact.code,emptyList()) },onDetails={onPeerDetails(contact)}
        )
    }
    if(shownPhones.isNotEmpty()) item(key="directory-phone-heading"){
        Text(stringResource(R.string.directory_phone),style=MaterialTheme.typography.titleSmall)
    }
    items(shownPhones,key={"phone-${it.key}"}) { group ->
        DirectoryPhoneCard(group,phoneEnabled,onLink=onEditLink,onDial=onDialPhone,
            onHistory={onHistory(null,listOf(it.number))},
            onGroupHistory={onHistory(null,group.rows.map{it.number})},onDetails={onPhoneDetails(group)})
    }
    if(shownPeers.isEmpty() && shownPhones.isEmpty() && combined.isEmpty()){
        item(key="empty"){
            if(favoritesOnly){
                Text(stringResource(R.string.home_favorites_empty),modifier=Modifier.padding(16.dp))
                TextButton(onClick={onFavoritesOnly(false)}){Text(stringResource(R.string.home_favorites_show_all))}
            }else if(directoryQuery.isNotBlank())
                Text(stringResource(R.string.directory_no_matches),modifier=Modifier.padding(16.dp))
            else if(directoryFilter==ContactDirectorySearch.Filter.PHONE)
                TextButton(onClick={
                    context.startActivity(Intent(context,com.dpsmpx.dpcall.telephony.PhoneContactsActivity::class.java))
                }){Text(stringResource(R.string.phone_contacts_title))}
            else if(phoneDirectory!=null || directoryFilter==ContactDirectorySearch.Filter.P2P)
                EmptyContacts(onAdd={onAdd()},onInvite={onInvite()})
        }
    }
}
