// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.Icons
import com.dpsmpx.dpcall.ui.components.PageTitle
import com.dpsmpx.dpcall.ui.components.Disclosure
import com.dpsmpx.dpcall.ui.components.ActionFlow
import com.dpsmpx.dpcall.ui.components.DpDialog
import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.net.Uri
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Alignment
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.ui.theme.DPCallTheme
import com.dpsmpx.dpcall.webrtc.CallState
import kotlinx.coroutines.*

class PhoneContactsActivity:ComponentActivity(){
    private val repository by lazy{PhoneContactsRepository(this)}
    private var saved by mutableStateOf(emptyList<PhoneContactCandidate>())
    private var preview by mutableStateOf<ContactScan?>(null)
    private var importPlan by mutableStateOf<PhoneContactTransactions.ImportPlan?>(null)
    private var busy by mutableStateOf(false)
    private var failure by mutableStateOf<Int?>(null)
    private var added by mutableStateOf<Int?>(null)
    private var skipped by mutableIntStateOf(0)
    private var editing by mutableStateOf(false)
    private var editRow by mutableStateOf<PhoneContactCandidate?>(null)
    private var addingTo by mutableStateOf<PhoneContactCandidate?>(null)
    private var confirmExport by mutableStateOf<PhoneContactTransactions.ExportPlan?>(null)
    private var pendingExport by mutableStateOf<PhoneContactTransactions.ExportPlan?>(null)
    private var exported by mutableStateOf(false)
    private val exportPicker=registerForActivityResult(ActivityResultContracts.CreateDocument("text/vcard")){uri->
        val plan=pendingExport
        pendingExport=null
        if(uri!=null){
            if(plan==null||busy)failure=R.string.phone_contacts_export_changed
            else exportVCard(uri,plan)
        }
    }
    private var shortcutRow by mutableStateOf<PhoneContactCandidate?>(null)
    private var deleting by mutableStateOf<PhoneContactCandidate?>(null)
    private var groupEdit by mutableStateOf<PhoneGroupEdit?>(null)
    private var systemDraft by mutableStateOf<PhoneContactCandidate?>(null)
    private val vcardPicker=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->uri?.let(::scanVCard)}
    private val permission=registerForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        if(granted)scan() else failure=R.string.phone_contacts_permission
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        setContent{DPCallTheme{Content()}}
        busy=true
        lifecycleScope.launch{
            try{saved=withContext(Dispatchers.IO){repository.list()}}
            catch(e:CancellationException){throw e}
            catch(_:Exception){failure=R.string.phone_contacts_error}
            finally{busy=false}
        }
    }
    private fun refreshLocal(){
        if(busy)return
        busy=true;failure=null;importPlan=null
        lifecycleScope.launch{
            try{saved=withContext(Dispatchers.IO){repository.list()}}
            catch(e:CancellationException){throw e}
            catch(_:Exception){failure=R.string.phone_contacts_error}
            finally{busy=false}
        }
    }
    private fun scan(){
        if(busy)return
        if(ContextCompat.checkSelfPermission(this,Manifest.permission.READ_CONTACTS)!=PackageManager.PERMISSION_GRANTED){
            permission.launch(Manifest.permission.READ_CONTACTS);return
        }
        busy=true;failure=null;added=null;skipped=0;preview=null;importPlan=null
        lifecycleScope.launch{
            try{
                val job=currentCoroutineContext().job
                preview=withContext(Dispatchers.IO){PhoneContactSources(contentResolver).scan{job.ensureActive()}}
            }catch(e:CancellationException){throw e}
            catch(_:Exception){failure=R.string.phone_contacts_error}
            finally{busy=false}
        }
    }
    private fun prepareImport(rows:List<PhoneContactCandidate>){
        val current=preview?:return
        if(busy||rows.isEmpty()||!RouteForeground.isAllowed(this,lifecycle))return
        if(!PhoneImportSelection.create(current.contacts).containsExact(rows)){
            failure=R.string.phone_contacts_import_changed;return
        }
        if(current.requiresPermission&&ContextCompat.checkSelfPermission(this,Manifest.permission.READ_CONTACTS)!=PackageManager.PERMISSION_GRANTED){
            preview=null;failure=R.string.phone_contacts_permission;return
        }
        busy=true;failure=null
        lifecycleScope.launch{
            try{
                val selected=rows.toList()
                val plan=withContext(Dispatchers.IO){PhoneContactTransactions.preview(repository.list(),selected)}
                if(preview===current&&RouteForeground.isAllowed(this@PhoneContactsActivity,lifecycle)){
                    if(current.requiresPermission&&ContextCompat.checkSelfPermission(this@PhoneContactsActivity,Manifest.permission.READ_CONTACTS)!=PackageManager.PERMISSION_GRANTED){
                        preview=null;failure=R.string.phone_contacts_permission
                    }else importPlan=plan
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){failure=R.string.phone_contacts_error}
            finally{busy=false}
        }
    }
    private fun commit(plan:PhoneContactTransactions.ImportPlan){
        val current=preview?:return
        if(busy||importPlan!==plan||!RouteForeground.isAllowed(this,lifecycle))return
        if(current.requiresPermission&&ContextCompat.checkSelfPermission(this,Manifest.permission.READ_CONTACTS)!=PackageManager.PERMISSION_GRANTED){
            preview=null;importPlan=null;failure=R.string.phone_contacts_permission;return
        }
        busy=true;failure=null;added=null;importPlan=null
        lifecycleScope.launch{
            try{
                val result=withContext(Dispatchers.IO){repository.importConfirmed(plan) to repository.list()}
                added=result.first;saved=result.second;preview=null
            }catch(e:CancellationException){throw e}
            catch(_:Exception){failure=R.string.phone_contacts_import_changed}
            finally{busy=false}
        }
    }
    private fun scanVCard(uri:Uri){
        if(busy)return
        busy=true;failure=null;added=null;skipped=0;preview=null;importPlan=null
        lifecycleScope.launch{
            try{
                val job=currentCoroutineContext().job
                val result=withContext(Dispatchers.IO){
                    contentResolver.openInputStream(uri)?.use{VCardPhoneImport.read(it){job.ensureActive()}}
                        ?:throw java.io.IOException("No vCard stream")
                }
                skipped=result.skippedNumbers
                preview=ContactScan(result.rows,false,requiresPermission=false)
            }catch(e:CancellationException){throw e}
            catch(_:Exception){failure=R.string.phone_contacts_vcf_error}
            finally{busy=false}
        }
    }
    private fun prepareExport(selected:List<PhoneContactCandidate>){
        if(busy||pendingExport!=null||preview!=null||!RouteForeground.isAllowed(this,lifecycle))return
        failure=null;exported=false
        try{confirmExport=PhoneContactTransactions.previewExport(saved,selected)}
        catch(_:IllegalArgumentException){failure=R.string.phone_contacts_export_changed}
    }
    private fun chooseExportDestination(plan:PhoneContactTransactions.ExportPlan){
        if(busy||pendingExport!=null||confirmExport!==plan||preview!=null||!RouteForeground.isAllowed(this,lifecycle))return
        confirmExport=null
        pendingExport=plan
        try{exportPicker.launch("DP_Call_contacts.vcf")}
        catch(_:Exception){pendingExport=null;failure=R.string.phone_contacts_export_error}
    }
    private fun exportVCard(uri:Uri,plan:PhoneContactTransactions.ExportPlan){
        busy=true;failure=null;exported=false
        lifecycleScope.launch{
            try{
                // Activity results may arrive before RESUMED. Never restore a plaintext
                // export authorization from saved instance state or a previous activity.
                val allowed=lifecycle.withResumed{RouteForeground.isAllowed(this@PhoneContactsActivity,lifecycle)}
                if(!allowed){failure=R.string.phone_contacts_export_changed;return@launch}
                val job=currentCoroutineContext().job
                val written=withContext(Dispatchers.IO){
                    val selected=PhoneContactTransactions.validateExport(repository.list(),plan)
                    val bytes=VCardPhoneExport.encode(selected){job.ensureActive()}
                    try{
                        // Reject a changed directory even if the change happened while encoding.
                        PhoneContactTransactions.validateExport(repository.list(),plan)
                        val foreground=withContext(Dispatchers.Main.immediate){
                            RouteForeground.isAllowed(this@PhoneContactsActivity,lifecycle)
                        }
                        if(!foreground)return@withContext false
                        job.ensureActive()
                        contentResolver.openOutputStream(uri,"wt")?.use{out->out.write(bytes);out.flush()}
                            ?:throw java.io.IOException("No destination")
                        true
                    }finally{bytes.fill(0)}
                }
                if(written)exported=true else failure=R.string.phone_contacts_export_changed
            }catch(e:CancellationException){throw e}
            catch(_:IllegalArgumentException){failure=R.string.phone_contacts_export_changed}
            catch(_:Exception){failure=R.string.phone_contacts_export_error}
            finally{busy=false}
        }
    }
    private fun editContact(old:PhoneContactCandidate?,name:String,number:String){
        if(busy)return
        busy=true;failure=null;added=null
        val anchor=addingTo
        lifecycleScope.launch{
            try{
                saved=withContext(Dispatchers.IO){
                    if(anchor!=null)repository.appendExpected(anchor,number)
                    else repository.editExpected(old,name,number)
                    repository.list()
                }
                editing=false;editRow=null;addingTo=null
            }catch(e:CancellationException){throw e}
            catch(_:Exception){failure=R.string.phone_contacts_edit_error}
            finally{busy=false}
        }
    }
    private fun saveShortcut(row:PhoneContactCandidate,favorite:Boolean,slot:Int?){
        if(busy)return
        busy=true;failure=null;added=null
        lifecycleScope.launch{
            try{
                saved=withContext(Dispatchers.IO){repository.updateShortcut(row,favorite,slot);repository.list()}
                shortcutRow=null
            }catch(e:CancellationException){throw e}
            catch(_:Exception){failure=R.string.phone_shortcut_error}
            finally{busy=false}
        }
    }
    private fun changeGroup(session:PhoneGroupEdit,target:PhoneContactCandidate?){
        if(busy||groupEdit!==session||preview!=null||!RouteForeground.isAllowed(this,lifecycle))return
        busy=true;failure=null;added=null
        groupEdit=null
        lifecycleScope.launch{
            try{
                saved=withContext(Dispatchers.IO){
                    val plan=PhoneContactGrouping.preview(session.rows,session.source,target)
                    repository.changeGroup(plan)
                    repository.list()
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){failure=R.string.phone_contacts_group_changed}
            finally{busy=false}
        }
    }
    private fun deleteContact(row:PhoneContactCandidate){
        if(busy)return
        busy=true;failure=null;added=null
        lifecycleScope.launch{
            try{
                saved=withContext(Dispatchers.IO){repository.removeExpected(row);repository.list()}
                deleting=null
            }catch(e:CancellationException){throw e}
            catch(_:Exception){failure=R.string.phone_contacts_error}
            finally{busy=false}
        }
    }
    private fun sourceLabel(s:PhoneContactSource)=when(s){
        PhoneContactSource.DEVICE->R.string.phone_contacts_device
        PhoneContactSource.GOOGLE->R.string.phone_contacts_google
        PhoneContactSource.OTHER_ACCOUNT->R.string.phone_contacts_other
        PhoneContactSource.SIM->R.string.phone_contacts_sim
        PhoneContactSource.UNKNOWN->R.string.phone_contacts_unknown
        PhoneContactSource.VCF->R.string.phone_contacts_vcf
        PhoneContactSource.MANUAL->R.string.phone_contacts_manual
    }
    @Composable private fun Content(){
        val call by CallManager.uiState.collectAsStateWithLifecycle()
        var directSimRow by remember{mutableStateOf<PhoneContactCandidate?>(null)}
        directSimRow?.let{row->ContactSimDialog(row,onDismiss={directSimRow=null})}
        var query by remember{mutableStateOf("")}
        var filter by remember{mutableStateOf<PhoneContactSource?>(null)}
        var favoritesOnly by remember{mutableStateOf(false)}
        var assignedOnly by remember{mutableStateOf(false)}
        val current=preview
        val rows=remember(current,saved,filter,query,favoritesOnly,assignedOnly){
            (current?.contacts?:saved).filter{(current!=null||!favoritesOnly||it.favorite)&&(current!=null||!assignedOnly||it.speedSlot in 2..9)&&(filter==null||it.source==filter) &&
                ContactDirectorySearch.matchesPhone(it,query)}.sortedWith(compareBy<PhoneContactCandidate>({!it.favorite},{it.name.lowercase()},{it.number}))
        }
        val groups=remember(rows){PhoneContactImport.groups(rows)}
        // A new scan has a different identity even when its rows happen to be equal.
        var selection by remember(current?.selectionIdentity){
            mutableStateOf(current?.let{PhoneImportSelection.create(it.contacts)})
        }
        val selectedRows=remember(rows,selection){
            selection?.selectedRows(rows).orEmpty()
        }
        if(editing){
            val old=editRow
            val anchor=addingTo
            var name by remember(old,anchor){mutableStateOf(old?.name?:anchor?.name.orEmpty())}
            var number by remember(old){mutableStateOf(old?.number.orEmpty())}
            val valid=DialInput.parse(number)?.kind==DialInput.Kind.NUMBER
            DpDialog(onDismissRequest={if(!busy){editing=false;editRow=null;addingTo=null}},
                title={Text(stringResource(if(anchor!=null)R.string.phone_contacts_add_number else if(old==null)R.string.phone_contacts_new else R.string.phone_contacts_edit))},
                text={
                    Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                        OutlinedTextField(name,{name=it.take(256)},singleLine=true,
                            label={Text(stringResource(R.string.phone_contacts_name))},enabled=!busy&&anchor==null)
                        OutlinedTextField(number,{number=it.take(DialInput.MAX_LENGTH+1)},singleLine=true,
                            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone),
                            label={Text(stringResource(R.string.sim_dial_number))},enabled=!busy,
                            isError=number.isNotBlank()&&!valid)
                        if(failure==R.string.phone_contacts_edit_error)Text(stringResource(R.string.phone_contacts_edit_error),color=MaterialTheme.colorScheme.error)
                    }
                },
                confirmButton={TextButton(enabled=valid&&!busy,onClick={editContact(old,name,number)}){
                    Text(stringResource(R.string.phone_contacts_save))}},
                dismissButton={TextButton(enabled=!busy,onClick={editing=false;editRow=null;addingTo=null}){
                    Text(stringResource(R.string.archive_cancel))}})
        }
        shortcutRow?.let{row->
            var favorite by remember(row){mutableStateOf(row.favorite)}
            var slot by remember(row){mutableStateOf(row.speedSlot)}
            DpDialog(
                bodyScrolls = true, onDismissRequest={if(!busy)shortcutRow=null},
                title={Text(stringResource(R.string.phone_shortcuts))},
                text={
                    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(4.dp)){
                        Text(row.name)
                        Text(row.number)
                        Row{
                            Checkbox(checked=favorite,enabled=!busy,onCheckedChange={favorite=it})
                            Text(stringResource(R.string.phone_favorites),modifier=Modifier.padding(top=10.dp))
                        }
                        Text(stringResource(R.string.phone_speed_dial))
                        for(keys in listOf(2..5,6..9))ActionFlow {
                            for(key in keys){
                                val occupied=saved.any{it.number!=row.number&&it.speedSlot==key}
                                FilterChip(selected=slot==key,enabled=!busy&&!occupied,onClick={slot=if(slot==key)null else key},
                                    label={Text(key.toString()+(if(occupied)" ·" else ""))})
                            }
                        }
                        TextButton(enabled=!busy&&slot!=null,onClick={slot=null}){Text(stringResource(R.string.phone_speed_clear))}
                        Text(stringResource(R.string.phone_speed_hint),style=MaterialTheme.typography.bodySmall)
                        if(failure==R.string.phone_shortcut_error)Text(stringResource(R.string.phone_shortcut_error),color=MaterialTheme.colorScheme.error)
                    }
                },
                confirmButton={TextButton(enabled=!busy,onClick={saveShortcut(row,favorite,slot)}){Text(stringResource(R.string.phone_contacts_save))}},
                dismissButton={TextButton(enabled=!busy,onClick={shortcutRow=null}){Text(stringResource(R.string.archive_cancel))}})
        }
        confirmExport?.let{plan->
            DpDialog(onDismissRequest={confirmExport=null},
                title={Text(stringResource(R.string.phone_contacts_export))},
                text={Text(stringResource(
                    if(plan.selected.size==plan.expected.size)R.string.phone_contacts_export_confirm
                    else R.string.phone_contacts_export_selected_confirm,plan.selected.size))},
                confirmButton={TextButton(enabled=!busy&&pendingExport==null,onClick={chooseExportDestination(plan)}){
                    Text(stringResource(R.string.phone_contacts_export))}},
                dismissButton={TextButton(onClick={confirmExport=null}){Text(stringResource(R.string.archive_cancel))}})
        }
        groupEdit?.let{session->
            PhoneContactGroupDialog(session,busy,onDismiss={groupEdit=null},
                onConfirm={target->changeGroup(session,target)})
        }
        deleting?.let{row->
            DpDialog(onDismissRequest={if(!busy)deleting=null},
                title={Text(stringResource(R.string.phone_contacts_delete))},
                text={Text(stringResource(R.string.phone_contacts_delete_confirm,row.name,row.number))},
                confirmButton={TextButton(enabled=!busy,onClick={deleteContact(row)}){
                    Text(stringResource(R.string.phone_contacts_delete))}},
                dismissButton={TextButton(enabled=!busy,onClick={deleting=null}){
                    Text(stringResource(R.string.archive_cancel))}})
        }
        importPlan?.let{plan->
            DpDialog(onDismissRequest={if(!busy)importPlan=null},
                title={Text(stringResource(R.string.phone_contacts_import_confirm_title))},
                text={Text(stringResource(R.string.phone_contacts_import_confirm_summary,plan.selected.size,plan.added,plan.retained,plan.duplicate))},
                confirmButton={TextButton(enabled=!busy&&plan.added>0,onClick={commit(plan)}){Text(stringResource(R.string.done))}},
                dismissButton={TextButton(enabled=!busy,onClick={importPlan=null}){Text(stringResource(R.string.cancel))}})
        }
        Scaffold(topBar = { PageTitle(stringResource(R.string.phone_contacts_title)) { finish() } }) { padding ->
            BoxWithConstraints(Modifier.fillMaxSize().padding(padding).imePadding(), contentAlignment = Alignment.TopCenter) {
                val listLimit = maxHeight
                val scroll = rememberScrollState()
                LaunchedEffect(current) { scroll.scrollTo(0) }
                Column(Modifier.widthIn(max = 780.dp).fillMaxSize().verticalScroll(scroll).padding(horizontal = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (current == null) FilledTonalButton(enabled = !busy, onClick = {
                        editRow = null; addingTo = null; failure = null; editing = true
                    }) { Text(stringResource(R.string.phone_contacts_new)) }
                    var tools by remember { mutableStateOf(false) }
                    if (current == null) Disclosure(stringResource(R.string.ui_contacts_tools), tools) { tools = it }
                    if (tools && current == null) {
                        Text(stringResource(R.string.phone_contacts_hint),style=MaterialTheme.typography.bodySmall)
                        ActionFlow {
                            Button(onClick=::scan,enabled=!busy){Text(stringResource(R.string.phone_contacts_scan))}

                            OutlinedButton(enabled=!busy,onClick={
                                vcardPicker.launch(arrayOf("text/vcard","text/x-vcard","text/plain","application/octet-stream"))
                            }){Text(stringResource(R.string.phone_contacts_vcf))}
                        }
                        TextButton(enabled=!busy,onClick=::refreshLocal){Text(stringResource(R.string.phone_contacts_refresh_local))}
                        TextButton(enabled=!busy&&pendingExport==null&&saved.isNotEmpty(),onClick={prepareExport(saved)}){
                            Text(stringResource(R.string.phone_contacts_export))}
                        if(rows.isNotEmpty()&&rows.size<saved.size)
                            TextButton(enabled=!busy&&pendingExport==null,onClick={prepareExport(rows)}){
                                Text(stringResource(R.string.phone_contacts_export_selected,rows.size))
                            }
                    }
                    if(current==null)SystemContactActions(!busy,systemDraft,onClearDraft={systemDraft=null})
                    if(exported)Text(stringResource(R.string.phone_contacts_exported))
                    failure?.let{Text(stringResource(it),color=MaterialTheme.colorScheme.error)}
                    if(current!=null&&skipped>0)Text(stringResource(R.string.phone_contacts_skipped,skipped))
                    added?.let{Text(stringResource(R.string.phone_contacts_added,it))}
                    if(current?.simUnavailable==true)Text(stringResource(R.string.phone_contacts_sim_unavailable))
                    if(current?.accountsUnavailable==true)Text(stringResource(R.string.phone_contacts_accounts_unavailable))
                    var menu by remember{mutableStateOf(false)}
                    Box{
                        OutlinedButton(onClick={menu=true},enabled=!busy){
                            Text(stringResource(filter?.let(::sourceLabel)?:R.string.phone_contacts_all))
                        }
                        DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                            DropdownMenuItem(text={Text(stringResource(R.string.phone_contacts_all))},onClick={filter=null;menu=false})
                            PhoneContactSource.values().forEach{s->
                                DropdownMenuItem(text={Text(stringResource(sourceLabel(s)))},onClick={filter=s;menu=false})
                            }
                        }
                    }
                    if(current==null)ActionFlow {
                        FilterChip(selected=favoritesOnly,enabled=!busy,onClick={favoritesOnly=!favoritesOnly;assignedOnly=false},
                            label={Text(stringResource(R.string.phone_favorites))})
                        FilterChip(selected=assignedOnly,enabled=!busy,onClick={assignedOnly=!assignedOnly;favoritesOnly=false},
                            label={Text(stringResource(R.string.phone_speed_dial))})
                    }
                    OutlinedTextField(query,{query=it.take(256)},singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth(),
                        label={Text(stringResource(R.string.phone_contacts_search))})
                    if(current!=null){
                        Text(stringResource(R.string.phone_contacts_selection_count,selectedRows.size,rows.size),
                            style=MaterialTheme.typography.bodySmall)
                        ActionFlow {
                            TextButton(enabled=!busy&&selectedRows.size<rows.size,onClick={
                                selection=selection?.setVisible(rows,true)
                            }){Text(stringResource(R.string.phone_contacts_select_shown))}
                            TextButton(enabled=!busy&&selectedRows.isNotEmpty(),onClick={
                                selection=selection?.setVisible(rows,false)
                            }){Text(stringResource(R.string.phone_contacts_clear_shown))}
                        }
                        ActionFlow {
                            Button(enabled=!busy&&selectedRows.isNotEmpty(),onClick={prepareImport(selectedRows)}){
                                Text(stringResource(R.string.phone_contacts_import,selectedRows.size))
                            }
                            TextButton(enabled=!busy,onClick={preview=null;importPlan=null;filter=null;query=""}){Text(stringResource(R.string.archive_cancel))}
                        }
                        Text(stringResource(R.string.phone_contacts_selection_hint),style=MaterialTheme.typography.bodySmall)
                    }
                    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                    LazyColumn(Modifier.heightIn(max = listLimit).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)){
                        items(groups,key={it.key}){group->
                            Card(Modifier.fillMaxWidth()){
                                Column(Modifier.padding(12.dp)){
                                    if (current == null) Text(group.rows.first().name,style=MaterialTheme.typography.titleMedium)
                                    for(row in group.rows){
                                    if(current!=null){
                                        val checked=selection?.isSelected(row)==true
                                        Row(Modifier.fillMaxWidth().toggleable(value=checked,enabled=!busy,
                                            role=Role.Checkbox,onValueChange={value->selection=selection?.setVisible(listOf(row),value)})
                                            .padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
                                            Checkbox(checked=checked,onCheckedChange=null,enabled=!busy)
                                            Column(Modifier.weight(1f).padding(start=8.dp)){
                                                Text(row.name)
                                                Text(row.number)
                                                Text(stringResource(sourceLabel(row.source))+
                                                    (row.simSlot?.let{" · SIM ${it+1}"}?:""),style=MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                    }else{
                                        var menuOpen by remember(row) { mutableStateOf(false) }
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                if (row.name != group.rows.first().name) Text(row.name)
                                                Text((if (row.favorite) "★ " else "") + row.number)
                                                Text(stringResource(sourceLabel(row.source)) +
                                                    (row.simSlot?.let { " · SIM " + (it + 1) } ?: "") +
                                                    (row.speedSlot?.let { " · " + it } ?: ""),
                                                    style = MaterialTheme.typography.bodySmall)
                                            }
                                            FilledTonalIconButton(enabled = call.state == CallState.IDLE && !busy, onClick = {
                                                if (ContactSimAuthorization.free() && directSimRow == null) directSimRow = row
                                                else failure = R.string.sim_dial_error
                                            }) { Icon(Icons.Default.Call, stringResource(R.string.sim_dial_open) + " · " + row.number) }
                                            IconButton(enabled = !busy, onClick = {
                                                editRow = row; addingTo = null; failure = null; editing = true
                                            }) { Icon(Icons.Default.Edit, stringResource(R.string.phone_contacts_edit) + " · " + row.number) }
                                            Box {
                                                IconButton(enabled = !busy, onClick = { menuOpen = true }) {
                                                    Icon(Icons.Default.MoreVert, stringResource(R.string.ui_actions) + " · " + row.number)
                                                }
                                                DropdownMenu(expanded = menuOpen && !busy, onDismissRequest = { menuOpen = false }) {
                                                    DropdownMenuItem(text = { Text(stringResource(R.string.phone_shortcuts)) },
                                                        onClick = { menuOpen = false; failure = null; shortcutRow = row })
                                                    if (row.groupId != null || saved.size > 1) DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.phone_contacts_group_manage)) },
                                                        onClick = { menuOpen = false; failure = null; groupEdit = PhoneGroupEdit(row, saved.toList()) })
                                                    DropdownMenuItem(text = { Text(stringResource(R.string.system_contacts_copy)) },
                                                        onClick = { menuOpen = false; systemDraft = row })
                                                    DropdownMenuItem(text = { Text(stringResource(R.string.phone_contacts_delete),
                                                        color = MaterialTheme.colorScheme.error) }, onClick = { menuOpen = false; deleting = row })
                                                }
                                            }
                                        }
                                    }
                                    }
                                    if(current==null)TextButton(enabled=!busy,onClick={
                                        editRow=null;addingTo=group.rows.first();failure=null;editing=true
                                    }){Text(stringResource(R.string.phone_contacts_add_number))}
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
