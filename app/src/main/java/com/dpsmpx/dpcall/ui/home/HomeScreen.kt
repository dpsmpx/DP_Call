package com.dpsmpx.dpcall.ui.home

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOnboardingDone: () -> Unit,
    onCall: (Contact) -> Unit,
    onAnswerOffer: (raw: String, onResult: (SignalResult) -> Unit) -> Unit,
    viewModel: HomeViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var contactToDelete by remember { mutableStateOf<Contact?>(null) }
    var contactToRename by remember { mutableStateOf<Contact?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var showCarrier by remember { mutableStateOf(false) }
    val carrierStatus by com.dpsmpx.dpcall.carrier.CarrierTransport.status.collectAsStateWithLifecycle()
    val roomActive = carrierStatus.phase != "off"
    var showQr by remember { mutableStateOf(false) }
    var showInvite by remember { mutableStateOf(false) }
    val tab = state.tab
    var directoryQuery by remember { mutableStateOf("") }
    var directoryFilter by remember { mutableStateOf(ContactDirectorySearch.Filter.ALL) }
    val phoneRepository = remember(context) { PhoneContactsRepository(context) }
    val phoneDirectory by phoneRepository.directory.collectAsStateWithLifecycle(initialValue = null)
    val phoneRows = phoneDirectory?.getOrNull().orEmpty()
    val peerEntries=remember(state.contacts){state.contacts.map{DirectoryPeer(PhonePeerLink(it.code,it.createdAt),it.name)}}
    val peerByIdentity=remember(state.contacts){state.contacts.associateBy{PhonePeerLink(it.code,it.createdAt)}}
    val projection=remember(peerEntries,phoneRows,directoryQuery,directoryFilter){
        if(directoryFilter==ContactDirectorySearch.Filter.ALL)PhonePeerAssociation.project(peerEntries,phoneRows,directoryQuery)
        else null
    }
    val shownPeers = remember(state.contacts,directoryQuery,directoryFilter,projection) {
        when(directoryFilter){
            ContactDirectorySearch.Filter.PHONE->emptyList()
            ContactDirectorySearch.Filter.ALL->projection?.peers.orEmpty().mapNotNull{peerByIdentity[it.identity]}
            ContactDirectorySearch.Filter.P2P->state.contacts.filter{ContactDirectorySearch.matchesPeer(it.name,it.code,directoryQuery)}
        }
    }
    val shownPhones = remember(phoneRows,directoryQuery,directoryFilter,projection) {
        when(directoryFilter){
            ContactDirectorySearch.Filter.P2P->emptyList()
            ContactDirectorySearch.Filter.ALL->projection?.phones.orEmpty()
            ContactDirectorySearch.Filter.PHONE->ContactDirectorySearch.phoneGroups(phoneRows,directoryQuery)
        }
    }
    val combined=projection?.combined.orEmpty()
    val linkScope=rememberCoroutineScope()
    var linkRow by remember{mutableStateOf<PhoneContactCandidate?>(null)}
    var linkBusy by remember{mutableStateOf(false)}
    var linkError by remember{mutableStateOf(false)}
    fun dialPhone(row:PhoneContactCandidate){
        if(CallManager.uiState.value.state!=CallState.IDLE||!SystemDialer.open(context,row.number))
            Toast.makeText(context,R.string.sim_dial_error,Toast.LENGTH_SHORT).show()
    }
    fun contactHistory(peer:String?,numbers:List<String>){
        if(CallManager.uiState.value.state!=CallState.IDLE||!HistoryNavigation.open(context,peer,numbers))
            Toast.makeText(context,R.string.contact_history_unavailable,Toast.LENGTH_SHORT).show()
    }
    fun editLink(row:PhoneContactCandidate){
        if(!linkBusy){linkError=false;linkRow=row}
    }
    val liveCall by CallManager.uiState.collectAsStateWithLifecycle()
    val callLogState by viewModel.callLogState.collectAsStateWithLifecycle()
    val callLog=(callLogState as? CallLogState.Ready)?.rows.orEmpty()
    val callLogKeys=remember(callLog){RecentPeerHistory.keys(callLog){it.eventId}}
    var clearLogSnapshot by remember{mutableStateOf<List<CallLogEntry>?>(null)}
    val scanQr = rememberQrScanner { scanned -> viewModel.onCodeFound(scanned, fillAddDialog = viewModel.uiState.value.showAddDialog) }
    var showHelp by remember { mutableStateOf(false) }
    val appSettings = remember { AppSettings.get(context) }
    val onboardingShown by appSettings.onboardingShown.collectAsStateWithLifecycle()
    val relayStatus by RelaySignaling.status.collectAsStateWithLifecycle()
    val background by appSettings.backgroundListening.collectAsStateWithLifecycle()
    val unseenMissed by appSettings.unseenMissed.collectAsStateWithLifecycle()
    val storedUpdate by appSettings.availableUpdate.collectAsStateWithLifecycle()
    val update = remember(storedUpdate) { UpdateChecker.pendingUpdate(context, storedUpdate) }
    // Разрешения и ограничения меняются в системных настройках — перечитываем при возврате.
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    val pathCheck by PathProbe.result.collectAsStateWithLifecycle()
    val restriction by NetworkRestriction.state.collectAsStateWithLifecycle()
    var showConnectionCheck by remember { mutableStateOf(false) }
    // Проверка маршрутов (STUN/TURN) — при открытии и после смены сети, не чаще раза в 10 минут.
    LaunchedEffect(resumes, roomActive) {
        PathProbe.runIfStale(context, busy = CallManager.uiState.value.state != CallState.IDLE)
    }
    val vendorSetupDone by appSettings.vendorSetupDone.collectAsStateWithLifecycle()
    var showVendorSetup by remember { mutableStateOf(false) }
    val readiness = remember(relayStatus.online, background, resumes, pathCheck, vendorSetupDone) {
        readinessOf(context, relayStatus.online, background, pathCheck, vendorSetupDone)
    }
    // Журнал открыт — пропущенные просмотрены.
    LaunchedEffect(tab, unseenMissed) {
        if (tab == 1 && unseenMissed > 0) {
            appSettings.clearUnseenMissed()
            CallNotifications.clearMissedCalls(context)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("DP Call", fontWeight = FontWeight.SemiBold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                actions = {
                    IconButton(onClick = {
                        context.startActivity(Intent(context, com.dpsmpx.dpcall.archive.ui.ArchiveActivity::class.java))
                    }) {
                        Icon(Icons.Default.MoreVert, stringResource(R.string.archive_open))
                    }
                    // Без приложения собеседнику не дозвониться — ссылка на него всегда под рукой.
                    FilledTonalButton(
                        onClick = { showInvite = true },
                        contentPadding = PaddingValues(horizontal = 14.dp),
                    ) {
                        Icon(Icons.Default.GroupAdd, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.invite))
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Default.Settings, stringResource(R.string.settings))
                    }
                }
            )
        },
        floatingActionButton = {
            if (!state.isLoading && state.error == null) {
                ExtendedFloatingActionButton(
                    onClick = {
                        if(tab==0 && directoryFilter==ContactDirectorySearch.Filter.PHONE)
                            context.startActivity(Intent(context, com.dpsmpx.dpcall.telephony.PhoneContactsActivity::class.java))
                        else viewModel.openAddDialog()
                    },
                    icon = { Icon(Icons.Default.PersonAdd, null) },
                    text = { Text(stringResource(R.string.contact)) }
                )
            }
        }
    ) { padding ->
        when {
            state.isLoading -> {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            state.error != null -> {
                Box(Modifier.fillMaxSize().padding(padding).padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(state.error ?: "", color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                }
            }
            else -> {
                LazyColumn(
                    Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "sim-dial") {
                        FilledTonalButton(onClick={context.startActivity(Intent(Intent.ACTION_DIAL).setClass(context,com.dpsmpx.dpcall.telephony.DialEntryActivity::class.java))},modifier=Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Call,null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.sim_dial_title))
                        }
                    }
                    item(key = "sim-capabilities") {
                        OutlinedButton(onClick={
                            context.startActivity(Intent(context,com.dpsmpx.dpcall.telephony.ManagedCallsActivity::class.java))
                        },modifier=Modifier.fillMaxWidth()){Text(stringResource(R.string.managed_calls_title))}
                    }
                    item(key = "phone-contacts") {
                        OutlinedButton(onClick={
                            context.startActivity(Intent(context, com.dpsmpx.dpcall.telephony.PhoneContactsActivity::class.java))
                        },modifier=Modifier.fillMaxWidth()) { Text(stringResource(R.string.phone_contacts_title)) }
                    }
                    item(key = "status") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!roomActive) {
                            ReadinessBanner(readiness, pathCheck, relayStatus.tor, restriction) {
                                when (readiness) {
                                    Readiness.NO_NOTIFICATIONS -> openNotificationSettings(context)
                                    Readiness.BATTERY_RESTRICTED -> requestBatteryExemption(context)
                                    Readiness.VENDOR_SETUP -> showVendorSetup = true
                                    Readiness.READY, Readiness.NO_PATH, Readiness.OFFLINE -> showConnectionCheck = true
                                    else -> showSettings = true
                                }
                            }
                        }
                        if (roomActive || showCarrier) {
                            com.dpsmpx.dpcall.carrier.CarrierPanel { code ->
                                onCall(state.contacts.firstOrNull { it.code == code } ?: Contact(name = code.take(5), code = code))
                            }
                        }
                        if (!roomActive) TextButton(onClick = { showCarrier = !showCarrier }) {
                            Text(stringResource(if (showCarrier) R.string.close else R.string.carrier_title))
                        }
                        }
                    }
                    update?.let { available ->
                        item(key = "update") {
                            UpdateBanner(
                                version = available.version,
                                onDownload = { openUrl(context, available.url) },
                                onDismiss = { appSettings.dismissUpdate() }
                            )
                        }
                    }
                    item(key = "own-code") {
                        OwnCodeCard(
                                                        copied = state.copied,
                            onQr = { showQr = true },
                            onCopy = { viewModel.copyCodeToClipboard() },
                            onShare = {
                                val code = state.identity?.value ?: return@OwnCodeCard
                                // Получатель должен понять, что это и где взять приложение.
                                shareText(
                                    context,
                                    context.getString(R.string.share_code_text, code, UpdateChecker.DIRECT_DOWNLOAD, UpdateChecker.RELEASES_PAGE),
                                    context.getString(R.string.share_my_code)
                                )
                            }
                        )
                    }
                    item(key = "tabs") {
                        TabRow(
                            selectedTabIndex = tab,
                            containerColor = Color.Transparent,
                            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                        ) {
                            Tab(selected = tab == 0, onClick = { viewModel.selectTab(0) }, text = {
                                Text(if (state.contacts.isEmpty() && phoneRows.isEmpty()) stringResource(R.string.contacts) else stringResource(R.string.contacts_count, state.contacts.size + PhoneContactImport.groups(phoneRows).size))
                            })
                            Tab(selected = tab == 1, onClick = { viewModel.selectTab(1) }, text = {
                                if (unseenMissed > 0 && tab != 1) {
                                    Text(
                                        stringResource(R.string.call_log_missed_count, unseenMissed),
                                        color = MaterialTheme.colorScheme.error
                                    )
                                } else {
                                    Text(stringResource(R.string.call_log))
                                }
                            })
                        }
                    }
                    if (tab == 1) {
                        item(key="protected-history"){
                            OutlinedButton(onClick={
                                context.startActivity(Intent(context,com.dpsmpx.dpcall.archive.ui.ArchiveActivity::class.java))
                            },modifier=Modifier.fillMaxWidth()){Text(stringResource(R.string.unified_history_archive_open))}
                        }
                        if(callLogState !is CallLogState.Ready){
                            item(key="log-state"){
                                Text(stringResource(if(callLogState==CallLogState.Loading)R.string.peer_history_recent_loading else R.string.peer_history_recent_unavailable),
                                    style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier=Modifier.fillMaxWidth().padding(vertical=24.dp))
                            }
                        }else if (callLog.isEmpty()) {
                            item(key = "log-empty") {
                                Text(
                                    stringResource(R.string.call_log_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp)
                                )
                            }
                        } else {
                            itemsIndexed(callLog, key = { index, _ -> "log-${callLogKeys[index]}" }) { _, entry ->
                                // Имя берём из контактов, если он ещё есть; иначе — сохранённое в журнале.
                                val contact = state.contacts.firstOrNull { it.code.equals(entry.code, ignoreCase = true) }
                                val name = contact?.name ?: entry.name
                                CallLogRow(
                                    entry = entry,
                                    displayName = name,
                                    onCall = if (CodeValidator.isValid(entry.code)) {
                                        { onCall(Contact(code = entry.code, name = name.ifBlank { entry.code.take(5) })) }
                                    } else {
                                        null
                                    },
                                    // Незнакомого абонента можно сохранить прямо из журнала.
                                    onAdd = if (contact == null && CodeValidator.isValid(entry.code)) {
                                        { viewModel.openAddDialog(entry.code) }
                                    } else {
                                        null
                                    }
                                )
                            }
                            item(key = "log-clear") {
                                TextButton(onClick = { clearLogSnapshot=callLog.toList() }, modifier = Modifier.fillMaxWidth()) {
                                    Text(stringResource(R.string.call_log_clear))
                                }
                            }
                        }
                    } else {
                        item(key = "directory-search") {
                            Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                OutlinedTextField(directoryQuery,{directoryQuery=it.take(256)},singleLine=true,
                                    modifier=Modifier.fillMaxWidth(),label={Text(stringResource(R.string.phone_contacts_search))})
                                Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                                    for(filter in ContactDirectorySearch.Filter.values()) {
                                        val label=when(filter){
                                            ContactDirectorySearch.Filter.ALL->R.string.phone_contacts_all
                                            ContactDirectorySearch.Filter.P2P->R.string.directory_p2p
                                            ContactDirectorySearch.Filter.PHONE->R.string.directory_phone
                                        }
                                        androidx.compose.material3.FilterChip(
                                            selected=directoryFilter==filter,onClick={directoryFilter=filter},
                                            label={Text(stringResource(label))})
                                    }
                                }
                                if(directoryFilter!=ContactDirectorySearch.Filter.P2P && phoneDirectory?.isFailure==true)
                                    Text(stringResource(R.string.phone_contacts_error),color=MaterialTheme.colorScheme.error)
                            }
                        }
                        if(combined.isNotEmpty()) item(key="directory-combined-heading"){
                            Text(stringResource(R.string.directory_combined),style=MaterialTheme.typography.titleSmall)
                        }
                        items(combined,key={"combined-${it.peer.identity.code}-${it.peer.identity.createdAt}"}){entry->
                            val contact=peerByIdentity[entry.peer.identity]
                            if(contact!=null)ContactItem(contact=contact,onCall={onCall(contact)},
                                onRename={contactToRename=contact},onDelete={contactToDelete=contact},
                                linkedRows=entry.rows,phoneEnabled=liveCall.state==CallState.IDLE,
                                onDialPhone=::dialPhone,onLink=::editLink,
                                onHistory={contactHistory(contact.code,entry.rows.map{it.number})},
                                onPhoneHistory={contactHistory(null,listOf(it.number))})
                        }
                        if(shownPeers.isNotEmpty()) item(key="directory-p2p-heading"){
                            Text(stringResource(R.string.directory_p2p),style=MaterialTheme.typography.titleSmall)
                        }
                        items(shownPeers, key = { "p2p-${it.code}" }) { contact ->
                            ContactItem(
                                contact = contact,
                                onCall = { onCall(contact) },
                                onRename = { contactToRename = contact },
                                onDelete = { contactToDelete = contact },
                                onHistory = { contactHistory(contact.code,emptyList()) }
                            )
                        }
                        if(shownPhones.isNotEmpty()) item(key="directory-phone-heading"){
                            Text(stringResource(R.string.directory_phone),style=MaterialTheme.typography.titleSmall)
                        }
                        items(shownPhones,key={"phone-${it.key}"}) { group ->
                            DirectoryPhoneCard(group,liveCall.state==CallState.IDLE,onLink=::editLink,onDial=::dialPhone,
                                onHistory={contactHistory(null,listOf(it.number))},
                                onGroupHistory={contactHistory(null,group.rows.map{it.number})})
                        }
                        if(shownPeers.isEmpty() && shownPhones.isEmpty() && combined.isEmpty()){
                            item(key="empty"){
                                if(directoryQuery.isNotBlank())
                                    Text(stringResource(R.string.directory_no_matches),modifier=Modifier.padding(16.dp))
                                else if(directoryFilter==ContactDirectorySearch.Filter.PHONE)
                                    TextButton(onClick={
                                        context.startActivity(Intent(context,com.dpsmpx.dpcall.telephony.PhoneContactsActivity::class.java))
                                    }){Text(stringResource(R.string.phone_contacts_title))}
                                else if(phoneDirectory!=null || directoryFilter==ContactDirectorySearch.Filter.P2P)
                                    EmptyContacts(onAdd={viewModel.openAddDialog()},onInvite={showInvite=true})
                            }
                        }
                    }
                }
            }
        }
    }


    clearLogSnapshot?.let{expected->
        AlertDialog(onDismissRequest={clearLogSnapshot=null},title={Text(stringResource(R.string.call_log_clear))},
            text={Text(stringResource(R.string.peer_history_recent_remove_confirm,expected.size))},
            confirmButton={TextButton(onClick={
                clearLogSnapshot=null
                viewModel.clearCallLog(expected){Toast.makeText(context,R.string.peer_history_recent_changed,Toast.LENGTH_SHORT).show()}
            }){Text(stringResource(R.string.call_log_clear))}},
            dismissButton={TextButton(onClick={clearLogSnapshot=null}){Text(stringResource(R.string.archive_cancel))}})
    }
    linkRow?.let{row->
        PeerLinkDialog(row= row,peers=state.contacts,busy=linkBusy,error=linkError,
            onDismiss={if(!linkBusy)linkRow=null},onSave={target->
                if(!linkBusy){
                    linkBusy=true;linkError=false
                    linkScope.launch{
                        try{
                            phoneRepository.updatePeerLink(row,target)
                            linkRow=null
                        }catch(e:CancellationException){throw e}
                        catch(_:Exception){linkError=true}
                        finally{linkBusy=false}
                    }
                }
            })
    }

    if (state.showAddDialog) {
        AddContactDialog(
            codeInput = state.addCodeInput,
            nameInput = state.addNameInput,
            error = state.addError,
            isAdding = state.isAdding,
            onCodeChange = viewModel::onAddCodeChange,
            onNameChange = viewModel::onAddNameChange,
            onPaste = viewModel::pasteCodeFromClipboard,
            onScan = scanQr,
            onConfirm = viewModel::confirmAddContact,
            onDismiss = viewModel::closeAddDialog
        )
    }

    if (state.showIncomingDialog) {
        IncomingOfferDialog(
            offerInput = state.incomingOfferInput,
            error = state.incomingError,
            onOfferChange = viewModel::onIncomingOfferChange,
            onPaste = viewModel::pasteIncomingOffer,
            onAccept = {
                onAnswerOffer(state.incomingOfferInput) { result ->
                    when (result) {
                        SignalResult.Ringing, SignalResult.Ignored -> viewModel.closeIncomingDialog()
                        SignalResult.AnswerApplied -> viewModel.closeIncomingDialog()
                        SignalResult.Own -> viewModel.setIncomingError(context.getString(R.string.own_invite))
                        SignalResult.Busy -> viewModel.setIncomingError(context.getString(R.string.finish_current_call))
                        SignalResult.Unexpected -> viewModel.setIncomingError(context.getString(R.string.answer_not_invite))
                        is SignalResult.Invalid -> viewModel.setIncomingError(result.message)
                    }
                }
            },
            onDismiss = viewModel::closeIncomingDialog
        )
    }

    if (showQr) {
        QrDialog(
            code = state.identity?.value.orEmpty(),
            onScan = {
                showQr = false
                scanQr()
            },
            onDismiss = { showQr = false }
        )
    }

    state.foundCode?.let { code ->
        FoundCodeDialog(
            code = code,
            contact = state.contacts.firstOrNull { it.code.equals(code, ignoreCase = true) },
            own = code == state.identity?.value,
            onCall = { contact ->
                viewModel.dismissFoundCode()
                onCall(contact)
            },
            onSave = viewModel::saveFoundCode,
            onDismiss = viewModel::dismissFoundCode
        )
    }

    if (showInvite) {
        InviteDialog(
            onShareLink = {
                showInvite = false
                shareAppLink(context)
            },
            onDismiss = { showInvite = false }
        )
    }

    if (showVendorSetup) {
        Vendor.current()?.let { vendor -> VendorSetupDialog(vendor, onDismiss = { showVendorSetup = false }) }
    }

    if (showConnectionCheck) {
        ConnectionCheckDialog(relayStatus, pathCheck, onDismiss = { showConnectionCheck = false })
    }

    if (showSettings) {
        SettingsDialog(
            relayStatus = relayStatus,
            onManualInvite = {
                showSettings = false
                viewModel.openIncomingDialog()
            },
            onHelp = {
                showSettings = false
                showHelp = true
            },
            onDismiss = { showSettings = false }
        )
    }

    if (!onboardingShown || showHelp) {
        OnboardingDialog(
            firstRun = !onboardingShown,
            onDone = {
                showHelp = false
                if (!onboardingShown) {
                    appSettings.setOnboardingShown()
                    onOnboardingDone()
                }
            }
        )
    }

    contactToDelete?.let { contact ->
        AlertDialog(
            onDismissRequest = { contactToDelete = null },
            title = { Text(stringResource(R.string.delete_contact_title)) },
            text = { Text(stringResource(R.string.delete_contact_text, contact.name)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.removeContact(contact.code)
                    contactToDelete = null
                }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { contactToDelete = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }

    contactToRename?.let { contact ->
        var name by remember(contact.code) { mutableStateOf(contact.name) }
        AlertDialog(
            onDismissRequest = { contactToRename = null },
            title = { Text(stringResource(R.string.rename)) },
            text = {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text(stringResource(R.string.name)) }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.renameContact(contact.code, name)
                        contactToRename = null
                    },
                    enabled = name.isNotBlank()
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { contactToRename = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}
