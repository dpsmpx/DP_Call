// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.home

import com.dpsmpx.dpcall.ui.components.SectionLink
import com.dpsmpx.dpcall.ui.components.DpDialog
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.call.CallNotifications
import com.dpsmpx.dpcall.call.fullScreenAllowed
import com.dpsmpx.dpcall.call.highPriorityCalls
import com.dpsmpx.dpcall.telephony.ExperimentalDialer
import com.dpsmpx.dpcall.telephony.ManagedCallNotifications

@Composable
internal fun IncomingSettings() {
    var open by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val title = stringResource(R.string.phone_incoming_settings)
    SectionLink(title, Icons.Default.Fullscreen) { open = true }
    if (!open) return
    var revision by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (ExperimentalDialer.enabled) ManagedCallNotifications.ensureChannels(context)
        revision++
    }
    fun launch(intent: Intent) {
        runCatching { context.startActivity(intent) }.onFailure {
            Toast.makeText(context, R.string.phone_alert_failed, Toast.LENGTH_SHORT).show()
        }
    }
    @Composable fun Access(label: Int, granted: Boolean, intent: Intent) {
        TextButton(onClick = { launch(intent) }) {
            Icon(if (granted) Icons.Default.CheckCircle else Icons.Default.Settings,
                if (granted) stringResource(R.string.phone_allowed) else stringResource(R.string.phone_setup))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(label))
        }
    }
    DpDialog(
        bodyScrolls = true, onDismissRequest = { open = false }, title = { Text(title) }, text = {
        key(revision) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.phone_over_apps_hint))
                Access(R.string.phone_over_apps, Settings.canDrawOverlays(context),
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package",context.packageName,null)))
                HorizontalDivider(Modifier.padding(vertical = 10.dp))
                Text(stringResource(R.string.phone_fullscreen_hint))
                ExperimentalDialer.fullscreenSettings(context)?.let {
                    Access(R.string.phone_fullscreen, context.fullScreenAllowed(), it)
                }
                @Composable fun Channel(label: Int, channel: String) {
                    Access(label, context.highPriorityCalls(channel),
                        if (CallNotifications.canPostNotifications(context)) ExperimentalDialer.channelSettings(context, channel)
                        else ExperimentalDialer.notificationSettings(context))
                }
                Channel(R.string.phone_internet_alerts, CallNotifications.CHANNEL_INCOMING)
                if (ExperimentalDialer.enabled) Channel(R.string.phone_sim_alerts, ManagedCallNotifications.INCOMING)
            }
        }
    }, confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.close)) } })
}
