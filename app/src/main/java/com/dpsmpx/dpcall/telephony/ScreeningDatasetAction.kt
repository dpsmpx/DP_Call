// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import com.dpsmpx.dpcall.ui.components.DpDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.ScreeningDataset
import com.dpsmpx.dpcall.archive.ScreeningDataset.State
import com.dpsmpx.dpcall.archive.ScreeningDataset.Snapshot
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream

@Composable
internal fun ScreeningDatasetAction(enabled: Boolean) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(enabled=enabled,onClick={open=true},modifier=Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.dataset_title))
    }
    if(open) DatasetDialog { open=false }
}

@Composable
private fun DatasetDialog(onDismiss:()->Unit) {
    val context=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val store=remember(context){ScreeningDatasetStore(context)}
    val scope=rememberCoroutineScope()
    var state by remember { mutableStateOf<State?>(null) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Pair<State,Snapshot>?>(null) }
    var rights by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(state)
    LaunchedEffect(store) {
        try { state=withContext(Dispatchers.IO){store.read()}; error=state==null }
        finally { busy=false }
    }
    fun change(action:()->State) {
        if(busy || !RouteForeground.isAllowed(context,lifecycle)) return
        busy=true; error=false
        scope.launch {
            try { state=withContext(Dispatchers.IO){action()}; preview=null; rights=false }
            catch(e:CancellationException){throw e}
            catch(_:Exception){error=true;state=withContext(Dispatchers.IO){store.read()}}
            finally {busy=false}
        }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        val expected=latest
        if(uri!=null && expected!=null && !busy) {
            busy=true;error=false;rights=false
            scope.launch {
                try {
                    val candidate=withContext(Dispatchers.IO){
                        val bytes=context.contentResolver.openInputStream(uri)?.use { stream ->
                            val out=ByteArrayOutputStream()
                            val buffer=ByteArray(4096)
                            while(true){
                                ensureActive()
                                val count=stream.read(buffer)
                                if(count<0)break
                                require(count>0 && out.size()+count<=ScreeningDataset.MAX_BYTES)
                                out.write(buffer,0,count)
                            }
                            out.toByteArray()
                        } ?: throw IllegalArgumentException("No file")
                        ScreeningDataset.parse(bytes)
                    }
                    preview=expected to candidate
                } catch(e:CancellationException){throw e}
                catch(_:Exception){error=true}
                finally{busy=false}
            }
        }
    }
    val current=state
    DpDialog(
        bodyScrolls = true, onDismissRequest={if(!busy)onDismiss()},title={Text(stringResource(R.string.dataset_title))},
        text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text(stringResource(R.string.dataset_notice),style=MaterialTheme.typography.bodySmall)
                current?.active?.let { DatasetMetadata(it) } ?: Text(stringResource(R.string.dataset_none))
                Row {
                    Switch(checked=current?.enabled==true,enabled=!busy&&current?.active!=null,
                        onCheckedChange={value->change{store.update{ live->require(live==current);ScreeningDataset.enable(live,value)}}})
                    Text(stringResource(R.string.dataset_enable),modifier=Modifier.padding(12.dp))
                }
                OutlinedButton(enabled=!busy&&current!=null,onClick={
                    preview=null;rights=false;error=false
                    runCatching{picker.launch(arrayOf("text/plain","application/octet-stream"))}.onFailure{error=true}
                }){Text(stringResource(R.string.dataset_import))}
                ScreeningCatalogAction(!busy && current!=null) { entry ->
                    val expected = state
                    if (expected!=null && !busy && RouteForeground.isAllowed(context,lifecycle)) {
                        busy=true; error=false; preview=null; rights=false
                        scope.launch {
                            try {
                                val candidate = ScreeningDatasetDownload.fetch(entry)
                                if (state==expected && RouteForeground.isAllowed(context,lifecycle))
                                    preview=expected to candidate
                            } catch(e:CancellationException){throw e}
                            catch(_:Exception){error=true}
                            finally{busy=false}
                        }
                    }
                }
                OutlinedButton(enabled=!busy&&current?.previous!=null,onClick={
                    change{store.update{live->require(live==current);ScreeningDataset.rollback(live)}}
                }){Text(stringResource(R.string.dataset_rollback))}
                TextButton(enabled=!busy&&(current==null||current.active!=null||current.previous!=null),
                    onClick={confirmRemove=true}){Text(stringResource(R.string.dataset_remove))}
                if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                if(error)Text(stringResource(R.string.dataset_error),color=MaterialTheme.colorScheme.error)
            }
        },confirmButton={TextButton(enabled=!busy,onClick=onDismiss){Text(stringResource(R.string.close))}})
    preview?.let{(expected,candidate)->
        DpDialog(
            bodyScrolls = true, onDismissRequest={if(!busy){preview=null;rights=false}},
            title={Text(stringResource(R.string.dataset_import))},
            text={Column(Modifier.verticalScroll(rememberScrollState())){
                DatasetMetadata(candidate)
                Text(stringResource(R.string.dataset_verify_notice))
                Row {
                    Checkbox(checked=rights,enabled=!busy,onCheckedChange={rights=it})
                    Text(stringResource(R.string.dataset_rights))
                }
            }},
            confirmButton={TextButton(enabled=!busy&&rights&&state==expected,onClick={
                change{store.update{ScreeningDataset.install(it,expected,candidate)}}
            }){Text(stringResource(R.string.done))}},
            dismissButton={TextButton(enabled=!busy,onClick={preview=null;rights=false}){Text(stringResource(R.string.cancel))}})
    }
    if(confirmRemove)DpDialog(onDismissRequest={confirmRemove=false},
        title={Text(stringResource(R.string.dataset_remove))},text={Text(stringResource(R.string.dataset_remove_confirm))},
        confirmButton={TextButton(enabled=!busy,onClick={confirmRemove=false;change{store.remove()}}){Text(stringResource(R.string.delete))}},
        dismissButton={TextButton(onClick={confirmRemove=false}){Text(stringResource(R.string.cancel))}})
}

@Composable
private fun DatasetMetadata(snapshot:Snapshot) {
    val m=snapshot.metadata
    Text(stringResource(R.string.dataset_metadata,m.source,m.url,m.license,m.version,m.coverage,m.attribution,
        m.sha256,snapshot.numbers.size),style=MaterialTheme.typography.bodySmall)
}
