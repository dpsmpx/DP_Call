package com.dpsmpx.dpcall.ui.home

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.runtime.key
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import com.dpsmpx.dpcall.ui.components.SectionLink
import com.dpsmpx.dpcall.ui.components.DpDialog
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

@Composable
private fun SettingRow(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange)
        .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

internal enum class SettingsPage(val title: Int) {
    MENU(R.string.settings), LISTEN(R.string.ui_notifications), LAYOUT(R.string.ui_layout),
    ROUTING(R.string.ui_routing), MODELS(R.string.ui_models), NETWORK(R.string.ui_network),
    ABOUT(R.string.ui_about)
}

@Composable
internal fun SettingsMenu(open: (SettingsPage) -> Unit, sound: () -> Unit) {
    SectionLink(stringResource(R.string.ui_notifications), Icons.Default.Notifications) { open(SettingsPage.LISTEN) }
    SectionLink(stringResource(R.string.sound_title), Icons.Default.GraphicEq, sound)
    SectionLink(stringResource(R.string.ui_routing), Icons.Default.Phone) { open(SettingsPage.ROUTING) }
    SectionLink(stringResource(R.string.ui_models), Icons.Default.Memory) { open(SettingsPage.MODELS) }
    SectionLink(stringResource(R.string.ui_layout), Icons.Default.Dashboard) { open(SettingsPage.LAYOUT) }
    SectionLink(stringResource(R.string.ui_network), Icons.Default.CloudQueue) { open(SettingsPage.NETWORK) }
    SectionLink(stringResource(R.string.ui_about), Icons.Default.Info) { open(SettingsPage.ABOUT) }
}

