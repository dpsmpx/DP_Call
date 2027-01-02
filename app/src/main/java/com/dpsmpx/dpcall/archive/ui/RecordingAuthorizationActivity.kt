// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import com.dpsmpx.dpcall.ui.components.ActionFlow
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.archive.platform.ArchiveKeyVault
import com.dpsmpx.dpcall.archive.platform.ArchiveSettings
import com.dpsmpx.dpcall.call.CallManager
import com.dpsmpx.dpcall.call.LocalRecordingPhase
import com.dpsmpx.dpcall.ui.theme.DPCallTheme
import kotlinx.coroutines.*

/** Only existing archives can be used. No key initialization/reset during a call.
 * No catalog is opened; a live foreground policy is revoked after one writer is minted.
 * External credential UI is the only permitted background transition before handoff.
 */
class RecordingAuthorizationActivity:ComponentActivity(){
    private lateinit var vault:ArchiveKeyVault
    private lateinit var settings:ArchiveSettings
    private var token=""
    private var resumed=false
    private var awaiting=false
    private var confirmed=false
    private var handedOff=false
    private var registered=false
    private var policy:ArchiveSessionPolicy?=null
    private var busy by mutableStateOf(false)
    private var mode by mutableStateOf<ArchiveKeyVault.Mode?>(null)
    private var passwordReady by mutableStateOf(false)
    private var minutes by mutableIntStateOf(RecordingLimits.DEFAULT_MINUTES)
    private var error by mutableStateOf<Int?>(null)
    private val screenOff=object:BroadcastReceiver(){
        override fun onReceive(context:Context?,intent:Intent?){abort()}
    }
    private val credential=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){result->
        if(!awaiting || result.resultCode!=Activity.RESULT_OK || CallManager.recordingAuthorizationPermit(token)==null){
            abort()
        }else{
            awaiting=false;confirmed=true;continueAuth()
        }
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        token=intent.getStringExtra(EXTRA_TOKEN).orEmpty()
        if(savedInstanceState!=null || CallManager.recordingAuthorizationPermit(token)==null){abort();return}
        vault=ArchiveKeyVault(this)
        settings=ArchiveSettings(this)
        minutes=settings.recordingMinutes
        ContextCompat.registerReceiver(this,screenOff,IntentFilter(Intent.ACTION_SCREEN_OFF),ContextCompat.RECEIVER_NOT_EXPORTED)
        registered=true
        setContent{DPCallTheme{Content()}}
        lifecycleScope.launch{
            try{mode=withContext(Dispatchers.IO){vault.mode()}}
            catch(e:CancellationException){throw e}
            catch(_:Exception){error=R.string.archive_auth_error}
        }
        lifecycleScope.launch{
            CallManager.uiState.collect{
                if(!handedOff && it.localRecording !in setOf(LocalRecordingPhase.AUTH_REQUIRED,LocalRecordingPhase.PREPARING,LocalRecordingPhase.ACTIVE)){
                    abort()
                }
            }
        }
    }
    override fun onResume(){super.onResume();resumed=true;continueAuth()}
    override fun onPause(){
        resumed=false
        if(!awaiting && !handedOff)abort()
        super.onPause()
    }
    override fun onDestroy(){
        policy?.revoke()
        if(!handedOff)CallManager.cancelRecordingAuthorization(token)
        if(registered)unregisterReceiver(screenOff)
        super.onDestroy()
    }
    private fun abort(){
        awaiting=false;confirmed=false;policy?.revoke()
        if(!handedOff)CallManager.cancelRecordingAuthorization(token)
        finish()
    }
    private fun begin(){
        if(!resumed||busy||awaiting||isFinishing)return
        val current=mode ?: return
        if(current==ArchiveKeyVault.Mode.NOT_INITIALIZED)return
        try{
            if(vault.deviceIsSecure()){
                val intent=vault.confirmationIntent(getString(R.string.recording_local_auth))
                    ?:throw SecurityException("No device credential")
                awaiting=true
                credential.launch(intent)
            }else if(current==ArchiveKeyVault.Mode.PASSWORD)passwordReady=true
            else error=R.string.archive_auth_error
        }catch(_:Exception){awaiting=false;error=R.string.archive_auth_error}
    }
    private fun continueAuth(){
        if(!resumed||!confirmed||busy||isFinishing)return
        if(mode==ArchiveKeyVault.Mode.DEVICE)open(null)
        else if(mode==ArchiveKeyVault.Mode.PASSWORD)passwordReady=true
    }
    private fun open(password:CharArray?){
        val permit=CallManager.recordingAuthorizationPermit(token)
        if(!resumed||busy||isFinishing||permit==null){password?.fill('\u0000');abort();return}
        if(vault.deviceIsSecure()&&!confirmed){password?.fill('\u0000');abort();return}
        if(password!=null&&!settings.passwordAllowed()){
            password.fill('\u0000');error=R.string.archive_password_wait;return
        }
        val selected=mode
        val durationMinutes=minutes
        busy=true;error=null
        val session=ArchiveSessionPolicy(SystemClock::elapsedRealtime,30_000)
        policy=session
        lifecycleScope.launch{
            try{
                val store=withContext(Dispatchers.IO){
                    val key=when(selected){
                        ArchiveKeyVault.Mode.DEVICE->vault.openDevice()
                        ArchiveKeyVault.Mode.PASSWORD->{
                            settings.passwordAttempt()
                            vault.openPassword(requireNotNull(password)).also{settings.passwordSuccess()}
                        }
                        else->throw SecurityException("Initialize archive first")
                    }
                    EncryptedArchiveStore(vault.archiveRoot.toPath(),key)
                }
                if(!resumed||isFinishing||CallManager.recordingAuthorizationPermit(token)!==permit){abort();return@launch}
                session.authenticated()
                val archive=AuthorizedArchive(store,session)
                if(!CallManager.authorizeLocalRecording(permit,archive,durationMinutes){ok->
                    archive.revoke()
                    if(ok){handedOff=true;finish()}
                    else abort()
                }){archive.revoke();abort()}
            }catch(e:CancellationException){session.revoke();throw e}
            catch(_:Exception){
                session.revoke()
                if(!isFinishing){busy=false;confirmed=false;passwordReady=false;error=R.string.archive_auth_error}
            }finally{password?.fill('\u0000')}
        }
    }
    @Composable private fun Content(){
        var password by remember{mutableStateOf("")}
        Scaffold{padding->
            Column(Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState())
                .padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)){
                Text(stringResource(R.string.recording_local_auth),style=MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.recording_auth_notice), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.recording_duration_limit))
                ActionFlow {
                    for(choice in RecordingLimits.choices)FilterChip(selected=minutes==choice,enabled=!busy&&!awaiting,
                        onClick={minutes=choice;settings.recordingMinutes=choice},label={Text(stringResource(R.string.archive_minutes,choice))})
                }
                error?.let{Text(stringResource(it),color=MaterialTheme.colorScheme.error)}
                when{
                    mode==ArchiveKeyVault.Mode.NOT_INITIALIZED->Text(stringResource(R.string.recording_auth_initialize))
                    passwordReady->{
                        OutlinedTextField(password,{password=it.take(256)},enabled=!busy,singleLine=true,
                            visualTransformation=PasswordVisualTransformation(),label={Text(stringResource(R.string.recording_auth_password))})
                        Button(enabled=!busy&&password.length in 8..256,onClick={
                            val value=password.toCharArray();password="";open(value)
                        }){Text(stringResource(R.string.archive_unlock))}
                    }
                    else->Button(enabled=mode!=null&&!busy&&!awaiting,onClick=::begin){Text(stringResource(R.string.archive_unlock))}
                }
                if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                TextButton(onClick=::abort){Text(stringResource(R.string.archive_cancel))}
            }
        }
    }
    companion object {const val EXTRA_TOKEN="recording_authorization_token"}
}
