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
import androidx.compose.foundation.lazy.rememberLazyListState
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
import com.dpsmpx.dpcall.archive.ContactCardSnapshot
import com.dpsmpx.dpcall.archive.DirectoryFavorites
import com.dpsmpx.dpcall.archive.HomeTab
import com.dpsmpx.dpcall.archive.HomeBlock
import com.dpsmpx.dpcall.archive.RecentHistoryFilter
import com.dpsmpx.dpcall.archive.MissedHistoryAttention
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import com.dpsmpx.dpcall.archive.RecentHistorySelection
import com.dpsmpx.dpcall.archive.PeerHistoryOutcome
import com.dpsmpx.dpcall.data.toPeerHistory
import java.util.Locale
import androidx.compose.runtime.saveable.rememberSaveable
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
    viewModel: HomeViewModel = viewModel(),
    onRoutedCall: (Contact) -> Unit = onCall,
    canStartPeer:()->Boolean={true}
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
    val contactsScroll = rememberLazyListState()
    val recentScroll = rememberLazyListState()
    var directoryQuery by remember { mutableStateOf("") }
    var directoryFilter by rememberSaveable { mutableStateOf(ContactDirectorySearch.Filter.ALL) }
    var favoritesOnly by rememberSaveable{mutableStateOf(false)}
    val phoneRepository = remember(context) { PhoneContactsRepository(context) }
    val phoneDirectory by phoneRepository.directory.collectAsStateWithLifecycle(initialValue = null)
    val phoneRows = phoneDirectory?.getOrNull().orEmpty()
    val peerEntries=remember(state.contacts){state.contacts.map{DirectoryPeer(PhonePeerLink(it.code,it.createdAt),it.name,it.favorite)}}
    val peerByIdentity=remember(state.contacts){state.contacts.associateBy{PhonePeerLink(it.code,it.createdAt)}}
    val projection=remember(peerEntries,phoneRows,directoryQuery,directoryFilter,favoritesOnly){
        if(directoryFilter==ContactDirectorySearch.Filter.ALL)
            DirectoryFavorites.project(PhonePeerAssociation.project(peerEntries,phoneRows,directoryQuery),favoritesOnly)
        else null
    }
    val shownPeers = remember(state.contacts,directoryQuery,directoryFilter,projection,favoritesOnly,peerEntries) {
        when(directoryFilter){
            ContactDirectorySearch.Filter.PHONE->emptyList()
            ContactDirectorySearch.Filter.ALL->projection?.peers.orEmpty().mapNotNull{peerByIdentity[it.identity]}
            ContactDirectorySearch.Filter.P2P->DirectoryFavorites.peers(peerEntries.filter{
                ContactDirectorySearch.matchesPeer(it.name,it.identity.code,directoryQuery)
            },favoritesOnly).mapNotNull{peerByIdentity[it.identity]}
        }
    }
    val shownPhones = remember(phoneRows,directoryQuery,directoryFilter,projection,favoritesOnly) {
        when(directoryFilter){
            ContactDirectorySearch.Filter.P2P->emptyList()
            ContactDirectorySearch.Filter.ALL->projection?.phones.orEmpty()
            ContactDirectorySearch.Filter.PHONE->DirectoryFavorites.groups(ContactDirectorySearch.phoneGroups(phoneRows,directoryQuery),favoritesOnly)
        }
    }
    val combined=projection?.combined.orEmpty()
    val linkScope=rememberCoroutineScope()
    var routeContact by remember { mutableStateOf<Contact?>(null) }
    var contactDetails by remember{mutableStateOf<ContactCardSnapshot?>(null)}
    fun detailsUnavailable(){Toast.makeText(context,R.string.home_contact_details_unavailable,Toast.LENGTH_SHORT).show()}
    fun openPeerDetails(contact:Contact){
        val peer=DirectoryPeer(PhonePeerLink(contact.code,contact.createdAt),contact.name,contact.favorite)
        contactDetails=if(phoneDirectory?.isSuccess==true)ContactCardSnapshot.forPeer(peer,peerEntries,phoneRows)else null
        if(contactDetails==null)detailsUnavailable()
    }
    fun openPhoneDetails(group:PhoneContactImport.Group){
        contactDetails=if(phoneDirectory?.isSuccess==true)ContactCardSnapshot.forGroup(group.key,phoneRows)
            ?.takeIf{card->group.rows.all{it in card.rows}}else null
        if(contactDetails==null)detailsUnavailable()
    }
    var directSimRow by remember { mutableStateOf<PhoneContactCandidate?>(null) }
    var linkRow by remember{mutableStateOf<PhoneContactCandidate?>(null)}
    var linkBusy by remember{mutableStateOf(false)}
    var linkError by remember{mutableStateOf(false)}
    fun dialPhone(row:PhoneContactCandidate){
        if(com.dpsmpx.dpcall.telephony.ContactSimAuthorization.free()&&directSimRow==null)directSimRow=row
        else Toast.makeText(context,R.string.sim_dial_error,Toast.LENGTH_SHORT).show()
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
    var historyQuery by remember{mutableStateOf("")}
    var historyDirection by rememberSaveable{mutableStateOf(RecentHistoryFilter.Direction.ALL)}
    var historyOutcome by rememberSaveable{mutableStateOf<PeerHistoryOutcome?>(null)}
    val historyFilter=remember(historyQuery,historyDirection,historyOutcome){
        RecentHistoryFilter(historyQuery,historyDirection,historyOutcome)
    }
    val historyNames=remember(state.contacts){
        state.contacts.groupBy{it.code.lowercase(Locale.ROOT)}.mapValues{it.value.first().name}
    }
    val historyIndices=remember(callLog,historyFilter,historyNames){
        historyFilter.indices(callLog.map{it.toPeerHistory()}){row->historyNames[row.code.lowercase(Locale.ROOT)]}
    }
    var clearLogSnapshot by remember{mutableStateOf<RecentHistorySelection<CallLogEntry>?>(null)}
    val scanQr = rememberQrScanner { scanned -> viewModel.onCodeFound(scanned, fillAddDialog = viewModel.uiState.value.showAddDialog) }
    var showHelp by remember { mutableStateOf(false) }
    val appSettings = remember { AppSettings.get(context) }
    val layout by appSettings.homeLayout.collectAsStateWithLifecycle()
    val onboardingShown by appSettings.onboardingShown.collectAsStateWithLifecycle()
    val relayStatus by RelaySignaling.status.collectAsStateWithLifecycle()
    val background by appSettings.backgroundListening.collectAsStateWithLifecycle()
    val missedCounter by appSettings.missedCounter.collectAsStateWithLifecycle()
    val unseenMissed=missedCounter.count
    val storedUpdate by appSettings.availableUpdate.collectAsStateWithLifecycle()
    val update = remember(storedUpdate) { UpdateChecker.pendingUpdate(context, storedUpdate) }
    // Разрешения и ограничения меняются в системных настройках — перечитываем при возврате.
    var resumes by remember { mutableIntStateOf(0) }
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle){mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
    LifecycleResumeEffect(Unit) {
        resumes++
        resumed=true
        onPauseOrDispose { resumed=false }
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
    // Opening a tab or applying a filter never acknowledges missed calls.
    val ready=!state.isLoading&&state.error==null&&callLogState is CallLogState.Ready
    val hasUpdate=update!=null
    LaunchedEffect(state.missedRequest,tab,ready,resumed,layout,hasUpdate){
        val request=state.missedRequest?:return@LaunchedEffect
        if(!MissedHistoryAttention.canNavigate(tab,ready,resumed))return@LaunchedEffect
        historyQuery=""
        historyDirection=RecentHistoryFilter.Direction.ALL
        historyOutcome=PeerHistoryOutcome.MISSED
        val anchor=MissedHistoryAttention.recentFiltersIndex(layout,hasUpdate)
        snapshotFlow{recentScroll.layoutInfo.totalItemsCount}.first{it>anchor}
        recentScroll.scrollToItem(anchor)
        // Consume only once the intended keyed item is actually in the viewport.
        snapshotFlow{recentScroll.layoutInfo.visibleItemsInfo.any{it.key==MissedHistoryAttention.FILTERS_KEY}}.first{it}
        viewModel.completeMissedRequest(request)
    }
    val renderedMissed=missedCounter
    val acknowledgeMissed:()->Unit={
        val live=viewModel.uiState.value
        if(MissedHistoryAttention.canAcknowledge(live.tab,!live.isLoading&&live.error==null&&
                viewModel.callLogState.value is CallLogState.Ready,
                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),renderedMissed.count)){
            val ok=appSettings.acknowledgeUnseenMissed(renderedMissed){
                CallNotifications.clearMissedCalls(context)
            }
            if(!ok)Toast.makeText(context,R.string.home_missed_changed,Toast.LENGTH_SHORT).show()
        }
    }

    val contactCount=remember(state.contacts,phoneRows){state.contacts.size+PhoneContactImport.groups(phoneRows).size}
    val openDial:()->Unit={
        context.startActivity(Intent(Intent.ACTION_DIAL).setClass(context,com.dpsmpx.dpcall.telephony.DialEntryActivity::class.java))
    }
    val navigation: @Composable ()->Unit = {
        HomeNavigation(layout=layout,tab=tab,contactCount=contactCount,unseenMissed=unseenMissed,
            onSelect=viewModel::selectTab,onDial=openDial)
    }
    Scaffold(
        topBar = {
            Column {
                HomeTopBar(onArchive={context.startActivity(Intent(context,com.dpsmpx.dpcall.archive.ui.ArchiveActivity::class.java))},
                    onInvite={showInvite=true},onSettings={showSettings=true})
                if(!layout.bottomNavigation)navigation()
            }
        },
        bottomBar = {
            if(layout.bottomNavigation)navigation()
        },
        floatingActionButton = {
            if (layout.showAddContact && !state.isLoading && state.error == null) {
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
                    state = if(tab==HomeTab.RECENT.id)recentScroll else contactsScroll,
                    contentPadding = PaddingValues(start = if(layout.compact) 8.dp else 16.dp,
                        end = if(layout.compact) 8.dp else 16.dp, top = 8.dp, bottom = if(layout.showAddContact)96.dp else 16.dp),
                    verticalArrangement = Arrangement.spacedBy(if(layout.compact) 4.dp else 8.dp)
                ) {
                    item(key="reverse-fallback") { ReverseFallbackOffer { routeContact=it } }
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
                                val known = viewModel.uiState.value.contacts.singleOrNull { it.code.equals(code,ignoreCase=true) }
                                if (known != null) routeContact = known
                                else onCall(Contact(name = code.take(5),code = code))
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
                    for(block in layout.visibleBlocks())when(block){
                        HomeBlock.PHONE_TOOLS->homePhoneActions(context)
                        HomeBlock.OWN_CODE->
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
                        HomeBlock.DIRECTORY->{
                            if (tab == 1) {
                                homeHistoryItems(context,state.contacts,callLogState,callLog,callLogKeys,onCall,onKnownCall={routeContact=it},
                                    onAdd={viewModel.openAddDialog(it)},filter=historyFilter,visibleIndices=historyIndices,
                                    onQuery={historyQuery=it.take(256)},onDirection={historyDirection=it},onOutcome={historyOutcome=it},
                                    onReset={historyQuery="";historyDirection=RecentHistoryFilter.Direction.ALL;historyOutcome=null},
                                    unseenMissed=unseenMissed,onAcknowledgeMissed=acknowledgeMissed,
                                    onClear={clearLogSnapshot=it})
                            } else {
                                homeDirectoryItems(context,directoryQuery,directoryFilter,phoneDirectory,combined,peerByIdentity,
                                    shownPeers,shownPhones,liveCall.state==CallState.IDLE,onQuery={directoryQuery=it},
                                    onFilter={directoryFilter=it},onCall=onCall,onCombinedCall={routeContact=it},
                                    onRename={contactToRename=it},onDelete={contactToDelete=it},
                                    onDialPhone=::dialPhone,onEditLink=::editLink,onHistory=::contactHistory,
                                    onPeerDetails=::openPeerDetails,onPhoneDetails=::openPhoneDetails,
                                    favoritesOnly=favoritesOnly,onFavoritesOnly={favoritesOnly=it},
                                    onAdd={viewModel.openAddDialog()},onInvite={showInvite=true})
                            }
                        }
                    }
                }
            }
        }
    }


    directSimRow?.let { row ->
        com.dpsmpx.dpcall.telephony.ContactSimDialog(row,onDismiss={directSimRow=null})
    }
    val reverseOffer by com.dpsmpx.dpcall.telephony.SimFallbackBridge.offer.collectAsStateWithLifecycle()
    AutomaticReverseCountdown(reverseOffer,canStartPeer=canStartPeer,allow=onboardingShown&&!showHelp&&!showSettings&&!showQr&&!showInvite&&
        !showVendorSetup&&!showConnectionCheck&&!showCarrier&&!roomActive&&!state.showAddDialog&&!state.showIncomingDialog&&
        routeContact==null&&directSimRow==null&&linkRow==null&&contactToDelete==null&&contactToRename==null&&clearLogSnapshot==null&&contactDetails==null)
    contactDetails?.let{card->
        val current=remember(card,peerEntries,phoneDirectory){
            phoneDirectory?.isSuccess==true&&card.matches(peerEntries,phoneRows)
        }
        fun act(action:()->Unit){
            val livePeers=viewModel.uiState.value.contacts.map{DirectoryPeer(PhonePeerLink(it.code,it.createdAt),it.name,it.favorite)}
            if(!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)||phoneDirectory?.isSuccess!=true||
                !card.matches(livePeers,phoneRows)){
                contactDetails=null;detailsUnavailable();return
            }
            contactDetails=null
            action()
        }
        ContactDetailsDialog(card,current,liveCall.state==CallState.IDLE,
            onPeerCall={act{
                val peer=card.peer
                val contact=viewModel.uiState.value.contacts.singleOrNull{
                    peer!=null&&peer.identity==PhonePeerLink(it.code,it.createdAt)&&peer.name==it.name
                }
                if(contact!=null)routeContact=contact else detailsUnavailable()
            }},onDial={row->act{dialPhone(row)}},
            onHistory={act{contactHistory(card.peer?.identity?.code,card.rows.map{it.number})}},
            onNumberHistory={row->act{contactHistory(null,listOf(row.number))}},
            onLink={row->act{editLink(row)}},
            onPeerFavorite={act{
                card.peer?.let{peer->viewModel.updatePeerFavorite(peer,!peer.favorite,::detailsUnavailable)}
            }},onFavorite={row->act{
                linkScope.launch{
                    try{phoneRepository.updateShortcut(row,!row.favorite,row.speedSlot)}
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){detailsUnavailable()}
                }
            }},onDismiss={contactDetails=null})
    }
    routeContact?.let { contact ->
        ContactRouteDialog(contact, phoneRows, phoneRepository, latestContacts = { viewModel.uiState.value.contacts },
            onP2p = onRoutedCall, onDismiss = { routeContact = null },canStartPeer=canStartPeer)
    }
    clearLogSnapshot?.let{expected->
        AlertDialog(onDismissRequest={clearLogSnapshot=null},title={Text(stringResource(R.string.home_history_remove_title))},
            text={Text(stringResource(R.string.home_history_remove_confirm,expected.indices.size,expected.expected.size))},
            confirmButton={TextButton(onClick={
                clearLogSnapshot=null
                viewModel.removeCallLog(expected){Toast.makeText(context,R.string.peer_history_recent_changed,Toast.LENGTH_SHORT).show()}
            }){Text(stringResource(R.string.home_history_remove_title))}},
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
                val known = viewModel.uiState.value.contacts.singleOrNull { it.code.equals(contact.code,ignoreCase=true) }
                if (known != null) routeContact = known else onCall(contact)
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
