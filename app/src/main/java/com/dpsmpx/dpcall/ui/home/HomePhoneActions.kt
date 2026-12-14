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

import androidx.compose.foundation.lazy.LazyListScope

internal fun LazyListScope.homePhoneActions(context: Context, showTools: Boolean = true) {
    item(key = "sim-dial") {
        FilledTonalButton(onClick={context.startActivity(Intent(Intent.ACTION_DIAL).setClass(context,com.dpsmpx.dpcall.telephony.DialEntryActivity::class.java))},modifier=Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Call,null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.sim_dial_title))
        }
    }
    if(showTools) item(key = "sim-capabilities") {
        OutlinedButton(onClick={
            context.startActivity(Intent(context,com.dpsmpx.dpcall.telephony.ManagedCallsActivity::class.java))
        },modifier=Modifier.fillMaxWidth()){Text(stringResource(R.string.managed_calls_title))}
    }
    if(showTools) item(key = "phone-contacts") {
        OutlinedButton(onClick={
            context.startActivity(Intent(context, com.dpsmpx.dpcall.telephony.PhoneContactsActivity::class.java))
        },modifier=Modifier.fillMaxWidth()) { Text(stringResource(R.string.phone_contacts_title)) }
    }
}
