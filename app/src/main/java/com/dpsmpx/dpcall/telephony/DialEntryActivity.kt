// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dpsmpx.dpcall.archive.DialEntryInput
import com.dpsmpx.dpcall.ui.theme.DPCallTheme

/** Inert ACTION_DIAL entry. Only the opted-in experimental overlay exports it. */
class DialEntryActivity:ComponentActivity(){
    private var entry by mutableStateOf<Pair<Long,String>?>(null)
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if(!accept(intent)){finish();return}
        setContent{DPCallTheme{
            entry?.let{current->key(current.first){
                SimDialDialog(current.second,onDismiss={finish()})
            }}
        }}
    }
    override fun onNewIntent(intent:Intent){
        super.onNewIntent(intent)
        setIntent(intent)
        // Even the same number is a new intent: no old confirmation or pending UI.
        if(!accept(intent)){entry=null;finish()}
    }
    private fun accept(intent:Intent):Boolean{
        if(intent.action!=Intent.ACTION_DIAL)return false
        val data=intent.data
        val initial=DialEntryInput.initial(data!=null,data?.scheme,data?.schemeSpecificPart,
            data?.fragment!=null,data?.isOpaque?:true)?:return false
        entry=((entry?.first?:0L)+1L) to initial
        return true
    }
}
