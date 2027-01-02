package com.dpsmpx.dpcall.ui.home

import androidx.compose.material3.IconToggleButton
import androidx.compose.material.icons.filled.Groups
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

internal val OnlineGreen: Color
    @Composable get() = if (isSystemInDarkTheme()) Color(0xFF8DE1D1) else Color(0xFF00685F)

/** Насколько приложение готово принять звонок. Порядок — от самого серьёзного препятствия. */
internal enum class Readiness { OFFLINE, NO_PATH, NO_NOTIFICATIONS, BACKGROUND_OFF, BATTERY_RESTRICTED, VENDOR_SETUP, READY }

/**
 * Соединения с релеями мало: звонок не дойдёт, если Android усыпит приложение, и останется
 * незамеченным без уведомлений, а без прямого пути и TURN не соединится. Плашка зелёная,
 * только когда выполнено всё.
 */
internal fun readinessOf(
    context: Context,
    online: Boolean,
    background: Boolean,
    path: PathCheck?,
    vendorSetupDone: Boolean
): Readiness = when {
    !online -> Readiness.OFFLINE
    path?.blocked == true -> Readiness.NO_PATH
    !CallNotifications.canPostNotifications(context) -> Readiness.NO_NOTIFICATIONS
    !background -> Readiness.BACKGROUND_OFF
    !isBatteryUnrestricted(context) -> Readiness.BATTERY_RESTRICTED
    // Оболочки Xiaomi, Huawei и др. закрывают приложение и без экономии батареи.
    !vendorSetupDone && Vendor.current() != null -> Readiness.VENDOR_SETUP
    else -> Readiness.READY
}

@Composable
internal fun ReadinessBanner(
    readiness: Readiness,
    path: PathCheck?,
    tor: TorState?,
    restriction: Restriction,
    roomsOpen: Boolean = false,
    toggleRooms: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val warning = if (isSystemInDarkTheme()) Color(0xFFFFC04D) else Color(0xFF8A5A00)
    val color = when (readiness) {
        Readiness.READY -> OnlineGreen
        // Tor ещё строит цепочку — это ожидание, а не поломка.
        Readiness.OFFLINE -> if (tor == TorState.STARTING) warning else MaterialTheme.colorScheme.error
        else -> warning
    }
    val text = when (readiness) {
        Readiness.READY -> stringResource(if (tor != null) R.string.online_banner_tor else R.string.online_banner)
        Readiness.OFFLINE -> when {
            tor == TorState.STARTING -> stringResource(R.string.tor_starting)
            tor == TorState.FAILED -> stringResource(R.string.tor_failed)
            restriction == Restriction.MOBILE_WHITELIST -> stringResource(R.string.restricted_mobile)
            restriction == Restriction.RELAYS_BLOCKED -> stringResource(R.string.restricted_relays)
            else -> stringResource(R.string.listen_offline)
        }
        Readiness.NO_PATH -> stringResource(R.string.ready_no_path)
        Readiness.NO_NOTIFICATIONS -> stringResource(R.string.ready_no_notifications)
        Readiness.BACKGROUND_OFF -> stringResource(R.string.ready_background_off)
        Readiness.BATTERY_RESTRICTED -> stringResource(R.string.ready_battery_restricted)
        Readiness.VENDOR_SETUP -> stringResource(R.string.ready_vendor_setup, Vendor.current()?.title.orEmpty())
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Surface(onClick = onClick, shape = MaterialTheme.shapes.large, modifier = Modifier.weight(1f),
            color = color.copy(alpha = 0.10f)) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(color, CircleShape))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f, fill = false)) {
                    Text(text, style = MaterialTheme.typography.labelLarge, color = color)
                    // Готов, но без TURN: в сетях, где прямой путь закрыт, звонок может не соединиться.
                    if (readiness == Readiness.READY && path != null && !path.turn) {
                        Text(
                            stringResource(R.string.ready_no_turn),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (readiness != Readiness.READY && readiness != Readiness.OFFLINE) {
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.fix), Modifier.size(18.dp), tint = color)
                }
            }
        }
        if (toggleRooms != null) IconToggleButton(checked = roomsOpen, onCheckedChange = { toggleRooms() }) {
            Icon(Icons.Default.Groups, stringResource(R.string.carrier_title))
        }
    }
}

@Composable
internal fun UpdateBanner(version: String, onDownload: () -> Unit, onDismiss: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(R.string.update_available, version),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onDownload) { Text(stringResource(R.string.update_download)) }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Default.Close, stringResource(R.string.update_later), Modifier.size(18.dp))
            }
        }
    }
}

internal fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        // Браузера нет — адрес остаётся в описании выпуска и в руководстве.
    }
}

internal fun openNotificationSettings(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (e: Exception) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (ignored: Exception) {
        }
    }
}

internal fun isBatteryUnrestricted(context: Context): Boolean =
    (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
        .isIgnoringBatteryOptimizations(context.packageName)

@SuppressLint("BatteryLife") // для звонилки без push это единственный способ не пропускать вызовы
internal fun requestBatteryExemption(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
        )
    } catch (e: Exception) {
        try {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (ignored: Exception) {
        }
    }
}
