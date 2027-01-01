// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.call

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.telephony.ManagedCallUiBridge
import com.dpsmpx.dpcall.webrtc.*

@Composable
internal fun VoicePreviewPanel(sound: CallSound, generation: Int, onModel: (Boolean) -> Unit) {
    val call by CallManager.uiState.collectAsStateWithLifecycle()
    val managed by ManagedCallUiBridge.state.collectAsStateWithLifecycle()
    if (call.state != CallState.IDLE || managed.owner != null || generation != CallManager.generation) return

    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val model = remember(context) { RnnoiseWeights(context.noBackupFilesDir) }
    val session = remember(generation) { VoicePreviewSession(scope, AndroidPreviewAudio(context), model) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mic = Manifest.permission.RECORD_AUDIO
    fun granted() = ContextCompat.checkSelfPermission(context, mic) == PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(granted()) }
    var denied by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = it
        denied = !it
    }
    DisposableEffect(session, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) session.clear()
            if (event == Lifecycle.Event.ON_RESUME) allowed = granted()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            session.clear()
        }
    }
    DisposableEffect(sound) {
        onDispose { if (session.active != PreviewAction.RECORD) session.stop() }
    }

    var installed by remember(generation) { mutableStateOf(false) }
    VoicePreviewControls(sound, session, allowed, denied, installed) {
        if (lifecycle.currentState == Lifecycle.State.RESUMED && generation == CallManager.generation &&
            CallManager.uiState.value.state == CallState.IDLE && !ManagedCallUiBridge.occupiesCallSession()) {
            if (granted()) session.start(PreviewAction.RECORD, sound) else permission.launch(mic)
        }
    }
    RnnoiseControls(model, session.active == null, generation) { installed = it; onModel(it) }
}

@Composable
internal fun VoicePreviewControls(
    sound: CallSound, session: VoicePreviewSession, allowed: Boolean, denied: Boolean,
    rnnoiseReady: Boolean = false, record: () -> Unit
) {
    Text(stringResource(R.string.preview_title), Modifier.padding(top = 12.dp),
        style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.preview_help), style = MaterialTheme.typography.bodySmall)
    val action = session.active
    if (action != null) {
        Text(stringResource(when {
            action == PreviewAction.RECORD -> R.string.preview_recording
            session.processing -> R.string.rn_processing
            else -> R.string.preview_playing
        }), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        OutlinedButton(onClick = session::stop, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.preview_stop))
        }
        return
    }
    if (!allowed && denied) Text(stringResource(R.string.error_mic_permission))
    if (session.filterFailed) Text(stringResource(R.string.rn_filter_failed), color = MaterialTheme.colorScheme.error)
    if (session.failed) Text(stringResource(R.string.preview_failed), color = MaterialTheme.colorScheme.error)
    if (session.ready) {
        val mic = PreviewAction.MICROPHONE.hasEffect(sound)
        val incoming = PreviewAction.INCOMING.hasEffect(sound)
        for ((target, label) in listOf(
            PreviewAction.ORIGINAL to R.string.preview_original,
            PreviewAction.MICROPHONE to R.string.preview_microphone,
            PreviewAction.INCOMING to R.string.preview_incoming
        )) {
            val needsModel = (target == PreviewAction.MICROPHONE && sound.microphone.neural) ||
                (target == PreviewAction.INCOMING && sound.incoming.neural)
            if (target == PreviewAction.ORIGINAL || (target.hasEffect(sound) && (!needsModel || rnnoiseReady))) {
                FilledTonalButton(onClick = { session.start(target, sound) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(label))
                }
            }
        }
        if (rnnoiseReady) {
            FilledTonalButton(onClick = { session.start(PreviewAction.RNNOISE, sound) },
                modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.rn_listen)) }
            session.previewMillis?.let {
                Text(stringResource(R.string.rn_time, it), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (!mic && !incoming && !rnnoiseReady) Text(stringResource(R.string.preview_no_effect))
        TextButton(onClick = session::clear) { Text(stringResource(R.string.preview_clear)) }
    }
    OutlinedButton(onClick = record, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(when {
            !allowed -> R.string.preview_permission
            session.ready -> R.string.preview_again
            else -> R.string.preview_record
        }))
    }
}