@Composable
internal fun SettingsDialog(relayStatus: RelayStatus, onManualInvite: () -> Unit, onHelp: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = remember { AppSettings.get(context) }
    val carrierStatus by com.dpsmpx.dpcall.carrier.CarrierTransport.status.collectAsStateWithLifecycle()
    val roomActive = carrierStatus.phase != "off"
    val background by settings.backgroundListening.collectAsStateWithLifecycle()
    val contactsOnly by settings.contactsOnly.collectAsStateWithLifecycle()
    val missedNotices by settings.missedNotices.collectAsStateWithLifecycle()
    val updateCheck by settings.updateCheck.collectAsStateWithLifecycle()
    val hardBackground by settings.hardBackground.collectAsStateWithLifecycle()
    var soundGeneration by remember { mutableStateOf<Int?>(null) }
    var showAbout by remember { mutableStateOf(false) }
    var confirmHard by remember { mutableStateOf(false) }
    var showVendorSetup by remember { mutableStateOf(false) }
    val vendor = remember { Vendor.current() }
    var checking by remember { mutableStateOf(false) }
    // Перечитывается при каждом открытии диалога и после возврата из системных настроек.
    val unrestricted = isBatteryUnrestricted(context)
    val upToDate = stringResource(R.string.update_none)
    val checkFailed = stringResource(R.string.update_check_failed)

    var page by rememberSaveable { mutableStateOf(SettingsPage.MENU) }
    val back: () -> Unit = {
        if (page == SettingsPage.MENU) onDismiss() else page = SettingsPage.MENU
    }
    DpDialog(
        bodyScrolls = true,
        onDismissRequest = back,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (page != SettingsPage.MENU) IconButton(onClick = back) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.ui_back))
                }
                Text(stringResource(page.title))
            }
        },
        text = {
            key(page) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    when (page) {
                        SettingsPage.MENU -> {
                            Text(
                                if (roomActive) stringResource(R.string.carrier_title)
                                else if (relayStatus.online) stringResource(R.string.relays_connected, relayStatus.connected, relayStatus.total)
                                else stringResource(R.string.relays_offline),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (relayStatus.online) OnlineGreen else MaterialTheme.colorScheme.error
                            )
                            SettingsMenu({ page = it }, { soundGeneration = CallManager.generation })
                        }
                        SettingsPage.LISTEN -> {
                            IncomingSettings()
                            Spacer(Modifier.height(8.dp))
                            SettingRow(
                                title = stringResource(R.string.setting_background),
                                description = stringResource(R.string.setting_background_desc),
                                checked = background,
                                onChange = {
                                    settings.setBackgroundListening(it)
                                    ListenService.sync(context)
                                }
                            )
                            if (background && !unrestricted) {
                                Text(
                                    stringResource(R.string.battery_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(8.dp))
                                FilledTonalButton(onClick = { requestBatteryExemption(context) }, modifier = Modifier.fillMaxWidth()) {
                                    Text(stringResource(R.string.battery_button))
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                            if (background && vendor != null) {
                                FilledTonalButton(onClick = { showVendorSetup = true }, modifier = Modifier.fillMaxWidth()) {
                                    Text(stringResource(R.string.vendor_button, vendor.title))
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                            if (background) {
                                SettingRow(
                                    title = stringResource(R.string.setting_hard_background),
                                    description = stringResource(R.string.setting_hard_background_desc),
                                    checked = hardBackground,
                                    onChange = { enable ->
                                        if (enable) {
                                            confirmHard = true
                                        } else {
                                            settings.setHardBackground(false)
                                            ListenService.sync(context)
                                            RelaySignaling.restart(context)
                                        }
                                    }
                                )
                            }
                            if (!roomActive) {
                                SettingRow(
                                    title = stringResource(R.string.setting_missed_notices),
                                    description = stringResource(R.string.setting_missed_notices_desc),
                                    checked = missedNotices,
                                    onChange = {
                                        settings.setMissedNotices(it)
                                        // Подписка на отметки задаётся при подключении к релеям.
                                        RelaySignaling.restart(context)
                                    }
                                )
                            }
                        }
                        SettingsPage.ROUTING -> {
                            SettingRow(
                                title = stringResource(R.string.setting_contacts_only),
                                description = stringResource(R.string.setting_contacts_only_desc),
                                checked = contactsOnly,
                                onChange = { settings.setContactsOnly(it) }
                            )
                            ContactRouteGlobalSettings()
                            PeerBlockSettings()
                            if (com.dpsmpx.dpcall.BuildConfig.SYSTEM_DIALER && android.os.Build.VERSION.SDK_INT >= 29) {
                                OutlinedButton(onClick = {
                                    context.startActivity(Intent(context, com.dpsmpx.dpcall.telephony.LocalScreeningActivity::class.java))
                                }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.screening_title)) }
                            }
                        }
                        SettingsPage.MODELS -> {
                            SectionLink(stringResource(R.string.ui_speech), Icons.Default.Mic) {
                                context.startActivity(Intent(context, com.dpsmpx.dpcall.archive.ui.AsrModelsActivity::class.java))
                            }
                            SectionLink(stringResource(R.string.ui_denoise), Icons.Default.GraphicEq) {
                                soundGeneration = CallManager.generation
                            }
                            SectionLink(stringResource(R.string.ui_summary), Icons.AutoMirrored.Filled.Article) {
                                context.startActivity(Intent(context, com.dpsmpx.dpcall.archive.ui.LocalLlmModelsActivity::class.java))
                            }
                        }
                        SettingsPage.LAYOUT -> HomeLayoutSettings(settings)
                        SettingsPage.NETWORK -> AdvancedSettings(onManualInvite = onManualInvite)
                        SettingsPage.ABOUT -> {
                            SectionLink(stringResource(R.string.about_title), Icons.Default.Info) { showAbout = true }
                            if (!roomActive) {
                                SettingRow(
                                    title = stringResource(R.string.setting_update_check),
                                    description = stringResource(
                                        R.string.setting_update_check_desc, UpdateChecker.installedVersion(context)
                                    ),
                                    checked = updateCheck,
                                    onChange = { settings.setUpdateCheck(it) }
                                )
                                TextButton(
                                    enabled = !checking,
                                    onClick = {
                                        checking = true
                                        scope.launch {
                                            val result = UpdateChecker.check(context)
                                            checking = false
                                            when (result) {
                                                // О найденной версии скажет плашка на главном экране.
                                                UpdateChecker.Result.UPDATE_AVAILABLE -> onDismiss()
                                                UpdateChecker.Result.UP_TO_DATE -> Toast.makeText(context, upToDate, Toast.LENGTH_SHORT).show()
                                                UpdateChecker.Result.FAILED -> Toast.makeText(context, checkFailed, Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(stringResource(if (checking) R.string.update_checking else R.string.update_check_now)) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) } },
        dismissButton = { if (page == SettingsPage.MENU) TextButton(onClick = onHelp) { Text(stringResource(R.string.how_to_use)) } }
    )

    soundGeneration?.let { generation ->
        com.dpsmpx.dpcall.ui.call.CallSoundEditor(settings.sound.current,
            previewGeneration = generation, onDismiss = { soundGeneration = null },
            onApply = { next, _ ->
                CallManager.changeSound(next, generation, inCall = false).also { if (it) soundGeneration = null }
            })
    }
    if(showAbout)AboutDialog(onDismiss={showAbout=false})

    if (confirmHard) {
        DpDialog(
            onDismissRequest = { confirmHard = false },
            title = { Text(stringResource(R.string.setting_hard_background)) },
            text = { Text(stringResource(R.string.hard_background_warning)) },
            confirmButton = {
                Button(onClick = {
                    confirmHard = false
                    settings.setHardBackground(true)
                    ListenService.sync(context)
                    // Частота проверки соединения задаётся при подключении к релеям.
                    RelaySignaling.restart(context)
                }) { Text(stringResource(R.string.hard_background_enable)) }
            },
            dismissButton = { TextButton(onClick = { confirmHard = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }

    if (showVendorSetup && vendor != null) {
        VendorSetupDialog(vendor, onDismiss = { showVendorSetup = false })
    }
}
